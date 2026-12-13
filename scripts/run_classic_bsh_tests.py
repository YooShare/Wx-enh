#!/usr/bin/env python3
"""Compile the pinned classic sources and run isolated Java regressions (no Gradle/APK)."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--javac", default=shutil.which("javac"))
    parser.add_argument("--java", default=shutil.which("java"))
    parser.add_argument("--android-jar", type=Path)
    parser.add_argument("--dx-jar", type=Path)
    parser.add_argument("--parse-only", type=Path, help="Additionally parse this source without evaluating it")
    args = parser.parse_args()
    if not args.javac or not args.java:
        parser.error("A JDK with java and javac is required")
    repo = Path(__file__).resolve().parents[1]
    java = repo / "app/src/main/java"
    fixtures = repo / "scripts/tests/classic_bsh"
    output = repo / "build/classic-bsh-tests"
    output.mkdir(parents=True, exist_ok=True)
    core = sorted((java / "bsh").rglob("*.java"))
    host = [java / name for name in [
        "bshrs/PluginCompatibility.java", "bshrs/PluginDataPathCompat.java",
        "dev/yoo/hooks/items/script/engine/ScriptInterpreter.java",
        "dev/yoo/hooks/items/script/engine/ClassicScriptInterpreter.java",
        "dev/yoo/hooks/items/script/engine/ClassicScriptSnapshot.java",
        "dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java",
        "dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java",
    ]]
    stub_log = fixtures / "dev/yoo/utils/HLog.java"

    def compile_sources(sources, target, classpath=None):
        target.mkdir(parents=True, exist_ok=True)
        arguments = ["-encoding", "UTF-8", "-d", str(target)]
        if classpath:
            arguments += ["-classpath", classpath]
        arguments += [str(p) for p in sources]
        argfile = output / (target.name + "-javac.args")
        argfile.write_text("\n".join('"' + value.replace("\\", "/") + '"' for value in arguments), encoding="utf-8")
        subprocess.run([args.javac, "@" + str(argfile)], check=True, cwd=repo)

    dev_tools = repo.parent / ".dev-tools"
    android_jar = args.android_jar or next(iter(sorted((dev_tools / "android-sdk/platforms").glob("*/android.jar"))), None)
    dx_jar = args.dx_jar or next(iter((dev_tools / "gradle-user-home/caches/modules-2/files-2.1").glob(
        "com.jakewharton.android.repackaged/dalvik-dx/*/*/*.jar")), None)
    if android_jar and dx_jar:
        compile_sources(core + host + [stub_log], output / "production", os.pathsep.join(map(str, [android_jar, dx_jar])))
        print("PASS production classic sources compile with Android + existing dalvik-dx", flush=True)
    else:
        print("SKIP Android loader compile: provide --android-jar and --dx-jar", flush=True)

    # Only the Android bytecode-to-DEX class loader is replaced for JVM execution.
    # Parser, AST, class generator, Java invocation, adapters and snapshots are production sources.
    jvm_core = [p for p in core if p.name not in {"BshConvertHelper.java", "BshLoaderHelper.java"}]
    compile_sources(jvm_core + host + sorted(fixtures.rglob("*.java")), output / "jvm")
    # Android has no JDK module system. Classic reflection eagerly indexes platform members;
    # these opens apply only to this desktop fixture, never to APK/runtime configuration.
    command = [args.java]
    for package in ("java.lang", "java.lang.reflect", "java.lang.ref", "java.lang.invoke",
                    "java.util", "java.io", "java.security", "java.net", "java.nio",
                    "java.nio.file", "java.nio.charset", "java.util.concurrent",
                    "java.util.concurrent.atomic", "java.util.concurrent.locks",
                    "java.util.regex", "java.util.stream", "jdk.internal.loader"):
        command += ["--add-opens", "java.base/" + package + "=ALL-UNNAMED"]
    command += ["-cp", str(output / "jvm"), "ClassicFixture"]
    if args.parse_only:
        command += [str(args.parse_only.resolve())]
    subprocess.run(command, check=True, cwd=output, timeout=45)


if __name__ == "__main__":
    main()
