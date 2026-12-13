#!/usr/bin/env python3
"""Freeze production classic core and check class generation/cache isolation on JDK 21."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    repo = Path(__file__).resolve().parents[1]
    jdk = repo.parent / ".dev-tools/jdk-21.0.10/bin"
    executable = ".exe" if os.name == "nt" else ""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--javac", type=Path, default=jdk / ("javac" + executable))
    parser.add_argument("--java", type=Path, default=jdk / ("java" + executable))
    parser.add_argument("--expect-invalidations", type=int, default=0,
                        help="Use 8 to reproduce the pre-fix global-cache invalidation")
    args = parser.parse_args()
    if not args.javac.is_file() or not args.java.is_file():
        parser.error("The fixed JDK 21.0.10 java and javac executables are required")

    output = repo / "build/classic-bsh-generation-tests"
    output.mkdir(parents=True, exist_ok=True)
    # A new directory prevents stale classes from a previous compilation entering a run.
    import tempfile
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source_root = repo / "app/src/main/java"
    production = sorted((source_root / "bsh").rglob("*.java"))
    production += [source_root / "bshrs/PluginCompatibility.java",
                   source_root / "bshrs/PluginDataPathCompat.java",
                   source_root / "dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java"]
    loader = repo / "scripts/tests/classic_bsh/bsh/loader/BshLoaderHelper.java"
    fixtures = sorted((repo / "scripts/tests/classic_bsh_generation").rglob("*.java"))
    inputs = production + [loader] + fixtures + [Path(__file__).resolve()]
    before = {str(path.relative_to(repo)).replace("\\", "/"): digest(path) for path in inputs}
    copied = []
    for path in inputs:
        target = run / "source" / path.relative_to(repo)
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
        if target.suffix == ".java":
            copied.append(target)
    frozen = {name: digest(run / "source" / name) for name in before}
    after = {name: digest(repo / name) for name in before}
    if before != frozen or before != after:
        raise RuntimeError("Production sources changed while freezing; run again after writers finish")
    aggregate = hashlib.sha256("\n".join(name + " " + frozen[name] for name in sorted(frozen)).encode()).hexdigest()
    manifest = {"source_sha256": aggregate, "inputs": frozen,
                "excluded_android_sources": ["bsh/loader/BshConvertHelper.java", "bsh/loader/BshLoaderHelper.java"],
                "loader_substitute": str(loader.relative_to(repo)).replace("\\", "/")}
    (run / "source-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (output / "latest-run.txt").write_text(str(run) + "\n", encoding="utf-8")
    sources = [path for path in copied if path not in {
        run / "source/app/src/main/java/bsh/loader/BshConvertHelper.java",
        run / "source/app/src/main/java/bsh/loader/BshLoaderHelper.java",
    }]
    classes = run / "classes"
    classes.mkdir()
    values = ["-encoding", "UTF-8", "-d", str(classes)] + [str(path) for path in sources]
    argfile = run / "javac.args"
    argfile.write_text("\n".join('"' + value.replace("\\", "/") + '"' for value in values), encoding="utf-8")
    print("FREEZE " + aggregate + " " + str(run), flush=True)
    subprocess.run([str(args.javac), "@" + str(argfile)], check=True, cwd=run, timeout=90)
    command = [str(args.java)]
    # JVM-only opens allow production eager reflection to inspect JDK classes as on Android.
    for package in ("java.lang", "java.lang.reflect", "java.lang.ref", "java.lang.invoke",
                    "java.util", "java.io", "java.security", "java.net", "java.nio",
                    "java.nio.file", "java.nio.charset", "java.util.concurrent",
                    "java.util.concurrent.atomic", "java.util.concurrent.locks",
                    "java.util.regex", "java.util.stream", "jdk.internal.loader"):
        command += ["--add-opens", "java.base/" + package + "=ALL-UNNAMED"]
    command += ["-cp", str(classes), "bsh.GenerationFixture", str(args.expect_invalidations)]
    subprocess.run(command, check=True, cwd=run, timeout=45)
    current = {name: digest(repo / name) for name in frozen}
    changed = [name for name in frozen if current[name] != frozen[name]]
    if changed:
        raise RuntimeError("Inputs changed after freeze; result does not verify current sources: " + ", ".join(changed))
    print("PASS current sources match frozen inputs; JVM loader substitute, no Android timing claim", flush=True)


if __name__ == "__main__":
    main()
