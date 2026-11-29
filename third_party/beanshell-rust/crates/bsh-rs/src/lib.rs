//! JNI entry points for the Rust BeanShell interpreter.
//!
//! Each bsh.Interpreter instance owns one engine (global namespace) here, so
//! multiple plugins do not share variables or script methods.

#[cfg(test)]
mod tests;
#[cfg(test)]
mod jni_tests;

use bsh_runtime::Interpreter;
use bincode::Options;
use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::ffi::{c_char, c_void};
use std::io::Write;
use std::ptr;
use std::rc::Rc;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, OnceLock, TryLockError};
use std::ops::{Deref, DerefMut};

pub type JObject = *mut c_void;
pub type JString = *mut c_void;
pub type JArray = *mut c_void;
pub type JClass = *mut c_void;
pub type JLong = i64;
pub type JInt = i32;
pub type JBoolean = u8;

const JNI_VERSION_1_6: JInt = 0x0001_0006;

#[repr(C)]
pub struct JniEnvRaw {
    functions: *const *const c_void,
}

pub type Env = *mut JniEnvRaw;

unsafe fn env_fn(env: Env, index: usize) -> *const c_void {
    let table = (*env).functions;
    *table.add(index)
}

unsafe fn get_string_chars(env: Env, s: JString) -> *const u16 {
    let f: unsafe extern "system" fn(Env, JString, *mut u8) -> *const u16 =
        std::mem::transmute(env_fn(env, 165));
    f(env, s, ptr::null_mut())
}

unsafe fn release_string_chars(env: Env, s: JString, chars: *const u16) {
    let f: unsafe extern "system" fn(Env, JString, *const u16) =
        std::mem::transmute(env_fn(env, 166));
    f(env, s, chars);
}

unsafe fn get_string_length(env: Env, s: JString) -> i32 {
    let f: unsafe extern "system" fn(Env, JString) -> i32 = std::mem::transmute(env_fn(env, 164));
    f(env, s)
}

unsafe fn new_string(env: Env, chars: *const u16, len: i32) -> JString {
    let f: unsafe extern "system" fn(Env, *const u16, i32) -> JString =
        std::mem::transmute(env_fn(env, 163));
    f(env, chars, len)
}

unsafe fn get_array_length(env: Env, array: JArray) -> i32 {
    let f: unsafe extern "system" fn(Env, JArray) -> i32 = std::mem::transmute(env_fn(env, 171));
    f(env, array)
}

unsafe fn get_object_array_element(env: Env, array: JArray, index: i32) -> JObject {
    let f: unsafe extern "system" fn(Env, JArray, i32) -> JObject =
        std::mem::transmute(env_fn(env, 173));
    f(env, array, index)
}

fn read_java_string(env: Env, s: JString) -> String {
    unsafe {
        if s.is_null() {
            return String::new();
        }
        let len = get_string_length(env, s);
        let chars = get_string_chars(env, s);
        if chars.is_null() {
            return String::new();
        }
        let slice = std::slice::from_raw_parts(chars, len as usize);
        let text = String::from_utf16_lossy(slice);
        release_string_chars(env, s, chars);
        text
    }
}

fn to_java_string(env: Env, text: &str) -> JString {
    let mut units: Vec<u16> = text.encode_utf16().collect();
    unsafe { new_string(env, units.as_mut_ptr(), units.len() as i32) }
}

fn log(message: &str) {
    #[cfg(target_os = "android")]
    unsafe {
        extern "C" {
            fn __android_log_write(prio: i32, tag: *const c_char, text: *const c_char) -> i32;
        }
        let tag = std::ffi::CString::new("bsh-rs").unwrap();
        let text = std::ffi::CString::new(message.replace('\u{0}', "")).unwrap();
        __android_log_write(4, tag.as_ptr(), text.as_ptr());
    }
    #[cfg(not(target_os = "android"))]
    {
        eprintln!("[bsh-rs] {}", message);
    }
}

