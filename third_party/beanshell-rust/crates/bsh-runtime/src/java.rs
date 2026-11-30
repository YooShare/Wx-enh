//! Conversion between interpreter values and JNI values.

use crate::error::{Error, Result};
use crate::interp::Interpreter;
use crate::value::Value;
use bsh_jvm::{JError, JObj, JVal};
use std::sync::Arc;
use std::cell::RefCell;
use std::rc::Rc;
use std::ops::{Deref, DerefMut};
use crate::value::ArrayValue;

/// A synchronous Java invocation's exported arrays. Nothing is cached globally
/// or kept after the call; this is not a persistent Java backing/async contract.
#[derive(Default)]
pub struct Arguments {
    values: Vec<JVal>,
    arrays: Vec<(Rc<RefCell<ArrayValue>>, Arc<JObj>)>,
}

impl Deref for Arguments {
    type Target = Vec<JVal>;
    fn deref(&self) -> &Self::Target { &self.values }
}
impl DerefMut for Arguments {
    fn deref_mut(&mut self) -> &mut Self::Target { &mut self.values }
}

impl Arguments {
    pub fn push_value(&mut self, interp: &mut Interpreter, value: &Value) -> Result<()> {
        let converted = to_jval_inner(interp, value, &mut self.arrays)?;
        self.values.push(converted);
        Ok(())
    }

    fn import_value(&self, value: JVal) -> Value {
        if let JVal::Obj(object) = &value {
            for (array, exported) in &self.arrays {
                if object.jvm().same_object(object, exported) {
                    return Value::Array(array.clone());
                }
            }
        }
        from_jval(value)
    }

    fn copy_back(&self) -> Result<()> {
        let mut first_error = None;
        for (array, object) in &self.arrays {
            // Do not hold a RefCell borrow across JNI or callbacks. Read every
            // element before committing, preserving component/dimension metadata.
            let read = (|| {
                let jvm = object.jvm();
                let len = jvm.array_len(object).map_err(error)?;
                let mut items = Vec::with_capacity(len);
                for index in 0..len {
                    items.push(self.import_value(jvm.array_get(object, index).map_err(error)?));
                }
                Ok::<_, Error>(items)
            })();
            match read {
                Ok(items) => array.borrow_mut().items = items,
                Err(failure) => if first_error.is_none() { first_error = Some(failure); },
            }
        }
        match first_error { Some(failure) => Err(failure), None => Ok(()) }
    }

    pub fn finish(&self, result: std::result::Result<JVal, JError>) -> Result<Value> {
        // Java can mutate a buffer before throwing. Always copy back before
        // propagating the original exception, never use `?` on the call first.
        let copied = self.copy_back();
        match result {
            Ok(value) => { copied?; Ok(self.import_value(value)) }
            Err(original) => {
                if let Err(failure) = copied {
                    if let JError::Thrown(thrown) = &original {
                        let jvm = thrown.jvm();
                        if let Ok(suppressed) = jvm.new_instance(bsh_jvm::RuntimeId(0), "java.lang.IllegalStateException", &[JVal::Str(format!("Array writeback failed: {}", failure))]) {
                            let _ = jvm.call(thrown, "addSuppressed", &[suppressed]);
                        }
                    }
                }
                Err(error(original))
            }
        }
    }
}

pub fn error(e: JError) -> Error {
    match e {
        JError::Thrown(o) => Error::Thrown(Value::Java(o)),
        JError::Api(m) => Error::Eval(m),
    }
}

pub fn from_jval(v: JVal) -> Value {
    match v {
        JVal::Null => Value::Null,
        JVal::Bool(b) => Value::Bool(b),
        JVal::Char(c) => Value::Char(c),
        JVal::Byte(b) => Value::Byte(b),
        JVal::Short(s) => Value::Short(s),
        JVal::Int(i) => Value::Int(i),
        JVal::Long(l) => Value::Long(l),
        JVal::Float(f) => Value::Float(f),
        JVal::Double(d) => Value::Double(d),
        JVal::Str(s) => Value::string(s),
        JVal::Obj(o) => {
            if let Some(handle) = o.script_handle {
                if let Some(value) = crate::proxy::scripted_value(handle) { return value; }
            }
            Value::Java(o)
        },
    }
}

pub fn to_jval(interp: &mut Interpreter, v: &Value) -> Result<JVal> {
    to_jval_inner(interp, v, &mut Vec::new())
}

