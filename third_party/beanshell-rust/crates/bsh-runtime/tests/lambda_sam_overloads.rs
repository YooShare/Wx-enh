//! JVM regressions for the actual script overload selector and proxy conversion.
//!
//! Compile tests/java/bshrs/tests/SamOverloadFixture.java with javac, add the
//! output directory to CLASSPATH, then run:
//! cargo test --offline -p bsh-runtime --test lambda_sam_overloads
//! A missing JVM or fixture is a failure, never a silently skipped regression.

use bsh_jvm::{RuntimeId, SamMetadata};
use bsh_runtime::Interpreter;

const FIXTURE: &str = "bshrs.tests.SamOverloadFixture";

const SDK: &str = r#"
    import java.util.Map;
    import java.util.HashMap;
    import java.util.function.Consumer;
    import java.util.function.BiConsumer;
    import bshrs.tests.SamOverloadFixture.DownloadCallback;
    import bshrs.tests.SamOverloadFixture.HttpCallback;
    import bshrs.tests.SamOverloadFixture.OtherConsumer;
    import bshrs.tests.SamOverloadFixture.Marker;

    int calls = 0;
    Map headers = new HashMap();
    headers.put("fixture", "local");

    download(String url, String path, Map headers, Consumer callback) {
        callback.accept("download4"); return "consumer4";
    }
    download(String url, String path, Map headers, DownloadCallback callback) {
        callback.onSuccess(null); return "callback4";
    }
    download(String url, String path, Map headers, long timeout, Consumer callback) {
        callback.accept("download5"); return "consumer5";
    }
    download(String url, String path, Map headers, long timeout, DownloadCallback callback) {
        callback.onSuccess(null); return "callback5";
    }
    get(String url, Map headers, Consumer callback) {
        callback.accept("get3"); return "consumer3";
    }
    get(String url, Map headers, HttpCallback callback) {
        callback.onSuccess(200, "fixture"); return "http3";
    }
    get(String url, Map headers, long timeout, Consumer callback) {
        callback.accept("get4"); return "consumer4";
    }
    get(String url, Map headers, long timeout, HttpCallback callback) {
        callback.onSuccess(200, "fixture"); return "http4";
    }
    post(String url, Map params, Map headers, Consumer callback) {
        callback.accept("post4"); return "consumer4";
    }
    post(String url, Map params, Map headers, HttpCallback callback) {
        callback.onSuccess(200, "fixture"); return "http4";
    }
    post(String url, Map params, Map headers, long timeout, Consumer callback) {
        callback.accept("post5"); return "consumer5";
    }
    post(String url, Map params, Map headers, long timeout, HttpCallback callback) {
        callback.onSuccess(200, "fixture"); return "http5";
    }
"#;

fn interpreter() -> Interpreter {
    let jvm = bsh_jvm::start().expect("JVM required for lambda/SAM regressions");
    assert!(jvm.class_exists(RuntimeId(0), FIXTURE),
        "compile tests/java/bshrs/tests/SamOverloadFixture.java and add its output to CLASSPATH");
    let mut interpreter = Interpreter::new(Box::new(std::io::sink()));
    assert!(interpreter.jvm_enabled, "BSH_RS_JVM=0 disables these required regressions");
    interpreter.jvm = Some(jvm);
    interpreter.eval_source(SDK).expect("declare local SDK-shaped overloads");
    interpreter
}

fn check(interpreter: &mut Interpreter, source: &str, expected: &str) {
    let value = interpreter.eval_source(source)
        .unwrap_or_else(|error| panic!("script failed: {source}\n{error}"));
    assert_eq!(value.to_display_string(), expected, "script: {source}");
}

fn reject(interpreter: &mut Interpreter, source: &str) -> String {
    match interpreter.eval_source(source) {
        Ok(value) => panic!("expected rejection: {source}; got {}", value.to_display_string()),
        Err(error) => error.to_string(),
    }
}

