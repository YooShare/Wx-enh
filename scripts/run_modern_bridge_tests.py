#!/usr/bin/env python3
"""Compile/run the isolated bridge contract with the real API102 jar, without Gradle.

Usage: python3 scripts/run_modern_bridge_tests.py --api-jar /path/to/api/classes.jar
JAVA/JAVAC may contain an executable plus arguments (for managed ARM64 wrappers).
Only temporary test stubs replace Android/KavaRef infrastructure, never libxposed.
"""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import shlex
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
STUBS = {
    "android/os/Bundle.java": """
package android.os;
import java.io.Serializable;
import java.util.HashMap;
public class Bundle {
  private final HashMap<String, Serializable> values = new HashMap<>();
  public void putSerializable(String key, Serializable value) { values.put(key, value); }
  public Serializable getSerializable(String key) { return values.get(key); }
}
""",
    "android/util/Log.java": """
package android.util;
public class Log {
  public static final int INFO = 4, ERROR = 6;
  public static int i(String tag, String text) { return 0; }
  public static int e(String tag, String text, Throwable error) { return 0; }
}
""",
    "android/content/pm/ApplicationInfo.java": """
package android.content.pm;
public class ApplicationInfo { public String packageName, processName, sourceDir; }
""",
    "android/content/SharedPreferences.java": """
package android.content;
public interface SharedPreferences {}
""",
    "android/os/ParcelFileDescriptor.java": """
package android.os;
public class ParcelFileDescriptor {}
""",
    "dev/yoo/utils/HLog.java": """
package dev.yoo.utils;
public class HLog {
  public static void e(String text, Throwable error) {
    dev.yoo.compat.xposed.XposedBridge.log(new RuntimeException(text, error));
  }
}
""",
    "dev/yoo/utils/KavaReflector.java": """
package dev.yoo.utils;
import java.lang.reflect.*;
import java.util.*;
public class KavaReflector {
  public static Class<?> loadClass(String name, ClassLoader loader) {
    try { return Class.forName(name, false, loader); } catch (ClassNotFoundException e) { return null; }
  }
  public static List<Method> declaredMethods(Class<?> type) {
    Method[] values = type.getDeclaredMethods();
    for (Method value : values) value.trySetAccessible();
    return Arrays.asList(values);
  }
  public static List<Constructor<?>> declaredConstructors(Class<?> type) {
    Constructor<?>[] values = type.getDeclaredConstructors();
    for (Constructor<?> value : values) value.trySetAccessible();
    return Arrays.asList(values);
  }
  public static Method findDeclaredMethod(Class<?> type, String name, Class<?>... parameters) {
    try { Method value = type.getDeclaredMethod(name, parameters); value.trySetAccessible(); return value; }
    catch (NoSuchMethodException e) { return null; }
  }
  public static Constructor<?> findConstructor(Class<?> type, Class<?>... parameters) {
    try { Constructor<?> value = type.getDeclaredConstructor(parameters); value.trySetAccessible(); return value; }
    catch (NoSuchMethodException e) { return null; }
  }
  public static Method findMethodRecursive(Class<?> type, String name, Class<?>... parameters) {
    for (Class<?> value = type; value != null; value = value.getSuperclass()) {
      Method method = findDeclaredMethod(value, name, parameters);
      if (method != null) return method;
    }
    return null;
  }
  public static Field findFieldRecursive(Class<?> type, String name) {
    for (Class<?> value = type; value != null; value = value.getSuperclass()) {
      try { Field field = value.getDeclaredField(name); field.setAccessible(true); return field; }
      catch (NoSuchFieldException ignored) {}
    }
    return null;
  }
}
""",
}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api-jar", required=True, type=Path)
    args = parser.parse_args()
    api_jar = args.api_jar.resolve(strict=True)
    with zipfile.ZipFile(api_jar) as archive:
        if "io/github/libxposed/api/XposedInterface$Chain.class" not in archive.namelist():
            raise SystemExit("Expected API102 classes.jar with interceptor-chain API")
    with tempfile.TemporaryDirectory(prefix="yoo-modern-bridge-") as temporary:
        temp = Path(temporary)
        sources = []
        for name, text in STUBS.items():
            path = temp / "stubs" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text.strip() + "\n", encoding="utf-8")
            sources.append(str(path))
        compat = ROOT / "app/src/main/java/dev/yoo/compat/xposed"
        sources.extend(str(path) for path in sorted(compat.rglob("*.java")))
        sources.append(str(ROOT / "app/src/main/java/bshrs/PluginCompatibility.java"))
        sources.append(str(ROOT / "scripts/tests/ModernBridgeContractTest.java"))
        classes = temp / "classes"
        classes.mkdir()
        javac = shlex.split(os.environ.get("JAVAC", "javac"))
        java = shlex.split(os.environ.get("JAVA", "java"))
        subprocess.run(javac + ["-encoding", "UTF-8", "-cp", str(api_jar),
                               "-d", str(classes)] + sources, check=True)
        subprocess.run(java + ["-cp", os.pathsep.join([str(classes), str(api_jar)]),
                              "dev.yoo.compat.xposed.ModernBridgeContractTest"], check=True)


if __name__ == "__main__":
    main()
