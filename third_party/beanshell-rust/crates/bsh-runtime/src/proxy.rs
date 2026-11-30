//! Script values exposed to Java as dynamic proxies.
//!
//! A script lambda, method reference or scripted object can be handed to a Java
//! API that expects an interface. We create a `java.lang.reflect.Proxy` whose
//! handler calls back into this module through a JNI native method, then back
//! into the evaluator.
//!
//! Callbacks normally happen on the interpreter thread and are dispatched
//! directly. When Java invokes the proxy from another thread the request is
//! queued and the interpreter drains the queue at cooperative blocking points
//! (Thread.join, Thread.sleep), so the script still runs single threaded.

use crate::error::{Error, Result};
use crate::interp::Interpreter;
use crate::value::{LambdaValue, Value};
use bsh_jvm::JVal;
use std::cell::{Cell, RefCell};
use std::collections::{HashMap, VecDeque};
use std::rc::Rc;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Condvar, Mutex, OnceLock, Weak};
use std::thread::ThreadId;
use std::time::{Duration, Instant};

thread_local! {
    static CURRENT_OWNER: Cell<u64> = Cell::new(0);
}

static PROXY_OWNERS: OnceLock<Mutex<HashMap<i64, u64>>> = OnceLock::new();

/// Tag proxies created from now on with the owning engine id.
pub fn set_current_owner(engine: u64) {
    CURRENT_OWNER.with(|cell| cell.set(engine));
}

pub fn owner_of(handle: i64) -> Option<u64> {
    PROXY_OWNERS.get()?.lock().ok()?.get(&handle).copied()
}

/// Drop every proxy/target/queue owned by an engine that is being unloaded.
pub fn release_owner(engine: u64) {
    let handles: Vec<i64> = {
        let Some(owners) = PROXY_OWNERS.get() else {
            return;
        };
        let Ok(owners) = owners.lock() else { return };
        owners
            .iter()
            .filter(|(_, owner)| **owner == engine)
            .map(|(handle, _)| *handle)
            .collect()
    };
    if handles.is_empty() {
        return;
    }
    if let Some(owners) = PROXY_OWNERS.get() {
        if let Ok(mut owners) = owners.lock() {
            for handle in &handles {
                owners.remove(handle);
            }
        }
    }
    if let Ok(mut proxies) = proxies().lock() {
        for handle in &handles {
            proxies.remove(handle);
        }
    }
    if let Ok(mut queues) = queues().lock() {
        for handle in &handles {
            queues.remove(handle);
        }
    }
}

fn record_owner(handle: i64) {
    let engine = CURRENT_OWNER.with(|cell| cell.get());
    if engine == 0 {
        return;
    }
    let owners = PROXY_OWNERS.get_or_init(|| Mutex::new(HashMap::new()));
    if let Ok(mut owners) = owners.lock() {
        owners.insert(handle, engine);
    }
}

#[derive(Clone)]
pub enum ProxyTarget {
    Lambda(Rc<LambdaValue>),
    /// A scripted object; calls are dispatched by method name.
    Scripted(Value),
    /// A method reference invoked with the callback arguments.
    MethodRef(Rc<crate::value::MethodRefValue>),
    /// A script namespace (bsh "this"); bsh.This implements Runnable.
    Namespace(Rc<RefCell<crate::namespace::Namespace>>),
}

type CallbackResult = std::result::Result<JVal, String>;

enum RequestState {
    Queued(Vec<JVal>),
    Running,
    Completed(CallbackResult),
}

/// Only Send data crosses threads. Script values/interpreters remain under the
/// engine's exclusive guard; a ticket can be claimed by exactly one dispatcher.
pub struct CallbackTicket {
    handle: i64,
    method: String,
    origin: ThreadId,
    ui_thread: bool,
    deadline: Instant,
    state: Mutex<RequestState>,
    wake: Arc<CallbackWake>,
    queue: Weak<CallbackQueue>,
}

impl CallbackTicket {
    fn timeout(&self, running: bool) -> String {
        if running {
            format!("Script callback {}() timed out after execution started", self.method)
        } else {
            format!("Script callback {}() timed out before the interpreter could service its queue", self.method)
        }
    }

