#!/usr/bin/env python3
"""Fresh-compile production runtime identity, descriptor cache, scheduler and API guards.

Uses existing Kotlin compiler jars and the project's real DexKit descriptor wrapper.
No Gradle/APK/native build, downloads, credentials, user files or installed WeChat.
All generated classes and synthetic APK/patch fixtures stay in a disposable test directory.
GRADLE_USER_HOME (or --gradle-user-home) is honored explicitly; never assumes C:/.gradle.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / "scripts/tests/wxenh_cache_isolation"
KOTLIN = [
    "app/src/main/java/dev/yoo/dexkit/DexCacheIdentity.kt",
    "app/src/main/java/dev/yoo/dexkit/DexMethodCache.kt",
    "app/src/main/java/dev/yoo/hooks/core/DexInstallScheduler.kt",
    "app/src/main/java/dev/yoo/hooks/core/HookRegistry.kt",
    "app/src/main/java/dev/yoo/hooks/api/model/WeChatVersionInfo.kt",
]
JAVA = [
    "app/src/main/java/dev/yoo/hooks/api/runtime/WeChatVersionApi.java",
    "app/src/main/java/dev/yoo/hooks/api/core/WechatApiFeature.java",
]
EXPECTED_CASES = 19


def argument_file(path: Path, arguments: list[str]) -> None:
    path.write_text("\n".join('"' + arg.replace("\\", "/").replace('"', '\\"') + '"' for arg in arguments), encoding="utf-8")


def run(command: list[str]) -> str:
    completed = subprocess.run(command, encoding="utf-8", errors="replace", capture_output=True, timeout=180)
    if completed.stdout:
        print(completed.stdout, end="")
    if completed.stderr:
        print(completed.stderr, end="", file=sys.stderr)
    completed.check_returncode()
    return completed.stdout


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gradle-user-home", default=os.environ.get("GRADLE_USER_HOME"))
    parser.add_argument("--kotlin-compiler", help="Existing kotlin-compiler-embeddable jar; never downloaded")
    parser.add_argument("--java-home", default=os.environ.get("JAVA_HOME"))
    args = parser.parse_args()
    gradle_home = Path(args.gradle_user_home).expanduser() if args.gradle_user_home else ROOT.parent / ".dev-tools/gradle-user-home"
    if not gradle_home.is_dir():
        parser.error("Existing GRADLE_USER_HOME required (explicit value is never replaced): " + str(gradle_home))
    candidates = [Path(args.kotlin_compiler)] if args.kotlin_compiler else sorted(gradle_home.rglob("kotlin-compiler-embeddable-*.jar"))
    if not candidates or not candidates[-1].is_file():
        parser.error("No existing Kotlin compiler jar under selected GRADLE_USER_HOME")
    compiler = candidates[-1].resolve()
    version = re.fullmatch(r"kotlin-compiler-embeddable-(.+)\.jar", compiler.name).group(1)
    stdlib = compiler.parent / f"kotlin-stdlib-{version}.jar"
    if not stdlib.is_file():
        available = sorted(gradle_home.rglob(f"kotlin-stdlib-{version}.jar"))
        if not available:
            parser.error("Matching existing Kotlin stdlib required")
        stdlib = available[-1]
    annotation_candidates = sorted(compiler.parent.glob("annotations-*.jar"))
    if not annotation_candidates:
        annotation_candidates = sorted(gradle_home.rglob("annotations-13.0.jar"))
    if not annotation_candidates:
        parser.error("Existing JetBrains annotations jar required")
    annotations = annotation_candidates[-1]
    suffix = ".exe" if os.name == "nt" else ""
    java = str(Path(args.java_home) / "bin" / ("java" + suffix)) if args.java_home else shutil.which("java")
    javac = str(Path(args.java_home) / "bin" / ("javac" + suffix)) if args.java_home else shutil.which("javac")
    if not java or not javac or not Path(java).is_file() or not Path(javac).is_file():
        parser.error("Existing java and javac required; use --java-home or JAVA_HOME")
    sys.dont_write_bytecode = True
    sys.path.insert(0, str(FIXTURES))
    from support_sources import all_sources
    production = [ROOT / name for name in KOTLIN + JAVA]
    fixtures = [FIXTURES / "CacheIsolationSuite.java", FIXTURES / "support_sources.py", Path(__file__).resolve()]
    aar = ROOT / "app/libs/dexkit-2.2.0-76551eb-idle.aar"
    tracked = production + fixtures + [aar]
    digests = {path: hashlib.sha256(path.read_bytes()).hexdigest() for path in tracked}
    with tempfile.TemporaryDirectory(prefix=".synthetic-", dir=FIXTURES) as directory:
        temporary = Path(directory).resolve()
        classes = temporary / "classes"
        classes.mkdir()
        dexkit = temporary / "dexkit-classes.jar"
        with zipfile.ZipFile(aar) as archive:
            dexkit.write_bytes(archive.read("classes.jar"))
        generated = []
        for name, content in all_sources().items():
            target = temporary / "sources" / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")
            generated.append(target)
        classpath = os.pathsep.join(map(str, [classes, stdlib, annotations, dexkit]))
        kotlin_args = temporary / "kotlin.args"
        all_java = generated + [ROOT / name for name in JAVA] + [FIXTURES / "CacheIsolationSuite.java"]
        argument_file(kotlin_args, ["-no-stdlib", "-no-reflect", "-jvm-target", "17", "-classpath", classpath,
                                    "-d", str(classes)] + [str(ROOT / name) for name in KOTLIN] + list(map(str, all_java)))
        run([java, "-Xmx768m", "-cp", str(compiler.parent / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "@" + str(kotlin_args)])
        javac_args = temporary / "javac.args"
        argument_file(javac_args, ["--release", "17", "-encoding", "UTF-8", "-cp", classpath, "-d", str(classes)] + list(map(str, all_java)))
        run([javac, "-J-Dfile.encoding=UTF-8", "@" + str(javac_args)])
        runtime = temporary / "runtime"
        runtime.mkdir()
        output = run([java, "-Xmx512m", "-cp", classpath, "fixture.CacheIsolationSuite", str(runtime), str(classes)])
        lines = [line.removeprefix("WXENH_CACHE_RESULT=") for line in output.splitlines() if line.startswith("WXENH_CACHE_RESULT=")]
        if len(lines) != 1:
            raise AssertionError("Expected exactly one complete suite report")
        result = json.loads(lines[0])
        names = [line.removeprefix("PASS ") for line in output.splitlines() if line.startswith("PASS ")]
        if result.get("status") != "PASS" or result.get("cases") != EXPECTED_CASES or len(set(names)) != EXPECTED_CASES or result.get("assertions", 0) < 80:
            raise AssertionError("Incomplete suite inventory: " + repr(result))
    for path, digest in digests.items():
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise AssertionError("Source changed during regression: " + str(path))
    report = {
        "schema": "wxenh-cache-isolation/v1", "status": "PASS", **result,
        "test_cases": names, "kotlin_compiler": str(compiler), "gradle_user_home": str(gradle_home.resolve()),
        "production_sha256": {str(path.relative_to(ROOT)): digests[path] for path in production},
        "dexkit_aar_sha256": digests[aar],
        "boundaries": ["Real production identity/cache/scheduler/API guard and HookRegistry compiled unchanged",
                       "Real project DexKit descriptor parser; synthetic Android, Kava and individual API boundaries",
                       "No Gradle/APK/native build, downloads, credentials, installed WeChat or device/ART validation"],
    }
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
