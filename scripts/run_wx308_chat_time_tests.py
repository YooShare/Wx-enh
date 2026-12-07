#!/usr/bin/env python3
"""Offline complete chat-time source regressions and optional read-only 78/80 APK evidence.

Uses only cached JDK/Kotlin compiler, Android SDK and DexKit Java API. No Gradle,
APK build/signing, host execution, plugins, chats, network or source-tree outputs.
"""
from pathlib import Path
import argparse
import importlib.util
import os
import subprocess
import sys
import uuid
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT.parent / '.dev-tools'
TESTS = ROOT / 'scripts/tests/wx308_chat_time'
PROD = ROOT / 'app/src/main/java/dev/yoo'


def load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def put(base, name, content):
    path = base / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding='utf-8', newline='\n')
    return path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--verify-apks', action='store_true')
    options = parser.parse_args()
    scratch = TOOLS / 'research/wx308' / ('chat-time-tests-' + uuid.uuid4().hex[:12])
    scratch.mkdir(parents=True)
    java_home = Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    java, javac = [str(java_home / ('bin/' + name + ('.exe' if os.name == 'nt' else '')))
                   for name in ('java', 'javac')]
    cached = sorted((TOOLS / 'gradle-user-home').glob('wrapper/dists/**/lib/kotlin-compiler-embeddable-*.jar'))
    if not cached:
        raise SystemExit('Cached Kotlin compiler missing; no download attempted')
    lib = cached[-1].parent
    compiler = list(lib.glob('kotlin*.jar')) + list(lib.glob('annotations*.jar')) + list(lib.glob('trove4j*.jar'))
    runtime = list(lib.glob('kotlin-stdlib-*.jar')) + list(lib.glob('annotations*.jar'))
    android_candidates = sorted((TOOLS / 'android-sdk/platforms').glob('*/android.jar'))
    if not android_candidates:
        raise SystemExit('Cached Android SDK missing; no download attempted')
    android = android_candidates[-1]
    dexjar = scratch / 'dexkit.jar'
    with zipfile.ZipFile(ROOT / 'app/libs/dexkit-2.2.0-76551eb-idle.aar') as aar:
        dexjar.write_bytes(aar.read('classes.jar'))
    boundaries = load('chat_time_boundaries', TESTS / 'boundaries.py')
    support = [put(scratch / 'support', name, text) for name, text in boundaries.SUPPORT.items()]
    fake_dexkit = [put(scratch / 'support', name, text) for name, text in boundaries.DEXKIT.items()]
    xposed = [PROD / 'compat/xposed/XC_MethodHook.java', PROD / 'compat/xposed/callbacks/XCallback.java']
    production = sorted((PROD / 'hooks/items/chattime').glob('*.kt')) + [
        PROD / 'dexkit/DexCacheIdentity.kt', PROD / 'dexkit/DexMethodCache.kt',
        PROD / 'hooks/core/DexInstallScheduler.kt', PROD / 'hooks/core/HookRegistry.kt',
        PROD / 'ui/FeatureSettingsProvider.kt', PROD / 'ui/SimpleFeatureSettingsProvider.kt']
    env = dict(os.environ, TMP=str(scratch), TEMP=str(scratch))

    def run(command):
        subprocess.run(command, check=True, timeout=180, cwd=scratch, env=env)

    def compile_to(out, java_sources, cp_extra, with_tests):
        out.mkdir()
        cp = os.pathsep.join(map(str, [out, dexjar] + cp_extra + runtime))
        run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-cp', cp,
             '-d', str(out)] + list(map(str, java_sources)))
        command = [java, '-Xmx640m', '-Djava.io.tmpdir=' + str(scratch), '-cp',
                   os.pathsep.join(map(str, compiler)), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                   '-no-stdlib', '-no-reflect', '-nowarn', '-jvm-target', '17', '-classpath', cp,
                   '-d', str(out)] + list(map(str, production))
        if with_tests:
            command.append(str(TESTS / 'ChatTimeSuite.kt'))
        run(command)
        return cp

    cp = compile_to(scratch / 'classes', support + fake_dexkit + xposed, [], True)
    run([java, '-Djava.io.tmpdir=' + str(scratch), '-cp', cp,
         'dev.yoo.hooks.items.chattime.ChatTimeSuiteKt'])
    real_support = [p for p in support if not p.relative_to(scratch / 'support').as_posix().startswith('android/')]
    compile_to(scratch / 'real-api-classes', real_support + xposed, [android], False)
    print('Complete production chat-time + actual scheduler/cache/registry compile against cached Android/DexKit ABI: PASS', flush=True)
    if options.verify_apks:
        verifier = load('chat_time_apk_contract', TESTS / 'apk_contract.py')
        verifier.verify(ROOT, scratch)
    print('Temporary outputs: ' + str(scratch), flush=True)


if __name__ == '__main__':
    main()
