#!/usr/bin/env python3
"""Focused offline complete-Hook outgoing-mention settle regression.

Uses the full current ScriptMessageHook.kt unchanged, and inserts only the exact
captureHandleMsgDispatch/prepareHandleMsgSnapshot members into a same-FQN synthetic
Runtime host. Real Store, DatabaseApi.query/cursorValue, Reader, model, bean, bridge,
interpreter and an explicitly supplied existing HOST Rust JNI library execute.
Eight finite groups cover the observed stale-snapshot/richer-same-row relation,
soft 1500ms timing, native callback inventory, shared prepare, unchanged controls,
no-data/no-retry and generation cancellation. All rows and scripts are synthetic.

No Gradle/Rust build, network, installed plugins, phone, user configuration, keys,
prebuilt app classes or external working-directory fixtures. JVM compilation uses
local cached Kotlin jars only. Temporary output is isolated outside the repository;
source, fixture, helper and native inputs are hash-checked read-only. This does NOT
establish Android ART, SQLite transaction timing, a general 1500ms guarantee, Code41
acceptance or a device fix; it does not authorize a Code42 build.

Run from any directory:
  python3 scripts/run_outgoing_mention_settle_tests.py --native-library /absolute/path/to/host/libbsh_rs.so
"""
from pathlib import Path
import argparse
import hashlib
import os
import re
import shlex
import subprocess
import sys
import tempfile

# Read-only imports must not create/update scripts/__pycache__ in the checkout.
sys.dont_write_bytecode = True
from run_message_source_compat_tests import BOUNDARIES
from run_mutable_array_compat_tests import PRODUCTION, ANDROID_CLASS_DEFINER
from run_script_callback_error_tests import kotlin_dependencies, member
from run_shengtu_bot_compat_tests import EVENTS, OBSERVED

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/outgoing_mention_settle'
BASE = ROOT / 'app/src/main/java/dev/yoo'
HOOK = BASE / 'hooks/items/script/ScriptMessageHook.kt'
RUNTIME = BASE / 'hooks/items/script/ScriptPluginRuntime.kt'
DATABASE = BASE / 'hooks/api/runtime/WeChatDatabaseApi.java'
STORE = BASE / 'hooks/api/message/WeChatMessageStoreApi.java'
READER = STORE.parent / 'MessageSourceReader.java'
MODEL = BASE / 'hooks/api/model'
BEAN = BASE / 'hooks/items/script/ScriptMessageBean.kt'
CAPTURE = 'fun captureHandleMsgDispatch(msgInfoBean: ScriptMessageBean): Runnable?'
PREPARE = 'private fun prepareHandleMsgSnapshot(msgInfoBean: ScriptMessageBean): ScriptMessageBean'
QUERY = 'public List<Map<String, Object>> query(String sql, String[] args)'
CURSOR_VALUE = 'private Object cursorValue(Cursor cursor, int index)'


def exact_member(text, declaration):
    if text.count(declaration) != 1:
        raise AssertionError('Production member is missing or ambiguous: ' + declaration)
    return member(text, declaration)


def substitute(text, marker, body):
    if text.count(marker) != 1:
        raise AssertionError('Fixture insertion marker is missing or ambiguous')
    return text.replace(marker, body)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def combined(paths, expected):
    result = hashlib.sha256()
    for path in sorted(paths):
        label = str(path.relative_to(ROOT)) if path.is_relative_to(ROOT) else path.name
        result.update(label.encode('utf-8') + b'\0' + expected[path].encode('ascii') + b'\n')
    return result.hexdigest()


