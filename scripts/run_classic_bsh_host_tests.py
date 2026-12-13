#!/usr/bin/env python3
"""Evaluate every production plugin global and callback wrapper with the classic interpreter.

Run scripts/run_classic_bsh_tests.py first. Android, WeChat and network receivers are
synthetic boundaries; no installed plugin is executed and no network is contacted.
"""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import textwrap

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build/classic-bsh-host-tests'
RUNTIME = ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt'
BASELINE = '495ab97284436de4cc25d67cce4be69d2b4fc3e1'
DECL = re.compile(r'^\s*(void|boolean|Object|String|Class|ClassLoader|Set|int|float|long|Map|List|Method|Constructor|Field|android\.app\.Activity)\s+([A-Za-z_]\w*)\s*\(([^)]*)\)\s*\{', re.M)


def template(text):
    start = text.index('private fun newInterpreter(')
    match = re.search(r'\beval\(\s*"""(.*?)"""\.trimIndent\(\)\s*\)', text[start:], re.S)
    if match is None:
        raise ValueError('Actual Runtime bootstrap was not found')
    return textwrap.dedent(match.group(1)).strip()


def declarations(source):
    values = []
    for ret, name, parameters in DECL.findall(source):
        params = [p.strip().rsplit(' ', 1)[0] for p in parameters.split(',')] if parameters.strip() else []
        values.append(ret.split('.')[-1] + '|' + name + '|' + ','.join(p.split('.')[-1] for p in params))
    return values


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    current = RUNTIME.read_text(encoding='utf-8')
    baseline = subprocess.run(['git', 'show', BASELINE + ':app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt'],
                              cwd=ROOT, capture_output=True, encoding='utf-8', check=True).stdout
    body = template(current)
    inventory = declarations(body)
    if len(inventory) != 282 or inventory != declarations(template(baseline)):
        raise ValueError('Global declarations changed from the exact v4.0.1 baseline')
    print('PASS all 282 declaration signatures match the exact v4.0.1 baseline', flush=True)
    (OUT / 'template.bsh').write_text(body, encoding='utf-8')
    (OUT / 'signatures.txt').write_text('\n'.join(inventory), encoding='utf-8')
    part = current[current.index('private fun callbackWrapper('):current.index('private fun resolvePluginFile(')]
    wrappers = dict(re.findall(r'^\s*"(\w+)"\s*->\s*"([^"\n]+)"\s*$', part, re.M))
    if len(wrappers) != 12:
        raise ValueError('Production callback wrapper inventory changed')
    (OUT / 'wrappers').mkdir(exist_ok=True)
    for name, code in wrappers.items():
        (OUT / 'wrappers' / (name + '.bsh')).write_text(code.replace('$methodName', 'fixtureHandler'), encoding='utf-8')

    sources = [ROOT / 'scripts/tests/classic_bsh_host/ClassicHostFixture.java',
               ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/engine/ClassicPluginEnvironment.java',
               ROOT / 'app/src/main/java/me/hd/wauxv/plugin/api/callback/PluginCallBack.java']
    owners = re.findall(r'^\s*import\s+([\w.]+)\s*;', body, re.M)
    owners += ['android.app.Activity', 'org.json.JSONObject']
    for owner in owners:
        if owner.startswith(('java.', 'javax.')) or owner == 'me.hd.wauxv.plugin.api.callback.PluginCallBack':
            continue
        package, name = owner.rsplit('.', 1)
        target = OUT / 'stubs' / (owner.replace('.', '/') + '.java')
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text('package ' + package + '; public class ' + name + ' {}\n', encoding='utf-8')
        sources.append(target)
    classes = OUT / 'classes'
    classes.mkdir(exist_ok=True)
    core = ROOT / 'build/classic-bsh-tests/jvm'
    if not (core / 'bsh/Interpreter.class').is_file():
        raise ValueError('Run scripts/run_classic_bsh_tests.py before this host fixture')
    classpath = os.pathsep.join([str(classes), str(core)])
    arguments = ['-encoding', 'UTF-8', '-cp', classpath, '-d', str(classes), *map(str, sources)]
    argfile = OUT / 'javac.args'
    argfile.write_text('\n'.join('"' + value.replace('\\', '/') + '"' for value in arguments), encoding='utf-8')
    subprocess.run(['javac', '@' + str(argfile)], check=True, cwd=OUT)
    command = ['java']
    # Desktop JDK module boundaries only; Android does not use these switches.
    for package in ('java.lang', 'java.lang.reflect', 'java.lang.ref', 'java.lang.invoke', 'java.util',
                    'java.io', 'java.security', 'java.net', 'java.nio', 'java.nio.file', 'java.nio.charset',
                    'java.util.concurrent', 'java.util.concurrent.atomic', 'java.util.concurrent.locks',
                    'java.util.regex', 'java.util.stream', 'java.util.function', 'java.math', 'jdk.internal.loader'):
        command += ['--add-opens', 'java.base/' + package + '=ALL-UNNAMED']
    command += ['-cp', classpath, 'ClassicHostFixture', str(OUT / 'template.bsh'),
                str(OUT / 'wrappers'), str(OUT / 'signatures.txt')]
    subprocess.run(command, check=True, cwd=OUT, timeout=60)
    record = {'status': 'PASS', 'global_declarations': 282, 'baseline': BASELINE, 'callback_wrappers': 12,
              'runtime_sha256': hashlib.sha256(RUNTIME.read_bytes()).hexdigest(),
              'boundaries': ['host/Android/WeChat receivers are synthetic',
                             'actual production classic parser/AST/interpreter/bootstrap code',
                             'no real device or network']}
    (OUT / 'validation.json').write_text(json.dumps(record, ensure_ascii=False, indent=2), encoding='utf-8')


if __name__ == '__main__':
    main()
