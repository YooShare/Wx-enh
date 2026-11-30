#!/usr/bin/env python3
"""Run a synthetic plugin-config persistence contract against the real Rust/JNI engine.

This is an offline fixture only.  It never loads Bot.zip or any Bot source, never
uses real plugin data, Android, WeChat, network, or a production plugin callback.
The fixture deliberately copies only the small JSON file helper shape used by the
reported plugin, including its StringBuilder-based line reader.

The caller must provide a HOST/Linux libbsh_rs.so with --native-library.  The
script compiles the production BshEngine/Bridge/RustScriptInterpreter/environment
and preprocessors from this checkout into a temporary directory, then runs a
fresh synthetic Java host.  Output is counts and hashes only; fixture values are
never printed.
"""
from pathlib import Path
import argparse
import hashlib
import os
import re
import shlex
import subprocess
import tempfile
import re
import textwrap
import textwrap

ROOT = Path(__file__).resolve().parents[1]
RUNTIME_SOURCE = ROOT / "app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt"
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
ANDROID_CLASS_DEFINER = ROOT / "scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java"
RUNTIME_SOURCE = ROOT / "app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt"
DEFAULT_JSON_JAR = Path("/toolchain/json-20240303.jar")
FALLBACK_JSON_JAR = ROOT.parent / "toolchain/json-20240303.jar"

# This is intentionally a small, synthetic equivalent of the plugin's helper;
# it is not extracted from, and does not load, Bot/main.java.
FIXTURE_SCRIPT = r'''
import org.json.*;
import java.io.*;
import java.lang.*;
import java.util.*;

private final String JAVA_PATH = pluginDir.getAbsolutePath();

// Exact selected two-argument wrapper declarations are extracted from the
// production ScriptPluginRuntime bootstrap by the Python harness. They call only
// the synthetic no-op `bridge` boundary; no Runtime object or plugin is loaded.
__BOOTSTRAP_WRAPPERS__
void NewFile(String path) {
    File file = new File(path);
    if (!file.exists()) {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try { file.createNewFile(); } catch (IOException e) { }
    }
}

String Read(String path) {
    try {
        File file = new File(path);
        if (!file.exists()) return null;
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(new FileInputStream(file), "UTF-8"));
        StringBuilder builder = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) builder.append("\n").append(line);
        reader.close();
        if (builder.length() == 0) return null;
        return builder.substring(1);
    } catch (IOException e) { return null; }
}

void Write(String path, String value) {
    try {
        File file = new File(path);
        if (!file.exists()) file.createNewFile();
        FileOutputStream output = new FileOutputStream(file);
        OutputStreamWriter writer = new OutputStreamWriter(output, "UTF-8");
        writer.write(value);
        writer.flush();
        writer.close();
    } catch (IOException e) { }
}

void putString(String setName, String itemName, String value) {
    try {
        String path = JAVA_PATH + "/data/" + pluginId + "/" + setName;
        NewFile(path);
        String old = Read(path);
        JSONObject json = (old == null || old.isEmpty()) ? new JSONObject() : new JSONObject(old);
        json.put(itemName, value);
        Write(path, json.toString());
    } catch (Exception e) { }
}

String getString(String setName, String itemName, String fallback) {
    try {
        String path = JAVA_PATH + "/data/" + pluginId + "/" + setName;
        String old = Read(path);
        if (old == null || old.isEmpty()) return fallback;
        JSONObject json = new JSONObject(old);
        return json.has(itemName) ? json.getString(itemName) : fallback;
    } catch (Exception e) { return fallback; }
}

void putBoolean(String setName, String itemName, boolean value) {
    try {
        String path = JAVA_PATH + "/data/" + pluginId + "/" + setName;
        NewFile(path);
        String old = Read(path);
        JSONObject json = (old == null || old.isEmpty()) ? new JSONObject() : new JSONObject(old);
        json.put(itemName, value);
        Write(path, json.toString());
    } catch (Exception e) { }
}

boolean getBoolean(String setName, String itemName, boolean fallback) {
    try {
        String path = JAVA_PATH + "/data/" + pluginId + "/" + setName;
        String old = Read(path);
        if (old == null || old.isEmpty()) return fallback;
        JSONObject json = new JSONObject(old);
        return json.has(itemName) ? json.getBoolean(itemName) : fallback;
    } catch (Exception e) { return fallback; }
}

void putInt(String setName, String itemName, int value) {
    try {
        String path = JAVA_PATH + "/data/" + pluginId + "/" + setName;
        NewFile(path);
        String old = Read(path);
        JSONObject json = (old == null || old.isEmpty()) ? new JSONObject() : new JSONObject(old);
        json.put(itemName, value);
        Write(path, json.toString());
    } catch (Exception e) { }
}

int getInt(String setName, String itemName, int fallback) {
    try {
        String path = JAVA_PATH + "/data/" + pluginId + "/" + setName;
        String old = Read(path);
        if (old == null || old.isEmpty()) return fallback;
        JSONObject json = new JSONObject(old);
        return json.has(itemName) ? json.getInt(itemName) : fallback;
    } catch (Exception e) { return fallback; }
}

Object listenerWithSave(final Runnable onSave) {
    return new ConfigPersistenceSuite.Click() {
        public void click() { onSave.run(); }
    };
}
Object makeNestedClick() {
    return listenerWithSave(new Runnable() {
        public void run() {
            putString("rose_ai_config", "api", "callback-api");
            putString("rose_ai_config", "key", "callback-key");
            putString("rose_ai_config", "persona", "回调😀persona");
            putBoolean("rose_ai_config", "quote", true);
            putBoolean("rose_ai_config", "memory", false);
            putInt("rose_ai_config", "delay", 321);
        }
    });
}
'''

