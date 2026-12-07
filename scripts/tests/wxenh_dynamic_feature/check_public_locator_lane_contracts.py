#!/usr/bin/env python3
"""Minimal source contracts for the two public resolver safety fixes; no Android/native execution."""
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[3]
FILES = {
    'favorite': 'app/src/main/java/dev/yoo/hooks/api/media/FavoriteVoiceResolver.kt',
    'sns': 'app/src/main/java/dev/yoo/hooks/api/sns/SnsInteractionLocator.kt',
}
assertions = 0


def ensure(condition, message):
    global assertions
    assertions += 1
    if not condition:
        raise AssertionError(message)


def methods(source):
    matches = list(re.finditer(r'^    (?:private )?fun (?:<[^>]+> )?(\w+)\(', source, re.M))
    return {m.group(1): source[m.start():matches[i+1].start() if i+1 < len(matches) else len(source)]
            for i, m in enumerate(matches)}


def main():
    for kind, relative in FILES.items():
        text = (ROOT / relative).read_text(encoding='utf-8')
        functions = methods(text)
        baseline = subprocess.run(['git', 'show', 'HEAD:' + relative], cwd=ROOT, check=True,
                                  stdout=subprocess.PIPE).stdout.decode('utf-8').replace('\r\n', '\n')
        old = methods(baseline)
        helper = functions['runDexQuery']
        ensure(helper.index('Looper.myLooper() == Looper.getMainLooper()') < helper.index('DexInstallScheduler.runDexKitTask'),
               kind + ': main-thread miss returns before the shared gate/native query')
        ensure('return null' in helper[:helper.index('DexInstallScheduler.runDexKitTask')], kind + ': UI miss explicitly reports unready')
        ensure('DexInstallScheduler.runDexKitTask(Runnable { result = query() })' in helper, kind + ': query executes inside shared lane')
        ensure('catch' not in helper and 'runCatching' not in helper, kind + ': shared-gate cancellation is not swallowed')
        ensure(not re.search(r'Thread\s*\(|Thread\.sleep|Executors\.|installWithRetry', text), kind + ': no private thread/retry system')
        if kind == 'favorite':
            for name in ('favoriteDownloadMethod', 'locateFavoriteDataPathMethods'):
                body = functions[name]
                ensure(body.index('return runDexQuery') < body.index('dexKitBridge.findMethod'), name + ': direct query is nested in shared lane')
                ensure('DynamicFeatureContracts.rethrowCancellation(it)' in body, name + ': query cancellation propagates')
                ensure('DynamicFeatureContracts.rethrowCancellation(failure); null' in body, name + ': member-resolution cancellation propagates')
            paths = functions['favoriteDataPaths']
            before_scan = paths[:paths.index('val candidates = locateFavoriteDataPathMethods')]
            ensure(before_scan.count('if (pathExists(classLoader, it)) return paths.toList()') == 2,
                   'valid memory and persistent path hits both return before locating candidates')
            ensure(paths.index('val runtimeKey = DexMethodCache.runtimeKey') < paths.index('favoriteDataPathMethodCache[memoryKey]'),
                   'favorite path cache lookup uses freshly sampled runtime key')
            download = functions['favoriteDownloadMethod']
            ensure(download.index('val runtimeKey = DexMethodCache.runtimeKey') < download.index('favoriteDownloadMethodCache[memoryKey]'),
                   'favorite download cache lookup uses freshly sampled runtime key')
            ensure(text.count('ConcurrentHashMap<Pair<String, Class<*>>, Method>()') == 2, 'favorite in-memory methods are runtime+Class isolated')
            ensure('runtimeKey to dataClass' in paths and 'runtimeKey to favoriteClass' in download, 'favorite memory identity includes exact ClassLoader-scoped Class')
            for name in ('favoriteDataPathScore', 'favoriteVoicePathScore', 'isFavoriteDownloadMethod',
                         'isFavoriteDataPathMethod', 'materializePath', 'requestDownload'):
                ensure(functions[name].strip() == old[name].strip(), name + ': existing score/ABI/business invocation unchanged')
            ensure(text.count('dexKitBridge.findMethod(') == 2, 'both favorite direct queries accounted for')
        else:
            ensure('@Synchronized' not in text, 'SNS does not hold instance monitor while acquiring the shared native lane')
            for name, member, accepts in (
                    ('nativeLikeMethod', 'likeMethod', 'isNativeLikeMethod'),
                    ('nativeCommentMethod', 'commentMethod', 'isNativeCommentMethod'),
                    ('timelineRefreshConstructor', 'refreshConstructor', 'isTimelineRefreshConstructor')):
                body = functions[name]
                ensure(body.index('return runDexQuery') < body.index('bridge.findClass'), name + ': class query nested in shared gate')
                ensure('DynamicFeatureContracts.rethrowCancellation(it)' in body, name + ': cancellation propagates')
                ensure(body.index('val runtimeKey = DexMethodCache.runtimeKey') < body.index(member + '?.takeIf'), name + ': fresh runtime identity precedes memory read')
                ensure('it.first == runtimeKey' in body and member + ' = runtimeKey to it' in body, name + ': in-memory descriptor identity is checked and stored')
                ensure('.firstOrNull(::' + accepts + ')' in body, name + ': established candidate selection unchanged')
            guards = functions['nativeCommentGuardMethods']
            ensure('it.first == runtimeKey' in guards and 'commentGuardMethods = runtimeKey to methods' in guards, 'SNS guard list is also runtime isolated')
            for name in ('isNativeLikeMethod', 'isNativeCommentMethod', 'isNativeCommentNodeMethod', 'isTimelineRefreshConstructor'):
                ensure(functions[name].strip() == old[name].strip(), name + ': action ABI and existing names unchanged')
            for anchor in ('MicroMsg.SnsService', 'can not add Comment', 'MicroMsg.NetSceneSnsTimeLine'):
                ensure(text.count('"' + anchor + '"') == baseline.count('"' + anchor + '"'), anchor + ': original exact anchors unchanged')
            ensure(text.count('bridge.findClass(') == 3, 'all three SNS direct queries accounted for')
    print(f'Public locator lane/cache source contracts: assertions={assertions} PASS (source checks, not Android/native tests)')


if __name__ == '__main__':
    main()
