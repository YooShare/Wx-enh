#!/usr/bin/env python3
"""Offline contracts and actual feature runtime regression, plus real DexKit ABI typecheck.

Only synthetic host boundaries run. Never runs Gradle, an APK, WeChat, signing or a network tool.
Temporary evidence stays in the caller's .dev-tools/research/wx308/game-status-* directory.
"""
from pathlib import Path
import importlib.util
import os
import subprocess
import sys
import tempfile
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
PROD = ROOT / 'app/src/main/java/dev/yoo'
FIXTURES = ROOT / 'scripts/tests/wx308_game_status'
TOOLS = ROOT.parent / '.dev-tools'


def put(root, name, text):
    path = root / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf-8', newline='\n')
    return path


def run(command):
    subprocess.run(list(map(str, command)), check=True, timeout=150)


def source_contracts():
    game = (PROD / 'hooks/items/gameemoji/GameEmojiFeature.kt').read_text(encoding='utf-8')
    status = (PROD / 'hooks/items/statuslimit/StatusTextLimitFeature.kt').read_text(encoding='utf-8')
    for source in (game, status):
        assert 'DexInstallScheduler.schedule(' in source
        assert 'throw CancellationException(' in source
        assert 'Thread.sleep' not in source and 'AlertDialog' not in source
    assert 'found.task?.let' in game and 'senderHook(found, task = true)' in game
    assert 'desired.set(Desired(pending.game, copy))' in game
    assert 'GameEmojiSendToken' in game and 'request.token.claim()' in game
    assert 'VoiceForwardMiuixDialog.showChoices(' in game and 'onActivityDestroyed' in game
    assert 'if (manager) it[0] = context.hostContext().applicationContext' in game
    assert 'hooks.forEach(registry::unhook); hooks.clear(); binding = null' in game
    assert 'found.nativeResult(game, value)' in game
    assert 'param.getObjectExtra(RESTORE)' in status and 'restore.binding.limit' in status
    assert 'declaredFields(activity' not in status and 'InputFilter' not in status
    for name in ('GameEmojiLocator.kt', 'StatusTextLocator.kt'):
        source = (PROD / 'dexkit' / name).read_text(encoding='utf-8')
        assert 'DexMethodCache.runtimeKey(' in source and '.SCHEMA' in source
        assert 'isInDexKitTask()' in source and 'key(context) != expectedKey' in source
        assert 'singleOrNull()' in source and 'DexInstallScheduler.rethrowIfCancelled' in source
        assert '.edit().clear().putString("runtime", expectedKey)' in source
        assert 'WX_8078' not in source and 'WX_8080' not in source
    contract = (PROD / 'compat/GameEmojiContract.java').read_text(encoding='utf-8')
    assert 'copyNativeResult' in contract and 'values[i] = read(original, FIELDS[i])' in contract
    assert 'result.size' not in contract and 'new Result(1, "1 点", "da1c289d4e363f3ce1ff36538903b92f", "dice_1.png")' in contract
    print('Game/status source ownership, scope, runtime-key and cancellation contracts: PASS', flush=True)