#[test]
fn sam_metadata_distinguishes_non_sam_from_unavailable() {
    let interpreter = interpreter();
    let jvm = interpreter.jvm.as_ref().unwrap();
    let rt = interpreter.runtime_id;
    assert_eq!(jvm.sam_metadata(rt, "java.util.function.Consumer"),
        SamMetadata::Functional { arity: 1, return_type: "void".into() });
    assert_eq!(jvm.sam_metadata(rt, "java.util.function.BiConsumer"),
        SamMetadata::Functional { arity: 2, return_type: "void".into() });
    assert_eq!(jvm.sam_metadata(rt, &format!("{FIXTURE}$DownloadCallback")), SamMetadata::NotFunctional);
    assert_eq!(jvm.sam_metadata(rt, &format!("{FIXTURE}$HttpCallback")), SamMetadata::NotFunctional);
    assert_eq!(jvm.sam_metadata(rt, &format!("{FIXTURE}$Marker")), SamMetadata::NotFunctional);
    assert_eq!(jvm.sam_metadata(rt, "java.lang.String"), SamMetadata::NotFunctional);
    assert_eq!(jvm.sam_metadata(rt, "bshrs.tests.MissingSamFixture"), SamMetadata::Unavailable);
    // Inherited methods with covariant returns still represent a single SAM.
    assert_eq!(jvm.sam_metadata(rt, &format!("{FIXTURE}$CovariantSource")),
        SamMetadata::Functional { arity: 0, return_type: "java.lang.Integer".into() });
    // Preserve the existing Rust API for callers that only need the SAM itself.
    assert_eq!(jvm.sam_info(rt, "java.util.function.Consumer"), Some((1, "void".into())));
    assert_eq!(jvm.sam_info(rt, &format!("{FIXTURE}$DownloadCallback")), None);
}

#[test]
fn download_overloads_choose_consumer_with_null_and_map() {
    let mut interpreter = interpreter();
    for headers in ["null", "headers"] {
        check(&mut interpreter, &format!(
            "download(\"local\", \"virtual\", {headers}, file -> {{ calls += 1; }});"), "consumer4");
        check(&mut interpreter, &format!(
            "download(\"local\", \"virtual\", {headers}, 1000L, file -> {{ calls += 1; }});"), "consumer5");
    }
    check(&mut interpreter, "calls;", "4");
}

#[test]
fn http_overloads_choose_consumer_with_null_and_map() {
    let mut interpreter = interpreter();
    for headers in ["null", "headers"] {
        check(&mut interpreter, &format!(
            "get(\"local\", {headers}, body -> {{ calls += 1; }});"), "consumer3");
        check(&mut interpreter, &format!(
            "get(\"local\", {headers}, 1000L, body -> {{ calls += 1; }});"), "consumer4");
        for params in ["null", "headers"] {
            check(&mut interpreter, &format!(
                "post(\"local\", {params}, {headers}, body -> {{ calls += 1; }});"), "consumer4");
            check(&mut interpreter, &format!(
                "post(\"local\", {params}, {headers}, 1000L, body -> {{ calls += 1; }});"), "consumer5");
        }
    }
    check(&mut interpreter, "calls;", "12");
}