# Java's source literal is generated by json.dumps below, so all fixture text is
# passed as UTF-8 without invoking a shell or writing outside the temp directory.
HOST_TEMPLATE = r'''
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import me.yun.bsh.rust.BshEngine;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import dev.yoo.hooks.items.script.engine.ScriptPluginEnvironment;

public final class ConfigPersistenceSuite {
    public interface Click { void click(); }
    /** Typed listener registration models the Android setter boundary, not ART/UI. */
    public static final class SyntheticButton {
        private Click listener;
        public void setOnClickListener(Click value) { listener = value; }
        public boolean hasListener() { return listener != null; }
        public void performClick() { listener.click(); }
    }
    private static final String SCRIPT = __SCRIPT__;
    private static Path root;
    private static Path pluginDir;
    private static RustScriptInterpreter interpreter;
    private static int passed;

    /** No-op compatibility API boundary implementing the host's two-argument config API. */
    public static final class SyntheticBridge {
        public String getString(java.io.File directory, String key, String fallback) {
            return "ordinary-key".equals(key) ? "BOOTSTRAP_SENTINEL" : fallback;
        }
        public boolean getBoolean(java.io.File directory, String key, boolean fallback) { return fallback; }
        public int getInt(java.io.File directory, String key, int fallback) { return fallback; }
        public void putString(java.io.File directory, String key, String value) { }
        public void putBoolean(java.io.File directory, String key, boolean value) { }
        public void putInt(java.io.File directory, String key, int value) { }
    }

    private static void require(boolean condition, String name) {
        if (!condition) throw new AssertionError("fixture test failed: " + name);
        passed++;
    }

    private static String evalString(String source) {
        Object value = interpreter.eval(source);
        return value == null ? null : String.valueOf(value);
    }

    private static boolean evalBoolean(String source) {
        return Boolean.parseBoolean(evalString(source));
    }

    private static void startInterpreter() {
        interpreter = new RustScriptInterpreter();
        interpreter.addClassLoader(ConfigPersistenceSuite.class.getClassLoader());
        ScriptPluginEnvironment.bindDirectories(interpreter, pluginDir.toFile(),
                pluginDir.toFile(), pluginDir.toFile());
        interpreter.set("pluginId", pluginDir.getFileName().toString());
        interpreter.set("bridge", new SyntheticBridge());
        interpreter.eval(SCRIPT);
    }

    private static void stopInterpreter() {
        if (interpreter != null) {
            interpreter.close();
            interpreter = null;
        }
    }

    private static Path dataPath(String directory, String fileName) {
        return pluginDir.resolve("data").resolve(directory).resolve(fileName);
    }

    private static void writeSyntheticJson(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path,
                "{\"api\":\"seed-api\",\"persona\":\"既有😀配置\",\"quote\":true,\"delay\":17}",
                StandardCharsets.UTF_8);
    }

    private static void test_direct_string_save() {
        interpreter.eval("putString(\"rose_ai_config\",\"api\",\"direct-api\");");
        interpreter.eval("putString(\"rose_ai_config\",\"key\",\"direct-key\");");
        require("direct-api".equals(evalString("getString(\"rose_ai_config\",\"api\",\"missing\");")), "direct api");
        require("direct-key".equals(evalString("getString(\"rose_ai_config\",\"key\",\"missing\");")), "direct key");
    }

    private static void test_direct_bool_int_save() {
        interpreter.eval("putBoolean(\"rose_ai_config\",\"quote\",true); putBoolean(\"rose_ai_config\",\"memory\",false); putInt(\"rose_ai_config\",\"delay\",123);");
        require(evalBoolean("getBoolean(\"rose_ai_config\",\"quote\",false);"), "direct true");
        require(!evalBoolean("getBoolean(\"rose_ai_config\",\"memory\",true);"), "direct false");
        require("123".equals(evalString("String.valueOf(getInt(\"rose_ai_config\",\"delay\",-1));")), "direct int");
    }

    private static void test_nested_runnable_click_save() {
        interpreter.eval("button = new ConfigPersistenceSuite.SyntheticButton(); button.setOnClickListener(makeNestedClick());");
        Object value = interpreter.get("button");
        require(value instanceof SyntheticButton && ((SyntheticButton) value).hasListener(), "typed click registration");
        ((SyntheticButton) value).performClick();
        require("callback-api".equals(evalString("getString(\"rose_ai_config\",\"api\",\"missing\");")), "callback api");
        require("callback-key".equals(evalString("getString(\"rose_ai_config\",\"key\",\"missing\");")), "callback key");
        require("回调😀persona".equals(evalString("getString(\"rose_ai_config\",\"persona\",\"missing\");")), "callback persona");
        require(evalBoolean("getBoolean(\"rose_ai_config\",\"quote\",false);"), "callback bool");
        require(!evalBoolean("getBoolean(\"rose_ai_config\",\"memory\",true);"), "callback false");
        require("321".equals(evalString("String.valueOf(getInt(\"rose_ai_config\",\"delay\",-1));")), "callback int");
    }

    private static void test_multi_field_merge() {
        interpreter.eval("putString(\"rose_ai_config\",\"merge-a\",\"one\"); putBoolean(\"rose_ai_config\",\"merge-b\",true); putInt(\"rose_ai_config\",\"merge-c\",9);");
        require("direct-api".equals(evalString("getString(\"rose_ai_config\",\"api\",\"missing\");")), "merge keeps string");
        require(evalBoolean("getBoolean(\"rose_ai_config\",\"merge-b\",false);"), "merge keeps bool");
        require("9".equals(evalString("String.valueOf(getInt(\"rose_ai_config\",\"merge-c\",-1));")), "merge int");
    }

    private static void test_existing_json_unicode_read() throws IOException {
        stopInterpreter();
        Path path = dataPath("Bot", "existing_unicode");
        writeSyntheticJson(path);
        startInterpreter();
        require("seed-api".equals(evalString("getString(\"existing_unicode\",\"api\",\"missing\");")), "existing json string");
        require("既有😀配置".equals(evalString("getString(\"existing_unicode\",\"persona\",\"missing\");")), "existing unicode");
        require(evalBoolean("getBoolean(\"existing_unicode\",\"quote\",false);"), "existing bool");
        require("17".equals(evalString("String.valueOf(getInt(\"existing_unicode\",\"delay\",-1));")), "existing int");
    }

    private static void test_restart_reads_merged_values() {
        stopInterpreter();
        startInterpreter();
        require("callback-api".equals(evalString("getString(\"rose_ai_config\",\"api\",\"missing\");")), "restart api");
        require("callback-key".equals(evalString("getString(\"rose_ai_config\",\"key\",\"missing\");")), "restart key");
        require(evalBoolean("getBoolean(\"rose_ai_config\",\"quote\",false);"), "restart bool");
        require("321".equals(evalString("String.valueOf(getInt(\"rose_ai_config\",\"delay\",-1));")), "restart int");
    }

    private static void test_lowercase_archive_path_is_distinct() throws IOException {
        Path lower = dataPath("bot", "rose_ai_config");
        Files.createDirectories(lower.getParent());
        Files.writeString(lower, "{\"archiveOnly\":\"lowercase\"}", StandardCharsets.UTF_8);
        require("fallback".equals(evalString("getString(\"rose_ai_config\",\"archiveOnly\",\"fallback\");")), "case-sensitive archive path");
        interpreter.eval("putString(\"rose_ai_config\",\"runtimeOnly\",\"uppercase-path\");");
        require(Files.exists(dataPath("Bot", "rose_ai_config")), "runtime path exists");
    }

    private static void test_legacy_case_data_roundtrip() throws IOException {
        Path original = pluginDir;
        stopInterpreter();
        try {
            pluginDir = root.resolve("LegacyBot");
            Path legacy = pluginDir.resolve("data/legacybot/rose_ai_config");
            writeSyntheticJson(legacy);
            startInterpreter();
            require("ALIAS".equals(interpreter.pluginDataPathStatus()), "legacy alias selected");
            require("LegacyBot".equals(interpreter.get("pluginId")), "public owner id preserved");
            require(pluginDir.toString().equals(interpreter.get("pluginDir")), "public plugin directory preserved");
            require("seed-api".equals(evalString("getString(\"rose_ai_config\",\"api\",\"missing\");")), "existing legacy config read");
            interpreter.eval("putString(\"rose_ai_config\",\"api\",\"legacy-updated\"); putBoolean(\"rose_ai_config\",\"quote\",false); putInt(\"rose_ai_config\",\"delay\",45);");
            require(Files.readString(legacy).contains("legacy-updated"), "save uses original legacy file");
            require(!Files.exists(pluginDir.resolve("data/LegacyBot")), "no shadow directory created");
            stopInterpreter();
            startInterpreter();
            require("legacy-updated".equals(evalString("getString(\"rose_ai_config\",\"api\",\"missing\");")), "legacy reread after restart");
            require("既有😀配置".equals(evalString("getString(\"rose_ai_config\",\"persona\",\"missing\");")), "legacy unrelated persona preserved");
            require(!evalBoolean("getBoolean(\"rose_ai_config\",\"quote\",true);"), "legacy toggle persisted");
            require("45".equals(evalString("String.valueOf(getInt(\"rose_ai_config\",\"delay\",-1));")), "legacy integer persisted");
            try (BshEngine raw = new BshEngine()) {
                raw.setVariable("requestedRoot", pluginDir.resolve("data/LegacyBot").toString());
                require(Boolean.FALSE.equals(raw.evalValue("new java.io.File(requestedRoot).exists();")), "raw engine has no global IO remap");
            }
        } finally {
            stopInterpreter();
            pluginDir = original;
            startInterpreter();
        }
    }

    private static void test_two_argument_bootstrap_isolated() {
        require("BOOTSTRAP_SENTINEL".equals(evalString("getString(\"ordinary-key\",\"fallback\");")), "two arg get");
        interpreter.eval("putString(\"ordinary-key\",\"ordinary-value\");");
        interpreter.eval("putString(\"arity_config\",\"api\",\"arity-value\");");
        require("arity-value".equals(evalString("getString(\"arity_config\",\"api\",\"missing\");")), "three arg get remains custom");
    }

    private static void test_string_builder_utf16_contract() {
        require(evalBoolean("boolean x(){ StringBuilder b=new StringBuilder(\"A😀中\"); String t=b.substring(1,3); b.delete(0,1).append(\"!\").setLength(3); return ConfigPersistenceSuite.charSequenceLength(t)==2 && b.length()==3; } x();"), "stringbuilder utf16");
    }

    private static void test_string_buffer_chain_contract() {
        require(evalBoolean("boolean x(){ StringBuffer b=new StringBuffer(\"ab\"); b.append(\"中\").insert(0,\"x\").delete(1,2); b.setLength(3); return b.length()==3 && b.substring(0,1).equals(\"x\"); } x();"), "stringbuffer chain");
    }

    private static void test_charsequence_proxy_argument() {
        require(evalBoolean("StringBuilder b=new StringBuilder(\"proxy😀\"); ConfigPersistenceSuite.charSequenceLength(b)==7;"), "charsequence proxy");
    }

    private static void test_invalid_builder_index_escapes() {
        require(evalBoolean("boolean x(){ try { new StringBuilder(\"x\").substring(2); return false; } catch (Exception e) { return true; } } x();"), "invalid index");
    }

    public static int charSequenceLength(CharSequence value) { return value.length(); }

    private static void test_builder_runtime_types() {
        require("java.lang.StringBuilder".equals(evalString("new StringBuilder().getClass().getName();")), "builder actual type");
        require("java.lang.StringBuffer".equals(evalString("new StringBuffer().getClass().getName();")), "buffer actual type");
    }

    private static void test_unicode_and_nul_config_roundtrip() {
        String value = "人设😀" + (char) 0 + "\\n后续𠮷";
        interpreter.set("unicodeFixtureValue", value);
        interpreter.eval("putString(\"unicode_config\",\"persona\",unicodeFixtureValue);");
        require(value.equals(interpreter.eval("getString(\"unicode_config\",\"persona\",\"missing\");")), "unicode and nul roundtrip");
    }

    public static final class ExactConstructor {
        public final String selected;
        public ExactConstructor(Object value) { selected = "object"; }
        public ExactConstructor(String value) { selected = "string"; }
    }
    public static String exactOverload(Object value) { return "object"; }
    public static String exactOverload(String value) { return "string"; }

    private static void test_exact_java_constructor_and_method() {
        require("string".equals(evalString("new ConfigPersistenceSuite.ExactConstructor(\"fixture\").selected;")), "exact string constructor");
        require("string".equals(evalString("ConfigPersistenceSuite.exactOverload(\"fixture\");")), "exact string method");
    }

    private static void removeTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var stream = Files.walk(path)) {
            for (Path entry : stream.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(entry);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("native library and temporary root are required");
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        root = Path.of(args[1]).toAbsolutePath().normalize();
        pluginDir = root.resolve("Bot");
        Files.createDirectories(pluginDir);
        startInterpreter();
        List<Method> tests = new ArrayList<>();
        for (Method method : ConfigPersistenceSuite.class.getDeclaredMethods())
            if (method.getName().startsWith("test_")) tests.add(method);
        tests.sort(Comparator.comparing(Method::getName));
        int declared = tests.size();
        int ran = 0;
        try {
            for (Method method : tests) {
                try {
                    method.setAccessible(true);
                    method.invoke(null);
                    ran++;
                } catch (InvocationTargetException failure) {
                    Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    throw new AssertionError(method.getName() + ": " + cause.getMessage(), cause);
                }
            }
        } finally {
            stopInterpreter();
            removeTree(root);
        }
        if (ran != declared) throw new AssertionError("declared/ran mismatch: " + declared + "/" + ran);
        if (passed == 0) throw new AssertionError("no fixture assertions ran");
        System.out.println("Plugin config persistence checks complete: declared=" + declared + "; ran=" + ran + "; assertions=" + passed + "; values=redacted");
    }
}
'''


