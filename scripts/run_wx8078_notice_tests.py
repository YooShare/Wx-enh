#!/usr/bin/env python3
"""Offline 8.0.78 contracts for the CURRENT production local-message API/delivery helper.

Only explicit 8.0.80 boundary fixtures and API-test class/method literals are mapped
into a temporary, isolated 8.0.78 classpath. Production Kotlin and the real host
profile are compiled directly and NEVER transformed or copied as an algorithm.
All original 14 API + 8 delivery tests must execute with zero skips. This verifies
API/field-binding contracts, NOT the production locator/cache, DEX, ART, native
notifications, database persistence or device compatibility. No Gradle, network,
precompiled app classes, Android accounts or user plugins are accessed.
"""
from pathlib import Path
import argparse
import os
import re
import shlex
import subprocess
import sys
import tempfile

# Reuse dependency discovery without leaving an import cache in the source tree.
sys.dont_write_bytecode = True
from run_notice_fix_tests import cached, local_test_jar

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/noticefix'
PROFILE = ROOT / 'app/src/main/java/dev/yoo/compat/WeChatHostProfile.java'
API_TEST = ROOT / 'app/src/test/java/dev/yoo/hooks/api/message/WeChatLocalMessageApiTest.kt'
DELIVERY_TEST = ROOT / 'app/src/test/java/dev/yoo/feature/antirecall/RecallNoticeDeliveryTest.kt'
PRODUCTION = (
    ROOT / 'app/src/main/java/dev/yoo/hooks/api/message/WeChatLocalMessageApi.kt',
    ROOT / 'app/src/main/java/dev/yoo/hooks/api/model/WeChatMessageTypes.kt',
    ROOT / 'app/src/main/java/dev/yoo/feature/antirecall/RecallNoticeDelivery.kt',
)

# Explicit active sources only. Never recursively compile unused e9/tn3/gp0/b41
# leftovers, or combine the incompatible 78-storage/80-message classes named f9.
MAPPED_FIXTURES = {
    'com/tencent/mm/storage/f9.java': 'com/tencent/mm/storage/e9.java',
    'com/tencent/mm/storage/g9.java': 'com/tencent/mm/storage/f9.java',
    'gp3/c4.java': 'tn3/c4.java',
    'zp0/j1.java': 'gp0/j1.java',
    'w41/ba.java': 'b41/aa.java',
    'com/tencent/mm/plugin/messenger/foundation/h2.java':
        'com/tencent/mm/plugin/messenger/foundation/h2.java',
    'dev/yoo/dexkit/DexFinder.java': 'dev/yoo/dexkit/DexFinder.java',
}
COMMON_FIXTURES = (
    'dev/yoo/utils/HLog.java',
    'dev/yoo/utils/KavaReflector.java',
    'noticefix/NoticeFixSuite.java',
)
SYMBOLS = {
    'f9': 'e9', 'g9': 'f9', 'gp3': 'tn3', 'zp0': 'gp0',
    'w41': 'b41', 'ba': 'aa', 'WX_8080': 'WX_8078',
}
METHODS = {
    'j1': 'k1', 't1': 'u1', 's1': 't1', 'a1': 'b1', 'd1': 'e1',
    's0': 'r0', 'Zb': 'yb', 'Oj': 'lj', 'o': 'n',
    'U3': 'O3', 'O3': 'fixtureSequenceLookup',
}
# ONE substitution pass: generated f9/t1/O3 must NOT be mapped a second time.
# j1 is a setter only in its int declaration or a bare method-name string;
# gp0.j1, its class declaration, and registry v(Class) remain j1/v.
_METHOD_WORDS = '|'.join(re.escape(name) for name in METHODS)
_OTHER_METHODS = '|'.join(re.escape(name) for name in METHODS if name != 'j1')
_SYMBOL_WORDS = '|'.join(re.escape(name) for name in SYMBOLS)
TOKEN = re.compile(
    r'"(?P<literal>' + _METHOD_WORDS + r')"'
    r'|\b(?P<setter>j1)\b(?=\s*\(\s*int\b)'
    r'|\b(?P<method>' + _OTHER_METHODS + r')\b(?=\s*\()'
    r'|\b(?P<symbol>' + _SYMBOL_WORDS + r')\b'
    r'|(?P<version>8\.0\.80)'
)


def remap_boundary(text):
    def replacement(match):
        if match.group('literal') is not None:
            return '"' + METHODS[match.group('literal')] + '"'
        for group in ('setter', 'method'):
            if match.group(group) is not None:
                return METHODS[match.group(group)]
        if match.group('symbol') is not None:
            return SYMBOLS[match.group('symbol')]
        return '8.0.78'
    return TOKEN.sub(replacement, text)


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def read_source(path):
    require(path.is_file(), f'Missing current source: {path}; this runner stays offline')
    return path.read_text(encoding='utf-8')


def test_names(text):
    return re.findall(r'@Test\s+fun\s+([A-Za-z_][A-Za-z_0-9]*)\s*\(', text)