fn throw_runtime(env: Env, message: &str) {
    unsafe {
        let find_class: unsafe extern "system" fn(Env, *const c_char) -> JClass =
            std::mem::transmute(env_fn(env, 6));
        let class = find_class(
            env,
            b"java/lang/RuntimeException\0".as_ptr() as *const c_char,
        );
        if class.is_null() {
            return;
        }
        let mut encoded = Vec::new();
        for unit in message.encode_utf16() {
            match unit {
                1..=0x7f => encoded.push(unit as u8),
                0..=0x7ff => {
                    encoded.push((0xc0 | (unit >> 6)) as u8);
                    encoded.push((0x80 | (unit & 0x3f)) as u8);
                }
                _ => {
                    encoded.push((0xe0 | (unit >> 12)) as u8);
                    encoded.push((0x80 | ((unit >> 6) & 0x3f)) as u8);
                    encoded.push((0x80 | (unit & 0x3f)) as u8);
                }
            }
        }
        encoded.push(0);
        let throw_new: unsafe extern "system" fn(Env, JClass, *const c_char) -> JInt =
            std::mem::transmute(env_fn(env, 14));
        throw_new(env, class, encoded.as_ptr() as *const c_char);
        let delete_local: unsafe extern "system" fn(Env, JObject) = std::mem::transmute(env_fn(env, 23));
        delete_local(env, class);
    }
}

struct SharedSink {
    out: Rc<RefCell<Vec<u8>>>,
    at_line_start: bool,
}

/// Local time prefix for script output: [HH:MM:SS.mmm].
#[cfg(target_os = "android")]
fn local_time_prefix() -> String {
    #[repr(C)]
    struct Tm {
        tm_sec: i32,
        tm_min: i32,
        tm_hour: i32,
        tm_mday: i32,
        tm_mon: i32,
        tm_year: i32,
        tm_wday: i32,
        tm_yday: i32,
        tm_isdst: i32,
        tm_gmtoff: i64,
        tm_zone: *const std::os::raw::c_char,
    }
    extern "C" {
        fn localtime_r(timer: *const i64, result: *mut Tm) -> *mut Tm;
    }
    let now = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default();
    let seconds = now.as_secs() as i64;
    let millis = now.subsec_millis();
    unsafe {
        let mut tm: Tm = std::mem::zeroed();
        if localtime_r(&seconds, &mut tm).is_null() {
            return String::new();
        }
        format!(
            "[{:02}:{:02}:{:02}.{:03}] ",
            tm.tm_hour, tm.tm_min, tm.tm_sec, millis
        )
    }
}

#[cfg(not(target_os = "android"))]
fn local_time_prefix() -> String {
    String::new()
}

impl Write for SharedSink {
    fn write(&mut self, data: &[u8]) -> std::io::Result<usize> {
        let mut out = self.out.borrow_mut();
        for &byte in data {
            if self.at_line_start {
                out.extend_from_slice(local_time_prefix().as_bytes());
                self.at_line_start = false;
            }
            out.push(byte);
            if byte == b'\n' {
                self.at_line_start = true;
            }
        }
        Ok(data.len())
    }
    fn flush(&mut self) -> std::io::Result<()> {
        Ok(())
    }
}

struct Runtime {
    #[allow(dead_code)]
    id: u64,
    interpreter: Interpreter,
    output: Rc<RefCell<Vec<u8>>>,
}

// Existing serialized-runtime ownership model: every access/clone/drop of the
// script Rc graph is under its owning slot guard. Only JVal/global JNI refs may
// escape that guard; no interpreter pointer is sent to a different thread.
unsafe impl Send for Runtime {}

struct EngineSlot {
    runtime: Mutex<Option<Runtime>>,
    wake: Arc<bsh_runtime::proxy::CallbackWake>,
}

static ENGINES: OnceLock<Mutex<HashMap<u64, Arc<EngineSlot>>>> = OnceLock::new();
static NEXT_ENGINE: AtomicU64 = AtomicU64::new(1);

