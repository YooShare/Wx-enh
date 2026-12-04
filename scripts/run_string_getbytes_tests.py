#!/usr/bin/env python3
"""Focused offline regression: actual Rust JNI String.getBytes -> Java byte[].

Use a caller-built host libbsh_rs.so, never the Android library. Compiles the
unchanged v3.0.4 Java bridge/interpreter and synthetic byte-stream fixtures.
No network, installed plugin, credentials, WeChat or Android runtime is used.
"""
from pathlib import Path
import argparse
import hashlib
import os
import shlex
import subprocess
import tempfile
from run_mutable_array_compat_tests import PRODUCTION, ANDROID_CLASS_DEFINER

ROOT = Path(__file__).resolve().parents[1]
HOST = r'''
package getbytes;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import me.yun.bsh.rust.BshEngine;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class GetBytesRegression {
    static int checks;
    static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        checks++;
    }
    static void bytes(RustScriptInterpreter engine, String source, byte[] expected, String label) {
        Object actual = engine.eval(source);
        check(actual instanceof byte[], label + ": JVM byte[] type");
        check(Arrays.equals(expected, (byte[]) actual), label + ": exact encoded bytes");
    }
    public static String select(Object value) { return "object"; }
    public static String select(byte[] value) { return "bytes"; }
    static void requestWrite(RustScriptInterpreter engine, boolean quote) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        String payload = quote ? "{\"prompt\":\"引用问题🙂\"}" : "{\"prompt\":\"普通问题🙂\"}";
        engine.set("requestOutput", output);
        engine.set("jsonBodyText", payload);
        engine.eval("requestOutput.write(jsonBodyText.toString().getBytes(\"UTF-8\")); requestOutput.flush();");
        check(Arrays.equals(payload.getBytes(StandardCharsets.UTF_8), output.toByteArray()),
              quote ? "quote-style HTTP request body" : "text-style HTTP request body");
    }
    public static void main(String[] args) throws Exception {
        BshEngine.setLibraryLoader(() -> System.load(args[0]));
        try (RustScriptInterpreter engine = new RustScriptInterpreter()) {
            engine.addClassLoader(GetBytesRegression.class.getClassLoader());
            bytes(engine, "\"中文🙂\\u0000\".getBytes(\"UTF-8\");", "中文🙂\u0000".getBytes(StandardCharsets.UTF_8), "UTF-8 Unicode/NUL");
            bytes(engine, "\"é中\".getBytes(\"UTF-16LE\");", "é中".getBytes(StandardCharsets.UTF_16LE), "UTF-16LE charset");
            bytes(engine, "\"é中\".getBytes(java.nio.charset.StandardCharsets.UTF_16BE);", "é中".getBytes(StandardCharsets.UTF_16BE), "Charset overload");
            bytes(engine, "\"abc\".getBytes();", "abc".getBytes(), "default charset");
            bytes(engine, "\"\".getBytes(\"UTF-8\");", new byte[0], "empty string");
            check("bytes".equals(engine.eval("getbytes.GetBytesRegression.select(\"data\".getBytes(\"UTF-8\"));")), "byte[] overload selection");
            check(Boolean.TRUE.equals(engine.eval("boolean invalidCharset = false; try { \"x\".getBytes(\"not-a-real-charset\"); } catch (java.io.UnsupportedEncodingException expected) { invalidCharset = true; } invalidCharset;")), "unsupported charset exception");
            requestWrite(engine, false);
            requestWrite(engine, true);
        }
        System.out.println("String.getBytes targeted JNI regression PASS: " + checks + " assertions; no network/WeChat.");
    }
}
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--native-library', type=Path, required=True)
    args = parser.parse_args()
    native = args.native_library.resolve(strict=True)
    sources = ([ROOT / p for p in PRODUCTION]
               + sorted((ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess').glob('*.java'))
               + [ANDROID_CLASS_DEFINER])
    with tempfile.TemporaryDirectory(prefix='wxenh-getbytes-') as tmp:
        temp = Path(tmp)
        fixture = temp / 'getbytes/GetBytesRegression.java'
        fixture.parent.mkdir()
        fixture.write_text(HOST, encoding='utf-8')
        classes = temp / 'classes'
        classes.mkdir()
        subprocess.run(shlex.split(os.environ.get('JAVAC', 'javac'))
                       + ['-encoding', 'UTF-8', '--release', '17', '-d', str(classes)]
                       + list(map(str, sources + [fixture])), check=True)
        subprocess.run(shlex.split(os.environ.get('JAVA', 'java'))
                       + ['-Xcheck:jni', '-Xmx384m', '-cp', str(classes), 'getbytes.GetBytesRegression', str(native)], check=True)
    print('native_sha256=' + hashlib.sha256(native.read_bytes()).hexdigest())


if __name__ == '__main__':
    main()
