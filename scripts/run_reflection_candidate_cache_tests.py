#!/usr/bin/env python3
"""Offline Java-only reflection-candidate cache regression and 82-item JNI A/B.

Fresh-compiles the production Java bridge and RustScriptInterpreter twice, with
an explicitly frozen baseline Bridge and the current Bridge, then uses the same
caller-built HOST/Linux native library. Never builds native code/APK/Gradle,
loads an installed/user plugin, reads its presets/config, or accesses network.
Only generated Chinese/emoji name/description JSON and synthetic controls run.
The timings include JSON parsing + eager construction/binding + real JNI/proxies,
not Android rendering or preset-file I/O. Cold means new engine, not cold JVM.
All timing samples are reported; no absolute performance threshold is asserted.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import shlex
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
BRIDGE = ROOT / "app/src/main/java/bshrs/Bridge.java"
FIXTURES = ROOT / "scripts/tests/reflection_candidate_cache"
PRODUCTION = [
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
UNCHANGED_HELPERS = (
    "static Object[] normalizeVarargs(",
    "static boolean matchesArity(",
    "static int scoreVarargs(",
    "static int scoreOne(",
    "static int score(",
)
SEMANTIC_TESTS = 7
CACHE_TESTS = 6
RESULT_PREFIX = "REFLECTION_CACHE_RESULT="


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def existing_file(value: str) -> Path:
    result = Path(value).expanduser().resolve(strict=True)
    if not result.is_file():
        raise ValueError("Expected an existing file: " + str(result))
    return result


def json_jar(value: str | None) -> Path:
    candidates = [Path(value).expanduser()] if value else []
    if os.environ.get("JSON_JAR"):
        candidates.append(Path(os.environ["JSON_JAR"]).expanduser())
    candidates.extend([ROOT.parent / "toolchain/json-20240303.jar", Path("/toolchain/json-20240303.jar")])
    for candidate in candidates:
        if candidate.is_file():
            return candidate.resolve(strict=True)
    raise ValueError("An existing local org.json jar is required; pass --json-jar (never downloaded)")


def method_source(source: str, signature: str) -> str:
    """Extract known helpers lexically, ignoring braces inside comments/literals."""
    if source.count(signature) != 1:
        raise ValueError("Expected one unchanged helper: " + signature)
    start = source.index(signature)
    first = source.index("{", start)
    i, depth, state = first, 0, "code"
    while i < len(source):
        c = source[i]
        following = source[i:i + 2]
        if state == "code":
            if following == "//":
                state = "line"
                i += 2
                continue
            if following == "/*":
                state = "block"
                i += 2
                continue
            if c in ('"', "'"):
                state = c
            elif c == "{":
                depth += 1
            elif c == "}":
                depth -= 1
                if depth == 0:
                    return source[start:i + 1]
        elif state == "line":
            if c == "\n":
                state = "code"
        elif state == "block":
            if following == "*/":
                state = "code"
                i += 2
                continue
        elif c == "\\":
            i += 2
            continue
        elif c == state:
            state = "code"
        i += 1
    raise ValueError("Unclosed Java helper: " + signature)


def run(command: list[str], environment: dict[str, str], timeout: int) -> str:
    completed = subprocess.run(command, text=True, encoding="utf-8", errors="replace",
                               capture_output=True, env=environment, timeout=timeout)
    if completed.returncode:
        sys.stderr.write(completed.stdout)
        sys.stderr.write(completed.stderr)
        raise subprocess.CalledProcessError(completed.returncode, command)
    if completed.stderr:
        sys.stderr.write(completed.stderr)
    return completed.stdout


def parse_result(output: str, variant: str, cold: int, warm: int) -> dict:
    reports = [line[len(RESULT_PREFIX):] for line in output.splitlines() if line.startswith(RESULT_PREFIX)]
    if len(reports) != 1:
        raise ValueError("Exactly one fixture result required for " + variant + ":\n" + output)
    result = json.loads(reports[0])
    if result["variant"] != variant or len(result["semantic_tests"]) != SEMANTIC_TESTS:
        raise ValueError("Variant or strict semantic test inventory mismatch")
    if len(set(result["semantic_tests"])) != SEMANTIC_TESTS:
        raise ValueError("Repeated semantic tests cannot stand in for missing cases")
    expected_cache = CACHE_TESTS if variant == "current" else 0
    if len(result["cache_tests"]) != expected_cache or result["cache_tests_applicable"] != (variant == "current"):
        raise ValueError("Strict current-cache test inventory mismatch")
    benchmark = result["benchmark"]
    if (result["assertions"] <= 0 or benchmark["item_count"] != 82
            or benchmark["cold_engine_first_list"]["sample_count"] != cold
            or benchmark["warm_engine_list"]["sample_count"] != warm
            or not benchmark["changed_payload_and_reopen_checked"]):
        raise ValueError("Strict 82-item benchmark or assertion inventory mismatch")
    for phase, count in (("cold_engine_first_list", cold), ("warm_engine_list", warm)):
        samples = benchmark[phase]["samples_ns"]
        if len(samples) != count or any(not isinstance(sample, int) or sample <= 0 for sample in samples):
            raise ValueError("Incomplete/non-positive timing samples for " + phase)
    return result


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline-bridge", required=True, help="Frozen Code42 Bridge.java source, copied only inside temp dir")
    parser.add_argument("--native-library", default=str(ROOT.parent / "toolchain/rust-bsh-cache/host/debug/libbsh_rs.so"),
                        help="Existing caller-built HOST/Linux libbsh_rs.so, never Android")
    parser.add_argument("--json-jar", help="Existing local org.json jar, never downloaded")
    parser.add_argument("--cold-samples", type=int, default=5)
    parser.add_argument("--warmups", type=int, default=5)
    parser.add_argument("--iterations", type=int, default=20)
    args = parser.parse_args()
    if not 1 <= args.cold_samples <= 30 or not 1 <= args.warmups <= 30 or not 1 <= args.iterations <= 100:
        parser.error("bounded workload required: cold/warmups 1..30, iterations 1..100")
    baseline = existing_file(args.baseline_bridge)
    native = existing_file(args.native_library)
    jar = json_jar(args.json_jar)
    current_text = BRIDGE.read_text(encoding="utf-8")
    baseline_text = baseline.read_text(encoding="utf-8")
    if sha256(baseline) == sha256(BRIDGE):
        raise ValueError("Baseline equals current Bridge; refusing a misleading A/B comparison")
    unchanged = {}
    for signature in UNCHANGED_HELPERS:
        original = method_source(baseline_text, signature)
        if original != method_source(current_text, signature):
            raise ValueError("Out-of-scope scoring/normalization helper changed: " + signature)
        unchanged[signature] = hashlib.sha256(original.encode("utf-8")).hexdigest()
    fixture_sources = sorted(FIXTURES.glob("**/*.java"))
    if len(fixture_sources) != 5:
        raise ValueError("Expected exactly five checked-in Java fixture sources")
    sources = [ROOT / name for name in PRODUCTION]
    sources += sorted((ROOT / "app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess").glob("*.java"))
    sources.append(ROOT / "scripts/tests/plugin_compat_runtime/bshrs/AndroidClassDefiner.java")
    tracked = sources + fixture_sources + [BRIDGE, baseline, native, jar, Path(__file__).resolve()]
    digests = {path: sha256(path) for path in tracked}
    environment = os.environ.copy()
    environment.pop("BSH_RS_JVM", None)
    java = shlex.split(os.environ.get("JAVA", "java"))
    javac = shlex.split(os.environ.get("JAVAC", "javac"))
    results = {}
    try:
        with tempfile.TemporaryDirectory(prefix="reflection-candidate-ab-") as temporary:
            temp = Path(temporary).resolve()
            # Independent classpaths/JVM processes: no ability to toggle a cache in
            # production, and no in-place edits or .class files in the repository.
            for variant, text in (("baseline", baseline_text), ("current", current_text)):
                work = temp / variant
                classes = work / "classes"
                classes.mkdir(parents=True)
                bridge_source = work / "source/bshrs/Bridge.java"
                bridge_source.parent.mkdir(parents=True)
                bridge_source.write_text(text, encoding="utf-8")
                classpath = os.pathsep.join([str(classes), str(jar)])
                run(javac + ["--release", "17", "-encoding", "UTF-8", "-classpath", classpath,
                             "-d", str(classes)] + list(map(str, sources + fixture_sources + [bridge_source])),
                    environment, 120)
                output = run(java + ["-Xcheck:jni", "-Xmx512m", "-Dfile.encoding=UTF-8", "-classpath", classpath,
                                     "bshrs.ReflectionCandidateCacheSuite", str(native), variant,
                                     str(args.cold_samples), str(args.warmups), str(args.iterations)],
                             environment, 240)
                results[variant] = parse_result(output, variant, args.cold_samples, args.iterations)
    finally:
        for path, digest in digests.items():
            if not path.is_file() or sha256(path) != digest:
                raise ValueError("Tracked source/dependency changed during regression: " + str(path))
    if results["baseline"]["benchmark"]["payload_sha256"] != results["current"]["benchmark"]["payload_sha256"]:
        raise ValueError("A/B variants did not use identical full 82-item payload")
    relative_sources = {str(path.relative_to(ROOT)): digest for path, digest in digests.items() if path.is_relative_to(ROOT)}
    comparisons = {}
    for phase in ("cold_engine_first_list", "warm_engine_list"):
        before, after = [results[variant]["benchmark"][phase] for variant in ("baseline", "current")]
        comparisons[phase] = {"baseline_median_ms": before["median_ms"], "current_median_ms": after["median_ms"],
                              "baseline_p95_ms": before["p95_ms"], "current_p95_ms": after["p95_ms"],
                              "median_ratio_current_over_baseline": after["median_ms"] / before["median_ms"]}
    report = {"schema": "reflection-candidate-cache-ab/v1", "status": "PASS", "variants": results,
              "comparison": comparisons, "unchanged_helper_sha256": unchanged,
              "source_sha256": relative_sources, "baseline_bridge_sha256": digests[baseline],
              "native_library_sha256": digests[native], "json_jar_sha256": digests[jar],
              "performance_threshold_asserted": False,
              "boundaries": ["Synthetic 82-item Chinese/emoji JSON only; no actual presets/config/chat/media",
                             "Same existing HOST native library; no native/Gradle/APK build, downloads, or network",
                             "No user plugin execution or Android UI rendering; cold refers to engine, not JVM",
                             "Cache-only invariants apply to current; both variants run all seven semantic cases",
                             "No production logs, counters, test switches, or public stats were added"]}
    print(json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