    /// Expiring queued work is terminal: a later pump cannot replay side effects.
    /// Work already running is not cancelled or falsely labelled never-pumped.
    pub fn result(&self) -> Option<CallbackResult> {
        let mut state = self.state.lock().unwrap_or_else(|e| e.into_inner());
        let result = match &*state {
            RequestState::Completed(result) => result.clone(),
            RequestState::Running if Instant::now() >= self.deadline => Err(self.timeout(true)),
            RequestState::Queued(_) if Instant::now() >= self.deadline => {
                let result = Err(self.timeout(false));
                *state = RequestState::Completed(result.clone());
                result
            }
            _ => return None,
        };
        drop(state);
        // A waiter-dispatched/expired ticket must not retain its JNI arguments
        // until an unrelated future eval happens to drain the queue.
        if let Some(queue) = self.queue.upgrade() {
            queue.pending.lock().unwrap_or_else(|e| e.into_inner()).pending
                .retain(|entry| !std::ptr::eq(entry.as_ref(), self));
        }
        self.wake.notify();
        Some(result)
    }

    fn claim(&self) -> Option<Vec<JVal>> {
        if self.ui_thread && self.origin != std::thread::current().id() {
            return None;
        }
        let mut state = self.state.lock().unwrap_or_else(|e| e.into_inner());
        if !matches!(&*state, RequestState::Queued(_)) {
            return None;
        }
        if Instant::now() >= self.deadline {
            *state = RequestState::Completed(Err(self.timeout(false)));
            drop(state);
            self.wake.notify();
            return None;
        }
        match std::mem::replace(&mut *state, RequestState::Running) {
            RequestState::Queued(args) => Some(args),
            _ => unreachable!(),
        }
    }

    fn complete(&self, result: CallbackResult) {
        *self.state.lock().unwrap_or_else(|e| e.into_inner()) = RequestState::Completed(result);
        self.wake.notify();
    }

    fn reject_queued(&self, message: &str) {
        let mut state = self.state.lock().unwrap_or_else(|e| e.into_inner());
        if matches!(&*state, RequestState::Queued(_)) {
            *state = RequestState::Completed(Err(message.to_string()));
        }
        drop(state);
        self.wake.notify();
    }

    fn queued(&self) -> bool {
        matches!(&*self.state.lock().unwrap_or_else(|e| e.into_inner()), RequestState::Queued(_))
    }

    pub fn wait(&self, observed: u64) {
        self.wake.wait(observed, self.deadline);
    }
}

/// A sequence counter closes the last-pump/engine-unlock lost-wakeup window.
/// It contains no interpreter or Rc pointer and is shared across reset generations.
pub struct CallbackWake {
    sequence: Mutex<u64>,
    changed: Condvar,
}

impl CallbackWake {
    fn new() -> Self {
        Self { sequence: Mutex::new(0), changed: Condvar::new() }
    }

    pub fn observed(&self) -> u64 {
        *self.sequence.lock().unwrap_or_else(|e| e.into_inner())
    }

    pub fn notify(&self) {
        let mut sequence = self.sequence.lock().unwrap_or_else(|e| e.into_inner());
        *sequence = sequence.wrapping_add(1);
        self.changed.notify_all();
    }

    fn wait(&self, observed: u64, deadline: Instant) {
        let mut sequence = self.sequence.lock().unwrap_or_else(|e| e.into_inner());
        while *sequence == observed {
            let now = Instant::now();
            if now >= deadline { return; }
            let (next, _) = self.changed.wait_timeout(sequence, deadline - now)
                .unwrap_or_else(|e| e.into_inner());
            sequence = next;
        }
    }
}

struct QueueState {
    closed: bool,
    pending: VecDeque<Arc<CallbackTicket>>,
}

/// Queue of cross-thread callbacks owned by one interpreter generation.
pub struct CallbackQueue {
    pending: Mutex<QueueState>,
    wake: Arc<CallbackWake>,
}

impl CallbackQueue {
    fn new(wake: Arc<CallbackWake>) -> CallbackQueue {
        CallbackQueue {
            pending: Mutex::new(QueueState { closed: false, pending: VecDeque::new() }),
            wake,
        }
    }

    pub fn wake(&self) -> Arc<CallbackWake> { self.wake.clone() }

