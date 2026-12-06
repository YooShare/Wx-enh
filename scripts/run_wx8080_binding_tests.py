#!/usr/bin/env python3
"""Offline profile and actual-DexFinder-binding JVM contract tests.

The runner extracts four method bodies verbatim from production DexFinder.java:
resolveLocalMessageApi, hasLocalMessageApi, isLocalMessageInsertMethod, and
isLocalMessageCreateTimeMethod. It compiles those bodies in a small test harness with
only the needed DexFinder fields, counters, KavaReflector boundary and cache-save stub.
Production WeChatHostProfile.java, WeChatHostCompatibility.java and YooHostScope.java
are compiled directly too. Loading eligibility remains separate from exact profiles.
Version-shaped host classes are isolated in separate fixture class loaders because
8.0.78 and 8.0.80 use the same binary name for different message/storage classes.

No Gradle, Android jar, network, APK, actual WeChat code, ART or DB is used. Fixture
success does not prove the real APK mapping, production runtime classloader, ART or
persistent database behavior. This runner is intentionally not executed automatically.
"""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/wx8080_binding'
PROFILE = ROOT / 'app/src/main/java/dev/yoo/compat/WeChatHostProfile.java'
COMPATIBILITY = ROOT / 'app/src/main/java/dev/yoo/compat/WeChatHostCompatibility.java'
HOST_SCOPE = ROOT / 'app/src/main/java/dev/yoo/YooHostScope.java'
MODULE = ROOT / 'app/src/main/java/dev/yoo/runtime/YooModule.java'
DEX_FINDER = ROOT / 'app/src/main/java/dev/yoo/dexkit/DexFinder.java'
SUITE = FIXTURES / 'ProfileContractSuite.java'
SUPPORT = FIXTURES / 'support'
METHODS = (
    ('resolveLocalMessageApi', 'public synchronized void resolveLocalMessageApi('),
    ('isLocalMessageInsertMethod', 'private boolean isLocalMessageInsertMethod('),
    ('hasLocalMessageApi', 'public boolean hasLocalMessageApi('),
    ('isLocalMessageCreateTimeMethod', 'private boolean isLocalMessageCreateTimeMethod('),
)


def extract_java_method(source, signature):
    """Return the exact source method text using brace counting that skips literals/comments."""
    start = source.find(signature)
    if start < 0:
        raise SystemExit(f'Production method signature not found: {signature}')
    opening = source.find('{', start + len(signature))
    if opening < 0:
        raise SystemExit(f'Production method body not found: {signature}')
    depth = 0
    index = opening
    state = 'code'
    while index < len(source):
        char = source[index]
        following = source[index + 1] if index + 1 < len(source) else ''
        if state == 'code':
            if char == '/' and following == '/':
                state = 'line_comment'; index += 2; continue
            if char == '/' and following == '*':
                state = 'block_comment'; index += 2; continue
            if char == '"':
                state = 'string'; index += 1; continue
            if char == "'":
                state = 'char'; index += 1; continue
            if char == '{': depth += 1
            elif char == '}':
                depth -= 1
                if depth == 0:
                    return source[start:index + 1]
        elif state == 'line_comment':
            if char == '\n': state = 'code'
        elif state == 'block_comment':
            if char == '*' and following == '/':
                state = 'code'; index += 2; continue
        elif state == 'string':
            if char == '\\': index += 2; continue
            if char == '"': state = 'code'
        elif state == 'char':
            if char == '\\': index += 2; continue
            if char == "'": state = 'code'
        index += 1
    raise SystemExit(f'Unbalanced method body: {signature}')


def make_harness(method_bodies, destination):
    methods = '\n\n'.join(body for _, body in method_bodies)
    source = '''package dev.yoo.dexkit;

import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.utils.HLog;
import dev.yoo.utils.KavaReflector;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Generated only in the temporary build tree; algorithms below are production-extracted. */
public final class DexFinderBindingHarness {
    private static final String TAG = "[test:DexFinder]";
    public final WeChatHostProfile hostProfile;
    private final ClassLoader classLoader;
    public Class<?> localMessageClass;
    public Constructor<?> localMessageCtor;
    public Method localSystemMessageMethod;
    public Method localMessageInsertMethod;
    public Method localMessageCreateTimeMethod;
    public Class<?> localMessageServiceClass;
    public Method localMessageServiceGetterMethod;
    public Method localMessageStorageGetterMethod;
    private boolean localMessageLocatorResolved;
    public int snapshotLoads;
    public boolean snapshotLoadResult;
    public int localSaves;
    public String savedLocatorVersion;

    public DexFinderBindingHarness(WeChatHostProfile profile, ClassLoader loader) {
        this.hostProfile = profile;
        this.classLoader = loader;
    }
    private boolean ensureSnapshotLoaded() {
        snapshotLoads++;
        return snapshotLoadResult;
    }
    private void saveLocalMessageCapability() {
        localSaves++;
        if (hostProfile != null) savedLocatorVersion = hostProfile.localMessageLocatorVersion;
    }
    public boolean localMessageLocatorResolvedForTest() { return localMessageLocatorResolved; }
    public void setLocalMessageLocatorResolvedForTest(boolean value) { localMessageLocatorResolved = value; }
    public boolean acceptsInsertForTest(Method method) { return isLocalMessageInsertMethod(method); }
    public boolean acceptsClockForTest(Method method) { return isLocalMessageCreateTimeMethod(method); }

    __ACTUAL_METHOD_BODIES__
}
'''.replace('__ACTUAL_METHOD_BODIES__', methods)
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(source, encoding='utf-8')


