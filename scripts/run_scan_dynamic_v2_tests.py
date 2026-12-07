#!/usr/bin/env python3
"""Offline tests of the actual QBar locator/contracts/policy and scan feature.

Uses synthetic host metadata/Java classes and existing offline JDK/Kotlin jars.
The final compile also checks the complete locator against the project's actual
DexKit ABI. No Gradle, APK building, downloads, WeChat code execution or user data.
All temporary files stay under ../.dev-tools/research/unknown-v2/scan-*.
"""
from pathlib import Path
import argparse
import hashlib
import importlib.util
import json
import os
import re
import subprocess
import sys
import tempfile
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/scan_dynamic_v2'
TOOLS = ROOT.parent / '.dev-tools'
PROD = ROOT / 'app/src/main/java/dev/yoo'
JAVA_SOURCES = ['compat/DynamicFeatureContracts.java', 'compat/WeChatHostProfile.java', 'scan/ScanSourcePolicy.java']
KOTLIN_SOURCES = ['dexkit/WxEnhFeatureLocator.kt', 'feature/scan/FakeScanCameraFeature.kt',
                  'hooks/items/fakescancamera/FakeScanCameraSettings.kt']
EXPECTED_CASES = 21


def put(directory, name, text):
    path = directory / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf-8', newline='\n')
    return path


def run(command):
    completed = subprocess.run(command, encoding='utf-8', errors='replace', capture_output=True, timeout=180)
    if completed.stdout:
        print(completed.stdout, end='')
    if completed.stderr:
        print(completed.stderr, end='', file=sys.stderr)
    completed.check_returncode()
    return completed.stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path, default=Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10')))
    parser.add_argument('--gradle-user-home', type=Path, default=Path(os.environ.get('GRADLE_USER_HOME', TOOLS / 'gradle-user-home')))
    args = parser.parse_args()
    suffix = '.exe' if os.name == 'nt' else ''
    java, javac = (args.java_home / 'bin' / (name + suffix) for name in ('java', 'javac'))
    if not java.is_file() or not javac.is_file():
        parser.error('Existing offline JDK required; no download attempted')
    compilers = sorted(args.gradle_user_home.glob('wrapper/dists/**/lib/kotlin-compiler-embeddable-*.jar'))
    if not compilers:
        parser.error('Existing offline Kotlin compiler required; no download attempted')
    compiler = compilers[-1]
    version = re.fullmatch(r'kotlin-compiler-embeddable-(.+)\.jar', compiler.name).group(1)
    stdlib = compiler.parent / f'kotlin-stdlib-{version}.jar'
    annotations = sorted(compiler.parent.glob('annotations-*.jar'))
    if not stdlib.is_file() or not annotations:
        parser.error('Existing bundled Kotlin stdlib and annotations required')
    runtime = [stdlib, annotations[-1]]
    spec = importlib.util.spec_from_file_location('scan_dynamic_v2_support', FIXTURES / 'support_sources.py')
    support = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(support)
    production = [PROD / name for name in JAVA_SOURCES + KOTLIN_SOURCES]
    suite = FIXTURES / 'ScanDynamicV2Suite.kt'
    aar = ROOT / 'app/libs/dexkit-2.2.0-76551eb-idle.aar'
    tracked = production + [suite, FIXTURES / 'support_sources.py', Path(__file__).resolve(), aar]
    digests = {path: hashlib.sha256(path.read_bytes()).hexdigest() for path in tracked}
    temporary_parent = (TOOLS / 'research/unknown-v2').resolve()
    temporary_parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='scan-tests-', dir=temporary_parent) as directory:
        temporary = Path(directory).resolve()
        assert temporary.parent == temporary_parent and temporary.name.startswith('scan-tests-')
        classes = temporary / 'classes'
        classes.mkdir()
        sources = [put(temporary / 'sources', name, content) for name, content in support.all_sources().items()]
        java_sources = sources + [PROD / name for name in JAVA_SOURCES]
        scheduler = put(temporary / 'sources', 'dev/yoo/hooks/core/DexInstallScheduler.kt', support.SCHEDULER)
        cp = os.pathsep.join(map(str, [classes] + runtime))
        run([str(javac), '--release', '17', '-encoding', 'UTF-8', '-cp', cp, '-d', str(classes)] + list(map(str, java_sources)))
        kotlin = [PROD / name for name in KOTLIN_SOURCES] + [scheduler]
        command = [str(java), '-Xmx512m', '-cp', str(compiler.parent / '*'),
                   'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17']
        run(command + ['-classpath', cp, '-d', str(classes)] + list(map(str, kotlin + [suite])))
        output = run([str(java), '-cp', cp, 'fixture.ScanDynamicV2SuiteKt'])
        reports = [json.loads(line.split('=', 1)[1]) for line in output.splitlines() if line.startswith('SCAN_DYNAMIC_V2_RESULT=')]
        names = [line.removeprefix('PASS ') for line in output.splitlines() if line.startswith('PASS ')]
        if len(reports) != 1 or reports[0].get('status') != 'PASS' or reports[0].get('cases') != EXPECTED_CASES or len(set(names)) != EXPECTED_CASES:
            raise AssertionError('Incomplete scan suite inventory: ' + repr(reports))
        if reports[0].get('assertions', 0) < 200:
            raise AssertionError('Incomplete scan suite assertions: ' + repr(reports))
        # Independent ABI check: discard every synthetic DexKit class, use the actual bundled jar.
        dexkit = temporary / 'dexkit-classes.jar'
        with zipfile.ZipFile(aar) as archive:
            dexkit.write_bytes(archive.read('classes.jar'))
        realclasses = temporary / 'real-abi-classes'
        realclasses.mkdir()
        realcp = os.pathsep.join(map(str, [dexkit, realclasses] + runtime))
        realjava = [path for path in java_sources if 'org/luckypray/dexkit/' not in path.as_posix()]
        run([str(javac), '--release', '17', '-encoding', 'UTF-8', '-cp', realcp, '-d', str(realclasses)] + list(map(str, realjava)))
        run(command + ['-classpath', realcp, '-d', str(realclasses)] + list(map(str, kotlin)))
        print('Actual complete QBar locator + scan feature compile against bundled DexKit ABI: PASS')
    for path, digest in digests.items():
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise AssertionError('Source changed during regression: ' + str(path))
    print(json.dumps({
        'schema': 'scan-dynamic-v2/offline-regression', **reports[0], 'test_cases': names,
        'production_sha256': {str(path.relative_to(ROOT)): digests[path] for path in production},
        'dexkit_aar_sha256': digests[aar], 'real_dexkit_abi_compile': 'PASS',
        'boundaries': ['Actual production locator, contracts, source policy, scan hook and setting compiled',
                       'Synthetic Android/Kava/DexKit metadata/cache/scheduler/hook/storage boundaries',
                       'Runtime identity/cache internals are separately covered by the shared cache isolation suite',
                       'Neither 80 nor 81 contains an observed 15-slot QBar main; 15-slot regressions assert refusal',
                       'No Gradle/APK build, download, WeChat execution, account, user data or device/ART test']
    }, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
