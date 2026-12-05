#!/usr/bin/env python3
"""Offline String-constructor / preset-file regression through real Rust JNI.

Requires a caller-built HOST/Linux libbsh_rs.so, never an Android artifact.
Fresh-compiles the production Java bridge, raw BshEngine and plugin-compatible
RustScriptInterpreter. Both modes run the same strict synthetic cases, using a
local org.json jar and temporary files only. No installed/user plugin, Android
UI, WeChat, network, Gradle or native-library rebuild is started by this runner.
The preset methods reproduce the byte[] read -> String -> JSONArray -> write
contract; all names/descriptions are synthetic and checked in full after CRUD
and a fresh interpreter reopen. No-JVM constructor completeness is not claimed.
"""
from pathlib import Path
import argparse
import hashlib
import os
import shlex
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
PRODUCTION = [
    "app/src/main/java/bshrs/Bridge.java",
    "app/src/main/java/bshrs/Native.java",
    "app/src/main/java/bshrs/PluginCompatibility.java",
    "app/src/main/java/bshrs/PluginDataPathCompat.java",
    "app/src/main/java/me/yun/bsh/rust/BshEngine.java",
    "app/src/main/java/me/yun/bsh/rust/Native.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptInterpreter.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/RustScriptSyntaxValidator.java",
    "app/src/main/java/dev/yoo/hooks/items/script/engine/ScriptPluginEnvironment.java",
]
RUST_SOURCES = [
    "third_party/beanshell-rust/crates/bsh-runtime/src/eval.rs",
    "third_party/beanshell-rust/crates/bsh-runtime/src/builtins/mod.rs",
    "third_party/beanshell-rust/crates/bsh-runtime/src/java.rs",
    "third_party/beanshell-rust/crates/bsh-runtime/src/value.rs",
]
ANDROID_CLASS_DEFINER = ROOT / "scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java"

