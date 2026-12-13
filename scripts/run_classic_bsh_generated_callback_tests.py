#!/usr/bin/env python3
"""Freeze classic production sources and exercise real generated Java callback stubs."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    repo = Path(__file__).resolve().parents[1]
    jdk = repo.parent / ".dev-tools/jdk-21.0.10/bin"
    suffix = ".exe" if os.name == "nt" else ""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--javac", type=Path, default=jdk / ("javac" + suffix))
    parser.add_argument("--java", type=Path, default=jdk / ("java" + suffix))
    parser.add_argument("--expect-unfixed", action="store_true", help="Reproduce the original late-void failure")
    parser.add_argument("--allow-source-changes", action="store_true", help="Report frozen-only results during other agents' edits")
    args = parser.parse_args()
    if not args.javac.is_file() or not args.java.is_file():
        parser.error("JDK java and javac are required")
    output = repo / "build/classic-bsh-generated-callback-tests"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source_root = repo / "app/src/main/java"
    production = sorted((source_root / "bsh").rglob("*.java"))
    production += [source_root / "bshrs/PluginCompatibility.java",
                   source_root / "bshrs/PluginDataPathCompat.java",
                   source_root / "dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java"]
    fixtures = sorted((repo / "scripts/tests/classic_bsh_generated_callback").rglob("*.java"))
    inputs = production + fixtures + [Path(__file__).resolve()]
    before = {path.relative_to(repo).as_posix(): digest(path) for path in inputs}
    sources = []
    excluded = {"app/src/main/java/bsh/loader/BshConvertHelper.java",
                "app/src/main/java/bsh/loader/BshLoaderHelper.java"}
    for path in inputs:
        name = path.relative_to(repo).as_posix()
        target = run / "source" / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
        if target.suffix == ".java" and name not in excluded:
            sources.append(target)
    frozen = {name: digest(run / "source" / name) for name in before}
    after = {name: digest(repo / name) for name in before}
    if before != frozen or before != after:
        raise RuntimeError("Sources changed while freezing; retry after writers finish")
    aggregate = hashlib.sha256("\n".join(name + " " + frozen[name] for name in sorted(frozen)).encode()).hexdigest()
    manifest = {"source_sha256": aggregate, "inputs": frozen,
                "excluded_android_sources": sorted(excluded),
                "loader_substitute": "scripts/tests/classic_bsh_generated_callback/bsh/loader/BshLoaderHelper.java",
                "expect_unfixed": args.expect_unfixed}
    (run / "source-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (output / "latest-run.txt").write_text(str(run) + "\n", encoding="utf-8")
    classes = run / "classes"
    classes.mkdir()
    values = ["-encoding", "UTF-8", "-d", str(classes)] + [str(path) for path in sources]
    argfile = run / "javac.args"
    argfile.write_text("\n".join('"' + value.replace("\\", "/") + '"' for value in values), encoding="utf-8")
    print("FREEZE " + aggregate + " " + str(run), flush=True)
    subprocess.run([str(args.javac), "@" + str(argfile)], check=True, cwd=run, timeout=90)
    command = [str(args.java)]
    for package in ("java.lang", "java.lang.reflect", "java.lang.ref", "java.lang.invoke",
                    "java.util", "java.io", "java.security", "java.net", "java.nio",
                    "java.nio.file", "java.nio.charset", "java.util.concurrent",
                    "java.util.concurrent.atomic", "java.util.concurrent.locks",
                    "java.util.regex", "java.util.stream", "jdk.internal.loader"):
        command += ["--add-opens", "java.base/" + package + "=ALL-UNNAMED"]
    command += ["-cp", str(classes), "bsh.GeneratedCallbackFixture"]
    if args.expect_unfixed:
        command.append("--expect-unfixed")
    subprocess.run(command, check=True, cwd=run, timeout=45)
    changed = [name for name in frozen if digest(repo / name) != frozen[name]]
    result = {"status": "PASS", "source_sha256": aggregate,
              "current_sources_match": not changed, "changed_after_freeze": changed,
              "scope": "JDK production core with JVM-only Android loader substitute; no ART/device claim"}
    (run / "result.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    if changed:
        print("PASS frozen snapshot only; changed after freeze: " + ", ".join(changed), flush=True)
        if not args.allow_source_changes:
            raise RuntimeError("Frozen result does not verify current sources")
    else:
        print("PASS current sources match frozen inputs; JVM loader substitute, no Android timing claim", flush=True)


if __name__ == "__main__":
    main()