    fn push(&self, request: Arc<CallbackTicket>) -> std::result::Result<(), String> {
        let mut state = self.pending.lock().unwrap_or_else(|e| e.into_inner());
        if state.closed { return Err("Script engine is closed or reset".to_string()); }
        state.pending.push_back(request);
        drop(state);
        self.wake.notify();
        Ok(())
    }

    pub fn close(&self) {
        let requests = {
            let mut state = self.pending.lock().unwrap_or_else(|e| e.into_inner());
            state.closed = true;
            std::mem::take(&mut state.pending)
        };
        for request in requests { request.reject_queued("Script engine is closed or reset"); }
        self.wake.notify();
    }

    fn take_claimable(&self) -> Option<(Arc<CallbackTicket>, Vec<JVal>)> {
        let mut state = self.pending.lock().unwrap_or_else(|e| e.into_inner());
        for _ in 0..state.pending.len() {
            let request = state.pending.pop_front()?;
            if let Some(args) = request.claim() { return Some((request, args)); }
            if request.queued() { state.pending.push_back(request); }
        }
        None
    }
}

thread_local! {
    /// The interpreter that is currently evaluating, used to re-enter it from a
    /// Java callback. Single threaded by construction.
    static CURRENT: Cell<*mut Interpreter> = const { Cell::new(std::ptr::null_mut()) };
}

#[derive(Clone)]
struct SendProxyTarget(ProxyTarget);

// ProxyTarget contains Rc values. Every access happens under the owning
// engine's mutex (or on the interpreter thread itself), so moving the handle
// table to the callback thread is serialized.
unsafe impl Send for SendProxyTarget {}

static PROXIES: OnceLock<Mutex<HashMap<i64, SendProxyTarget>>> = OnceLock::new();

fn proxies() -> &'static Mutex<HashMap<i64, SendProxyTarget>> {
    PROXIES.get_or_init(|| Mutex::new(HashMap::new()))
}

static NEXT_HANDLE: AtomicI64 = AtomicI64::new(1);

/// Maps a proxy handle to the queue of the interpreter that owns it.
static QUEUES: OnceLock<Mutex<HashMap<i64, Arc<CallbackQueue>>>> = OnceLock::new();

fn queues() -> &'static Mutex<HashMap<i64, Arc<CallbackQueue>>> {
    QUEUES.get_or_init(|| Mutex::new(HashMap::new()))
}

/// Installs the callback and makes the current interpreter reachable from it.
pub struct InterpGuard(*mut Interpreter);

impl InterpGuard {
    pub fn new(interp: &mut Interpreter) -> InterpGuard {
        let ptr = interp as *mut Interpreter;
        let previous = CURRENT.with(|c| c.replace(ptr));
        InterpGuard(previous)
    }
}

impl Drop for InterpGuard {
    fn drop(&mut self) {
        CURRENT.with(|c| c.set(self.0));
    }
}

pub fn new_queue() -> Arc<CallbackQueue> {
    new_queue_with_wake(Arc::new(CallbackWake::new()))
}

pub fn new_queue_with_wake(wake: Arc<CallbackWake>) -> Arc<CallbackQueue> {
    Arc::new(CallbackQueue::new(wake))
}

/// Register the proxy dispatcher with the JVM bridge (idempotent).
pub fn install() {
    bsh_jvm::set_proxy_handler(Box::new(dispatch));
}

fn dispatch(handle: i64, method: &str, args: Vec<JVal>) -> std::result::Result<JVal, String> {
    let pointer = CURRENT.with(|c| c.get());
    if !pointer.is_null() {
        // SAFETY: single threaded interpreter; the callback happens while the
        // outer frame is blocked inside the JNI call.
        return unsafe { dispatch_on(pointer, handle, method, args) };
    }
    forward_to_owner(handle, method, args)
}

/// Called on a foreign Java thread: hand the work to the interpreter thread and
/// wait for the result.
fn forward_to_owner(
    handle: i64,
    method: &str,
    args: Vec<JVal>,
) -> std::result::Result<JVal, String> {
    let ui_thread = match bsh_jvm::global() {
        Some(jvm) => jvm.is_ui_thread().map_err(|error| error.to_string())?,
        None => false,
    };
    let ticket = enqueue_callback(handle, method, args, ui_thread)?;
    loop {
        let observed = ticket.wake.observed();
        if let Some(result) = ticket.result() { return result; }
        ticket.wait(observed);
    }
}