HOST_SOURCE = r'''
package compat;

import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import dev.yoo.hooks.items.script.engine.ScriptPluginEnvironment;
import me.yun.bsh.rust.BshEngine;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public final class StringConstructorSuite {
    private static final int EXPECTED_TESTS = 15;
    private static final String TEXT = "合成名字🙂\u0000尾\n行";
    private static final String NAME_ONE = "合成一🙂";
    private static final String DESC_ONE = "描述甲\n第二行，完整保留🙂";
    private static final String NAME_TWO = "合成二";
    private static final String DESC_TWO = "描述乙，独立合成数据";
    private static final String NAME_EDIT = "合成二已改";
    private static final String DESC_EDIT = "修改描述🙂\n仍须逐字相等";
    private static int assertions;

    // Same read/write operations as a BeanShell preset helper; only synthetic
    // files beneath the runner-created temporary plugin directory can be used.
    private static final String PRESET_METHODS = """
        String readPresets() {
            String path = pluginDir + "/gpt_image2_preset_config.json";
            File f = new File(path);
            if (!f.exists()) return "[]";
            try {
                FileInputStream fis = new FileInputStream(f);
                byte[] data = new byte[(int) f.length()];
                fis.read(data);
                fis.close();
                return new String(data, "UTF-8");
            } catch (Exception e) {
                return "[]";
            }
        }
        void writePresets(String data) {
            String path = pluginDir + "/gpt_image2_preset_config.json";
            try {
                FileOutputStream fos = new FileOutputStream(path);
                fos.write(data.getBytes("UTF-8"));
                fos.close();
            } catch (Exception e) {}
        }
        """;

    private static void require(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        assertions++;
    }

    private static void equal(Object expected, Object actual, String label) {
        require(java.util.Objects.equals(expected, actual),
                label + " expected=" + expected + "; actual=" + actual);
    }

    private static final class Environment implements AutoCloseable {
        final String mode;
        final Path directory;
        final Path plugin;
        final BshEngine raw;
        final RustScriptInterpreter compatible;
        Environment(String mode, Path directory) throws Exception {
            this.mode = mode;
            this.directory = directory;
            Path scripts = Files.createDirectories(directory.resolve("scripts"));
            plugin = Files.createDirectories(scripts.resolve("SyntheticPreset"));
            Path cache = Files.createDirectories(directory.resolve("Cache"));
            if ("raw".equals(mode)) {
                raw = new BshEngine();
                compatible = null;
                raw.addClassLoader(StringConstructorSuite.class.getClassLoader());
                raw.setVariable("pluginDir", plugin.toString());
            } else if ("plugin".equals(mode)) {
                raw = null;
                compatible = new RustScriptInterpreter();
                compatible.addClassLoader(StringConstructorSuite.class.getClassLoader());
                ScriptPluginEnvironment.bindDirectories(compatible,
                        scripts.toFile(), plugin.toFile(), cache.toFile());
            } else {
                throw new IllegalArgumentException("Unknown fixture mode");
            }
            eval("import java.io.*; import org.json.*;");
            set("expectedText", TEXT);
            set("hostBytes", TEXT.getBytes(StandardCharsets.UTF_8));
            set("hostChars", TEXT.toCharArray());
        }
        Object eval(String source) {
            return raw != null ? raw.evalValue(source) : compatible.eval(source);
        }
        void set(String name, Object value) {
            if (raw != null) raw.setVariable(name, value);
            else compatible.set(name, value);
        }
        Path presets() { return plugin.resolve("gpt_image2_preset_config.json"); }
        void helpers() { eval(PRESET_METHODS); }
        Environment reopen() throws Exception {
            close();
            Environment next = new Environment(mode, directory);
            next.helpers();
            return next;
        }
        @Override public void close() {
            if (raw != null) raw.close();
            else compatible.close();
        }
    }

    private static String scriptBytes(byte[] bytes) {
        StringBuilder source = new StringBuilder("new byte[] {");
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) source.append(',');
            source.append("(byte)").append(bytes[i]);
        }
        return source.append('}').toString();
    }

    private static byte[] paddedBytes() {
        byte[] payload = TEXT.getBytes(StandardCharsets.UTF_8);
        byte[] padded = new byte[payload.length + 3];
        padded[0] = 'x'; padded[1] = 'y';
        System.arraycopy(payload, 0, padded, 2, payload.length);
        padded[padded.length - 1] = 'z';
        return padded;
    }

    private static void test_empty_and_string_copy(Environment e) {
        equal("", e.eval("new String();"), "empty constructor");
        equal(TEXT, e.eval("new java.lang.String(expectedText);"), "String copy including NUL and emoji");
    }

    private static void test_script_byte_array_utf8(Environment e) {
        equal("[]", e.eval("new String(new byte[] {(byte)91,(byte)93}, \"UTF-8\");"),
                "byte constructor must decode, not render a numeric list");
        equal(TEXT, e.eval("byte[] data = " + scriptBytes(TEXT.getBytes(StandardCharsets.UTF_8))
                + "; new java.lang.String(data, \"UTF-8\");"), "script typed byte[] UTF-8");
    }

    private static void test_java_byte_array_utf8(Environment e) {
        equal(TEXT, e.eval("new String(hostBytes, \"UTF-8\");"), "injected real Java byte[]");
        equal(TEXT, e.eval("new String(expectedText.getBytes(\"UTF-8\"), \"UTF-8\");"),
                "getBytes real Java byte[] roundtrip");
    }

    private static void test_charset_object_byte_arrays(Environment e) {
        equal(TEXT, e.eval("new String(hostBytes, java.nio.charset.StandardCharsets.UTF_8);"),
                "real Java byte[] Charset overload");
        equal(TEXT, e.eval("new String(" + scriptBytes(TEXT.getBytes(StandardCharsets.UTF_8))
                + ", java.nio.charset.StandardCharsets.UTF_8);"), "script byte[] Charset overload");
    }

    private static void test_byte_offsets_string_encoding(Environment e) {
        e.set("padded", paddedBytes());
        e.set("payloadLength", TEXT.getBytes(StandardCharsets.UTF_8).length);
        equal(TEXT, e.eval("new String(padded, 2, payloadLength, \"UTF-8\");"), "Java byte[] offset/count encoding");
        equal(TEXT, e.eval("new String(" + scriptBytes(paddedBytes())
                + ", 2, payloadLength, \"UTF-8\");"), "script byte[] offset/count encoding");
    }

    private static void test_byte_offsets_charset(Environment e) {
        e.set("padded", paddedBytes());
        e.set("payloadLength", TEXT.getBytes(StandardCharsets.UTF_8).length);
        equal(TEXT, e.eval("new String(padded, 2, payloadLength, java.nio.charset.StandardCharsets.UTF_8);"),
                "Java byte[] offset/count Charset");
        equal(TEXT, e.eval("new String(" + scriptBytes(paddedBytes())
                + ", 2, payloadLength, java.nio.charset.StandardCharsets.UTF_8);"),
                "script byte[] offset/count Charset");
    }

    private static void test_script_char_array_and_offsets(Environment e) {
        equal("合成字", e.eval("new String(new char[] {'合','成','字'});"), "script char[]");
        equal("合成字", e.eval("new String(new char[] {'x','合','成','字','y'}, 1, 3);"),
                "script char[] offset/count");
    }

    private static void test_java_char_array_and_offsets(Environment e) {
        equal(TEXT, e.eval("new String(hostChars);"), "Java char[] UTF-16, emoji and NUL");
        e.set("paddedChars", ("xx" + TEXT + "z").toCharArray());
        e.set("charCount", TEXT.length());
        equal(TEXT, e.eval("new String(paddedChars, 2, charCount);"), "Java char[] offset/count");
    }

    private static void test_legacy_charset_preserves_high_bytes(Environment e) {
        equal("éÿ", e.eval("new String(new byte[] {(byte)-23,(byte)-1}, \"ISO-8859-1\");"),
                "non-UTF-8 encoding is not ignored");
    }

    private static void test_default_byte_constructor(Environment e) {
        equal(new String(TEXT.getBytes(StandardCharsets.UTF_8)), e.eval("new String(hostBytes);"),
                "default encoding Java byte[]");
        equal(new String(TEXT.getBytes(StandardCharsets.UTF_8)),
                e.eval("new String(" + scriptBytes(TEXT.getBytes(StandardCharsets.UTF_8)) + ");"),
                "default encoding script byte[]");
    }

    private static void test_unsupported_charset_throws(Environment e) {
        equal(Boolean.TRUE, e.eval("boolean rejected = false; try { new String(hostBytes, \"not-a-real-charset\"); }"
                + " catch (java.io.UnsupportedEncodingException expected) { rejected = true; } rejected;"),
                "unsupported charset must propagate its real Java exception");
    }

    private static void test_invalid_bounds_throw(Environment e) {
        equal(Boolean.TRUE, e.eval("boolean rejected = false; try { new String(hostBytes, -1, 1, \"UTF-8\"); }"
                + " catch (IndexOutOfBoundsException expected) { rejected = true; } rejected;"),
                "invalid byte offset must not be ignored");
        equal(Boolean.TRUE, e.eval("boolean rejectedChars = false; try { new String(hostChars, 0, hostChars.length + 1); }"
                + " catch (IndexOutOfBoundsException expected) { rejectedChars = true; } rejectedChars;"),
                "invalid char count must not be ignored");
    }

    private static JSONArray presets(String[] names, String[] descriptions) {
        require(names.length == descriptions.length, "fixture names/descriptions aligned");
        JSONArray array = new JSONArray();
        for (int i = 0; i < names.length; i++)
            array.put(new JSONObject().put("name", names[i]).put("desc", descriptions[i]));
        return array;
    }

    private static void assertArray(JSONArray actual, String[] names, String[] descriptions, String label) {
        equal(names.length, actual.length(), label + " count");
        for (int i = 0; i < names.length; i++) {
            require(actual.get(i) instanceof JSONObject, label + " item " + i + " is JSONObject, not a byte number");
            JSONObject item = actual.getJSONObject(i);
            equal(names[i], item.getString("name"), label + " complete name " + i);
            equal(descriptions[i], item.getString("desc"), label + " complete description " + i);
            equal(2, item.length(), label + " contains only name/desc");
        }
    }

    private static void assertState(Environment e, String[] names, String[] descriptions) throws Exception {
        Object read = e.eval("new JSONArray(readPresets());");
        require(read instanceof JSONArray, "script read returns real JSONArray");
        assertArray((JSONArray) read, names, descriptions, "script reread");
        assertArray(new JSONArray(Files.readString(e.presets(), StandardCharsets.UTF_8)),
                names, descriptions, "on-disk JSON");
    }

    private static void test_file_stream_read_and_json_text(Environment e) throws Exception {
        String expected = presets(new String[]{NAME_ONE}, new String[]{DESC_ONE}).toString();
        byte[] payload = expected.getBytes(StandardCharsets.UTF_8);
        Files.write(e.presets(), payload);
        e.set("expectedBytes", payload);
        e.helpers();
        e.eval("File f = new File(pluginDir + \"/gpt_image2_preset_config.json\");"
                + " FileInputStream fis = new FileInputStream(f); byte[] data = new byte[(int)f.length()];"
                + " int count = fis.read(data); fis.close();");
        Object fileLength = e.eval("f.length();");
        Object count = e.eval("count;");
        Object dataLength = e.eval("data.length;");
        Object firstByte = e.eval("(int)data[0];");
        Object firstEqualsInt = e.eval("data[0] == 91;");
        Object firstMismatch = e.eval("int firstMismatch = -1;"
                + " int compareLength = data.length < expectedBytes.length ? data.length : expectedBytes.length;"
                + " for (int i = 0; i < compareLength; i++) {"
                + " if ((int)data[i] != (int)expectedBytes[i]) { firstMismatch = i; break; } } firstMismatch;");
        Object exported = e.eval("data;");
        // Diagnostics only: Rust Arrays.equals currently handles two script arrays,
        // not a script Value::Array paired with injected Java Value::Java byte[].
        // That separate compatibility gap is not an oracle for stream copyback.
        Object mixedArrayEquals = e.eval("java.util.Arrays.equals(data, expectedBytes);");
        System.out.println("DIAG " + e.mode + " synthetic_file_read file_length=" + fileLength
                + "; count=" + count + "; data_length=" + dataLength + "; first_byte=" + firstByte
                + "; byte_equals_int=" + firstEqualsInt + "; script_first_mismatch=" + firstMismatch
                + "; exported_type=" + (exported == null ? "null" : exported.getClass().getName())
                + "; mixed_arrays_equals_diagnostic_only=" + mixedArrayEquals);
        equal(Long.valueOf(payload.length), fileLength, "File.length preserves byte count");
        equal(Integer.valueOf(payload.length), count, "FileInputStream.read returns complete synthetic byte count");
        equal(Integer.valueOf(payload.length), dataLength, "int cast and byte[] allocation preserve file length");
        equal(Integer.valueOf(91), firstByte, "stream copyback preserves leading byte");
        equal(Boolean.TRUE, firstEqualsInt, "numeric byte/int comparison preserves leading byte");
        equal(Integer.valueOf(-1), firstMismatch, "script per-index comparison preserves every byte");
        require(exported instanceof byte[], "script byte[] exports as typed Java byte[]");
        byte[] actual = (byte[]) exported;
        equal(payload.length, actual.length, "exported byte[] complete length");
        for (int i = 0; i < payload.length; i++)
            equal(Byte.valueOf(payload[i]), Byte.valueOf(actual[i]), "Java independent per-index byte " + i);
        equal(expected, e.eval("readPresets();"), "readPresets preserves complete JSON source text");
        assertState(e, new String[]{NAME_ONE}, new String[]{DESC_ONE});
    }

    private static void test_json_preset_crud_and_reopen(Environment e) throws Exception {
        Files.writeString(e.presets(), presets(new String[]{NAME_ONE}, new String[]{DESC_ONE}).toString(),
                StandardCharsets.UTF_8);
        e.helpers();
        assertState(e, new String[]{NAME_ONE}, new String[]{DESC_ONE});
        e.set("newName", NAME_TWO); e.set("newDesc", DESC_TWO);
        e.eval("JSONArray items = new JSONArray(readPresets()); JSONObject item = new JSONObject();"
                + " item.put(\"name\", newName); item.put(\"desc\", newDesc); items.put(item); writePresets(items.toString());");
        assertState(e, new String[]{NAME_ONE, NAME_TWO}, new String[]{DESC_ONE, DESC_TWO});
        e.set("editName", NAME_EDIT); e.set("editDesc", DESC_EDIT);
        e.eval("JSONArray items = new JSONArray(readPresets()); JSONObject item = new JSONObject();"
                + " item.put(\"name\", editName); item.put(\"desc\", editDesc); items.put(1, item); writePresets(items.toString());");
        assertState(e, new String[]{NAME_ONE, NAME_EDIT}, new String[]{DESC_ONE, DESC_EDIT});
        e.eval("JSONArray items = new JSONArray(readPresets()); JSONArray retained = new JSONArray();"
                + " for (int i = 0; i < items.length(); i++) { if (i != 0) retained.put(items.getJSONObject(i)); }"
                + " writePresets(retained.toString());");
        assertState(e, new String[]{NAME_EDIT}, new String[]{DESC_EDIT});
        try (Environment reopened = e.reopen()) {
            assertState(reopened, new String[]{NAME_EDIT}, new String[]{DESC_EDIT});
        }
    }

    private static void test_missing_preset_file_add_and_reopen(Environment e) throws Exception {
        require(!Files.exists(e.presets()), "synthetic preset starts absent");
        e.helpers();
        equal("[]", e.eval("readPresets();"), "absent preset default");
        e.set("newName", NAME_ONE); e.set("newDesc", DESC_ONE);
        e.eval("JSONArray items = new JSONArray(readPresets()); JSONObject item = new JSONObject();"
                + " item.put(\"name\", newName); item.put(\"desc\", newDesc); items.put(item); writePresets(items.toString());");
        assertState(e, new String[]{NAME_ONE}, new String[]{DESC_ONE});
        try (Environment reopened = e.reopen()) {
            assertState(reopened, new String[]{NAME_ONE}, new String[]{DESC_ONE});
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("HOST native library and temporary fixture root required");
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        Path root = Path.of(args[1]).toAbsolutePath().normalize();
        require(Files.isDirectory(root), "runner-created fixture root exists");
        List<Method> tests = new ArrayList<>();
        for (Method method : StringConstructorSuite.class.getDeclaredMethods())
            if (method.getName().startsWith("test_") && Arrays.equals(method.getParameterTypes(), new Class<?>[]{Environment.class}))
                tests.add(method);
        tests.sort(Comparator.comparing(Method::getName));
        equal(EXPECTED_TESTS, tests.size(), "strict discovered test inventory");
        int ran = 0, failed = 0;
        for (String mode : new String[]{"raw", "plugin"}) {
            for (Method test : tests) {
                Path directory = root.resolve(mode + "-" + test.getName()).normalize();
                require(directory.startsWith(root) && !directory.equals(root), "fixture stays below temporary root");
                Files.createDirectory(directory);
                ran++;
                try (Environment e = new Environment(mode, directory)) {
                    try { test.invoke(null, e); }
                    catch (InvocationTargetException error) { throw error.getCause(); }
                    System.out.println("PASS " + mode + " " + test.getName());
                } catch (Throwable failure) {
                    failed++;
                    System.err.println("FAIL " + mode + " " + test.getName());
                    failure.printStackTrace(System.err);
                }
            }
        }
        System.out.println("string-constructor JNI checks: declared=" + tests.size()
                + "; raw_ran=" + tests.size() + "; plugin_ran=" + tests.size()
                + "; total_ran=" + ran + "; failed=" + failed + "; assertions=" + assertions);
        if (ran != EXPECTED_TESTS * 2 || failed != 0 || assertions == 0)
            throw new AssertionError("String constructor compatibility suite failed; no cases skipped");
    }
}
'''


