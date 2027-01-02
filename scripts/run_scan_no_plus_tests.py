#!/usr/bin/env python3
"""Verify the scan plugin without its home plus-menu entry; never evaluate plugin top level."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import uuid


BASELINE_SHA = 'b35a369ffea341d629111d8e0d3b3a26eba3dc7e12da8f0d5cf5d3ab23a870d3'
OPTIMIZED_SHA = '99b81a4100a37202ae92fa149306ee97278bd5ca8e9f1fc52724cded450123b1'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def without_plus(data, optimized=False):
    """Return a deletion-only projection, with every retained byte accounted for."""
    changes = []

    def literal(value, reason):
        # The supplied original has mixed LF/CRLF lines; delete the actual bytes.
        pattern = b'\r?\n'.join(re.escape(part) for part in value.encode('utf-8').split(b'\n'))
        matches = list(re.finditer(pattern, data))
        if len(matches) != 1:
            raise AssertionError('Nonunique deletion: ' + value)
        match = matches[0]
        changes.append((match.start(), match.end(), reason))

    def span(first, following, reason):
        start_token, end_token = first.encode('utf-8'), following.encode('utf-8')
        if data.count(start_token) != 1 or data.count(end_token) != 1:
            raise AssertionError('Nonunique range: ' + first)
        start = data.index(start_token)
        changes.append((start, data.index(end_token, start), reason))

    for name in ('android.util.SparseArray', 'android.widget.BaseAdapter',
                 'android.widget.PopupWindow', 'java.lang.reflect.Constructor'):
        literal('import ' + name + ';\n', 'unused menu-only import')
    if optimized:
        literal('import dev.yoo.utils.KavaReflector;\n', 'unused optimized menu-only import')
        literal('    clearPlusMenuCaches()\n', 'removed menu cache cleanup')
    span('var plusMenuId = ', 'var cachedShareFriendTargets = ', 'menu ID, host/data and metadata caches')
    literal('    hookHomePlusMenuEntry()\n    if (hookCancelled) return\n', 'menu installation and its redundant cancellation guard')
    span('void hookHomePlusMenuEntry() {', 'void unhookAny(Object handle) {', 'menu anchor lookup, build/click filters and hook callbacks')
    span('// 仅缓存 Class/Field/Constructor 元数据' if optimized else 'void appendHomePlusEntry(Object host) {',
         'Object getAnyField(Object obj, String name) {',
         'menu reflection, injection, constructors, adapter notification, popup dismissal and exclusive helpers')
    changes.sort()
    result = bytearray()
    removed, retained = [], []
    cursor = 0
    for start, end, reason in changes:
        if start < cursor:
            raise AssertionError('Overlapping deletion ranges')
        if start > cursor:
            retained.append(retained_record(data, cursor, start, len(result)))
            result.extend(data[cursor:start])
        removed.append({'first_line': data[:start].count(b'\n') + 1,
                        'last_line': data[:end].count(b'\n'), 'bytes': end - start,
                        'sha256': sha(data[start:end]), 'reason': reason})
        cursor = end
    retained.append(retained_record(data, cursor, len(data), len(result)))
    result.extend(data[cursor:])
    return bytes(result), {'deleted': removed, 'retained': retained}


def retained_record(data, start, end, output_start):
    return {'input_first_line': data[:start].count(b'\n') + 1,
            'input_last_line': data[:end].count(b'\n'),
            'input_offset': start, 'output_offset': output_start,
            'bytes': end - start, 'sha256': sha(data[start:end])}


def between(text, first, following):
    start = text.index(first)
    return text[start:text.index(following, start)]


def extracted(text):
    # Only the exact installation worker, settings/command dispatch and unload bodies
    # are evaluated. Capture, history/UI, DB and send implementations remain uncalled.
    imports = '''import android.app.Activity;
import android.os.Bundle;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import fixture.ScanNoPlusFixture;
var hookList = new ArrayList();
var hookedKeys = new HashSet();
var hookStarted = false;
var hookFinished = false;
var hookCancelled = false;
var replayMethod = null;
var replayClass = null;
var activeHistoryDialog = null;
var recordQueueLock = new Object();
var recordWriterStarted = false;
var debugLogEnabled = 1;
void log(String text) { ScanNoPlusFixture.log(text); }
Object findMemberList(Object anchors) { return ScanNoPlusFixture.findMemberList(anchors); }
void recordFromHookParam(Object param, String kind) { ScanNoPlusFixture.recordCallback(kind); }
void showHistoryDialog() { ScanNoPlusFixture.showHistory(); }
void confirmClearHistory(Object dialog) { ScanNoPlusFixture.clearHistory(); }
String getTargetTalker() { return "synthetic-talker"; }
String buildHistoryText(int count) { return "synthetic-history:" + count; }
void sendText(String talker, String text) { ScanNoPlusFixture.send(talker, text); }
void unhook(Object handle) { throw new AssertionError("Unexpected unhook fallback"); }
'''
    return (imports + between(text, 'void debugLog(String text) {', 'void onLoad() {')
            + between(text, 'void onUnload() {', 'void resolveAndHookByDexKit() {')
            + between(text, 'void resolveAndHookByDexKit() {', 'void logHookHit(String kind, Method method) {')
            + between(text, 'void hookMediaSelectMethods() {', 'void recordFromBundle(Bundle bundle, String fromText) {'))


def static_checks(baseline, optimized, candidate):
    if sha(baseline) != BASELINE_SHA or sha(optimized) != OPTIMIZED_SHA:
        raise AssertionError('Read-only input changed')
    expected, original_boundary = without_plus(baseline)
    from_optimized, optimized_boundary = without_plus(optimized, True)
    if expected != candidate or from_optimized != candidate:
        raise AssertionError('Candidate must exactly equal both deletion-only projections')
    text = candidate.decode('utf-8')
    for forbidden in ('plusMenu', 'PlusMenu', 'HomePlus', 'PlusItem', 'PlusWrapper',
                      'plus-build:', 'plus-click:', 'home-plus-', '2147483001',
                      'dyna plus config is null, we use default one', 'processOnItemClick',
                      'getSparseValue', 'findWrapperByItemId', 'dismissPopupWindowDeep',
                      'isSimpleObject', 'shouldSkipDeepScan', 'android.util.SparseArray',
                      'android.widget.BaseAdapter', 'android.widget.PopupWindow', 'KavaReflector'):
        if forbidden in text:
            raise AssertionError('Menu residue: ' + forbidden)
    required = ('void onLoad()', 'void onUnload()', 'void openSettings()',
                'boolean onClickSendBtn(String text)', 'void hookScanBundleMethods()',
                'void hookDecodeRunnableMethods()', 'void hookGalleryResultRunMethods()',
                'void hookImageResultEventMethods()', 'void hookMediaSelectMethods()',
                'void resolveReplayMethod()', 'void ensureHistoryDb()',
                'void recordFromHookParam(Object param, String kind)',
                'void showHistoryDialog()', 'boolean isIntType(Class type)',
                'Object getAnyField(Object obj, String name)')
    for declaration in required:
        if declaration not in text:
            raise AssertionError('Required declaration lost: ' + declaration)
    signatures = re.compile(r'^[A-Za-z_][A-Za-z0-9_.<>\[\]]*\s+\w+\([^\n]*\)\s*\{', re.MULTILINE)
    original_methods = signatures.findall(baseline.decode('utf-8'))
    candidate_methods = signatures.findall(text)
    return {'baseline_sha256': sha(baseline), 'optimized_sha256': sha(optimized),
            'candidate_sha256': sha(candidate), 'candidate_bytes': len(candidate),
            'candidate_lines': candidate.count(b'\n'),
            'original_boundary': original_boundary, 'optimized_boundary': optimized_boundary,
            'original_methods': len(original_methods), 'candidate_methods': len(candidate_methods),
            'deleted_declarations': [item for item in original_methods if item not in candidate_methods],
            'both_projections_identical': True, 'inserted_or_modified_bytes': 0}


def run_logged(command, run, stem, timeout):
    result = subprocess.run(command, cwd=run, encoding='utf-8', errors='replace',
                            capture_output=True, timeout=timeout)
    (run / (stem + '-stdout.txt')).write_text(result.stdout, encoding='utf-8')
    (run / (stem + '-stderr.txt')).write_text(result.stderr, encoding='utf-8')
    if result.stdout:
        print(result.stdout, end='', flush=True)
    if result.stderr:
        print(result.stderr, end='', flush=True)
    result.check_returncode()
    return result.stdout


def main():
    sys.stdout.reconfigure(encoding='utf-8')
    sys.stderr.reconfigure(encoding='utf-8')
    repo = Path(__file__).resolve().parents[1]
    workspace = repo.parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', type=Path, default=workspace / '.dev-tools/research/bot-scan-current/scan/main.java')
    parser.add_argument('--optimized', type=Path, default=workspace / '插件/扫码记录/菜单优化/源码/main.java')
    parser.add_argument('--candidate', type=Path, default=workspace / '插件/扫码记录/无加号入口/源码/main.java')
    parser.add_argument('--write-plugin', action='store_true', help='Create the candidate if it does not exist')
    parser.add_argument('--static-only', action='store_true')
    parser.add_argument('--javac', type=Path)
    parser.add_argument('--java', type=Path)
    args = parser.parse_args()
    baseline, optimized = args.baseline.read_bytes(), args.optimized.read_bytes()
    if sha(baseline) != BASELINE_SHA or sha(optimized) != OPTIMIZED_SHA:
        raise AssertionError('Read-only input hash mismatch')
    expected, _ = without_plus(baseline)
    if args.write_plugin:
        args.candidate.parent.mkdir(parents=True, exist_ok=True)
        with args.candidate.open('xb') as stream:
            stream.write(expected)
    candidate = args.candidate.read_bytes()
    record = static_checks(baseline, optimized, candidate)
    output = workspace / '.dev-tools/research/scan-no-plus'
    output.mkdir(parents=True, exist_ok=True)
    print('PASS deletion-only boundaries; candidate=' + record['candidate_sha256'], flush=True)
    (output / 'boundaries.json').write_text(json.dumps(record, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    if args.static_only:
        return

    # Use normal directories instead of private tempfile ACLs on Python 3.14/Windows.
    run = output / ('run-' + uuid.uuid4().hex[:12])
    run.mkdir()
    core, classes = run / 'core', run / 'classes'
    core.mkdir()
    classes.mkdir()
    source_root = repo / 'app/src/main/java'
    production = sorted((source_root / 'bsh').rglob('*.java'))
    production += [source_root / 'bshrs/PluginCompatibility.java', source_root / 'bshrs/PluginDataPathCompat.java',
                   source_root / 'dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java']
    production = [path for path in production if path.name not in {'BshConvertHelper.java', 'BshLoaderHelper.java'}]
    loader = repo / 'scripts/tests/classic_bsh/bsh/loader/BshLoaderHelper.java'
    core_sources = {str(path.relative_to(repo)).replace('\\', '/'): sha(path.read_bytes()) for path in production}
    frozen_core = []
    for path in [*production, loader]:
        target = run / 'source' / path.relative_to(repo)
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
        if sha(path.read_bytes()) != sha(target.read_bytes()):
            raise AssertionError('Core changed during freeze: ' + str(path))
        frozen_core.append(target)
    fixture_sources = sorted((repo / 'scripts/tests/scan_no_plus').rglob('*.java'))
    frozen_fixtures = []
    for path in fixture_sources:
        target = run / 'source' / path.relative_to(repo)
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
        frozen_fixtures.append(target)
    inputs = [args.baseline, args.optimized, args.candidate, Path(__file__).resolve(), loader, *fixture_sources]
    frozen = {str(path): sha(path.read_bytes()) for path in inputs}
    for name, data in [('baseline', baseline), ('optimized', optimized), ('candidate', candidate)]:
        (run / (name + '.bsh')).write_bytes(data)
    (run / 'worker.bsh').write_text(extracted(candidate.decode('utf-8')), encoding='utf-8')
    classpath = os.pathsep.join([str(classes), str(core)])
    jdk = workspace / '.dev-tools/jdk-21.0.10/bin'
    extension = '.exe' if os.name == 'nt' else ''
    javac = args.javac or jdk / ('javac' + extension)
    java = args.java or jdk / ('java' + extension)
    for stem, sources, target, cp in [('core', frozen_core, core, None), ('fixture', frozen_fixtures, classes, classpath)]:
        arguments = ['-encoding', 'UTF-8', '-d', str(target)]
        if cp:
            arguments += ['-cp', cp]
        arguments += list(map(str, sources))
        argfile = run / (stem + '-javac.args')
        argfile.write_text('\n'.join('"' + item.replace('\\', '/') + '"' for item in arguments), encoding='utf-8')
        run_logged([str(javac), '-J-Duser.language=en', '-J-Duser.country=US',
                    '-J-Dfile.encoding=UTF-8', '@' + str(argfile)], run, stem + '-javac', 90)
    command = [str(java), '-Dfile.encoding=UTF-8', '-Duser.language=en', '-Duser.country=US']
    for package in ('java.lang', 'java.lang.reflect', 'java.lang.ref', 'java.lang.invoke', 'java.util',
                    'java.io', 'java.security', 'java.net', 'java.nio', 'java.nio.file', 'java.nio.charset',
                    'java.util.concurrent', 'java.util.concurrent.atomic', 'java.util.concurrent.locks',
                    'java.util.regex', 'java.util.stream', 'java.util.function', 'java.math', 'jdk.internal.loader'):
        command += ['--add-opens', 'java.base/' + package + '=ALL-UNNAMED']
    command += ['-cp', classpath, 'fixture.ScanNoPlusFixture',
                *[str(run / (name + '.bsh')) for name in ('baseline', 'optimized', 'candidate', 'worker')]]
    print('FREEZE fresh_core_sources=' + str(len(production)) + ' run=' + str(run), flush=True)
    stdout = run_logged(command, run, 'fixture', 90)
    if any(sha(Path(path).read_bytes()) != digest for path, digest in frozen.items()):
        raise AssertionError('Input changed during verification')
    if any(sha((repo / name).read_bytes()) != digest for name, digest in core_sources.items()):
        raise AssertionError('Production core changed during verification')
    record.update({'status': 'PASS', 'run': str(run), 'core_sources': core_sources,
                   'inputs': frozen, 'stdout': stdout.splitlines(),
                   'scope': ['All three complete scripts parsed only with fresh production Classic core',
                             'Exact extracted installation worker, hook installer and dispatch/unload bodies evaluated',
                             'Synthetic Android and Xposed, member lookup, history UI, capture and send boundaries',
                             'Original onLoad/top-level/capture/history/DB/send implementations never executed',
                             'No user data, network, Android device, APK build or device performance measurement']})
    for target in (run / 'validation.json', output / 'validation.json'):
        target.write_text(json.dumps(record, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    (output / 'latest-run.txt').write_text(str(run) + '\n', encoding='utf-8')
    print('PASS inputs unchanged; validation=' + str(run / 'validation.json'), flush=True)


if __name__ == '__main__':
    main()