#[test]
fn lambda_arity_selects_sam_and_rejects_mismatch() {
    let mut interpreter = interpreter();
    interpreter.eval_source(r#"
        arity(Consumer callback) { return "unary"; }
        arity(BiConsumer callback) { return "binary"; }
        unary(Consumer callback) { calls += 100; return "wrong"; }
    "#).unwrap();
    check(&mut interpreter, "arity(x -> {});", "unary");
    check(&mut interpreter, "arity((x, y) -> {});", "binary");
    for source in ["unary(() -> {});", "unary((x, y) -> {});",
        "download(\"local\", \"virtual\", null, () -> {});",
        "download(\"local\", \"virtual\", headers, 1000L, (x, y) -> {});"] {
        let error = reject(&mut interpreter, source);
        assert!(!error.contains("Ambiguous script method"), "{error}");
    }
    reject(&mut interpreter, "Consumer wrong = (x, y) -> {};");
    check(&mut interpreter, "calls;", "0");
}

#[test]
fn non_sam_rejects_bare_lambda_and_method_reference() {
    let mut interpreter = interpreter();
    interpreter.eval_source(r#"
        only(DownloadCallback callback) { calls += 100; return "wrong"; }
        marker(Marker callback) { calls += 100; return "wrong"; }
        void remember(Object value) { calls += 1; }
    "#).unwrap();
    for source in ["only(file -> {});", "only(this::remember);", "marker(() -> {});"] {
        let error = reject(&mut interpreter, source);
        assert!(!error.contains("Ambiguous script method"), "{error}");
    }
    reject(&mut interpreter, "DownloadCallback wrong = file -> {};");
    reject(&mut interpreter, "DownloadCallback wrongRef = this::remember;");
    reject(&mut interpreter, "bshrs.tests.SamOverloadFixture.callback(file -> {});");
    check(&mut interpreter, "calls;", "0");
}

#[test]
fn explicit_interface_objects_keep_their_overloads() {
    let mut interpreter = interpreter();
    interpreter.eval_source(r#"
        Consumer consumer = new Consumer() {
            public void accept(Object value) { calls += 1; }
        };
        DownloadCallback callback = new DownloadCallback() {
            public void onSuccess(java.io.File file) { calls += 10; }
            public void onError(Exception error) { calls += 100; }
        };
        HttpCallback http = new HttpCallback() {
            public void onSuccess(int status, String body) { calls += 1000; }
            public void onError(Exception error) { calls += 10000; }
        };
    "#).unwrap();
    check(&mut interpreter, "download(\"local\", \"virtual\", null, consumer);", "consumer4");
    check(&mut interpreter, "download(\"local\", \"virtual\", headers, 1000L, consumer);", "consumer5");
    check(&mut interpreter, "download(\"local\", \"virtual\", null, callback);", "callback4");
    check(&mut interpreter, "download(\"local\", \"virtual\", headers, 1000L, callback);", "callback5");
    check(&mut interpreter, "get(\"local\", null, http);", "http3");
    check(&mut interpreter, "post(\"local\", null, headers, 1000L, http);", "http5");
    check(&mut interpreter, "bshrs.tests.SamOverloadFixture.callback(callback);", "java-callback");
    check(&mut interpreter, "calls;", "2132");
}

#[test]
fn method_references_keep_functional_targets() {
    let mut interpreter = interpreter();
    interpreter.eval_source("void remember(Object value) { calls += 1; }").unwrap();
    check(&mut interpreter, "download(\"local\", \"virtual\", null, this::remember);", "consumer4");
    check(&mut interpreter, "get(\"local\", headers, this::remember);", "consumer3");
    check(&mut interpreter, "post(\"local\", null, headers, 1000L, this::remember);", "consumer5");
    check(&mut interpreter, "bshrs.tests.SamOverloadFixture.consumer(this::remember);", "java-consumer");
    check(&mut interpreter, "calls;", "4");
}

#[test]
fn unrelated_sams_remain_ambiguous_in_both_orders() {
    let mut interpreter = interpreter();
    interpreter.eval_source(r#"
        first(Consumer callback) { calls += 100; return "wrong"; }
        first(OtherConsumer callback) { calls += 100; return "wrong"; }
        reversed(OtherConsumer callback) { calls += 100; return "wrong"; }
        reversed(Consumer callback) { calls += 100; return "wrong"; }
        void remember(Object value) { calls += 1; }
    "#).unwrap();
    for source in ["first(x -> {});", "reversed(x -> {});",
        "first(this::remember);", "reversed(this::remember);"] {
        let error = reject(&mut interpreter, source);
        assert!(error.contains("Ambiguous script method"), "{source}: {error}");
    }
    check(&mut interpreter, "calls;", "0");
}

#[test]
fn ordinary_script_overloads_are_unchanged() {
    let mut interpreter = interpreter();
    interpreter.eval_source(r#"
        number(int value) { return "int"; }
        number(long value) { return "long"; }
        reference(Object value) { return "object"; }
        reference(String value) { return "string"; }
        nullable(String value) { return "wrong"; }
        nullable(Map value) { return "wrong"; }
        arrays(Object[] values) { return "objects"; }
        arrays(String[] values) { return "strings"; }
        count(String... values) { return values.length; }
    "#).unwrap();
    check(&mut interpreter, "number(1);", "int");
    check(&mut interpreter, "number(1L);", "long");
    check(&mut interpreter, "reference(\"fixture\");", "string");
    check(&mut interpreter, "reference(null);", "string");
    check(&mut interpreter, "reference(new Object());", "object");
    check(&mut interpreter, "arrays(new String[0]);", "strings");
    check(&mut interpreter, "count(\"a\", \"b\");", "2");
    let error = reject(&mut interpreter, "nullable(null);");
    assert!(error.contains("Ambiguous script method"), "{error}");
}

#[test]
fn host_fallback_rejects_non_sam_and_wrong_arity() {
    let mut interpreter = interpreter();
    interpreter.define_host_method("callback", 1, FIXTURE, None, false);
    interpreter.define_host_method("consumer", 1, FIXTURE, None, false);
    reject(&mut interpreter, "callback(file -> {});");
    reject(&mut interpreter, "consumer(() -> {});");
    reject(&mut interpreter, "consumer((x, y) -> {});");
    check(&mut interpreter, "consumer(value -> { calls += 1; });", "java-consumer");
    // A cached unary signature must still reject an incompatible subsequent call.
    reject(&mut interpreter, "consumer(() -> {});");
    check(&mut interpreter, "callback(new DownloadCallback() { public void onSuccess(java.io.File file) { calls += 10; } public void onError(Exception error) { calls += 100; } });", "java-callback");
    check(&mut interpreter, "calls;", "111");
}