def prepare_sources(temporary):
    generated = temporary / 'sources'
    java_sources = []
    for original, destination in MAPPED_FIXTURES.items():
        text = remap_boundary(read_source(FIXTURES / original))
        output = generated / destination
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(text, encoding='utf-8')
        java_sources.append(output)
    for relative in COMMON_FIXTURES:
        # Shared standard reflection/logging/strict JUnit suite are compiled unmodified.
        source = FIXTURES / relative
        read_source(source)
        java_sources.append(source)
    read_source(PROFILE)
    java_sources.append(PROFILE)  # Real profile, with BOTH host contracts, unchanged.

    api_original = read_source(API_TEST)
    api_mapped = remap_boundary(api_original)
    delivery = read_source(DELIVERY_TEST)
    require(len(test_names(api_original)) == 14, 'Expected all 14 current API tests')
    require(test_names(api_mapped) == test_names(api_original), 'API test identity changed')
    require(len(test_names(delivery)) == 8, 'Expected all 8 current delivery tests')
    assertions = r'\bassert(?:Equals|True|False|Same|NotNull|Null|ArrayEquals)\b'
    require(re.findall(assertions, api_mapped) == re.findall(assertions, api_original),
            'Boundary mapping changed the API assertion inventory')
    for literal in ('"com.tencent.mm.storage.e9"', '"com.tencent.mm.storage.f9"',
                    '"tn3.c4"', '"gp0.j1"', '"b41.aa"',
                    'listOf("k1", "u1", "t1", "b1", "e1", "setType", "r0", "f1")',
                    'setField(finder, "hostProfile", null)', '"host=unknown"',
                    '"sequenceLookupCalls"'):
        require(literal in api_mapped, f'Missing preserved/mapped API boundary: {literal}')
    api_temporary = generated / 'WeChatLocalMessageApiTest.kt'
    api_temporary.write_text(api_mapped, encoding='utf-8')

    # Detect transformation drift BEFORE compiling; neither fixture may expose two O3s.
    message = read_source(generated / 'com/tencent/mm/storage/e9.java')
    storage = read_source(generated / 'com/tencent/mm/storage/f9.java')
    binder = read_source(generated / 'dev/yoo/dexkit/DexFinder.java')
    registry = read_source(generated / 'gp0/j1.java')
    owner = read_source(generated / 'com/tencent/mm/plugin/messenger/foundation/h2.java')
    clock = read_source(generated / 'b41/aa.java')
    for literal in ('class e9', 'void k1(int', 'void u1(String', 'void t1(int',
                    'void b1(String', 'void e1(long', 'int r0()'):
        require(literal in message, f'Wrong 78 message fixture: {literal}')
    for literal in ('class f9', 'long yb(e9', 'e9 O3(String',
                    'e9 fixtureSequenceLookup(String'):
        require(literal in storage, f'Wrong 78 storage fixture: {literal}')
    require(len(re.findall(r'\bO3\s*\(', storage)) == 1, 'Server/sequence getter collision')
    require('class j1' in registry and 'Object v(Class<?>' in registry,
            'Registry j1/v accidentally changed with the message setter')
    require('f9 lj()' in owner and 'long n(String' in clock, 'Wrong 78 owner/clock methods')
    for literal in ('WX_8078', 'storage.e9.class', 'storage.f9.class',
                    'tn3.c4.class', 'gp0.j1.class', 'b41.aa.class', '"yb"', '"lj"', '"n"'):
        require(literal in binder, f'Wrong 78 field-binding fixture: {literal}')
    for source in PRODUCTION:
        read_source(source)
    return java_sources, [*PRODUCTION, api_temporary, DELIVERY_TEST]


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
                            ('org.jetbrains.intellij.deps', 'trove4j'),
                            ('org.jetbrains', 'annotations')):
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
    print('8.0.78 isolated contracts: CURRENT production API/delivery/profile; 14+8 tests.', flush=True)
    print('Only boundary fixtures/test literals are mapped; NOT locator/cache/DEX/ART/device proof.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-wx8078-notice-') as temporary:
        root = Path(temporary)
        fixture_sources, kotlin_sources = prepare_sources(root)
        classes = root / 'classes'
        classes.mkdir()
        runtime_cp = os.pathsep.join(map(str, [classes, *runtime]))
        subprocess.run(javac + ['-encoding', 'UTF-8', '-source', '17', '-target', '17',
                                '-classpath', runtime_cp, '-d', str(classes)]
                       + list(map(str, fixture_sources)), check=True)
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                               '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                               '-module-name', 'wx8078_notice_contract',
                               '-classpath', runtime_cp, '-d', str(classes)]
                       + list(map(str, kotlin_sources)), check=True)
        subprocess.run(java + ['-cp', runtime_cp, 'noticefix.NoticeFixSuite',
                               'dev.yoo.hooks.api.message.WeChatLocalMessageApiTest',
                               'dev.yoo.feature.antirecall.RecallNoticeDeliveryTest'], check=True)
    print('8.0.78 field-binding contracts completed: 22 tests; skipped=0; no device execution.', flush=True)


if __name__ == '__main__':
    main()
