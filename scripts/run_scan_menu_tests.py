#!/usr/bin/env python3
"""Run extracted scan-menu methods on the production Classic core and synthetic Android objects.

The original plugin top level is never evaluated. Baseline instrumentation changes only
reflection calls to transparent counters; optimized source calls the same counters via
the synthetic KavaReflector API boundary. Neither mode accesses user data or a network.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def between(text, start, end):
    begin = text.index(start)
    return text[begin:text.index(end, begin)]


def extracted(text, instrument):
    imports = """import android.util.SparseArray;
import android.widget.BaseAdapter;
import android.widget.AdapterView;
import android.widget.PopupWindow;
import android.content.Context;
import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import dev.yoo.utils.KavaReflector;
import fixture.MenuProbe;
import fixture.ScanMenuFixture;
var hookList = new ArrayList();
var hookedKeys = new HashSet();
void debugLog(String text) { ScanMenuFixture.log(text); }
void showHistoryDialog() { ScanMenuFixture.showDialog(); }
"""
    declarations = between(text, 'var plusMenuId = ', 'var cachedShareFriendTargets = ')
    click = between(text, 'boolean hookPlusMenuClickOnce(Method method) {', 'void unhookAny(Object handle) {')
    menu = between(text, '// 仅缓存 Class/Field/Constructor 元数据' if '// 仅缓存 Class/Field/Constructor 元数据' in text
                   else 'void appendHomePlusEntry(Object host) {', 'void tryDismissPlusMenu(Object helper) {')
    helpers = between(text, 'void tryDismissPlusMenu(Object helper) {', 'int codeTypeFromName(String name) {')
    integer = between(text, 'boolean isIntType(Class type) {', 'int replaySceneFromSource(int source) {')
    body = imports + declarations + click + menu + helpers + integer
    if instrument:
        body = body.replace('cls.getDeclaredFields()', 'MenuProbe.fields(cls)')
        body = body.replace('sampleItem.getClass().getDeclaredConstructors()', 'MenuProbe.constructors(sampleItem.getClass())')
        body = body.replace('sampleWrapper.getClass().getDeclaredConstructors()', 'MenuProbe.constructors(sampleWrapper.getClass())')
        body = re.sub(r'\bf\.get\((obj|wrapper|item)\)', r'MenuProbe.read(f, \1)', body)
    return body


def main():
    repo = Path(__file__).resolve().parents[1]
    workspace = repo.parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--baseline', type=Path, default=workspace / '.dev-tools/research/bot-scan-current/scan/main.java')
    parser.add_argument('--optimized', type=Path, default=workspace / '插件/扫码记录/菜单优化/源码/main.java')
    args = parser.parse_args()
    if sha(args.baseline) != 'b35a369ffea341d629111d8e0d3b3a26eba3dc7e12da8f0d5cf5d3ab23a870d3':
        raise RuntimeError('The original scan 1.1.5 baseline changed')
    output = workspace / '.dev-tools/research/classic-test3-menu'
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix='run-', dir=output))
    source_root = repo / 'app/src/main/java'
    production = sorted((source_root / 'bsh').rglob('*.java'))
    production += [source_root / 'bshrs/PluginCompatibility.java',
                   source_root / 'bshrs/PluginDataPathCompat.java',
                   source_root / 'dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java']
    loader = repo / 'scripts/tests/classic_bsh/bsh/loader/BshLoaderHelper.java'
    core_sources = {str(path.relative_to(repo)).replace('\\', '/'): sha(path) for path in production}
    core = run / 'core'
    core.mkdir()
    frozen_core = []
    for path in [*production, loader]:
        if path in {source_root / 'bsh/loader/BshConvertHelper.java', source_root / 'bsh/loader/BshLoaderHelper.java'}:
            continue
        target = run / 'source' / path.relative_to(repo)
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, target)
        frozen_core.append(target)
        if sha(path) != sha(target):
            raise RuntimeError('Core changed during freeze: ' + str(path))
    fixtures = sorted((repo / 'scripts/tests/scan_menu').rglob('*.java'))
    inputs = [args.baseline, args.optimized, Path(__file__).resolve(), *fixtures]
    frozen = {str(path): sha(path) for path in inputs}
    (run / 'baseline.bsh').write_text(extracted(args.baseline.read_text(encoding='utf-8'), True), encoding='utf-8')
    (run / 'optimized.bsh').write_text(extracted(args.optimized.read_text(encoding='utf-8'), False), encoding='utf-8')
    classes = run / 'classes'
    classes.mkdir()
    classpath = os.pathsep.join([str(classes), str(core)])
    jdk = workspace / '.dev-tools/jdk-21.0.10/bin'
    executable = '.exe' if os.name == 'nt' else ''
    arguments = ['-encoding', 'UTF-8', '-cp', classpath, '-d', str(classes), *map(str, fixtures)]
    argfile = run / 'javac.args'
    argfile.write_text('\n'.join('"' + value.replace('\\', '/') + '"' for value in arguments), encoding='utf-8')
    core_argfile = run / 'core-javac.args'
    core_arguments = ['-encoding', 'UTF-8', '-d', str(core), *map(str, frozen_core)]
    core_argfile.write_text('\n'.join('"' + value.replace('\\', '/') + '"' for value in core_arguments), encoding='utf-8')
    print('FREEZE script_sha256=' + frozen[str(args.optimized)] + ' core=' + str(core) + ' run=' + str(run), flush=True)
    subprocess.run([str(jdk / ('javac' + executable)), '@' + str(core_argfile)], cwd=run, check=True, timeout=90)
    subprocess.run([str(jdk / ('javac' + executable)), '@' + str(argfile)], cwd=run, check=True, timeout=60)
    command = [str(jdk / ('java' + executable))]
    for package in ('java.lang', 'java.lang.reflect', 'java.lang.ref', 'java.lang.invoke', 'java.util',
                    'java.io', 'java.security', 'java.net', 'java.nio', 'java.nio.file', 'java.nio.charset',
                    'java.util.concurrent', 'java.util.concurrent.atomic', 'java.util.concurrent.locks',
                    'java.util.regex', 'java.util.stream', 'java.util.function', 'java.math', 'jdk.internal.loader'):
        command += ['--add-opens', 'java.base/' + package + '=ALL-UNNAMED']
    command += ['-cp', classpath, 'fixture.ScanMenuFixture', str(run / 'baseline.bsh'), str(run / 'optimized.bsh'),
                str(classes / 'fixture/LoaderItem.class')]
    result = subprocess.run(command, cwd=run, encoding='utf-8', capture_output=True, timeout=120)
    (run / 'stdout.txt').write_text(result.stdout, encoding='utf-8')
    (run / 'stderr.txt').write_text(result.stderr, encoding='utf-8')
    print(result.stdout, end='', flush=True)
    if result.stderr:
        print(result.stderr, end='', flush=True)
    result.check_returncode()
    if any(sha(Path(path)) != value for path, value in frozen.items()):
        raise RuntimeError('Fixture or plugin source changed during verification')
    if any(sha(repo / name) != value for name, value in core_sources.items()):
        raise RuntimeError('Production core changed during verification')
    record = {'status': 'PASS', 'baseline_sha256': sha(args.baseline), 'optimized_sha256': sha(args.optimized),
              'core_classes': str(core), 'core_sources': core_sources, 'inputs': frozen,
              'stdout': result.stdout.splitlines(), 'scope': ['Exact extracted menu and click bodies',
               'Baseline reflection counters are transparent instrumentation', 'Synthetic Android/KavaReflector boundary',
               'Production Classic interpreter', 'No plugin initialization, database, network or device timing']}
    (run / 'validation.json').write_text(json.dumps(record, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    (output / 'latest-run.txt').write_text(str(run) + '\n', encoding='utf-8')
    (output / 'validation.json').write_text(json.dumps(record, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('PASS frozen inputs unchanged; validation=' + str(run / 'validation.json'), flush=True)


if __name__ == '__main__':
    main()