thread_local! {
    static CURRENT_INTERPRETER: Cell<*mut Interpreter> = Cell::new(ptr::null_mut());
    static CURRENT_SESSION: Cell<*mut Runtime> = Cell::new(ptr::null_mut());
    static CURRENT_ENGINE: Cell<u64> = Cell::new(0);
    // Same-thread re-entry only, including A -> B -> A. These addresses are
    // never stored in a callback ticket or shared with another thread.
    static ACTIVE_SESSIONS: RefCell<Vec<(u64, *mut Runtime)>> = RefCell::new(Vec::new());
}

fn engines() -> &'static Mutex<HashMap<u64, Arc<EngineSlot>>> {
    ENGINES.get_or_init(|| Mutex::new(HashMap::new()))
}

fn lock_engines() -> MutexGuard<'static, HashMap<u64, Arc<EngineSlot>>> {
    engines().lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn engine_slot(engine: u64) -> Result<Arc<EngineSlot>, String> {
    lock_engines().get(&engine).cloned()
        .ok_or_else(|| format!("Script engine is closed: {}", engine))
}

fn create_engine() -> u64 {
    let id = NEXT_ENGINE.fetch_add(1, Ordering::Relaxed);
    let runtime = new_runtime(id);
    let wake = runtime.interpreter.callback_queue.wake();
    lock_engines().insert(id, Arc::new(EngineSlot { runtime: Mutex::new(Some(runtime)), wake }));
    id
}

struct RuntimeGuard<'a> {
    state: Option<MutexGuard<'a, Option<Runtime>>>,
    wake: Arc<bsh_runtime::proxy::CallbackWake>,
}

impl Deref for RuntimeGuard<'_> {
    type Target = Runtime;
    fn deref(&self) -> &Runtime { self.state.as_ref().unwrap().as_ref().unwrap() }
}
impl DerefMut for RuntimeGuard<'_> {
    fn deref_mut(&mut self) -> &mut Runtime { self.state.as_mut().unwrap().as_mut().unwrap() }
}
impl Drop for RuntimeGuard<'_> {
    fn drop(&mut self) {
        // Unlock first; the waiter observes this release even if it arrived
        // immediately after the previous session's final cooperative pump.
        drop(self.state.take());
        self.wake.notify();
    }
}

impl EngineSlot {
    fn lock(&self) -> Result<RuntimeGuard<'_>, String> {
        let state = self.runtime.lock().unwrap_or_else(|error| error.into_inner());
        if state.is_none() { return Err("Script engine is closed".to_string()); }
        Ok(RuntimeGuard { state: Some(state), wake: self.wake.clone() })
    }

    fn try_lock(&self) -> Result<Option<RuntimeGuard<'_>>, String> {
        let state = match self.runtime.try_lock() {
            Ok(state) => state,
            Err(TryLockError::WouldBlock) => return Ok(None),
            Err(TryLockError::Poisoned(error)) => error.into_inner(),
        };
        if state.is_none() { return Err("Script engine is closed".to_string()); }
        Ok(Some(RuntimeGuard { state: Some(state), wake: self.wake.clone() }))
    }
}

struct CurrentGuard {
    interpreter: *mut Interpreter,
    session: *mut Runtime,
    engine: u64,
}

impl CurrentGuard {
    fn enter(session: &mut Runtime) -> Self {
        let pointer = session as *mut Runtime;
        let previous = Self {
            interpreter: CURRENT_INTERPRETER.with(|cell| cell.replace(&mut session.interpreter)),
            session: CURRENT_SESSION.with(|cell| cell.replace(pointer)),
            engine: CURRENT_ENGINE.with(|cell| cell.replace(session.id)),
        };
        ACTIVE_SESSIONS.with(|sessions| sessions.borrow_mut().push((session.id, pointer)));
        bsh_runtime::proxy::set_current_owner(session.id);
        previous
    }
}
impl Drop for CurrentGuard {
    fn drop(&mut self) {
        ACTIVE_SESSIONS.with(|sessions| { sessions.borrow_mut().pop(); });
        CURRENT_INTERPRETER.with(|cell| cell.set(self.interpreter));
        CURRENT_SESSION.with(|cell| cell.set(self.session));
        CURRENT_ENGINE.with(|cell| cell.set(self.engine));
        bsh_runtime::proxy::set_current_owner(self.engine);
    }
}