/// Queue a ticket without blocking; JNI hosts may acquire the now-idle owner
/// themselves instead of relying on a future, unrelated eval to pump the queue.
pub fn enqueue_callback(
    handle: i64,
    method: &str,
    args: Vec<JVal>,
    ui_thread: bool,
) -> std::result::Result<Arc<CallbackTicket>, String> {
    let queue = queues().lock().unwrap_or_else(|e| e.into_inner())
        .get(&handle).cloned().ok_or_else(|| format!("Unknown proxy handle {}", handle))?;
    let timeout_ms = std::env::var("BSH_RS_CALLBACK_TIMEOUT_MS").ok()
        .and_then(|value| value.parse::<u64>().ok()).unwrap_or(30_000);
    let ticket = Arc::new(CallbackTicket {
        handle,
        method: method.to_string(),
        origin: std::thread::current().id(),
        ui_thread,
        deadline: Instant::now() + Duration::from_millis(timeout_ms),
        state: Mutex::new(RequestState::Queued(args)),
        wake: queue.wake(),
        queue: Arc::downgrade(&queue),
    });
    queue.push(ticket.clone())?;
    Ok(ticket)
}

pub fn ticket_wake(ticket: &CallbackTicket) -> Arc<CallbackWake> { ticket.wake.clone() }

/// Must be called only under this ticket's owning engine guard.
pub fn dispatch_ticket(interp: &mut Interpreter, ticket: &CallbackTicket) {
    if let Some(args) = ticket.claim() {
        let result = dispatch_current(interp, ticket.handle, &ticket.method, args);
        ticket.complete(result);
    }
}

/// Dispatch a proxy callback on the current thread (same interpreter lock).
pub fn dispatch_current(
    interp: &mut Interpreter,
    handle: i64,
    method: &str,
    args: Vec<JVal>,
) -> std::result::Result<JVal, String> {
    // This path is used when a Java proxy callback acquires an otherwise idle
    // engine. Mark the interpreter current so a nested hook callback (e.g. a
    // script calling the function it just hooked) can re-enter it instead of
    // trying to lock the engine again.
    let _guard = InterpGuard::new(interp);
    let pointer = interp as *mut Interpreter;
    unsafe { dispatch_on(pointer, handle, method, args) }
}

/// Hand a callback to the interpreter thread via the callback queue.
pub fn queue_dispatch(
    handle: i64,
    method: &str,
    args: Vec<JVal>,
) -> std::result::Result<JVal, String> {
    forward_to_owner(handle, method, args)
}

