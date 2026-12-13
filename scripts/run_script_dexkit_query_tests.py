#!/usr/bin/env python3
"""Compile the production script DexKit bridge/cache and run synthetic host regression.

Uses existing local JDK/Kotlin jars only. DexKit query responses contain synthetic
reflection metadata; a second compilation removes all synthetic DexKit classes
and checks the production sources against the bundled real DexKit AAR ABI.
No Gradle/APK/native build, user script, WeChat, database, account, or network.
Every generated file/log/report stays in build/script-dexkit-query-tests/run-*.
"""
from pathlib import Path
import argparse
import hashlib
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT.parent / ".dev-tools"
FIXTURES = ROOT / "scripts/tests/script_dexkit_query"
PRODUCTION = [ROOT / ("app/src/main/java/dev/yoo/hooks/items/script/" + name) for name in (
    "ScriptDexKitBridge.kt", "ScriptDexKitQueryCache.kt")]
WIRING = ROOT / "app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginBridge.kt"
EXPECTED_CASES = 37


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def run(command, log):
    # File-backed stdio avoids the Windows sandbox's named-pipe boundary.
    with log.open("w", encoding="utf-8", newline="\n") as output:
        completed = subprocess.run(list(map(str, command)), stdout=output, stderr=subprocess.STDOUT, timeout=180)
    text = log.read_text(encoding="utf-8", errors="replace")
    if completed.returncode:
        print(text, file=sys.stderr)
        raise subprocess.CalledProcessError(completed.returncode, command)
    return text


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path, default=Path(os.environ.get("WXENH_JAVA_HOME", TOOLS / "jdk-21.0.10")))
    parser.add_argument("--gradle-user-home", type=Path, default=Path(os.environ.get("GRADLE_USER_HOME", TOOLS / "gradle-user-home")))
    args = parser.parse_args()
    suffix = ".exe" if os.name == "nt" else ""
    java = args.java_home / "bin" / ("java" + suffix)
    javac = args.java_home / "bin" / ("javac" + suffix)
    javap = args.java_home / "bin" / ("javap" + suffix)
    if not all(path.is_file() for path in (java, javac, javap)):
        system = [shutil.which(name) for name in ("java", "javac", "javap")]
        if not all(system):
            parser.error("Existing local JDK required; no download attempted")
        java, javac, javap = map(Path, system)
    compilers = sorted(args.gradle_user_home.glob("wrapper/dists/**/lib/kotlin-compiler-embeddable-*.jar"))
    if not compilers:
        parser.error("Existing local bundled Kotlin compiler required; no download attempted")
    compiler = compilers[-1]
    version = re.fullmatch(r"kotlin-compiler-embeddable-(.+)\.jar", compiler.name).group(1)
    stdlib = compiler.parent / f"kotlin-stdlib-{version}.jar"
    annotations = sorted(compiler.parent.glob("annotations-*.jar"))
    if not stdlib.is_file() or not annotations:
        parser.error("Bundled Kotlin stdlib and annotations are required")
    aar = ROOT / "app/libs/dexkit-2.2.0-76551eb-idle.aar"
    suite = FIXTURES / "ScriptDexKitQuerySuite.kt"
    support_file = FIXTURES / "support_sources.py"
    tracked = PRODUCTION + [WIRING, suite, support_file, Path(__file__).resolve(), aar]
    digests = {path: sha256(path) for path in tracked}
    wiring = WIRING.read_text(encoding="utf-8")
    if not re.search(r"ScriptDexKitBridge\(\s*context\.dexKitBridge\(\),\s*context\.dexBridgeHolder\(\),\s*context\.hostClassLoader\(\),\s*context\.hostContext\(\)\s*\)", wiring):
        raise AssertionError("Production ScriptPluginBridge.from must pass the live host Context")
    spec = importlib.util.spec_from_file_location("script_dexkit_query_support", support_file)
    support = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(support)
    parent = ROOT / "build/script-dexkit-query-tests"
    parent.mkdir(parents=True, exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix="run-", dir=parent)).resolve()
    sources = []
    for name, text in support.all_sources().items():
        source = work / "sources" / name
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_text(text, encoding="utf-8", newline="\n")
        sources.append(source)
    classes = work / "classes"
    classes.mkdir()
    runtime = [stdlib, annotations[-1]]
    cp = os.pathsep.join(map(str, [classes] + runtime))
    run([javac, "--release", "17", "-encoding", "UTF-8", "-cp", cp, "-d", classes] + sources, work / "javac-fixtures.log")
    command = [java, "-Xmx512m", "-cp", str(compiler.parent / "*"),
               "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect", "-jvm-target", "17"]
    run(command + ["-classpath", cp, "-d", classes] + PRODUCTION + [suite], work / "kotlin-production-suite.log")
    output = run([java, "-Xmx256m", "-cp", cp, "dev.yoo.hooks.items.script.ScriptDexKitQuerySuiteKt", classes], work / "suite.log")
    cases = [line.removeprefix("PASS ") for line in output.splitlines() if line.startswith("PASS ")]
    reports = [json.loads(line.split("=", 1)[1]) for line in output.splitlines() if line.startswith("SCRIPT_DEXKIT_QUERY_RESULT=")]
    if len(reports) != 1 or reports[0].get("status") != "PASS" or reports[0].get("cases") != EXPECTED_CASES:
        raise AssertionError("Incomplete suite report: " + repr(reports))
    if len(cases) != EXPECTED_CASES or len(set(cases)) != EXPECTED_CASES or reports[0].get("assertions", 0) < 200:
        raise AssertionError("Incomplete unique case/assertion inventory: " + repr(reports))
    dexkit = work / "real-dexkit.jar"
    with zipfile.ZipFile(aar) as archive:
        dexkit.write_bytes(archive.read("classes.jar"))
    abi = work / "real-abi-classes"
    abi.mkdir()
    realcp = os.pathsep.join(map(str, [abi, dexkit] + runtime))
    real_sources = [path for path in sources if "org/luckypray/dexkit/" not in path.as_posix() and "/fixture/" not in path.as_posix()]
    run([javac, "--release", "17", "-encoding", "UTF-8", "-cp", realcp, "-d", abi] + real_sources, work / "javac-real-abi-boundaries.log")
    run(command + ["-classpath", realcp, "-d", abi] + PRODUCTION, work / "kotlin-real-dexkit-abi.log")
    metadata = run([javap, "-classpath", dexkit, "org.luckypray.dexkit.result.MethodData"], work / "real-methoddata-abi.log")
    for signature in ("boolean isConstructor();", "boolean isMethod();", "getConstructorInstance(java.lang.ClassLoader)", "getMethodInstance(java.lang.ClassLoader)"):
        if signature not in metadata:
            raise AssertionError("Bundled DexKit metadata ABI missing: " + signature)
    for path, digest in digests.items():
        if sha256(path) != digest:
            raise AssertionError("Source changed during regression: " + str(path))
    report = {
        "schema": "script-dexkit-query/offline-regression/v1", **reports[0], "test_cases": cases,
        "real_dexkit_abi_compile": "PASS", "legacy_constructor_abi": "PASS", "production_context_wiring": "PASS",
        "source_frozen": True,
        "source_sha256": {str(path.relative_to(ROOT)): value for path, value in digests.items() if path != aar},
        "dexkit_aar_sha256": digests[aar],
        "boundaries": ["Real production ScriptDexKitBridge.kt and ScriptDexKitQueryCache.kt freshly compiled, never source-extracted",
                       "Synthetic Android, scheduler lane, runtime identity and DexKit responses; real Java reflection methods/constructors",
                       "Independent production compile against bundled DexKit AAR with every synthetic DexKit class excluded",
                       "Instance LRU caches whole query results including misses; no result limit or global resolved members",
                       "No Gradle/APK/native build, user plugin/Bot/scan execution, WeChat, DB, network or device/ART validation"],
    }
    report_path = work / "report.json"
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"Script DexKit query PASS: cases={len(cases)}; assertions={reports[0]['assertions']}; real DexKit ABI=PASS; source frozen=PASS")
    print("Report: " + str(report_path))


if __name__ == "__main__":
    main()