fn active_session(engine: u64) -> Option<*mut Runtime> {
    ACTIVE_SESSIONS.with(|sessions| sessions.borrow().iter().rev()
        .find(|(id, _)| *id == engine).map(|(_, pointer)| *pointer))
}

fn new_runtime(id: u64) -> Runtime {
    ensure_callback_handler();
    let output = Rc::new(RefCell::new(Vec::new()));
    let sink = SharedSink {
        out: output.clone(),
        at_line_start: true,
    };
    let mut interpreter = Interpreter::new(Box::new(sink));
    interpreter.runtime_id = bsh_jvm::RuntimeId(id);
    Runtime {
        id,
        interpreter,
        output,
    }
}

/// Foreign callbacks retry their own engine after it becomes idle. Cooperative
/// pumping remains available for worker Runnables, but never steals UI work.
fn ensure_callback_handler() {
    bsh_jvm::set_proxy_handler(Box::new(|handle, method, args| {
        let owner = bsh_runtime::proxy::owner_of(handle)
            .ok_or_else(|| format!("Unknown or closed proxy handle {}", handle))?;
        if let Some(pointer) = active_session(owner) {
            // Same thread and the matching owner guard is already held.
            let session = unsafe { &mut *pointer };
            let _current = CurrentGuard::enter(session);
            return bsh_runtime::proxy::dispatch_current(&mut session.interpreter, handle, method, args);
        }
        let slot = engine_slot(owner)?;
        if let Some(mut session) = slot.try_lock()? {
            let _current = CurrentGuard::enter(&mut session);
            return bsh_runtime::proxy::dispatch_current(&mut session.interpreter, handle, method, args);
        }
        let ui_thread = bsh_jvm::global().ok_or_else(|| "No JVM available".to_string())?
            .is_ui_thread().map_err(|error| error.to_string())?;
        let ticket = bsh_runtime::proxy::enqueue_callback(handle, method, args, ui_thread)?;
        let wake = bsh_runtime::proxy::ticket_wake(&ticket);
        loop {
            // Observe before attempting the lock: a release between our failed
            // try_lock and wait changes the sequence, so cannot be missed.
            let observed = wake.observed();
            if let Some(result) = ticket.result() { return result; }
            if let Some(mut session) = slot.try_lock()? {
                let _current = CurrentGuard::enter(&mut session);
                bsh_runtime::proxy::dispatch_ticket(&mut session.interpreter, &ticket);
                if let Some(result) = ticket.result() { return result; }
            }
            ticket.wait(observed);
        }
    }));
}

fn with_engine<T>(engine: u64, f: impl FnOnce(&mut Runtime) -> T) -> Result<T, String> {
    if let Some(pointer) = active_session(engine) {
        // Re-entry is thread-local and retains the outer exclusive owner guard.
        let session = unsafe { &mut *pointer };
        let _current = CurrentGuard::enter(session);
        return Ok(f(session));
    }
    let slot = engine_slot(engine)?;
    let mut session = slot.lock()?;
    let _current = CurrentGuard::enter(&mut session);
    Ok(f(&mut session))
}

const AST_HEADER: &[u8; 8] = b"BSHAST\0\x01";
const MAX_AST_BYTES: usize = 16 * 1024 * 1024;

fn ast_options() -> impl Options {
    bincode::DefaultOptions::new()
        .with_fixint_encoding()
        .with_limit((MAX_AST_BYTES - AST_HEADER.len()) as u64)
        .reject_trailing_bytes()
}

