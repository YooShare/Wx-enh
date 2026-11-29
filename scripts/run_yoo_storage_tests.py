#!/usr/bin/env python3
"""Offline JVM boundary tests for the real typed YooStorage Kotlin importer.

Compiles production YooStorage.kt and LegacyNames.java, not copies of migration
logic. Fixtures replace Android Context/SharedPreferences, the FastKV storage API
and HLog only. Filesystem checks use JUnit temporary directories. This establishes
name/value/reset/commit-policy contracts, not FastKV binary format, disk crash
atomicity or Android sandbox behavior. No Gradle, Android SDK or downloads.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile

from run_notice_fix_tests import cached, local_test_jar

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/storage'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    args = parser.parse_args()
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable'))
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = (cached('org.jetbrains.kotlin', artifact, version, False)
               or cached('org.jetbrains.kotlin', artifact, required=False))
        if jar:
            compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar:
            compiler.append(jar)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', version),
               local_test_jar(args.junit_jar, 'JUNIT_JAR', 'junit', 'junit', '4.13.2'),
               local_test_jar(args.hamcrest_jar, 'HAMCREST_JAR', 'org.hamcrest', 'hamcrest-core', '1.3')]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    storage = ROOT / 'app/src/main/java/dev/yoo/preferences/YooStorage.kt'
    names = ROOT / 'app/src/main/java/dev/yoo/migration/LegacyNames.java'
    sources = sorted(FIXTURES.rglob('*.java'))
    tests = [source for source in sources if source.name.endswith('Test.java')]
    boundaries = [source for source in sources if source not in tests]
    for source in (storage, names, FIXTURES / 'storagefix/YooStorageSuite.java'):
        if not source.is_file():
            raise SystemExit(f'Missing production or suite source: {source}')
    if not tests or not boundaries:
        raise SystemExit(f'Missing storage boundary/test sources: {FIXTURES}')
    classes_to_run = ['.'.join(source.relative_to(FIXTURES).with_suffix('').parts) for source in tests]
    print('Testing real YooStorage.kt typed import + real LegacyNames.java.', flush=True)
    print('Boundary-only Android/FastKV/log fixtures; filesystem data is temporary.', flush=True)
    print('Failed commit fixture may apply memory before disk failure; completion must stay false.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-storage-tests-') as temporary:
        classes = Path(temporary) / 'classes'
        classes.mkdir()
        runtime_cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17',
                                '-classpath', runtime_cp, '-d', str(classes)]
                       + list(map(str, boundaries + [names])), check=True)
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                               '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                               '-module-name', 'yoo_storage_boundary', '-classpath', runtime_cp,
                               '-d', str(classes), str(storage)], check=True)
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17',
                                '-classpath', runtime_cp, '-d', str(classes)]
                       + list(map(str, tests)), check=True)
        subprocess.run(java + ['-Xmx256m', '-cp', runtime_cp, 'storagefix.YooStorageSuite']
                       + classes_to_run, check=True)


if __name__ == '__main__':
    main()
