#!/usr/bin/env python3
"""Compile the real QQMusicClient and fixture tests in isolation (no Gradle).

Uses the project's cached Kotlin 2.4.20 compiler and public Maven test jars.
Pass --live to additionally execute one public-song API smoke request.
Android logging is stubbed; no WeChat runtime, account or database is accessed.
"""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path.home() / '.gradle/caches/modules-2/files-2.1'


def cached(group, artifact, version):
    matches = list((CACHE / group / artifact / version).glob('**/*.jar'))
    if not matches:
        raise SystemExit(f'Missing cached dependency: {group}:{artifact}:{version}')
    return matches[0]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--live', action='store_true')
    args = parser.parse_args()
    compiler = [cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20')]
    # Compiler transitives are already present from the actual project build.
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jars = sorted((CACHE / 'org.jetbrains.kotlin' / artifact).glob('*/*/*.jar'))
        if jars:
            compiler.append(next((p for p in jars if '/2.4.20/' in str(p)), jars[-1]))
    for artifact in ('kotlinx-coroutines-core-jvm',):
        jars = sorted((CACHE / 'org.jetbrains.kotlinx' / artifact).glob('*/*/*.jar'))
        if jars:
            compiler.append(jars[-1])
    annotation_jars = sorted((CACHE / 'org.jetbrains' / 'annotations').glob('*/*/*.jar'))
    compiler.extend(annotation_jars[-1:])
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', '2.4.20'),
               cached('com.squareup.okhttp3', 'okhttp', '4.12.0'),
               cached('com.squareup.okio', 'okio-jvm', '3.6.0')]
    with tempfile.TemporaryDirectory(prefix='yoo-music-test-') as tmp:
        tmp = Path(tmp)
        for group, artifact, version in [('junit', 'junit', '4.13.2'),
                                          ('org.hamcrest', 'hamcrest-core', '1.3'),
                                          ('org.json', 'json', '20240303')]:
            jars = list((CACHE / group / artifact / version).glob('**/*.jar'))
            if jars:
                runtime.append(jars[0])
            else:
                dest = tmp / f'{artifact}-{version}.jar'
                url = f'https://repo.maven.apache.org/maven2/{group.replace(".", "/")}/{artifact}/{version}/{dest.name}'
                with urllib.request.urlopen(url, timeout=30) as response:
                    dest.write_bytes(response.read())
                runtime.append(dest)
        classes = tmp / 'classes'
        classes.mkdir()
        stub = tmp / 'HLog.java'
        stub.write_text('package dev.yoo.utils; public final class HLog { public static void e(String message, Throwable error) {} }\n')
        subprocess.run(['javac', '-d', str(classes), str(stub)], check=True)
        suite = tmp / 'MusicSuite.java'
        suite.write_text('''import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
public final class MusicSuite {
 public static void main(String[] names) throws Exception {
  Class<?>[] types = new Class<?>[names.length]; int expected = 0;
  for(int i=0;i<names.length;i++) {
   types[i]=Class.forName(names[i]);
   for(java.lang.reflect.Method m:types[i].getMethods()) if(m.isAnnotationPresent(org.junit.Test.class)) expected++;
  }
  Result r=JUnitCore.runClasses(types);
  for(org.junit.runner.notification.Failure f:r.getFailures()) System.err.println(f.getTrace());
  if(expected!=22 || !r.wasSuccessful() || r.getRunCount()!=expected || r.getIgnoreCount()!=0 || r.getAssumptionFailureCount()!=0)
   throw new AssertionError("Music suite incomplete: ran="+r.getRunCount()+", expected="+expected);
  System.out.println("QQ music client/matcher fully executed: 22 tests; skipped=0");
 }
}
''', encoding='utf-8')
        subprocess.run(['javac', '-cp', os.pathsep.join(map(str, runtime)), '-d', str(classes), str(suite)], check=True)
        sources = [ROOT / 'app/src/main/java/dev/yoo/feature/music/QQMusicClient.kt',
                   ROOT / 'app/src/main/java/dev/yoo/feature/music/QQMusicSongMatcher.kt',
                   ROOT / 'app/src/test/java/dev/yoo/feature/music/QQMusicClientTest.kt',
                   ROOT / 'app/src/test/java/dev/yoo/feature/music/QQMusicClientConcurrencyTest.kt',
                    ROOT / 'app/src/test/java/dev/yoo/feature/music/QQMusicSongMatcherTest.kt']
        if args.live:
            live = tmp / 'QQMusicLiveSmoke.kt'
            live.write_text('''package dev.yoo.feature.music
object QQMusicLiveSmoke {
    @JvmStatic fun main(args: Array<String>) {
        val client = QQMusicClient(logError = { message, error -> System.err.println("$message: ${error.message}") })
        when (val result = client.search("晴天")) {
            is QQMusicSearchResult.Success -> {
                val track = result.track
                println("LIVE PASS: ${track.title} / ${track.singer}; host=${java.net.URL(track.playUrl).host}; lyrics=${track.lyric.length}; cover=${track.coverUrl.isNotEmpty()}")
            }
            else -> error("LIVE RESULT: $result")
        }
    }
}
''', encoding='utf-8')
            sources.append(live)
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(['java', '-Xmx1024m', '-cp', os.pathsep.join(map(str, compiler)),
                        'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                        '-jvm-target', '17', '-classpath', cp, '-d', str(classes)] + list(map(str, sources)), check=True)
        subprocess.run(['java', '-cp', cp, 'MusicSuite',
                        'dev.yoo.feature.music.QQMusicClientTest',
                         'dev.yoo.feature.music.QQMusicClientConcurrencyTest',
                        'dev.yoo.feature.music.QQMusicSongMatcherTest'], check=True)
        if args.live:
            subprocess.run(['java', '-cp', cp, 'dev.yoo.feature.music.QQMusicLiveSmoke'], check=True)


if __name__ == '__main__':
    main()