fn to_jval_inner(interp: &mut Interpreter, v: &Value,
                 arrays: &mut Vec<(Rc<RefCell<ArrayValue>>, Arc<JObj>)>) -> Result<JVal> {
    Ok(match v {
        Value::Void | Value::Null => JVal::Null,
        Value::Bool(b) => JVal::Bool(*b),
        Value::Char(c) => JVal::Char(*c),
        Value::Byte(b) => JVal::Byte(*b),
        Value::Short(s) => JVal::Short(*s),
        Value::Int(i) => JVal::Int(*i),
        Value::Long(l) => JVal::Long(*l),
        Value::Float(f) => JVal::Float(*f),
        Value::Double(d) => JVal::Double(*d),
        Value::Str(s) => JVal::Str(s.to_string()),
        Value::Java(o) => JVal::Obj(o.clone()),
        Value::Class(c) => {
            let jvm = interp
                .jvm()
                .ok_or_else(|| Error::eval("No JVM available"))?;
            let class = jvm.class_ref(interp.runtime_id, &c.name).map_err(error)?;
            JVal::Obj(class)
        }
        Value::Array(a) => {
            if let Some((_, exported)) = arrays.iter().find(|(existing, _)| Rc::ptr_eq(existing, a)) {
                return Ok(JVal::Obj(exported.clone()));
            }
            let jvm = interp
                .jvm()
                .ok_or_else(|| Error::eval("No JVM available"))?;
            let (component, items) = {
                let b = a.borrow();
                let component = component_name(interp, &b.component);
                (component, b.items.clone())
            };
            let created = jvm
                .new_array(interp.runtime_id, &component, items.len())
                .map_err(error)?;
            let obj: Arc<JObj> = match created {
                JVal::Obj(o) => o,
                _ => return Err(Error::eval("Cannot create Java array")),
            };
            // Register before descending: repeated arguments and nested aliases
            // share the same Java array, including an Object[] self-reference.
            arrays.push((a.clone(), obj.clone()));
            for (i, item) in items.iter().enumerate() {
                let jv = to_jval_inner(interp, item, arrays)?;
                jvm.array_set(&obj, i, &jv).map_err(error)?;
            }
            JVal::Obj(obj)
        }
        Value::Object(o) => {
            let java = o.borrow().java.clone();
            match java {
                Some(java) => JVal::Obj(java),
                None => crate::proxy::boxed_object(interp, v)?,
            }
        }
        Value::Builtin(b) => {
            let class_name = {
                let b = b.borrow();
                b.class_name().to_string()
            };
            if matches!(
                class_name.as_str(),
                "ArrayList" | "LinkedList" | "HashSet" | "Set" | "Vector"
            ) {
                let items = crate::builtins::iterate(interp, v)?;
                let jvm = interp
                    .jvm()
                    .ok_or_else(|| Error::eval("No JVM available"))?;
                let created = jvm
                    .new_instance(interp.runtime_id, "java.util.ArrayList", &[])
                    .map_err(error)?;
                let list = match created {
                    JVal::Obj(o) => o,
                    _ => return Err(Error::eval("Cannot create java.util.ArrayList")),
                };
                for item in items {
                    let jv = to_jval_inner(interp, &item, arrays)?;
                    jvm.call(&list, "add", &[jv]).map_err(error)?;
                }
                JVal::Obj(list)
            } else {
                return Err(Error::eval(format!(
                    "Cannot pass host object {} to Java",
                    class_name
                )));
            }
        }
        Value::Lambda(_) | Value::MethodRef(_) => return Err(Error::eval(
            "A lambda or method reference needs a target functional interface when passed to Java",
        )),
        Value::Namespace(ns) => {
            // bsh.This is a Runnable whose run() calls the namespace's run().
            let target = crate::proxy::ProxyTarget::Namespace(ns.clone());
            let proxy =
                crate::proxy::make_proxy(interp, &["java.lang.Runnable".to_string()], target)?;
            match proxy {
                Value::Java(object) => JVal::Obj(object),
                _ => return Err(Error::eval("Cannot create a Runnable for this namespace")),
            }
        }
        Value::Method(_) => {
            return Err(Error::eval(format!(
                "Cannot convert {} to a Java value",
                v.type_name()
            )))
        }
    })
}

fn component_name(interp: &mut Interpreter, ty: &Option<bsh_syntax::ast::TypeRef>) -> String {
    let ty = match ty {
        Some(t) => t,
        None => return "java.lang.Object".to_string(),
    };
    // Primitive array TypeRefs have an empty name vector (the primitive is
    // stored separately). Returning the empty base name produces JNI lookups
    // such as Class.forName("") and breaks boolean[]/int[] method arguments.
    if let Some(primitive) = ty.primitive {
        return primitive.name().to_string();
    }
    let name = ty.base_name();
    if interp
        .jvm()
        .map(|j| j.class_exists(interp.runtime_id, &name))
        .unwrap_or(false)
    {
        return name;
    }
    if let Some(class) = interp.resolve_class(&name) {
        return class.name.clone();
    }
    let candidate = format!("java.lang.{}", name);
    if interp
        .jvm()
        .map(|j| j.class_exists(interp.runtime_id, &candidate))
        .unwrap_or(false)
    {
        return candidate;
    }
    name
}