fn compile_ast(source: &str) -> Result<Vec<u8>, String> {
    let program = parse_source(source)?;
    let payload = ast_options().serialize(&program).map_err(|error| format!("AST encode: {error}"))?;
    let mut bytes = Vec::with_capacity(AST_HEADER.len() + payload.len());
    bytes.extend_from_slice(AST_HEADER);
    bytes.extend_from_slice(&payload);
    Ok(bytes)
}

fn decode_ast(bytes: &[u8]) -> Result<bsh_syntax::Program, String> {
    if bytes.len() > MAX_AST_BYTES {
        return Err("AST exceeds 16 MiB limit".into());
    }
    if !bytes.starts_with(AST_HEADER) {
        return Err("Invalid AST header or unsupported version".into());
    }
    ast_options().deserialize(&bytes[AST_HEADER.len()..])
        .map_err(|error| format!("AST decode: {error}"))
}

#[cfg(test)]
fn eval_ast_session(engine: u64, program: &bsh_syntax::Program, source_name: &str)
    -> (String, Result<bsh_runtime::Value, String>) {
    run_session_with(engine, |interpreter| interpreter.eval_named_program(program, source_name), |_, value| Ok(value))
}

fn validate_source(source: &str) -> Result<(), String> {
    parse_source(source).map(|_| ())
}

#[cfg(test)]
fn eval_source_session(engine: u64, source: &str, source_name: &str)
    -> (String, Result<bsh_runtime::Value, String>) {
    run_session_with(engine, |interpreter| interpreter.eval_named_source(source, source_name), |_, value| Ok(value))
}

fn parse_source(source: &str) -> Result<bsh_syntax::Program, String> {
    let program = bsh_syntax::parse(source)
        .map_err(|error| Interpreter::parse_error_message(source, &error))?;
    for stmt in &program.stmts {
        let is_native = match &stmt.kind {
            bsh_syntax::StmtKind::Method(method) => method.modifiers.is_native,
            bsh_syntax::StmtKind::VarDecl(declaration) => declaration.modifiers.is_native,
            bsh_syntax::StmtKind::Class(declaration) => declaration.modifiers.is_native,
            _ => false,
        };
        if is_native {
            let error = bsh_syntax::SyntaxError::new("Top-level native declarations are not supported", stmt.span);
            return Err(Interpreter::parse_error_message(source, &error));
        }
    }
    Ok(program)
}

#[cfg(test)]
fn eval_session(
    engine: u64,
    source: &str,
    file: Option<&str>,
) -> (String, Result<bsh_runtime::Value, String>) {
    run_session_with(engine, |interpreter| match file {
        Some(path) => interpreter.eval_file(path),
        None => interpreter.eval_source(source),
    }, |_, value| Ok(value))
}

fn run_session_with<T>(
    engine: u64,
    eval: impl FnOnce(&mut Interpreter) -> bsh_runtime::error::Result<bsh_runtime::Value>,
    finish: impl FnOnce(&mut Interpreter, bsh_runtime::Value) -> Result<T, String>,
) -> (String, Result<T, String>) {
    with_engine(engine, |session| {
        session.output.borrow_mut().clear();
        session.interpreter.async_threads.clear();
        let result = eval(&mut session.interpreter);
        session.interpreter.await_started_threads(2000);
        session.interpreter.settle_callbacks(2, 100);
        session.interpreter.drain_java_errors();
        let text = String::from_utf8_lossy(&session.output.borrow()).to_string();
        if !text.is_empty() { log(text.trim_end()); }
        // Conversion AND dropping the script Value happen before unlocking the
        // slot. Only thread-safe JNI global references can escape to callers.
        let result = result.map_err(|error| error.to_string())
            .and_then(|value| finish(&mut session.interpreter, value));
        (text, result)
    }).unwrap_or_else(|error| (String::new(), Err(error)))
}

fn run_session(
    engine: u64,
    eval: impl FnOnce(&mut Interpreter) -> bsh_runtime::error::Result<bsh_runtime::Value>,
) -> (String, Result<bsh_jvm::JVal, String>) {
    run_session_with(engine, eval, |interpreter, value| {
        bsh_runtime::java::to_jval(interpreter, &value).map_err(|error| error.to_string())
    })
}

