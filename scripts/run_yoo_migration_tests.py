#!/usr/bin/env python3
"""Offline pure-JVM contracts for real Yoo migration sources; no Android or Gradle.

All filesystem fixtures are temporary. Shared local_test_jar/cached resolution comes
from run_notice_fix_tests; --junit-jar/--hamcrest-jar or environment overrides work
identically. JAVA/JAVAC accept wrapper arguments. No dependency downloads occur.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile

from run_notice_fix_tests import local_test_jar

ROOT = Path(__file__).resolve().parents[1]
PRODUCTION = ROOT / 'app/src/main/java/dev/yoo/migration'
TESTS = ROOT / 'app/src/test/java/dev/yoo/migration'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    args = parser.parse_args()
    # local_test_jar uses the existing shared cached() fallback for offline jars.
    junit = local_test_jar(args.junit_jar, 'JUNIT_JAR', 'junit', 'junit', '4.13.2')
    hamcrest = local_test_jar(args.hamcrest_jar, 'HAMCREST_JAR',
                              'org.hamcrest', 'hamcrest-core', '1.3')
    production = sorted(PRODUCTION.glob('*.java'))
    tests = sorted(TESTS.glob('*.java'))
    test_classes = ['dev.yoo.migration.' + path.stem for path in tests
                    if path.name.endswith('Test.java')]
    required = [PRODUCTION / 'LegacyNames.java', PRODUCTION / 'LegacyPluginDirectory.java',
                TESTS / 'YooMigrationSuite.java']
    for source in required:
        if not source.is_file():
            raise SystemExit(f'Missing real migration source: {source}')
    if not test_classes:
        raise SystemExit(f'Missing migration tests: {TESTS}')
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    print('Compiling real LegacyNames + LegacyPluginDirectory; temporary files only.', flush=True)
    print('Offline JVM/JUnit; Android, Gradle and installed user data are untouched.', flush=True)
    print('Test classes: ' + ', '.join(test_classes), flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-migration-tests-') as temporary:
        classes = Path(temporary) / 'classes'
        classes.mkdir()
        runtime_cp = os.pathsep.join(map(str, [classes, junit, hamcrest]))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '8', '-d', str(classes)]
                       + list(map(str, production)), check=True)
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17',
                                '-classpath', runtime_cp, '-d', str(classes)]
                       + list(map(str, tests)), check=True)
        subprocess.run(java + ['-Xmx256m', '-cp', runtime_cp,
                               'dev.yoo.migration.YooMigrationSuite'] + test_classes, check=True)


if __name__ == '__main__':
    main()
