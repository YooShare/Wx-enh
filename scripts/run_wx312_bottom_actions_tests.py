#!/usr/bin/env python3
"""Offline WX312 footer contracts: actual Kotlin policies plus focused Compose source wiring.

Uses existing local Kotlin jars only. No Gradle, downloads, Android, app classes,
user plugins, chats, credentials or screenshots. This does not prove device rendering.
"""
from pathlib import Path
import argparse
import importlib.util
import os
import shlex
import subprocess
import tempfile
import run_notice_fix_tests as dependencies

ROOT = Path(__file__).resolve().parents[1]
CONTRACTS = ROOT / 'scripts/tests/wx312_bottom_actions'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--gradle-cache', type=Path, default=dependencies.DEFAULT_GRADLE_HOME,
                        help='Existing Gradle user home; read cache only, never runs Gradle')
    parser.add_argument('--source-only', action='store_true',
                        help='Explicitly skip Kotlin execution and report source checks only')
    args = parser.parse_args()
    spec = importlib.util.spec_from_file_location('wx312_bottom_action_sources', CONTRACTS / 'source_contracts.py')
    source_contracts = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(source_contracts)
    source_contracts.run(ROOT)
    if args.source_only:
        print('WX312 source-only requested; production Kotlin policies NOT executed', flush=True)
        return

    dependencies.CACHE = args.gradle_cache / 'caches/modules-2/files-2.1'
    cached = dependencies.cached
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', required=False))
    if compiler_jar is None:
        bundled = sorted((args.gradle_cache / 'wrapper/dists').glob('**/lib/kotlin-compiler-embeddable-*.jar'))
        if not bundled:
            raise SystemExit('Missing existing local Kotlin compiler; this runner stays offline')
        compiler_jar = bundled[-1]
    version = compiler_jar.name.removeprefix('kotlin-compiler-embeddable-').removesuffix('.jar')
    compiler = [compiler_jar]
    for group, artifact in [('org.jetbrains.kotlin', item) for item in
                            ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable')] + [
                                ('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                                ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')]:
        jar = cached(group, artifact, version if group == 'org.jetbrains.kotlin' else None, False)
        if jar is None:
            bundled = sorted(compiler_jar.parent.glob(artifact + '-*.jar'))
            jar = bundled[-1] if bundled else cached(group, artifact, required=False)
        if jar:
            compiler.append(jar)
    stdlib = next((jar for jar in compiler if jar.name.startswith('kotlin-stdlib-')), None)
    if stdlib is None:
        raise SystemExit('Missing existing local Kotlin stdlib; this runner stays offline')
    runtime = [stdlib]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    sources = [ROOT / f'app/src/main/java/dev/yoo/ui/{name}.kt'
               for name in ('PageActionPolicy', 'PageViewportPolicy')]
    sources.append(CONTRACTS / 'BottomActionsContract.kt')
    for source in sources:
        if not source.is_file():
            raise SystemExit(f'Missing production policy or contract: {source}')
    java = shlex.split(os.environ.get('JAVA', 'java'))
    with tempfile.TemporaryDirectory(prefix='wx312-bottom-actions-') as temporary:
        classes = Path(temporary) / 'classes'
        classes.mkdir()
        runtime_cp = os.pathsep.join(map(str, [classes] + runtime))
        print('Executing real production PageActionPolicy + PageViewportPolicy with cached Kotlin; no Android/Compose rendering.', flush=True)
        subprocess.run(java + ['-Xmx384m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                               '-jvm-target', '17', '-module-name', 'wx312_bottom_actions_contract',
                               '-classpath', runtime_cp, '-d', str(classes)] + list(map(str, sources)), check=True)
        subprocess.run(java + ['-cp', runtime_cp, 'dev.yoo.ui.BottomActionsContract'], check=True)


if __name__ == '__main__':
    main()
