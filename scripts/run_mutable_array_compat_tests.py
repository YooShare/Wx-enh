#!/usr/bin/env python3
"""Offline synthetic regression tests for mutable Rust-script / Java arrays.

Requires a HOST/Linux libbsh_rs.so via --native-library. Compiles the real
BshEngine, Bridge, RustScriptInterpreter, preprocessing sources and the unused
AndroidClassDefiner fixture into a temporary directory, then runs synthetic
Java-only fixtures through raw and plugin-compatible engines. It does not load
any user plugin, contact a network, use Android/WeChat, or write outside the
system temporary directory. The separate no-JVM pass checks standalone Rust
array behavior. Capture-alias, retained-array and asynchronous Java mutations
are documented known limits, not passing assertions.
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
ANDROID_CLASS_DEFINER = ROOT / "scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java"
DEFAULT_JSON_JAR = Path("/toolchain/json-20240303.jar")
FALLBACK_JSON_JAR = ROOT.parent / "toolchain/json-20240303.jar"

HOST_SOURCE = r'''
package compat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import me.yun.bsh.rust.BshEngine;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;

public final class MutableArraySuite {
    private static int assertions;

    private interface Script {
        Object eval(String source);
        Object get(String name);
        void close();
    }

    private static void require(boolean condition, String name) {
        if (!condition) throw new AssertionError("fixture assertion failed: " + name);
        assertions++;
    }

    private static boolean evalTrue(Script script, String source) {
        return Boolean.TRUE.equals(script.eval(source));
    }

    private static byte[] expectedPayload() {
        byte[] bytes = new byte[2507];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) ((i * 31 + 7) & 0xff);
        return bytes;
    }

    public static byte[] payload() { return expectedPayload(); }

    public static boolean verifyLoop(byte[] actual, byte[] lastChunk) {
        byte[] expected = expectedPayload();
        if (actual.length != expected.length) return false;
        for (int i = 0; i < expected.length; i++) if (actual[i] != expected[i]) return false;
        int finalRead = expected.length - 2 * 1024;
        for (int i = 0; i < finalRead; i++) if (lastChunk[i] != expected[2 * 1024 + i]) return false;
        return true;
    }

    public static boolean verifyOffset(byte[] bytes, int read, int zero, int eof) {
        return read == 2 && zero == 0 && eof == -1 && bytes.length == 4
                && bytes[0] == 1 && bytes[1] == 21 && bytes[2] == 22 && bytes[3] == 4;
    }

    public static final class PartialInputStream extends InputStream {
        private int calls;
        @Override public int read() throws IOException {
            if (calls++ == 0) return 0x5a;
            throw new IOException("synthetic partial read failure");
        }
        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            if (length == 0) return 0;
            bytes[offset] = (byte) 0x5a;
            throw new IOException("synthetic partial read failure");
        }
    }

    public static boolean verifyPartial(byte[] bytes) {
        return bytes.length == 4 && bytes[0] == 1 && bytes[1] == 0x5a
                && bytes[2] == 3 && bytes[3] == 4;
    }

    public static void mutateStatic(byte[] bytes) { bytes[0] = 41; }
    public static void mutateInstance(byte[] bytes) { bytes[0] = 42; }
    public static final class MutatingConstructor {
        public MutatingConstructor(byte[] bytes) { bytes[0] = 43; }
    }
    public static Method staticMutator() throws Exception {
        return MutableArraySuite.class.getMethod("mutateStatic", byte[].class);
    }
    public static Constructor<?> mutatingConstructor() throws Exception {
        return MutatingConstructor.class.getConstructor(byte[].class);
    }
    public static byte[] identity(byte[] bytes) { return bytes; }
    public static void rebindOnly(byte[] bytes) { bytes = new byte[] { 99 }; }
    public static boolean sameAndCrossRead(byte[] first, byte[] second) {
        if (first != second) return false;
        first[0] = 51;
        return second[0] == 51;
    }
    public static void mutateNested(Object[] outer) {
        if (outer.length < 2 || outer[0] != outer[1]) throw new AssertionError("nested identity");
        ((byte[]) outer[0])[0] = 61;
    }
    public static void sortInJava(int[] values) { Arrays.sort(values); }
    public static void reflectiveSet(int[] values) { Array.set(values, 0, Integer.valueOf(71)); }
    public static void mutatePrimitives(byte[] b, short[] s, char[] c, int[] i,
                                        long[] l, float[] f, double[] d, boolean[] z) {
        b[0] = 12; s[0] = 1234; c[0] = '\u03a9'; i[0] = 123456;
        l[0] = 1234567890123L; f[0] = 1.25f; d[0] = -9.5d; z[0] = true;
    }
    public static boolean verifyPrimitives(byte[] b, short[] s, char[] c, int[] i,
                                           long[] l, float[] f, double[] d, boolean[] z) {
        return b[0] == 12 && s[0] == 1234 && c[0] == '\u03a9' && i[0] == 123456
                && l[0] == 1234567890123L && f[0] == 1.25f && d[0] == -9.5d && z[0];
    }
    public static void invokeConsumer(Consumer<byte[]> callback, byte[] values) {
        callback.accept(values);
    }
    public static boolean callbackTypes(Object callback, Object values) {
        return callback instanceof Consumer && values instanceof byte[];
    }

    private static void test_byte_stream_roundtrip(Script script) {
        String source = "byte[] data = new byte[1024];"
                + "java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(compat.MutableArraySuite.payload());"
                + "java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();"
                + "int nRead; while ((nRead = in.read(data, 0, data.length)) != -1) { out.write(data, 0, nRead); }"
                + "compat.MutableArraySuite.verifyLoop(out.toByteArray(), data);";
        require(evalTrue(script, source), "byte-stream roundtrip and final chunk");
    }

    private static void test_offset_zero_length_and_eof(Script script) {
        String source = "byte[] data = new byte[] {(byte)1,(byte)2,(byte)3,(byte)4};"
                + "java.io.ByteArrayInputStream in = new java.io.ByteArrayInputStream(new byte[] {(byte)21,(byte)22});"
                + "int zero = in.read(data, 0, 0); int count = in.read(data, 1, 2);"
                + "int eof = in.read(data, 0, 1);"
                + "compat.MutableArraySuite.verifyOffset(data, count, zero, eof);";
        require(evalTrue(script, source), "offset/zero-length/EOF");
    }

    private static void test_partial_write_survives_exception(Script script) {
        String source = "byte[] data = new byte[] {(byte)1,(byte)2,(byte)3,(byte)4};"
                + "java.io.InputStream in = new compat.MutableArraySuite.PartialInputStream();"
                + "boolean threw = false; try { in.read(data, 1, 3); }"
                + "catch (Exception e) { threw = e.getClass().getName().equals(\"java.io.IOException\"); }"
                + "threw && compat.MutableArraySuite.verifyPartial(data);";
        require(evalTrue(script, source), "partial mutation retained on IOException");
    }

    private static void test_static_instance_and_constructor_mutation(Script script) {
        require(evalTrue(script, "byte[] a = new byte[1]; compat.MutableArraySuite.mutateStatic(a); a[0] == 41;"), "static mutation");
        require(evalTrue(script, "byte[] b = new byte[1]; new compat.MutableArraySuite().mutateInstance(b); b[0] == 42;"), "instance mutation");
        require(evalTrue(script, "byte[] c = new byte[1]; new compat.MutableArraySuite.MutatingConstructor(c); c[0] == 43;"), "constructor mutation");
    }

    private static void test_reflective_nested_arguments(Script script) {
        String source = "byte[] a = new byte[1];"
                + "compat.MutableArraySuite.staticMutator().invoke(null, new Object[] {a});"
                + "a[0] == 41;";
        require(evalTrue(script, source), "Method.invoke nested array mutation");
        source = "byte[] b = new byte[1];"
                + "compat.MutableArraySuite.mutatingConstructor().newInstance(new Object[] {b});"
                + "b[0] == 43;";
        require(evalTrue(script, source), "Constructor.newInstance nested array mutation");
    }

    private static void test_same_argument_identity_return_alias_and_rebind(Script script) {
        require(evalTrue(script, "byte[] a = new byte[1];"
                + "compat.MutableArraySuite.sameAndCrossRead(a, a) && a[0] == 51;"), "duplicate argument shares Java array");
        require(evalTrue(script, "byte[] a = new byte[] {(byte)1}; byte[] b = compat.MutableArraySuite.identity(a);"
                + "b[0] = 52; a[0] == 52;"), "same-object return preserves script alias");
        require(evalTrue(script, "byte[] a = new byte[] {(byte)7}; compat.MutableArraySuite.rebindOnly(a); a[0] == 7;"), "Java parameter rebinding is not caller replacement");
    }

    private static void test_nested_object_array_child_mutation(Script script) {
        String source = "byte[] child = new byte[1]; Object[] outer = new Object[] {child, child};"
                + "compat.MutableArraySuite.mutateNested(outer); child[0] == 61;";
        require(evalTrue(script, source), "nested Object[] child identity and copyback");
    }

    private static void test_java_sort_and_reflect_array_set(Script script) {
        require(evalTrue(script, "int[] values = new int[] {3,1,2};"
                + "compat.MutableArraySuite.sortInJava(values); values[0] == 1 && values[2] == 3;"), "Java Arrays.sort mutation");
        require(evalTrue(script, "int[] values = new int[] {1,2};"
                + "compat.MutableArraySuite.reflectiveSet(values); values[0] == 71;"), "reflective Array.set mutation");
    }

    private static void test_collection_to_array_special_case(Script script) {
        String source = "java.util.ArrayList list = new java.util.ArrayList(); list.add(\"one\"); list.add(\"two\");"
                + "Object[] small = new Object[1]; Object[] larger = list.toArray(small);"
                + "Object[] exact = new Object[2]; Object[] exactResult = list.toArray(exact);"
                + "Object[] over = new Object[4]; over[3] = \"tail\"; Object[] overResult = list.toArray(over);"
                + "larger.length == 2 && larger != small && exactResult == exact && exact[1].equals(\"two\")"
                + " && overResult == over && over[2] == null && over[3].equals(\"tail\");";
        require(evalTrue(script, source), "Collection.toArray capacities and alias");
    }

    private static void test_primitive_array_types_roundtrip(Script script) {
        String source = "byte[] b = new byte[1]; short[] s = new short[1];"
                + "char[] c = new char[] {'x'}; int[] i = new int[] {0}; long[] l = new long[] {0};"
                + "float[] f = new float[] {0}; double[] d = new double[] {0}; boolean[] z = new boolean[] {false};"
                + "compat.MutableArraySuite.mutatePrimitives(b,s,c,i,l,f,d,z);"
                + "compat.MutableArraySuite.verifyPrimitives(b,s,c,i,l,f,d,z);";
        require(evalTrue(script, source), "eight primitive array kinds");
    }

    public static final class ScriptArrayReceiver {
        public void accept(byte[] values) { values[0] = 81; }
    }

    private static void test_java_to_script_callback_array_argument(Script script) {
        String source = "java.util.function.Consumer callback = new java.util.function.Consumer() {"
                + "public void accept(Object argument) { byte[] buffer = (byte[])argument; buffer[0] = (byte)81; } };"
                + "byte[] values = new byte[1];"
                + "if(!compat.MutableArraySuite.callbackTypes(callback, values)) throw new IllegalStateException(\"callback types\");"
                + "compat.MutableArraySuite.invokeConsumer(callback, values); values[0] == 81;";
        require(evalTrue(script, source), "callback explicit Java array argument");
    }

    /*
     * Known limitation, deliberately not named test_* and never counted as PASS:
     * if a Java callback mutates a captured script array (rather than its explicit
     * Java array argument), temporary-array state can diverge or be overwritten.
     * Also unasserted: Java-retained arrays after the synchronous call and async
     * writes. A synchronous argument frame is not persistent Java array identity.
     */
    @SuppressWarnings("unused")
    private static void known_limit_capture_alias_and_retention() { }

    private static List<java.lang.reflect.Method> tests() {
        List<java.lang.reflect.Method> result = new ArrayList<>();
        for (java.lang.reflect.Method method : MutableArraySuite.class.getDeclaredMethods())
            if (method.getName().startsWith("test_") && method.getParameterCount() == 1) result.add(method);
        result.sort(Comparator.comparing(java.lang.reflect.Method::getName));
        return result;
    }

    private static Script rawScript() {
        final BshEngine engine = new BshEngine();
        engine.addClassLoader(MutableArraySuite.class.getClassLoader());
        return new Script() {
            public Object eval(String source) { return engine.evalValue(source); }
            public Object get(String name) { return engine.getVariable(name); }
            public void close() { engine.close(); }
        };
    }

    private static Script pluginScript() {
        final RustScriptInterpreter engine = new RustScriptInterpreter();
        engine.addClassLoader(MutableArraySuite.class.getClassLoader());
        return new Script() {
            public Object eval(String source) { return engine.eval(source); }
            public Object get(String name) { return engine.get(name); }
            public void close() { engine.close(); }
        };
    }

    private static int runTests(Script script, String mode) throws Exception {
        int ran = 0;
        try {
            for (java.lang.reflect.Method method : tests()) {
                try {
                    method.setAccessible(true);
                    method.invoke(null, script);
                    ran++;
                } catch (java.lang.reflect.InvocationTargetException failure) {
                    throw new AssertionError(mode + " fixture failed: " + method.getName(), failure.getCause());
                }
            }
        } finally {
            script.close();
        }
        return ran;
    }

    private static void test_standalone_rust_array_semantics() {
        BshEngine engine = new BshEngine();
        try {
            Object value = engine.evalValue("int[] a = new int[] {3,1,2}; int[] alias = a;"
                    + "alias[0] = 4; java.util.Arrays.sort(a);"
                    + "int[] clone = a.clone(); clone[0] = 9; a[0] == 1 && a[1] == 2 && clone[0] == 9;");
            require(Boolean.TRUE.equals(value), "standalone alias/sort/clone");
        } finally { engine.close(); }
    }

    private static int standalone() throws Exception {
        List<java.lang.reflect.Method> standaloneTests = new ArrayList<>();
        for (java.lang.reflect.Method method : MutableArraySuite.class.getDeclaredMethods())
            if (method.getName().startsWith("test_standalone_") && method.getParameterCount() == 0)
                standaloneTests.add(method);
        standaloneTests.sort(Comparator.comparing(java.lang.reflect.Method::getName));
        int ran = 0;
        for (java.lang.reflect.Method method : standaloneTests) {
            try {
                method.setAccessible(true);
                method.invoke(null);
                ran++;
            } catch (java.lang.reflect.InvocationTargetException failure) {
                throw new AssertionError("standalone fixture failed: " + method.getName());
            }
        }
        if (ran != standaloneTests.size() || ran == 0)
            throw new AssertionError("standalone declared/ran count mismatch");
        return ran;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("native library and mode are required");
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        if ("standalone".equals(args[1])) {
            int ran = standalone();
            System.out.println("mutable-array standalone checks: declared=" + ran + "; ran=" + ran + "; assertions=" + assertions);
            return;
        }
        if (!"jni".equals(args[1])) throw new IllegalArgumentException("unknown fixture mode");
        int declared = tests().size();
        int rawRan = runTests(rawScript(), "raw");
        int pluginRan = runTests(pluginScript(), "plugin");
        int expected = declared;
        if (rawRan != expected || pluginRan != expected || assertions == 0)
            throw new AssertionError("declared/ran/assertion count mismatch");
        System.out.println("mutable-array JNI checks: declared=" + declared + "; raw_ran=" + rawRan
                + "; plugin_ran=" + pluginRan + "; assertions=" + assertions
                + "; known_limits=capture-alias,retained-array,async-write (not asserted)");
    }
}
'''


def resolve_jar(value: str | None) -> Path:
    candidates = [Path(value)] if value else []
    if os.environ.get("JSON_JAR"):
        candidates.append(Path(os.environ["JSON_JAR"]))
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
    for source in sources:
        if not source.is_file():
            raise SystemExit("required production fixture source is missing")
    source_hashes = {str(source.relative_to(ROOT)): hashlib.sha256(source.read_bytes()).hexdigest()
                     for source in sources}

    with tempfile.TemporaryDirectory(prefix="mutable-array-compat-") as temporary:
        temp = Path(temporary)
        classes = temp / "classes"
        classes.mkdir()
        host = temp / "MutableArraySuite.java"
        host.write_text(HOST_SOURCE, encoding="utf-8")
        classpath = os.pathsep.join([str(classes), str(json_jar)])
        javac = shlex.split(os.environ.get("JAVAC", "javac"))
        java = shlex.split(os.environ.get("JAVA", "java"))
        subprocess.run(javac + ["--release", "17", "-encoding", "UTF-8", "-classpath", classpath,
                                "-d", str(classes)] + [str(source) for source in sources] + [str(host)],
                       check=True)
        command = java + ["-Xcheck:jni", "-Xmx512m", "-classpath", classpath,
                          "compat.MutableArraySuite", str(native), "jni"]
        subprocess.run(command, check=True, timeout=120)
        standalone_env = os.environ.copy()
        standalone_env["BSH_RS_JVM"] = "0"
        subprocess.run(java + ["-Xcheck:jni", "-Xmx512m", "-classpath", classpath,
                               "compat.MutableArraySuite", str(native), "standalone"],
                       check=True, timeout=60, env=standalone_env)

    for name, digest in source_hashes.items():
        if hashlib.sha256((ROOT / name).read_bytes()).hexdigest() != digest:
            raise SystemExit("production source changed while mutable-array fixture ran")
    print("mutable-array fixture production_sources=" + str(len(source_hashes)))
    print("native_library_sha256=" + hashlib.sha256(native.read_bytes()).hexdigest())
    for name, digest in source_hashes.items():
        print("source_sha256=" + digest + " " + name)


if __name__ == "__main__":
    main()