def main():
    source_contracts()
    spec = importlib.util.spec_from_file_location('wx308_game_status_boundaries', FIXTURES / 'boundaries.py')
    boundary = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(boundary)
    jhome = Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    java = jhome / ('bin/java.exe' if os.name == 'nt' else 'bin/java')
    javac = jhome / ('bin/javac.exe' if os.name == 'nt' else 'bin/javac')
    compilers = sorted((TOOLS / 'gradle-user-home').glob('wrapper/dists/**/lib/kotlin-compiler-embeddable-*.jar'))
    if not compilers:
        raise SystemExit('Existing offline Kotlin compiler required; no download attempted')
    lib = compilers[-1].parent
    compiler = list(lib.glob('kotlin*.jar')) + list(lib.glob('annotations*.jar')) + list(lib.glob('trove4j*.jar'))
    stdlib = list(lib.glob('kotlin-stdlib-*.jar')) + list(lib.glob('annotations*.jar'))
    research = TOOLS / 'research/wx308'
    research.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='game-status-tests-', dir=research) as temp:
        temp = Path(temp)
        classes = temp / 'classes'
        classes.mkdir()
        sources = [put(temp / 'java', name, text) for name, text in boundary.JAVA.items()]
        contracts = [PROD / 'compat/GameEmojiContract.java', PROD / 'compat/GameEmojiSendToken.java', PROD / 'compat/StatusTextContract.java']
        cp = os.pathsep.join(map(str, [classes] + stdlib))
        run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-d', classes] + sources + contracts + [FIXTURES / 'GameStatusContracts.java'])
        run([java, '-cp', cp, 'GameStatusContracts'])
        kotlin = [put(temp / 'kotlin', name, text) for name, text in boundary.KOTLIN.items()]
        production = list((PROD / 'hooks/items/gameemoji').glob('*.kt')) + list((PROD / 'hooks/items/statuslimit').glob('*.kt'))
        command = [java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                   '-no-stdlib', '-no-reflect', '-nowarn', '-jvm-target', '17', '-classpath', cp, '-d', classes]
        run(command + kotlin + production + [FIXTURES / 'GameStatusRuntime.kt'])
        run([java, '-cp', cp, 'GameStatusRuntimeKt'])
        # Independent API compile: complete production locators against the project's actual DexKit AAR.
        with zipfile.ZipFile(ROOT / 'app/libs/dexkit-2.2.0-76551eb.aar') as aar:
            dexjar = temp / 'dexkit.jar'
            dexjar.write_bytes(aar.read('classes.jar'))
        real_java = temp / 'real-java'
        real_java.mkdir()
        # Do not let test locator classes leak into this phase.
        real_sources = [p for p in sources if '/dev/yoo/compat/xposed/' not in p.as_posix()]
        run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-d', real_java] + real_sources + contracts)
        real_stub = put(temp, 'RealBoundary.kt', REAL_BOUNDARY)
        real_context = put(temp, 'RealContext.kt', '''package dev.yoo.hooks.core
class FeatureContext {fun hostContext()=android.content.Context();fun hostClassLoader():ClassLoader=javaClass.classLoader;fun dexKitBridge():org.luckypray.dexkit.DexKitBridge=throw UnsupportedOperationException()}
object DexInstallScheduler {@JvmStatic fun isInDexKitTask()=true;@JvmStatic fun rethrowIfCancelled(t:Throwable){if(t is java.util.concurrent.CancellationException)throw t}}
''')
        realcp = os.pathsep.join(map(str, [real_java, dexjar] + stdlib))
        realout = temp / 'real-locators'
        realout.mkdir()
        run([java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
             '-no-stdlib', '-no-reflect', '-nowarn', '-jvm-target', '17', '-classpath', realcp, '-d', realout,
             real_stub, real_context, temp / 'kotlin/dev/yoo/utils/HLog.kt',
             PROD / 'dexkit/GameEmojiLocator.kt', PROD / 'dexkit/StatusTextLocator.kt'])
        print('Complete production GameEmojiLocator/StatusTextLocator against real bundled DexKit ABI: PASS', flush=True)
    print('WX308 game/status offline regression: PASS (synthetic JVM; no device claim)', flush=True)


REAL_BOUNDARY = '''package dev.yoo.dexkit
import java.lang.reflect.Method
class Prefs {fun getString(k:String,d:String?):String?=d;fun edit()=Editor();class Editor {fun clear()=this;fun putString(k:String,v:String)=this;fun remove(k:String)=this;fun apply(){}}}
object DexMethodCache {
 fun runtimeKey(c:android.content.Context,l:ClassLoader,s:String)="synthetic|$s";fun prefs(c:android.content.Context,n:String)=Prefs()
 fun loadList(p:Prefs,k:String,l:ClassLoader,n:String):List<Method> = emptyList()
 fun saveList(p:Prefs,k:String,n:String,m:List<Method>){};fun clear(p:Prefs,k:String,n:String){}
}
'''

if __name__ == '__main__':
    main()