def compile_sources(javac, sources, output, classpath=None):
    command = javac + ['-encoding', 'UTF-8', '-source', '17', '-target', '17']
    if classpath:
        command += ['-classpath', str(classpath)]
    command += ['-d', str(output)] + [str(source) for source in sources]
    subprocess.run(command, check=True)


def make_invalid_fixture_sources(temporary, version, fixture_sources, shape):
    """Only mutate fixture signatures; production method bodies remain untouched."""
    root = temporary / 'invalid-sources' / version / shape
    source_root = FIXTURES / ('wx8078' if version == '8.0.78' else 'wx8080')
    message, storage, insert, clock_owner, clock_method = (
        ('e9', 'f9', 'yb', 'b41/aa.java', 'n') if version == '8.0.78'
        else ('f9', 'g9', 'Zb', 'w41/ba.java', 'o'))
    output = []
    for fixture in fixture_sources:
        relative = fixture.relative_to(source_root)
        source = fixture.read_text(encoding='utf-8')
        if relative.as_posix() == f'com/tencent/mm/storage/{storage}.java':
            original = f'public long {insert}({message} message) {{ return 1L; }}'
            if shape == 'wrong-return':
                replacement = f'public int {insert}({message} message) {{ return 1; }}'
            elif shape == 'static':
                replacement = f'public static long {insert}({message} message) {{ return 1L; }}'
            elif shape == 'abstract':
                source = source.replace(f'public class {storage}', f'public abstract class {storage}')
                replacement = f'public abstract long {insert}({message} message);'
            else:
                raise SystemExit(f'Unknown fixture shape: {shape}')
            if original not in source:
                raise SystemExit(f'Cannot mutate fixture insert signature: {fixture}')
            source = source.replace(original, replacement)
        if relative.as_posix() == clock_owner:
            original = f'public static long {clock_method}(String talker, long seconds) {{ return seconds; }}'
            if shape == 'wrong-return':
                replacement = f'public static int {clock_method}(String talker, long seconds) {{ return (int) seconds; }}'
            elif shape == 'static':
                replacement = f'public long {clock_method}(String talker, long seconds) {{ return seconds; }}'
            else:
                source = source.replace('public final class ', 'public abstract class ')
                replacement = f'public abstract long {clock_method}(String talker, long seconds);'
            if original not in source:
                raise SystemExit(f'Cannot mutate fixture clock signature: {fixture}')
            source = source.replace(original, replacement)
        if shape == 'abstract':
            source = source.replace(f'return new {storage}();', 'return null;')
        destination = root / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_text(source, encoding='utf-8')
        output.append(destination)
    return output


def main():
    for source in (PROFILE, COMPATIBILITY, HOST_SCOPE, MODULE, DEX_FINDER, SUITE):
        if not source.is_file():
            raise SystemExit(f'Missing production/test source: {source}')
    source_text = DEX_FINDER.read_text(encoding='utf-8')
    method_bodies = [(name, extract_java_method(source_text, signature)) for name, signature in METHODS]
    if 'LOCAL_MESSAGE_LOCATOR_VERSION =' in source_text:
        raise SystemExit('Unexpected single-version locator constant; expect per-profile locatorVersion')
    module_source = MODULE.read_text(encoding='utf-8')
    module_gate = extract_java_method(module_source,
                                     'public static boolean isSupportedHostVersion(')
    save_body = extract_java_method(source_text, 'private void saveLocalMessageCapability(')
    if 'hostProfile.localMessageLocatorVersion' not in save_body:
        raise SystemExit('Capability save does not use the active profile locator version')
    fixture_78 = sorted((FIXTURES / 'wx8078').rglob('*.java'))
    fixture_80 = sorted((FIXTURES / 'wx8080').rglob('*.java'))
    support = sorted(SUPPORT.rglob('*.java'))
    if not fixture_78 or not fixture_80 or not support:
        raise SystemExit('Both isolated version fixtures and reflection/logging stubs are required')

    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    java = shlex.split(os.environ.get('JAVA', 'java'))
    print('Compiling actual extracted DexFinder binding methods and both host profiles.', flush=True)
    print('Not proof of real APK mapping, ART reflection, WeChat execution, or DB persistence.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-wx8080-binding-') as temporary:
        temporary = Path(temporary)
        generated = temporary / 'generated/dev/yoo/dexkit/DexFinderBindingHarness.java'
        make_harness(method_bodies, generated)
        gate = temporary / 'generated/dev/yoo/runtime/YooModuleGateHarness.java'
        gate.parent.mkdir(parents=True)
        gate.write_text('package dev.yoo.runtime;\npublic final class YooModuleGateHarness {\n'
                        + module_gate + '\n}\n', encoding='utf-8')
        common = temporary / 'common'
        out_78 = temporary / 'wx8078'
        out_80 = temporary / 'wx8080'
        common.mkdir()
        out_78.mkdir()
        out_80.mkdir()
        compile_sources(javac, [PROFILE, COMPATIBILITY, HOST_SCOPE, SUITE, generated, gate] + support, common)
        compile_sources(javac, fixture_78, out_78, common)
        compile_sources(javac, fixture_80, out_80, common)
        invalid_root = temporary / 'invalid'
        for version, fixtures in (('8.0.78', fixture_78), ('8.0.80', fixture_80)):
            for shape in ('wrong-return', 'static', 'abstract'):
                invalid_output = invalid_root / version / shape
                invalid_output.mkdir(parents=True)
                invalid_sources = make_invalid_fixture_sources(temporary, version, fixtures, shape)
                compile_sources(javac, invalid_sources, invalid_output, common)
        subprocess.run(java + ['-cp', str(common), 'wx8080binding.ProfileContractSuite',
                               str(out_78), str(out_80), str(invalid_root), str(MODULE)], check=True)


if __name__ == '__main__':
    main()