def checked_run(command, stage, timeout, stdout_pass=False):
    """Do not echo commands, native paths, synthetic scripts, rows or JNI error values."""
    try:
        result = subprocess.run(command, check=False, timeout=timeout, capture_output=True, text=True,
                                encoding='utf-8', errors='replace')
    except subprocess.TimeoutExpired as error:
        raise RuntimeError(stage + ' exceeded its finite timeout') from error
    if result.returncode:
        if stage != 'native-suite':
            # Compilation diagnostics contain only repo/synthetic fixture source, never user data.
            print((result.stdout + result.stderr)[-16000:], file=sys.stderr)
        else:
            # Print assertion labels/stack locations only, not nested JNI error text or message values.
            labels = re.findall(r'(?m)^(?:Exception in thread "[^"]+" )?java\.lang\.AssertionError: ([^\n]+)',
                                result.stderr)
            for label in labels[:3]:
                if re.fullmatch(r'[A-Za-z0-9 ._:/()=-]{1,180}', label):
                    print('ASSERTION: ' + label, file=sys.stderr)
            frames = re.findall(r'(?m)^\s+at outgoingmentionsettle\.[^\n]+', result.stderr)
            for frame in frames[:8]:
                print(frame.strip(), file=sys.stderr)
        raise RuntimeError(stage + ' failed with exit code ' + str(result.returncode))
    if stdout_pass:
        lines = result.stdout.splitlines()
        passed = [line for line in lines if re.fullmatch(
            r'PASS outgoing-mention-settle groups=8 finiteCases=18 assertions=[0-9]+ producerEmits=[0-9]+'
            r' callbackThread=YooScriptMessage timerMainLike=true', line)]
        if len(passed) != 1:
            raise AssertionError('Native suite did not return its finite summary')
        return passed[0]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--native-library', required=True,
                        help='Explicit existing host-compatible JNI library; never built or downloaded')
    args = parser.parse_args()
    native = Path(args.native_library).resolve(strict=True)
    if not native.is_file():
        raise RuntimeError('Native library must be an existing regular file')

    production_java = [ROOT / name for name in PRODUCTION]
    production_java += sorted((BASE / 'hooks/items/script/engine/preprocess').glob('*.java'))
    production_java += [ANDROID_CLASS_DEFINER, ROOT / 'app/src/main/java/me/hd/wauxv/data/bean/MsgInfoBean.java']
    production_kt = [MODEL / 'WeChatMessage.kt', MODEL / 'WeChatMessageTypes.kt', MODEL / 'DatabaseChange.kt', BEAN, HOOK]
    helpers = [ROOT / ('scripts/' + name) for name in (
        'run_message_source_compat_tests.py', 'run_mutable_array_compat_tests.py',
        'run_script_callback_error_tests.py', 'run_notice_fix_tests.py', 'run_shengtu_bot_compat_tests.py')]
    fixtures = sorted(path for path in FIXTURES.rglob('*') if path.is_file())
    sources = sorted(set(production_java + production_kt + [RUNTIME, DATABASE, STORE, READER]))
    all_inputs = sorted(set(sources + fixtures + helpers + [Path(__file__).resolve(), native]))
    expected = {path: digest(path) for path in all_inputs}
    for path in fixtures:
        path.read_text(encoding='utf-8', errors='strict')

    runtime_text = RUNTIME.read_text(encoding='utf-8')
    database_text = DATABASE.read_text(encoding='utf-8')
    runtime_host = (FIXTURES / 'Runtime.kt.in').read_text(encoding='utf-8')
    runtime_host = substitute(runtime_host, '/*__PRODUCTION_CAPTURE__*/', exact_member(runtime_text, CAPTURE))
    runtime_host = substitute(runtime_host, '/*__PRODUCTION_PREPARE__*/', exact_member(runtime_text, PREPARE))
    database_host = (FIXTURES / 'DatabaseBoundary.java.in').read_text(encoding='utf-8')
    database_host = substitute(database_host, '/*__PRODUCTION_QUERY__*/', exact_member(database_text, QUERY))
    database_host = substitute(database_host, '/*__PRODUCTION_CURSOR_VALUE__*/', exact_member(database_text, CURSOR_VALUE))

    compiler, libraries = kotlin_dependencies()
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    print('Offline synthetic complete Hook -> exact capture/prepare -> actual Store/query/Cursor/Reader/model/bean -> existing Rust JNI.', flush=True)
    try:
        with tempfile.TemporaryDirectory(prefix='outgoing-mention-settle-') as temporary:
            directory = Path(temporary)
            classes = directory / 'classes'
            classes.mkdir()

            def put(name, text):
                path = directory / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding='utf-8')
                return path

            boundaries = dict(BOUNDARIES)
            boundaries['android/database/Cursor.java'] = (FIXTURES / 'Cursor.java').read_text(encoding='utf-8')
            boundaries['dev/yoo/hooks/api/runtime/WeChatDatabaseApi.java'] = database_host
            for name in ('Looper', 'Handler', 'SystemClock'):
                boundaries['android/os/' + name + '.java'] = (FIXTURES / (name + '.java')).read_text(encoding='utf-8')
            # Existing unused KavaReflector boundary throws if invoked. Store enrichment has no reflection probe.
            foundation = [put('stubs/' + name, body) for name, body in boundaries.items()]
            classpath = os.pathsep.join(map(str, [classes] + libraries))
            javac_options = ['--release', '17', '-encoding', 'UTF-8', '-cp', classpath, '-d', str(classes)]
            checked_run(javac + javac_options + list(map(str, foundation + production_java)), 'java-foundation', 90)

            kotlin_fixtures = [
                put('stubs/dev/yoo/event/Events.kt', EVENTS),
                put('stubs/dev/yoo/hooks/api/message/WeChatMessageObserveApi.kt', OBSERVED),
                put('stubs/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt', runtime_host),
            ]
            for name, package in (
                ('WeChatApis.kt', 'dev/yoo/hooks/api/core'),
                ('SyntheticMessageChanges.kt', 'dev/yoo/hooks/api/message'),
                ('FeatureContext.kt', 'dev/yoo/hooks/core'),
                ('FinderMediaDownloadSupport.kt', 'dev/yoo/hooks/items/shortvideo'),
                ('HLog.kt', 'dev/yoo/utils'),
            ):
                kotlin_fixtures.append(put('stubs/' + package + '/' + name,
                                           (FIXTURES / name).read_text(encoding='utf-8')))
            checked_run(java + ['-Xmx384m', '-cp', os.pathsep.join(map(str, compiler)),
                        'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                        '-jvm-target', '17', '-classpath', classpath, '-d', str(classes)]
                        + list(map(str, production_kt + kotlin_fixtures + [STORE, READER])), 'kotlin-full-hook', 90)
            checked_run(javac + javac_options + list(map(str, [STORE, READER,
                        FIXTURES / 'OutgoingMentionSettleSuite.java'])), 'java-store-and-suite', 90)
            summary = checked_run(java + ['-Xcheck:jni', '-Xmx256m', '-cp', classpath,
                        'outgoingmentionsettle.OutgoingMentionSettleSuite', str(native),
                        str(FIXTURES / 'callback.bsh')], 'native-suite', 120, stdout_pass=True)
    finally:
        changed = [path for path, value in expected.items() if digest(path) != value]
        if changed:
            # Parent and child coordinate a fixed read-only window; any concurrent edit is a hard failure.
            raise AssertionError('Read-only input hash changed during regression; input count=' + str(len(changed)))
    print(summary, flush=True)
    print('READONLY_HASH source_sha256=' + combined(sources, expected)
          + ' fixture_sha256=' + combined(fixtures, expected)
          + ' helper_sha256=' + combined(helpers + [Path(__file__).resolve()], expected)
          + ' native_sha256=' + expected[native] + ' inputFiles=' + str(len(all_inputs)), flush=True)
    print('Boundary: synthetic clock/initial ChangeApi snapshot/DB wrapper/account/plugin-map/locks/logging; '
          'not ART, transaction chronology, a universal 1500ms bound, or device acceptance. No Gradle/Rust build or network.', flush=True)


if __name__ == '__main__':
    main()