fn eval_jval_session(engine: u64, source: &str, file: Option<&str>)
    -> (String, Result<bsh_jvm::JVal, String>) {
    run_session(engine, |interpreter| match file {
        Some(path) => interpreter.eval_file(path),
        None => interpreter.eval_source(source),
    })
}

fn export_jval(env: Env, value: &bsh_jvm::JVal) -> Result<JObject, String> {
    bsh_jvm::global().ok_or_else(|| "No JVM available".to_string())?
        .export_object_raw(env as *mut c_void, value).map_err(|error| error.to_string())
}

fn import_value(env: Env, object: JObject) -> Result<bsh_runtime::value::Value, String> {
    if object.is_null() {
        return Ok(bsh_runtime::value::Value::Null);
    }
    let jvm = bsh_jvm::global().ok_or_else(|| "No JVM available".to_string())?;
    let jval = jvm
        .import_object_raw(env as *mut c_void, object as *mut c_void)
        .map_err(|error| format!("{}", error))?;
    Ok(bsh_runtime::java::from_jval(jval))
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_validate(
    env: Env,
    _this: JClass,
    source: JString,
) -> JString {
    jni_guard(env, ptr::null_mut(), || {
        let source = read_java_string(env, source);
        Ok(match validate_source(&source) {
            Ok(()) => ptr::null_mut(),
            Err(error) => to_java_string(env, &error),
        })
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_compileAst(
    env: Env,
    _this: JClass,
    source: JString,
) -> JArray {
    jni_guard(env, ptr::null_mut(), || {
        let bytes = compile_ast(&read_java_string(env, source))?;
        let new_array: unsafe extern "system" fn(Env, JInt) -> JArray = std::mem::transmute(env_fn(env, 176));
        let set_region: unsafe extern "system" fn(Env, JArray, JInt, JInt, *const i8) = std::mem::transmute(env_fn(env, 208));
        let array = new_array(env, bytes.len() as JInt);
        if !array.is_null() {
            set_region(env, array, 0, bytes.len() as JInt, bytes.as_ptr() as *const i8);
        }
        Ok(array)
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_evalAst(
    env: Env,
    _this: JClass,
    engine: JLong,
    ast: JArray,
    source_name: JString,
) -> JObject {
    jni_guard(env, ptr::null_mut(), || {
        if ast.is_null() { return Err("AST byte array is null".into()); }
        let length = get_array_length(env, ast);
        if length < 0 || length as usize > MAX_AST_BYTES {
            return Err("AST exceeds 16 MiB limit".into());
        }
        let mut bytes = vec![0u8; length as usize];
        let get_region: unsafe extern "system" fn(Env, JArray, JInt, JInt, *mut i8) = std::mem::transmute(env_fn(env, 200));
        get_region(env, ast, 0, length, bytes.as_mut_ptr() as *mut i8);
        let program = decode_ast(&bytes)?;
        let name = read_java_string(env, source_name);
        let value = run_session(engine as u64, |interpreter| interpreter.eval_named_program(&program, &name)).1?;
        export_jval(env, &value)
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_evalSource(
    env: Env,
    _this: JClass,
    engine: JLong,
    source: JString,
    source_name: JString,
) -> JObject {
    jni_guard(env, ptr::null_mut(), || {
        let source = read_java_string(env, source);
        let name = read_java_string(env, source_name);
        let value = run_session(engine as u64, |interpreter| interpreter.eval_named_source(&source, &name)).1?;
        export_jval(env, &value)
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_unsetVariable(
    env: Env,
    _this: JClass,
    engine: JLong,
    name: JString,
) {
    jni_guard(env, (), || {
        let name = read_java_string(env, name);
        with_engine(engine as u64, |session| session.interpreter.unset_variable(&name))?;
        Ok(())
    })
}

fn jni_guard<T>(env: Env, fallback: T, action: impl FnOnce() -> Result<T, String>) -> T {
    match std::panic::catch_unwind(std::panic::AssertUnwindSafe(action)) {
        Ok(Ok(value)) => value,
        Ok(Err(error)) => { throw_runtime(env, &error); fallback }
        Err(_) => { throw_runtime(env, "interpreter panicked"); fallback }
    }
}

#[no_mangle]
pub unsafe extern "system" fn JNI_OnLoad(vm: *mut c_void, _reserved: *mut c_void) -> JInt {
    match bsh_jvm::install_external(vm) {
        Ok(_) => {}
        Err(error) => log(&format!("JVM attach failed: {}", error)),
    }
    JNI_VERSION_1_6
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_createEngine(
    _env: Env,
    _this: JClass,
) -> JLong {
    create_engine() as i64
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_destroyEngine(
    env: Env,
    _this: JClass,
    engine: JLong,
) {
    jni_guard(env, (), || {
        let id = engine as u64;
        if active_session(id).is_some() { return Err("Cannot close an executing script engine".to_string()); }
        let slot = engine_slot(id)?;
        let mut state = slot.runtime.lock().unwrap_or_else(|error| error.into_inner());
        if let Some(runtime) = state.as_ref() { runtime.interpreter.callback_queue.close(); }
        // Drop proxy Rc targets and the runtime under the SAME owner lock.
        bsh_runtime::proxy::release_owner(id);
        drop(state.take()); // Tombstone: previously cloned slots cannot revive it.
        drop(state);
        slot.wake.notify();
        lock_engines().remove(&id);
        Ok(())
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_eval(
    env: Env,
    _this: JClass,
    engine: JLong,
    source: JString,
) -> JString {
    let code = read_java_string(env, source);
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        eval_jval_session(engine as u64, &code, None)
    }))
    .unwrap_or_else(|_| ("".to_string(), Err("interpreter panicked".to_string())));
    match result {
        (text, Ok(_)) => to_java_string(env, &text),
        (text, Err(error)) => {
            let mut out = text;
            if !out.is_empty() && !out.ends_with('\n') {
                out.push('\n');
            }
            out.push_str(&error);
            out.push('\n');
            to_java_string(env, &out)
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_evalValue(
    env: Env,
    _this: JClass,
    engine: JLong,
    source: JString,
) -> JObject {
    let code = read_java_string(env, source);
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        eval_jval_session(engine as u64, &code, None)
    }));
    match result {
        Ok((_, Ok(value))) => match export_jval(env, &value) {
            Ok(object) => object,
            Err(error) => { throw_runtime(env, &error); ptr::null_mut() }
        },
        Ok((_, Err(error))) => {
            throw_runtime(env, &error);
            ptr::null_mut()
        }
        Err(_) => {
            throw_runtime(env, "interpreter panicked");
            ptr::null_mut()
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_evalFile(
    env: Env,
    _this: JClass,
    engine: JLong,
    path: JString,
) -> JObject {
    let file = read_java_string(env, path);
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        eval_jval_session(engine as u64, "", Some(&file))
    }));
    match result {
        Ok((_, Ok(value))) => match export_jval(env, &value) {
            Ok(object) => object,
            Err(error) => { throw_runtime(env, &error); ptr::null_mut() }
        },
        Ok((_, Err(error))) => {
            throw_runtime(env, &error);
            ptr::null_mut()
        }
        Err(_) => {
            throw_runtime(env, "interpreter panicked");
            ptr::null_mut()
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_setVariable(
    env: Env,
    _this: JClass,
    engine: JLong,
    name: JString,
    value: JObject,
) {
    let key = read_java_string(env, name);
    let outcome =
        std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| -> Result<(), String> {
            with_engine(engine as u64, |session| {
                let value = import_value(env, value)?;
                session.interpreter.set_variable_value(&key, value);
                Ok(())
            })?
        }));
    match outcome {
        Ok(Ok(())) => {}
        Ok(Err(error)) => throw_runtime(env, &error),
        Err(_) => throw_runtime(env, "interpreter panicked"),
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_getVariable(
    env: Env,
    _this: JClass,
    engine: JLong,
    name: JString,
) -> JObject {
    jni_guard(env, ptr::null_mut(), || {
        let key = read_java_string(env, name);
        let value = with_engine(engine as u64, |session| {
            match session.interpreter.get_variable_value(&key) {
                Some(value) => bsh_runtime::java::to_jval(&mut session.interpreter, &value)
                    .map_err(|error| error.to_string()),
                None => Ok(bsh_jvm::JVal::Null),
            }
        })??;
        export_jval(env, &value)
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_importClass(
    env: Env,
    _this: JClass,
    engine: JLong,
    name: JString,
) {
    jni_guard(env, (), || {
        let class_name = read_java_string(env, name);
        with_engine(engine as u64, |session| session.interpreter.add_import_name(&class_name))?;
        Ok(())
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_defineMethod(
    env: Env,
    _this: JClass,
    engine: JLong,
    name: JString,
    instance: JObject,
    class_name: JString,
    argc: JInt,
    varargs: JBoolean,
) {
    jni_guard(env, (), || {
        let method = read_java_string(env, name);
        let class_name = read_java_string(env, class_name);
        with_engine(engine as u64, |session| {
            let instance = if instance.is_null() { None } else {
                match import_value(env, instance) {
                    Ok(bsh_runtime::Value::Java(object)) => Some(object),
                    _ => None,
                }
            };
            session.interpreter.define_host_method(
                &method, argc as usize, &class_name, instance, varargs != 0,
            );
        })?;
        Ok(())
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_scriptMethods(
    env: Env,
    _this: JClass,
    engine: JLong,
) -> JString {
    jni_guard(env, ptr::null_mut(), || {
        let methods = with_engine(engine as u64, |session| session.interpreter.script_methods())?;
        let text = methods.iter().map(|(name, argc)| format!("{}|{}", name, argc))
            .collect::<Vec<_>>().join("\n");
        Ok(to_java_string(env, &text))
    })
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_invokeMethod(
    env: Env,
    _this: JClass,
    engine: JLong,
    name: JString,
    args: JArray,
) -> JObject {
    let method = read_java_string(env, name);
    let argc = if args.is_null() {
        0
    } else {
        get_array_length(env, args) as usize
    };
    let outcome = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        with_engine(engine as u64, |session| {
            let mut values = Vec::with_capacity(argc);
            for index in 0..argc {
                let argument = get_object_array_element(env, args, index as i32);
                values.push(import_value(env, argument)?);
            }
            let value = session.interpreter.invoke_script_method(&method, values);
            session.interpreter.settle_callbacks(2, 100);
            let value = value.map_err(|error| error.to_string())?;
            bsh_runtime::java::to_jval(&mut session.interpreter, &value).map_err(|error| error.to_string())
        })?
    }));
    match outcome {
        Ok(Ok(value)) => match export_jval(env, &value) {
            Ok(object) => object,
            Err(error) => { throw_runtime(env, &error); ptr::null_mut() }
        },
        Ok(Err(error)) => {
            throw_runtime(env, &format!("{}", error));
            ptr::null_mut()
        }
        Err(_) => {
            throw_runtime(env, "interpreter panicked");
            ptr::null_mut()
        }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_me_yun_bsh_rust_Native_reset(
    env: Env,
    _this: JClass,
    engine: JLong,
) {
    jni_guard(env, (), || {
        let id = engine as u64;
        if active_session(id).is_some() { return Err("Cannot reset an executing script engine".to_string()); }
        let slot = engine_slot(id)?;
        let mut runtime = slot.lock()?;
        runtime.interpreter.callback_queue.close();
        bsh_runtime::proxy::release_owner(id);
        let mut replacement = new_runtime(id);
        replacement.interpreter.callback_queue = bsh_runtime::proxy::new_queue_with_wake(slot.wake.clone());
        *runtime = replacement;
        Ok(())
    });
}