def extract_config_bootstrap_wrappers() -> str:
    """Take the six real 2-arg storage declarations, not a handwritten twin."""
    source = RUNTIME_SOURCE.read_text(encoding="utf-8")
    start = source.index("private fun newInterpreter(")
    block = re.search(r'\beval\(\s*"""(.*?)"""\.trimIndent\(\)\s*\)', source[start:], re.S)
    if block is None:
        raise SystemExit("Cannot find the actual Runtime bootstrap triple-quoted eval block")
    template = textwrap.dedent(block.group(1))
    wanted = {"getString", "getBoolean", "getInt", "putString", "putBoolean", "putInt"}
    declarations = []
    for match in re.finditer(
        r'^\s*(?:String|boolean|int|void)\s+'
        r'(getString|getBoolean|getInt|putString|putBoolean|putInt)\s*\([^)]*\)\s*\{[^{}\n]*\}',
        template, re.M,
    ):
        declarations.append((match.group(1), match.group(0).strip()))
    by_name = {}
    for name, declaration in declarations:
        by_name.setdefault(name, []).append(declaration)
    if set(by_name) != wanted or any(len(by_name[name]) != 1 for name in wanted):
        counts = {name: len(by_name.get(name, [])) for name in sorted(wanted)}
        raise SystemExit(f"Actual bootstrap storage wrapper inventory drift: {counts}")
    return "\n".join(by_name[name][0] for name in
                      ("getString", "getBoolean", "getInt", "putString", "putBoolean", "putInt"))


