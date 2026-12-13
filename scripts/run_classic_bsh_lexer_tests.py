#!/usr/bin/env python3
"""Fresh-compile the production classic core and test lexer/parser regressions only."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess


OPEN_PACKAGES = (
    "java.lang", "java.lang.reflect", "java.lang.ref", "java.lang.invoke",
    "java.util", "java.io", "java.security", "java.net", "java.nio",
    "java.nio.file", "java.nio.charset", "java.util.concurrent",
    "java.util.concurrent.atomic", "java.util.concurrent.locks",
    "java.util.regex", "java.util.stream", "java.util.function", "jdk.internal.loader",
)


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--javac", default=shutil.which("javac"))
    parser.add_argument("--java", default=shutil.which("java"))
    parser.add_argument("--parse-only", action="append", type=Path, default=[],
                        help="Parse an external source to EOF without evaluating it; repeatable")
    parser.add_argument("--baseline-parser-dir", type=Path,
                        help="Optional test1 Parser.java/ParserConstants.java/ParserTokenManager.java")
    args = parser.parse_args()
    if not args.javac or not args.java:
        parser.error("A JDK with java and javac is required")

    repo = Path(__file__).resolve().parents[1]
    source = repo / "app/src/main/java"
    fixtures = repo / "scripts/tests/classic_bsh_lexer"
    output = repo / "build/classic-bsh-lexer-tests"
    output.mkdir(parents=True, exist_ok=True)
    core = [p for p in sorted((source / "bsh").rglob("*.java"))
            if p.name not in {"BshConvertHelper.java", "BshLoaderHelper.java"}]
    # Every AST and operator consumer is compiled with the matching current token
    # constants. No cached Parser/AST .class can shadow this production snapshot.
    dependencies = [source / name for name in (
        "bshrs/PluginCompatibility.java", "bshrs/PluginDataPathCompat.java",
        "dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java",
    )]
    loader = [
        repo / "scripts/tests/classic_bsh/bsh/loader/BshLoaderHelper.java",
    ]
    sources = core + dependencies + loader + sorted(fixtures.rglob("*.java"))
    hashes = {str(p.relative_to(repo)): sha(p) for p in sources}

    def compile_sources(paths, target, label, classpath=None, snapshot=False):
        target.mkdir(parents=True, exist_ok=True)
        if snapshot:
            copied = []
            for path in paths:
                dest = output / "source-snapshot" / path.relative_to(repo)
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(path.read_bytes())
                if sha(dest) != hashes[str(path.relative_to(repo))]:
                    raise RuntimeError("Source changed during snapshot: " + str(path))
                copied.append(dest)
            paths = copied
        arguments = ["-encoding", "UTF-8", "-d", str(target)]
        if classpath:
            arguments += ["-classpath", classpath]
        arguments += [str(p) for p in paths]
        argfile = output / (label + "-javac.args")
        argfile.write_text("\n".join('"' + a.replace("\\", "/") + '"'
                                     for a in arguments), encoding="utf-8")
        subprocess.run([args.javac, "-J-Duser.language=en", "-J-Duser.country=US",
                        "@" + str(argfile)], cwd=repo, check=True)

    def run(classpath, main_class, extra=()):
        command = [args.java, "-Dfile.encoding=UTF-8"]
        for package in OPEN_PACKAGES:
            command += ["--add-opens", "java.base/" + package + "=ALL-UNNAMED"]
        command += ["-cp", classpath, main_class] + list(extra)
        subprocess.run(command, cwd=output, timeout=60, check=True)

    current = output / "current"
    compile_sources(sources, current, "current", snapshot=True)
    for path in sources:
        if sha(path) != hashes[str(path.relative_to(repo))]:
            raise RuntimeError("Source changed while compiling: " + str(path))
    (output / "source-manifest.json").write_text(
        json.dumps({"fresh_production_sources": hashes}, indent=2) + "\n", encoding="utf-8")
    print("PASS fresh production classic core compiled: " + str(len(core)) + " sources", flush=True)

    if args.baseline_parser_dir:
        baseline = output / "baseline"
        original = [args.baseline_parser_dir.resolve() / name for name in (
            "Parser.java", "ParserConstants.java", "ParserTokenManager.java",
        )]
        # Recompile all AST/operator consumers with the old paired constants;
        # a later shared build cannot silently change this control experiment.
        paired = {p.name for p in original}
        baseline_sources = original + [
            output / "source-snapshot" / p.relative_to(repo)
            for p in core + dependencies + loader if p.name not in paired
        ] + [output / "source-snapshot" / (fixtures / "bsh/ClassicLexerBaselineFixture.java").relative_to(repo)]
        compile_sources(baseline_sources, baseline, "baseline")
        run(str(baseline), "bsh.ClassicLexerBaselineFixture")
    run(str(current), "bsh.ClassicLexerFixture")
    if args.parse_only:
        run(str(current), "bsh.ClassicSourceParseFixture",
            [str(p.resolve()) for p in args.parse_only])


if __name__ == "__main__":
    main()