unsafe fn dispatch_on(
    pointer: *mut Interpreter,
    handle: i64,
    method: &str,
    args: Vec<JVal>,
) -> std::result::Result<JVal, String> {
    let target = {
        let table = proxies()
            .lock()
            .map_err(|_| "proxy table poisoned".to_string())?;
        table.get(&handle).map(|entry| entry.0.clone())
    }
    .ok_or_else(|| format!("Unknown proxy handle {}", handle))?;
    let interp = &mut *pointer;
    let values: Vec<Value> = args.into_iter().map(crate::java::from_jval).collect();
    let result = match target {
        ProxyTarget::Lambda(lambda) => {
            let previous_file = interp.source_file.clone();
            let previous_text = interp.source_text.clone();
            if lambda.source_file.is_some() {
                interp.source_file = lambda.source_file.clone();
            }
            if lambda.source_text.is_some() {
                interp.source_text = lambda.source_text.clone();
            }
            if let Some(body) = &lambda.method.body {
                interp.current_span = Some(body.span);
            }
            let result = interp.invoke_scripted(&lambda.method, None, values);
            interp.source_file = previous_file;
            interp.source_text = previous_text;
            result
        }
        ProxyTarget::Scripted(object) => {
            let ns = interp.global.clone();
            interp.call_method_on(&object, method, values, &ns)
        }
        ProxyTarget::MethodRef(method_ref) => {
            let ns = interp.global.clone();
            interp.invoke_method_ref(&method_ref, values, &ns)
        }
        ProxyTarget::Namespace(ns) => {
            let target_ns = ns.clone();
            let argc = values.len();
            let declared = {
                let namespace = target_ns.borrow();
                namespace.methods.get(method).and_then(|methods| {
                    methods
                        .iter()
                        .find(|m| {
                            m.params.len() == argc || crate::value::has_varargs(&m.params, argc)
                        })
                        .cloned()
                })
            };
            if let Some(method_def) = declared {
                interp.invoke_scripted(&method_def, None, values)
            } else {
                match crate::namespace::Namespace::lookup_value(&target_ns, method) {
                    Some(Value::Method(method_def)) => {
                        interp.invoke_scripted(&method_def, None, values)
                    }
                    Some(Value::Lambda(lambda)) => {
                        interp.invoke_scripted(&lambda.method, None, values)
                    }
                    Some(Value::MethodRef(method_ref)) => {
                        interp.invoke_method_ref(&method_ref, values, &target_ns)
                    }
                    _ => Err(crate::error::Error::eval(format!(
                        "No method {}() in the script namespace",
                        method
                    ))),
                }
            }
        }
    };
    match result {
        Ok(value) => crate::java::to_jval(interp, &value).map_err(|e| {
            if std::env::var("BSH_RS_DEBUG").is_ok() {
                eprintln!("[proxy] {} -> {}", method, e);
            }
            e.to_string()
        }),
        Err(e) => {
            if std::env::var("BSH_RS_DEBUG").is_ok() {
                eprintln!("[proxy] {} failed: {}", method, e);
            }
            match e {
                crate::error::Error::Eval(message) => Err(interp.decoration(&message)),
                other => Err(other.to_string()),
            }
        }
    }
}

/// Run pending cross-thread callbacks on the interpreter thread.
pub fn pump(interp: &mut Interpreter) -> usize {
    let pointer = interp as *mut Interpreter;
    let mut processed = 0;
    loop {
        let (request, args) = match interp.callback_queue.take_claimable() {
            Some(request) => request,
            None => break,
        };
        // UI callbacks are claimable only on their original Java UI thread.
        // SAFETY: the host holds the owning engine's exclusive interpreter guard.
        let result = unsafe { dispatch_on(pointer, request.handle, &request.method, args) };
        request.complete(result);
        processed += 1;
    }
    processed
}

/// Register a scripted instance so generated Java overrides can call back.
pub fn register_instance(interp: &mut Interpreter, target: ProxyTarget) -> i64 {
    let handle = NEXT_HANDLE.fetch_add(1, Ordering::Relaxed);
    if let Ok(mut table) = proxies().lock() {
        table.insert(handle, SendProxyTarget(target));
    }
    if let Ok(mut map) = queues().lock() {
        map.insert(handle, interp.callback_queue.clone());
    }
    record_owner(handle);
    handle
}

pub fn scripted_value(handle: i64) -> Option<Value> {
    let owner = CURRENT_OWNER.with(|cell| cell.get());
    if owner_of(handle).unwrap_or(0) != owner { return None; }
    let table = proxies().lock().ok()?;
    match &table.get(&handle)?.0 {
        ProxyTarget::Scripted(value) => Some(value.clone()),
        _ => None,
    }
}

fn remove_handle(handle: i64) {
    if let Some(owners) = PROXY_OWNERS.get() {
        if let Ok(mut owners) = owners.lock() { owners.remove(&handle); }
    }
    if let Ok(mut table) = proxies().lock() { table.remove(&handle); }
    if let Ok(mut map) = queues().lock() { map.remove(&handle); }
}

