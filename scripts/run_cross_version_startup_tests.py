#!/usr/bin/env python3
"""Run real bootstrap/settings code with JVM fixtures; never invoke Gradle or create APKs.

Requires JDK 21, a local Kotlin compiler distribution (or Gradle's embedded compiler
libraries), and android.jar for installer signature linkage. All compiler outputs
stay in a new temporary directory. No Android/DexKit native/Xposed/device code runs.
"""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import runpy
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / "scripts/tests/cross_version_startup"
TOOLS = ROOT.parent / ".dev-tools"
PRODUCTION = ROOT / "app/src/main/java/dev/yoo"


def run(command: list[str]) -> None:
    # Inherit stdio: usable in the Windows sandbox without child-process pipes.
    subprocess.run(command, cwd=ROOT, check=True, timeout=60)


def materialize(directory: Path, sources: dict[str, str]) -> list[Path]:
    paths: list[Path] = []
    for relative, content in sources.items():
        target = directory / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        paths.append(target)
    return paths


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path)
    parser.add_argument("--kotlin-lib-dir", type=Path)
    parser.add_argument("--android-jar", type=Path)
    args = parser.parse_args()
    suffix = ".exe" if os.name == "nt" else ""
    java_home = args.java_home or (Path(os.environ["JAVA_HOME"]) if os.environ.get("JAVA_HOME") else TOOLS / "jdk-21.0.10")
    java = java_home / "bin" / ("java" + suffix)
    javac = java_home / "bin" / ("javac" + suffix)
    if not java.is_file() or not javac.is_file():
        java_command, javac_command = shutil.which("java"), shutil.which("javac")
        if not java_command or not javac_command:
            raise SystemExit("JDK missing: supply --java-home; no dependencies will be downloaded")
        java, javac = Path(java_command), Path(javac_command)
    kotlin_lib = args.kotlin_lib_dir
    if kotlin_lib is None:
        compiler = sorted((TOOLS / "gradle-user-home/wrapper/dists").glob("*/**/lib/kotlin-compiler-embeddable-*.jar"))
        if compiler:
            kotlin_lib = compiler[-1].parent
    if kotlin_lib is None or not list(kotlin_lib.glob("kotlin-compiler*.jar")):
        raise SystemExit("Local Kotlin compiler missing: supply --kotlin-lib-dir; no Gradle task will run")
    standard = sorted(kotlin_lib.glob("kotlin-stdlib-*.jar"))
    if not standard:
        raise SystemExit("Kotlin standard library missing in compiler directory")
    android_jar = args.android_jar
    if android_jar is None:
        jars = sorted((TOOLS / "android-sdk/platforms").glob("*/android.jar"))
        android_jar = jars[-1] if jars else None
    if android_jar is None or not android_jar.is_file():
        raise SystemExit("android.jar missing: supply --android-jar; it is used only for installer API signatures")

    output = Path(tempfile.mkdtemp(prefix="yoo-cross-version-startup-"))
    print("Scope: real policy/API102/runtime/manager/resolver/installer code + explicit JVM fixtures.", flush=True)
    print("No APK inspection, native DexKit, KavaRef/ART, Xposed interception or device/UI verification.", flush=True)
    print(f"JVM artifacts: {output}", flush=True)

    def java_suite(name: str, sources: list[Path], main_classes: list[str], extra_cp: str = "") -> None:
        destination = output / name / "classes"
        destination.mkdir(parents=True)
        command = [str(javac), "-encoding", "UTF-8", "-d", str(destination)]
        if extra_cp:
            command += ["-cp", extra_cp]
        print(f"Compile {name}", flush=True)
        run(command + [str(source) for source in sources])
        classpath = str(destination) + (os.pathsep + extra_cp if extra_cp else "")
        for main_class in main_classes:
            run([str(java), "-cp", classpath, main_class])

    policy = [PRODUCTION / "YooHostScope.java", PRODUCTION / "compat/WeChatHostProfile.java", PRODUCTION / "compat/HostLoadPolicy.java"]
    java_suite("policy", policy + [FIXTURES / "HostLoadPolicyTest.java"], ["dev.yoo.tests.HostLoadPolicyTest"])

    fixture_data = runpy.run_path(str(FIXTURES / "fixtures.py"))
    locator_sources = materialize(output / "locator/src", fixture_data["JAVA"])
    java_suite("locator", locator_sources + [PRODUCTION / "dexkit/SettingsDexFinder.java", FIXTURES / "SettingsLocatorTest.java"], ["dev.yoo.tests.SettingsLocatorTest"])

    runtime_data = runpy.run_path(str(FIXTURES / "runtime_fixtures.py"))
    runtime_sources = materialize(output / "runtime/src", runtime_data["JAVA"])
    java_suite("runtime", runtime_sources + policy + [PRODUCTION / "runtime/YooModule.java", PRODUCTION / "runtime/HostRuntime.java", FIXTURES / "RuntimeStartupTest.java"], ["dev.yoo.tests.RuntimeStartupTest"])

    topbar_sources = sorted((ROOT / "scripts/tests/settings_topbar").glob("*.java"))
    java_suite("topbar", topbar_sources + [PRODUCTION / "hooks/api/ui/SettingsTopBarEntry.java", FIXTURES / "SettingsTopBarResultTest.java"], ["dev.yoo.hooks.api.ui.SettingsTopBarRegression", "dev.yoo.hooks.api.ui.SettingsTopBarResultTest"])

    injector_data = runpy.run_path(str(FIXTURES / "injector_fixtures.py"))
    injector_sources = materialize(output / "injector/src", injector_data["JAVA"])
    java_suite("injector", injector_sources + [PRODUCTION / "hooks/api/ui/SettingsTopBarEntry.java", PRODUCTION / "hooks/api/ui/SettingsInjector.java", FIXTURES / "SettingsInjectorFailureTest.java"], ["dev.yoo.hooks.api.ui.SettingsInjectorFailureTest"], str(android_jar))

    kotlin_sources = materialize(output / "kotlin/src", fixture_data["KOTLIN"])
    kotlin_sources += [PRODUCTION / "hooks/core/Feature.kt", PRODUCTION / "hooks/core/FeatureManager.kt", PRODUCTION / "hooks/items/settings/SettingsFeature.kt", FIXTURES / "FeatureIsolationTest.kt"]
    kotlin_output = output / "kotlin/classes"
    kotlin_output.mkdir(parents=True)
    print("Compile Kotlin manager/settings coordinator", flush=True)
    run([str(java), "-cp", str(kotlin_lib / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect", "-nowarn", "-jvm-target", "17", "-classpath", str(standard[-1]), "-d", str(kotlin_output)] + [str(source) for source in kotlin_sources])
    run([str(java), "-cp", str(kotlin_output) + os.pathsep + str(standard[-1]), "dev.yoo.tests.FeatureIsolationTestKt"])
    print("Cross-version synthetic startup/settings suites: PASS", flush=True)


if __name__ == "__main__":
    main()
