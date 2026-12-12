#!/usr/bin/env python3
"""Compile real ScriptReadState with counted JVM boundaries; no Gradle/network/device.

ScriptWaBridge's two read methods are extracted unchanged and executed with the real
helper. DexKit/Android/preferences/database are explicit fixtures. This proves lazy
binding, lane ownership, runtime/loader invalidation, failure/cancellation semantics
and preserved business mutations; it does not validate real host internals or ART.
"""
from pathlib import Path
import argparse
import os
import re
import runpy
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT.parent / '.dev-tools'
PRODUCTION = ROOT / 'app/src/main/java/dev/yoo/hooks/items/script'
FIXTURES = ROOT / 'scripts/tests/script_read_state'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java-home', type=Path)
    parser.add_argument('--kotlin-lib-dir', type=Path)
    args = parser.parse_args()
    suffix = '.exe' if os.name == 'nt' else ''
    java = args.java_home / 'bin' / ('java' + suffix) if args.java_home else Path(shutil.which('java') or '')
    if not java.is_file():
        raise SystemExit('Local JDK missing; supply --java-home. Nothing will be downloaded.')
    kotlin_lib = args.kotlin_lib_dir
    if kotlin_lib is None:
        compilers = sorted((TOOLS / 'gradle-user-home/wrapper/dists').glob('*/**/lib/kotlin-compiler-embeddable-*.jar'))
        kotlin_lib = compilers[-1].parent if compilers else None
    if kotlin_lib is None or not list(kotlin_lib.glob('kotlin-compiler*.jar')):
        raise SystemExit('Local Kotlin compiler missing; supply --kotlin-lib-dir. No Gradle task will run.')
    standard = sorted(kotlin_lib.glob('kotlin-stdlib-*.jar'))
    if not standard:
        raise SystemExit('Kotlin standard library missing in compiler directory')
    helper = (PRODUCTION / 'ScriptReadState.kt').read_text(encoding='utf-8')
    feature = (PRODUCTION / 'ScriptPluginFeature.kt').read_text(encoding='utf-8')
    bridge = (PRODUCTION / 'ScriptWaBridge.kt').read_text(encoding='utf-8')
    assert re.search(r'fun bind\(context: FeatureContext\)\s*\{\s*featureContext = context\s*}', helper), 'Binding must only save context'
    assert 'DexInstallScheduler.schedule' not in helper, 'Read operations must never schedule background retries'
    assert 'ScriptReadState.bind(context)' in feature and 'QuickMarkReadRuntime' not in feature
    assert 'FinderMediaDownloadSupport.install(context)' in feature, 'Script Finder support must remain installed'
    methods = []
    for name, signature in [('clearUnread', 'talker: String?'), ('clearAllUnread', '')]:
        pattern = rf'    fun {name}\({re.escape(signature)}\): Boolean \{{\n.*?\n    }}'
        match = re.search(pattern, bridge, re.S)
        assert match, f'Public read bridge signature changed: {name}'
        methods.append(match.group())
    data = runpy.run_path(str(FIXTURES / 'fixtures.py'))['KOTLIN']
    with tempfile.TemporaryDirectory(prefix='yoo-script-read-state-') as temporary:
        output = Path(temporary)
        sources = []
        for relative, text in data.items():
            target = output / 'src' / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text, encoding='utf-8')
            sources.append(target)
        contract = output / 'src/WaReadContract.kt'
        contract.write_text('package dev.yoo.hooks.items.script\nimport dev.yoo.hooks.api.core.WeChatApis\n'
                            'class WaReadContract {\nprivate val bridge = object { val hostContext = dev.yoo.tests.Environment.context.app }\n'
                            + '\n'.join(methods) + '\n}\n', encoding='utf-8')
        sources += [contract, PRODUCTION / 'ScriptReadState.kt', FIXTURES / 'ScriptReadStateTest.kt']
        classes = output / 'classes'
        classes.mkdir()
        subprocess.run([str(java), '-cp', str(kotlin_lib / '*'), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                        '-no-stdlib', '-no-reflect', '-nowarn', '-jvm-target', '17', '-classpath', str(standard[-1]),
                        '-d', str(classes)] + [str(source) for source in sources], cwd=ROOT, check=True, timeout=60)
        subprocess.run([str(java), '-cp', str(classes) + os.pathsep + str(standard[-1]),
                        'dev.yoo.hooks.items.script.ScriptReadStateTestKt'], cwd=ROOT, check=True, timeout=60)


if __name__ == '__main__':
    main()
