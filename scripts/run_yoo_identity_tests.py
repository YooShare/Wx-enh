#!/usr/bin/env python3
"""Compile production YooIdentity and HLog; use only a recording XposedBridge boundary."""
from pathlib import Path
import os, shlex, subprocess, tempfile

ROOT = Path(__file__).resolve().parents[1]
BRIDGE = '''package h.Hchat.compat.xposed;
public final class XposedBridge {
    public static Throwable last;
    public static void log(Throwable value) { last = value; }
}
'''
SUITE = '''package fixtures;
import dev.yoo.product.YooIdentity;
import h.Hchat.utils.HLog;
import h.Hchat.compat.xposed.XposedBridge;
public final class YooIdentitySuite {
    private static int count;
    private static void check(boolean condition) {
        count++;
        if (!condition) throw new AssertionError("Yoo identity contract #" + count);
    }
    public static void main(String[] args) {
        check("Yoo".equals(YooIdentity.NAME));
        check(YooIdentity.diagnosticMessage(null) == null);
        check("".equals(YooIdentity.diagnosticMessage("")));
        check("[Yoo:Test] message".equals(YooIdentity.diagnosticMessage("[Hchat:Test] message")));
        check("[Yoo:Test] message".equals(YooIdentity.diagnosticMessage("[Wx-enh:Test] message")));
        String next = "[Yoo:Test] message";
        check(YooIdentity.diagnosticMessage(next) == next);
        String data = "data h.Hchat.wx8078 Hchat8078/ [Hchat:literal]";
        check(YooIdentity.diagnosticMessage(data) == data);
        String source = "[Other:Test]";
        check(YooIdentity.diagnosticMessage(source) == source);
        HLog.e("[Hchat:Old] details");
        check("[Yoo:Old] details".equals(XposedBridge.last.getMessage()));
        RuntimeException cause = new RuntimeException("original cause");
        HLog.e("[Hchat:Old] details", cause);
        check(XposedBridge.last.getCause() == cause);
        check("[Yoo:Old] details".equals(XposedBridge.last.getMessage()));
        HLog.e("[Wx-enh:UI] details", null);
        check("[Yoo:UI] details".equals(XposedBridge.last.getMessage()));
        HLog.e(data, cause);
        check(XposedBridge.last.getMessage() == data && XposedBridge.last.getCause() == cause);
        HLog.e(null);
        check(XposedBridge.last.getMessage() == null);
        if (count != 14) throw new AssertionError("contract count changed: " + count);
        System.out.println("Yoo identity contracts PASS: " + count + " assertions; production identity/logger; host absent");
    }
}
'''

def main():
    with tempfile.TemporaryDirectory(prefix='yoo-identity-') as temp:
        root = Path(temp)
        bridge = root/'h/Hchat/compat/xposed/XposedBridge.java'
        suite = root/'fixtures/YooIdentitySuite.java'
        bridge.parent.mkdir(parents=True); suite.parent.mkdir(parents=True)
        bridge.write_text(BRIDGE); suite.write_text(SUITE)
        classes = root/'classes'; classes.mkdir()
        javac = shlex.split(os.environ.get('JAVAC', 'javac'))
        java = shlex.split(os.environ.get('JAVA', 'java'))
        subprocess.run(javac+['-encoding', 'UTF-8', '--release', '17', '-d', str(classes),
            str(ROOT/'app/src/main/java/dev/yoo/product/YooIdentity.java'),
            str(ROOT/'app/src/main/java/h/Hchat/utils/HLog.java'),str(bridge),str(suite)], check=True)
        subprocess.run(java+['-cp',str(classes),'fixtures.YooIdentitySuite'],check=True)

if __name__ == '__main__': main()
