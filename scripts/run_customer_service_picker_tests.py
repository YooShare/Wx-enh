#!/usr/bin/env python3
"""Run real customer-service picker repository JVM regressions and static UI contracts.

Compiles production SelectedMessageContactRepository, ContactPickerNames,
WeChatContact, and CustomerServiceContactContract. Android TextUtils, WeChatApis,
HLog, and the Compose dialog value object are in-memory boundaries. No Gradle,
APK, database, credentials, Android runtime, sender, or network is accessed.
The Compose checks are source contracts, not rendering/touch or device evidence.
All compilation output lives in an automatically removed temporary directory.
"""
from pathlib import Path
import argparse
import os
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT.parent / '.dev-tools'
FIXTURES = ROOT / 'scripts/tests/customer_service_picker'
PRODUCTION = ROOT / 'app/src/main/java/dev/yoo'


def run(command):
    # Inherit stdio: do not create subprocess pipes or hide compiler/test failures.
    subprocess.run(list(map(str, command)), check=True, timeout=180)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path)
    parser.add_argument('--compiler-lib', type=Path)
    args = parser.parse_args()
    java_home = args.java_home or Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    suffix = '.exe' if os.name == 'nt' else ''
    java = java_home / ('bin/java' + suffix)
    javac = java_home / ('bin/javac' + suffix)
    if not java.is_file() or not javac.is_file():
        raise SystemExit('Offline JDK missing; set --java-home or WXENH_JAVA_HOME. No download attempted.')
    if args.compiler_lib:
        lib = args.compiler_lib
    else:
        candidates = sorted((TOOLS / 'gradle-user-home/wrapper/dists').glob(
            '**/lib/kotlin-compiler-embeddable-*.jar'))
        if not candidates:
            raise SystemExit('Offline Kotlin compiler missing; set --compiler-lib. No download attempted.')
        lib = candidates[-1].parent
    compiler = sorted(lib.glob('kotlin*.jar')) + sorted(lib.glob('annotations*.jar')) + sorted(lib.glob('trove4j*.jar'))
    runtime = sorted(lib.glob('kotlin-stdlib-*.jar')) + sorted(lib.glob('annotations*.jar'))
    if not list(lib.glob('kotlin-compiler-embeddable-*.jar')) or not runtime:
        raise SystemExit('Incomplete offline Kotlin toolchain; no download attempted.')

    run([sys.executable, '-B', FIXTURES / 'test_source_contracts.py'])
    with tempfile.TemporaryDirectory(prefix='wxenh-customer-service-picker-') as temporary:
        classes = Path(temporary) / 'classes'
        classes.mkdir()
        classpath = os.pathsep.join(map(str, [classes] + runtime))
        run([javac, '-encoding', 'UTF-8', '--release', '17', '-cp', classpath, '-d', classes,
             FIXTURES / 'TextUtils.java', PRODUCTION / 'compat/CustomerServiceContactContract.java'])
        source = [PRODUCTION / 'hooks/api/model/WeChatContact.kt',
                  PRODUCTION / 'ui/miuix/ContactPickerNames.kt',
                  PRODUCTION / 'hooks/items/selectedmessages/SelectedMessageContactRepository.kt']
        source += sorted(FIXTURES.glob('*.kt'))
        run([java, '-Dfile.encoding=UTF-8', '-Xmx384m', '-cp', os.pathsep.join(map(str, compiler)),
             'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
             '-jvm-target', '17', '-module-name', 'customer_service_picker_contracts',
             '-classpath', classpath, '-d', classes] + source)
        run([java, '-Dfile.encoding=UTF-8', '-cp', classpath,
             'dev.yoo.hooks.items.selectedmessages.CustomerServicePickerRegressionKt'])
    print('Customer-service picker PASS: real repository/model JVM execution plus static Compose contracts; skipped=0.', flush=True)


if __name__ == '__main__':
    main()
