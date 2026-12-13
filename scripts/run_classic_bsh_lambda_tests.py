#!/usr/bin/env python3
"""Freeze production classic sources and check real-thread lambda state on JDK 21."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    repo = Path(__file__).resolve().parents[1]
    executable = ".exe" if os.name == "nt" else ""
    jdk = repo.parent / ".dev-tools/jdk-21.0.10/bin"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--javac", type=Path, default=jdk / ("javac" + executable))
    parser.add_argument("--java", type=Path, default=jdk / ("java" + executable))
    parser.add_argument("--threads", type=int, default=12)
    parser.add_argument("--iterations", type=int, default=96)
    parser.add_argument("--baseline-lambda", type=Path,
                        help="Compile this saved pre-fix BshLambda instead of the working copy")
    parser.add_argument("--expect-regression", action="store_true",
                        help="Require the baseline to report a real lambda concurrency regression")
    parser.add_argument("--skip-core-regression", action="store_true",
                        help="Skip the existing ClassicFixture (normally run after concurrency passes)")
    parser.add_argument("--report-dir", type=Path,
                        default=repo.parent / ".dev-tools/research/wx402-lambda/runs")
    args = parser.parse_args()
    if not args.javac.is_file() or not args.java.is_file():
        parser.error("The JDK 21 java and javac executables are required")
    if args.threads < 2 or args.iterations < 1:
        parser.error("Use at least two real threads and one iteration")
    if args.expect_regression and not args.baseline_lambda:
        parser.error("--expect-regression requires an explicit saved --baseline-lambda")
    args.report_dir.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="baseline-" if args.baseline_lambda else "fixed-",
                                dir=args.report_dir))
    source_root = repo / "app/src/main/java"
    production = sorted((source_root / "bsh").rglob("*.java"))
    production += [source_root / name for name in (
        "bshrs/PluginCompatibility.java", "bshrs/PluginDataPathCompat.java",
        "dev/yoo/hooks/items/script/engine/ScriptInterpreter.java",
        "dev/yoo/hooks/items/script/engine/ClassicScriptInterpreter.java",
        "dev/yoo/hooks/items/script/engine/ClassicScriptSnapshot.java",
        "dev/yoo/hooks/items/script/engine/RustScriptSnapshot.java",
        "dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java")]
    fixtures = sorted((repo / "scripts/tests/classic_bsh").rglob("*.java"))
    fixtures += sorted((repo / "scripts/tests/classic_bsh_lambda").rglob("*.java"))
    inputs = production + fixtures + [Path(__file__).resolve()]
    names = {path: path.relative_to(repo).as_posix() for path in inputs}
    before = {names[path]: digest(path) for path in inputs}
    for path in inputs:
        target = run / "source" / names[path]
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
    frozen = {name: digest(run / "source" / name) for name in before}
    after_freeze = {names[path]: digest(path) for path in inputs}
    if before != frozen or before != after_freeze:
        raise RuntimeError("Inputs changed while freezing; rerun after writers finish")
    baseline_hash = None
    if args.baseline_lambda:
        baseline = args.baseline_lambda.resolve()
        baseline_hash = digest(baseline)
        shutil.copyfile(baseline, run / "source/app/src/main/java/bsh/BshLambda.java")
        if digest(baseline) != baseline_hash:
            raise RuntimeError("Saved baseline changed while freezing")
        frozen["app/src/main/java/bsh/BshLambda.java"] = baseline_hash
    aggregate = hashlib.sha256("\n".join(name + " " + frozen[name]
                                         for name in sorted(frozen)).encode()).hexdigest()
    excluded = {"app/src/main/java/bsh/loader/BshConvertHelper.java",
                "app/src/main/java/bsh/loader/BshLoaderHelper.java"}
    compiled = {name: value for name, value in frozen.items()
                if name.endswith(".java") and name not in excluded}
    compiled_hash = hashlib.sha256("\n".join(name + " " + compiled[name]
                                             for name in sorted(compiled)).encode()).hexdigest()
    manifest = {"source_sha256": aggregate, "compiled_source_sha256": compiled_hash,
                "inputs": frozen, "working_inputs_before": before,
                "excluded_android_sources": sorted(excluded),
                "loader_substitute": "scripts/tests/classic_bsh/bsh/loader/BshLoaderHelper.java",
                "baseline_lambda_sha256": baseline_hash,
                "threads": args.threads, "iterations": args.iterations}
    manifest_path = run / "source-manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (args.report_dir / "latest-run.txt").write_text(str(run) + "\n", encoding="utf-8")
    classes = run / "classes"
    classes.mkdir()
    values = ["-encoding", "UTF-8", "-d", str(classes)]
    values += [str(run / "source" / name) for name in compiled]
    argfile = run / "javac.args"
    argfile.write_text("\n".join('"' + value.replace("\\", "/") + '"'
                                  for value in values), encoding="utf-8")
    print("FREEZE " + aggregate + " " + str(run), flush=True)
    print("COMPILED " + compiled_hash + "; JVM loader substitute; no Android timing claim", flush=True)

    def execute(command, log_name, timeout):
        result = subprocess.run(list(map(str, command)), cwd=run, timeout=timeout,
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                encoding="utf-8", errors="replace")
        (run / log_name).write_text(result.stdout, encoding="utf-8")
        print(result.stdout, end="", flush=True)
        return result

    compile_result = execute([args.javac, "-J-Duser.language=en", "-J-Duser.country=US",
                              "-J-Dfile.encoding=UTF-8", "@" + str(argfile)], "javac.log", 120)
    if compile_result.returncode:
        raise RuntimeError("Frozen production core did not compile; see " + str(run / "javac.log"))
    command = [args.java, "-Dfile.encoding=UTF-8", "-Duser.language=en", "-Duser.country=US"]
    for package in ("java.lang", "java.lang.reflect", "java.lang.ref", "java.lang.invoke",
                    "java.util", "java.io", "java.security", "java.net", "java.nio",
                    "java.nio.file", "java.nio.charset", "java.util.concurrent",
                    "java.util.concurrent.atomic", "java.util.concurrent.locks",
                    "java.util.regex", "java.util.stream", "jdk.internal.loader"):
        command += ["--add-opens", "java.base/" + package + "=ALL-UNNAMED"]
    command += ["-cp", classes]
    concurrency = execute(command + ["bsh.LambdaConcurrencyFixture", args.threads, args.iterations],
                          "concurrency.log", 120)
    expected_regression = (args.expect_regression and concurrency.returncode != 0
                           and "LAMBDA_CONCURRENCY_REGRESSION" in concurrency.stdout)
    core_result = None
    if concurrency.returncode == 0 and not args.skip_core_regression:
        core_result = execute(command + ["ClassicFixture"], "core-regression.log", 60)
    current = {names[path]: digest(path) for path in inputs}
    drift = [name for name in before if current[name] != before[name]]
    manifest["working_inputs_after"] = current
    manifest["changed_working_inputs"] = drift
    manifest["concurrency_exit_code"] = concurrency.returncode
    manifest["core_exit_code"] = None if core_result is None else core_result.returncode
    manifest["expected_regression_observed"] = expected_regression
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    if args.expect_regression:
        if not expected_regression:
            raise RuntimeError("The saved baseline did not expose the required concurrency regression")
        print("PASS saved baseline exposed a real concurrency regression", flush=True)
    elif concurrency.returncode or (core_result is not None and core_result.returncode):
        raise RuntimeError("Regression fixture failed; see " + str(run))
    else:
        print("PASS frozen production lambda concurrency and requested core regressions", flush=True)
    if drift:
        print("SNAPSHOT ONLY: working inputs changed after freeze: " + ", ".join(drift), flush=True)
    elif args.baseline_lambda:
        print("PASS working sources unchanged during saved-baseline comparison; substitution recorded", flush=True)
    else:
        print("PASS current sources match frozen inputs; JVM loader substitute, no Android timing claim", flush=True)
    print("REPORT " + str(manifest_path), flush=True)


if __name__ == "__main__":
    main()