def resolve_jar(value: str | None) -> Path:
    candidates = []
    if value:
        candidates.append(Path(value))
    env = os.environ.get("JSON_JAR")
    if env:
        candidates.append(Path(env))
    candidates.extend([DEFAULT_JSON_JAR, FALLBACK_JSON_JAR])
    for candidate in candidates:
        candidate = candidate.expanduser()
        if candidate.is_file():
            return candidate.resolve()
    raise SystemExit("JSON jar not found; pass --json-jar /path/to/json-20240303.jar")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--native-library", required=True,
                        help="HOST/Linux libbsh_rs.so; never an Android artifact")
    parser.add_argument("--json-jar", default=None,
                        help="local org.json jar (default: /toolchain/json-20240303.jar or checkout sibling)")
    args = parser.parse_args()
    native = Path(args.native_library).expanduser().resolve(strict=True)
    json_jar = resolve_jar(args.json_jar)
    sources = [ROOT / name for name in PRODUCTION]
    sources += sorted((ROOT / "app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess").glob("*.java"))
    sources.append(ANDROID_CLASS_DEFINER)
    source_hashes = {
        str(source.relative_to(ROOT)): hashlib.sha256(source.read_bytes()).hexdigest()
        for source in sources
    }
    source_hashes[str(RUNTIME_SOURCE.relative_to(ROOT))] = hashlib.sha256(RUNTIME_SOURCE.read_bytes()).hexdigest()
    print("Compiling real BshEngine/Bridge/RustScriptInterpreter/Environment + preprocessors; synthetic fixture only.", flush=True)
    with tempfile.TemporaryDirectory(prefix="plugin-config-persistence-") as temporary:
        temp = Path(temporary)
        classes = temp / "classes"
        classes.mkdir()
        host = temp / "ConfigPersistenceSuite.java"
        # json.dumps is intentionally imported locally to keep this runner's
        # output independent of fixture contents and avoid shell interpolation.
        import json
        fixture = FIXTURE_SCRIPT.replace("__BOOTSTRAP_WRAPPERS__", extract_config_bootstrap_wrappers())
        host.write_text(HOST_TEMPLATE.replace("__SCRIPT__", json.dumps(fixture, ensure_ascii=False)), encoding="utf-8")
        classpath = os.pathsep.join([str(classes), str(json_jar)])
        javac = shlex.split(os.environ.get("JAVAC", "javac"))
        java = shlex.split(os.environ.get("JAVA", "java"))
        subprocess.run(javac + ["--release", "17", "-encoding", "UTF-8", "-classpath", classpath,
                                "-d", str(classes)] + [str(source) for source in sources] + [str(host)],
                       check=True)
        subprocess.run(java + ["-Xcheck:jni", "-Xmx512m", "-classpath", classpath,
                               "ConfigPersistenceSuite", str(native), str(temp / "fixture-root")],
                       check=True, timeout=90)
    for name, digest in source_hashes.items():
        if hashlib.sha256((ROOT / name).read_bytes()).hexdigest() != digest:
            raise SystemExit("production source changed during config fixture")
    print("native_library_sha256=" + hashlib.sha256(native.read_bytes()).hexdigest())
    print("json_jar_sha256=" + hashlib.sha256(json_jar.read_bytes()).hexdigest())
    for name, digest in source_hashes.items():
        print("source_sha256=" + digest + " " + name)


if __name__ == "__main__":
    main()
