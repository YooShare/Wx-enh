#!/usr/bin/env python3
"""Freeze and test the production loader, replacing only Android bytecode conversion."""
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
    parser.add_argument("--loader-only", action="store_true", help="Skip the changing core; compile real helper and DataUtil only")
    args = parser.parse_args()
    if not args.javac.is_file() or not args.java.is_file():
        parser.error("JDK java and javac executables are required")

    output = repo / "build/classic-bsh-loader-tests"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    java = repo / "app/src/main/java"
    fixtures = repo / "scripts/tests/classic_bsh_loader"
    converter = fixtures / "bsh/loader/BshConvertHelper.java"
    loader_fixture = fixtures / "bsh/loader/LoaderCacheFixture.java"
    member_fixture = fixtures / "bsh/MemberCacheFixture.java"
    probe = fixtures / "fixture/LoaderProbe.java"
    if args.loader_only:
        production = [java / "bsh/loader/BshLoaderHelper.java", java / "bsh/loader/DataUtil.java"]
        sources = production + [converter, loader_fixture]
    else:
        # Every bsh class is production, including the real loader helper.
        production = sorted((java / "bsh").rglob("*.java"))
        production += [java / "bshrs/PluginCompatibility.java", java / "bshrs/PluginDataPathCompat.java",
                       java / "dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java"]
        sources = [path for path in production if path != java / "bsh/loader/BshConvertHelper.java"]
        sources += [converter, loader_fixture, member_fixture]
    inputs = sorted(set(production + sources + [probe, Path(__file__).resolve()]))
    before = {str(path.relative_to(repo)).replace("\\", "/"): digest(path) for path in inputs}
    for path in inputs:
        target = run / "source" / path.relative_to(repo)
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
    frozen = {name: digest(run / "source" / name) for name in before}
    current = {name: digest(repo / name) for name in before}
    if before != frozen or before != current:
        raise RuntimeError("Inputs changed while freezing; retry when writers finish")
    aggregate = hashlib.sha256("\n".join(name + " " + frozen[name] for name in sorted(frozen)).encode()).hexdigest()
    manifest = {"source_sha256": aggregate, "inputs": frozen,
                "mode": "loader-only" if args.loader_only else "core-plus-loader",
                "excluded_android_sources": ["bsh/loader/BshConvertHelper.java"],
                "jvm_converter_substitute": str(converter.relative_to(repo)).replace("\\", "/"),
                "production_helper": "app/src/main/java/bsh/loader/BshLoaderHelper.java"}
    (run / "source-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    (output / "latest-run.txt").write_text(str(run) + "\n", encoding="utf-8")

    def frozen_path(path):
        return run / "source" / path.relative_to(repo)

    def compile_java(paths, target, label):
        target.mkdir()
        values = ["-encoding", "UTF-8", "-d", str(target)] + [str(frozen_path(path)) for path in paths]
        argfile = run / (label + "-javac.args")
        argfile.write_text("\n".join('"' + value.replace("\\", "/") + '"' for value in values), encoding="utf-8")
        subprocess.run([str(args.javac), "@" + str(argfile)], check=True, cwd=run, timeout=90)

    print("FREEZE " + aggregate + " " + str(run), flush=True)
    classes = run / "classes"
    probe_classes = run / "probe"
    compile_java([probe], probe_classes, "probe")
    compile_java(sources, classes, "fixtures")
    base = [str(args.java), "-cp", str(classes)]
    probe_class = probe_classes / "fixture/LoaderProbe.class"
    subprocess.run(base + ["bsh.loader.LoaderCacheFixture", str(probe_class)], check=True, cwd=run, timeout=45)
    if not args.loader_only:
        command = [str(args.java)]
        for package in ("java.lang", "java.lang.reflect", "java.lang.ref", "java.lang.invoke", "java.util",
                        "java.io", "java.security", "java.net", "java.nio", "java.nio.file", "java.nio.charset",
                        "java.util.concurrent", "java.util.concurrent.atomic", "java.util.concurrent.locks",
                        "java.util.regex", "java.util.stream", "jdk.internal.loader"):
            command += ["--add-opens", "java.base/" + package + "=ALL-UNNAMED"]
        command += ["-cp", str(classes), "bsh.MemberCacheFixture"]
        subprocess.run(command, check=True, cwd=run, timeout=45)
    current = {name: digest(repo / name) for name in frozen}
    changed = [name for name in frozen if current[name] != frozen[name]]
    result = {"source_sha256": aggregate, "inputs_unchanged": not changed, "changed_inputs": changed,
              "loader_helper_substituted": False, "android_conversion_executed": False,
              "gc_timing_assertions": False, "mode": manifest["mode"]}
    (run / "result.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    if changed:
        raise RuntimeError("Frozen regression passed, but current inputs changed: " + ", ".join(changed))
    print("PASS classic loader cache: " + manifest["mode"] + "; real helper and weak cache regressions", flush=True)
    print("PASS current sources match frozen inputs; real helper, JVM converter only; no ART unload timing claim", flush=True)


if __name__ == "__main__":
    main()