def resolve_json_jar(value: str | None) -> Path:
    candidates = [Path(value)] if value else []
    if os.environ.get("JSON_JAR"):
        candidates.append(Path(os.environ["JSON_JAR"]))
    candidates.extend([Path("/toolchain/json-20240303.jar"), ROOT.parent / "toolchain/json-20240303.jar"])
    for candidate in candidates:
        if candidate.expanduser().is_file():
            return candidate.expanduser().resolve()
    raise SystemExit("Local org.json jar required; pass --json-jar /path/to/json-20240303.jar")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--native-library", required=True, help="HOST/Linux libbsh_rs.so, never Android")
    parser.add_argument("--json-jar", help="Existing local org.json jar; never downloaded")
    args = parser.parse_args()
    native = Path(args.native_library).expanduser().resolve(strict=True)
    json_jar = resolve_json_jar(args.json_jar)
    sources = [ROOT / name for name in PRODUCTION]
    sources += sorted((ROOT / "app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess").glob("*.java"))
    sources.append(ANDROID_CLASS_DEFINER)
    tracked = sources + [ROOT / name for name in RUST_SOURCES] + [Path(__file__).resolve()]
    for source in tracked:
        if not source.is_file():
            raise SystemExit("Missing required fixture production source: " + str(source.relative_to(ROOT)))
    hashes = {str(source.relative_to(ROOT)): hashlib.sha256(source.read_bytes()).hexdigest() for source in tracked}
    native_hash = hashlib.sha256(native.read_bytes()).hexdigest()
    environment = os.environ.copy()
    environment.pop("BSH_RS_JVM", None)
    print("String constructor fixtures: production bridge/interpreter; raw + plugin; real JVM; synthetic data only.", flush=True)
    print("native_library_sha256=" + native_hash, flush=True)
    print("json_jar_sha256=" + hashlib.sha256(json_jar.read_bytes()).hexdigest(), flush=True)
    try:
        with tempfile.TemporaryDirectory(prefix="string-constructor-compat-") as temporary:
            temp = Path(temporary).resolve()
            classes = temp / "classes"
            classes.mkdir()
            fixtures = temp / "fixtures"
            fixtures.mkdir()
            host = temp / "StringConstructorSuite.java"
            host.write_text(HOST_SOURCE, encoding="utf-8")
            classpath = os.pathsep.join([str(classes), str(json_jar)])
            javac = shlex.split(os.environ.get("JAVAC", "javac"))
            java = shlex.split(os.environ.get("JAVA", "java"))
            subprocess.run(javac + ["--release", "17", "-encoding", "UTF-8", "-classpath", classpath,
                                    "-d", str(classes)] + [str(source) for source in sources] + [str(host)],
                           check=True, timeout=120, env=environment)
            subprocess.run(java + ["-Xcheck:jni", "-Xmx512m", "-Dfile.encoding=UTF-8", "-classpath", classpath,
                                   "compat.StringConstructorSuite", str(native), str(fixtures)],
                           check=True, timeout=120, env=environment)
    finally:
        for name, digest in hashes.items():
            if hashlib.sha256((ROOT / name).read_bytes()).hexdigest() != digest:
                raise SystemExit("Source changed during String constructor fixture: " + name)
        if hashlib.sha256(native.read_bytes()).hexdigest() != native_hash:
            raise SystemExit("Native library changed during String constructor fixture")
        print("string-constructor fixture production_sources=" + str(len(sources)), flush=True)
        for name, digest in hashes.items():
            print("source_sha256=" + digest + " " + name, flush=True)


if __name__ == "__main__":
    main()