pub fn boxed_object(interp: &mut Interpreter, value: &Value) -> Result<JVal> {
    let Value::Object(object) = value else { return Err(Error::eval("Not a scripted object")); };
    let jvm = interp.jvm().ok_or_else(|| Error::eval("No JVM available"))?;
    interp.boxed_exports = interp.boxed_exports.wrapping_add(1);
    if interp.boxed_exports % 64 == 0 {
        let removed = jvm.drain_boxed(interp.runtime_id).map_err(crate::java::error)?;
        for handle in &removed { remove_handle(*handle); }
        interp.boxed_objects.retain(|_, handle| !removed.contains(handle));
    }
    let identity = Rc::as_ptr(object) as usize;
    let handle = if let Some(handle) = interp.boxed_objects.get(&identity) { *handle } else {
        let handle = register_instance(interp, ProxyTarget::Scripted(value.clone()));
        interp.boxed_objects.insert(identity, handle);
        handle
    };
    let mut interfaces = Vec::new();
    let mut current = Some(object.borrow().class.clone());
    while let Some(class) = current {
        for name in &class.interfaces {
            if let Some(interface) = interp.resolve_class(name) {
                if jvm.is_interface(interp.runtime_id, &interface.name) && !interfaces.contains(&interface.name) {
                    interfaces.push(interface.name.clone());
                }
            }
        }
        current = class.superclass.clone();
    }
    match jvm.boxed_proxy(interp.runtime_id, &interfaces, handle) {
        Ok(value) => Ok(value),
        Err(error) => {
            interp.boxed_objects.remove(&identity);
            remove_handle(handle);
            Err(crate::java::error(error))
        }
    }
}

pub fn make_proxy(
    interp: &mut Interpreter,
    interfaces: &[String],
    target: ProxyTarget,
) -> Result<Value> {
    let jvm = interp
        .jvm()
        .ok_or_else(|| Error::eval("No JVM available for a Java interface proxy"))?;
    let handle = NEXT_HANDLE.fetch_add(1, Ordering::Relaxed);
    if let Ok(mut table) = proxies().lock() {
        table.insert(handle, SendProxyTarget(target));
    }
    if let Ok(mut map) = queues().lock() {
        map.insert(handle, interp.callback_queue.clone());
    }
    record_owner(handle);
    match jvm.proxy(interp.runtime_id, interfaces, handle) {
        Ok(JVal::Obj(obj)) => Ok(Value::Java(obj)),
        Ok(_) => {
            if let Ok(mut table) = proxies().lock() {
                table.remove(&handle);
            }
            Err(Error::eval("Proxy creation returned null"))
        }
        Err(e) => {
            if let Ok(mut table) = proxies().lock() {
                table.remove(&handle);
            }
            Err(crate::java::error(e))
        }
    }
}

#[cfg(test)]
mod callback_queue_tests {
    use super::*;

    fn ticket(queue: &Arc<CallbackQueue>, ui_thread: bool, deadline: Instant) -> Arc<CallbackTicket> {
        Arc::new(CallbackTicket {
            handle: 1,
            method: "fixture".to_string(),
            origin: std::thread::current().id(),
            ui_thread,
            deadline,
            state: Mutex::new(RequestState::Queued(vec![JVal::Int(7)])),
            wake: queue.wake(),
            queue: Arc::downgrade(queue),
        })
    }

    #[test]
    fn expired_ticket_is_terminal_and_retired() {
        let queue = new_queue();
        let request = ticket(&queue, false, Instant::now() - Duration::from_millis(1));
        queue.push(request.clone()).unwrap();
        assert!(request.result().unwrap().is_err());
        assert!(request.claim().is_none());
        assert!(queue.pending.lock().unwrap().pending.is_empty());
    }

    #[test]
    fn ui_ticket_cannot_be_claimed_by_a_foreign_pump() {
        let queue = new_queue();
        let request = ticket(&queue, true, Instant::now() + Duration::from_secs(10));
        let foreign = request.clone();
        assert!(std::thread::spawn(move || foreign.claim().is_none()).join().unwrap());
        assert!(request.claim().is_some());
        assert!(request.claim().is_none());
        request.complete(Ok(JVal::Int(42)));
        assert!(matches!(request.result(), Some(Ok(JVal::Int(42)))));
    }

    #[test]
    fn close_rejects_old_generation_and_release_notifications_are_not_lost() {
        let queue = new_queue();
        let request = ticket(&queue, false, Instant::now() + Duration::from_secs(10));
        queue.push(request.clone()).unwrap();
        let observed = queue.wake.observed();
        queue.close();
        // The notify happened BEFORE wait: sequence matching must not block.
        request.wait(observed);
        assert!(request.result().unwrap().unwrap_err().contains("closed or reset"));
        assert!(request.claim().is_none());
        assert!(queue.push(ticket(&queue, false, Instant::now())).is_err());
    }
}
