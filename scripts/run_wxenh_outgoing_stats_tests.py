#!/usr/bin/env python3
"""Offline contracts for the production outgoing-message accumulator and repository.

Compiles the pure Kotlin accumulator, real repository, InputHintSettings, DatabaseChange,
WeChatMessage and WeChatMessageTypes. Minimal Android scheduling/ContentValues/preferences
and WeChatApis/store/listener fixtures replace platform/database boundaries only.
No Gradle, dependency download, WeChat process, real database, UI or sending is involved.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached, local_test_jar

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/outgoing_stats'
STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/content/SharedPreferences.java': '''package android.content;
public interface SharedPreferences { String getString(String key, String defaultValue); }''',
    'android/content/ContentValues.java': '''package android.content;
import java.util.HashMap;
public final class ContentValues {
 private final HashMap<String,Object> values = new HashMap<>();
 public ContentValues() {}
 public ContentValues(ContentValues other) { values.putAll(other.values); }
 public void put(String key, Long value) { values.put(key,value); }
 public void put(String key, Integer value) { values.put(key,value); }
 public void put(String key, String value) { values.put(key,value); }
 public boolean containsKey(String key) { return values.containsKey(key); }
 public Long getAsLong(String key) {
  Object value=values.get(key);
  return value==null ? null : value instanceof Number ? ((Number)value).longValue() : Long.valueOf(value.toString());
 }
 public Integer getAsInteger(String key) {
  Object value=values.get(key);
  return value==null ? null : value instanceof Number ? ((Number)value).intValue() : Integer.valueOf(value.toString());
 }
}''',
    'android/os/Looper.java': '''package android.os;
public final class Looper {
 private static final Looper MAIN = new Looper();
 public static Looper getMainLooper() { return MAIN; }
}''',
    'android/os/Handler.java': '''package android.os;
import java.util.concurrent.ConcurrentLinkedQueue;
public final class Handler {
 private static final ConcurrentLinkedQueue<Runnable> POSTED = new ConcurrentLinkedQueue<>();
 public Handler(Looper looper) {}
 public boolean post(Runnable callback) { POSTED.add(callback); return true; }
 public static void dispatchPosted() { Runnable task; while((task=POSTED.poll())!=null) task.run(); }
 public static void clearPosted() { POSTED.clear(); }
}''',
    'dev/yoo/preferences/YooStorage.java': '''package dev.yoo.preferences;
import android.content.Context; import android.content.SharedPreferences;
public final class YooStorage {
 public static SharedPreferences preferences(Context context, String name) {
  throw new AssertionError("Statistics contracts never open preferences");
 }
}''',
    'fixtures/OutgoingStatsSuite.java': '''package fixtures;
import org.junit.runner.JUnitCore; import org.junit.runner.Result; import org.junit.runner.notification.Failure;
import java.lang.reflect.Method;
public final class OutgoingStatsSuite {
 public static void main(String[] names) throws Exception {
  Class<?>[] types=new Class<?>[names.length]; int expected=0;
  for(int i=0;i<names.length;i++) {
   types[i]=Class.forName(names[i]);
   for(Method method:types[i].getMethods()) if(method.isAnnotationPresent(org.junit.Test.class)) expected++;
  }
  Result result=JUnitCore.runClasses(types);
  for(Failure failure:result.getFailures()) System.err.println(failure.getTrace());
  if(!result.wasSuccessful() || result.getIgnoreCount()!=0 || result.getAssumptionFailureCount()!=0 || result.getRunCount()!=expected)
   throw new AssertionError("Statistics contract failure: ran="+result.getRunCount()+", expected="+expected+", ignored="+result.getIgnoreCount());
  System.out.println("Outgoing statistics contracts fully executed: "+expected+" tests; skipped=0; production accumulator/repository/model; Android/database=fixtures");
 }
}'''
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    args = parser.parse_args()
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable'))
    version = compiler_jar.parents[1].name
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = (cached('org.jetbrains.kotlin', artifact, version, False)
               or cached('org.jetbrains.kotlin', artifact, required=False))
        if jar:
            compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar:
            compiler.append(jar)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', version),
               local_test_jar(args.junit_jar, 'JUNIT_JAR', 'junit', 'junit', '4.13.2'),
               local_test_jar(args.hamcrest_jar, 'HAMCREST_JAR', 'org.hamcrest', 'hamcrest-core', '1.3')]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    sources = [
        ROOT / 'app/src/main/java/dev/yoo/stats/OutgoingMessageStatsAccumulator.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/items/inputhint/OutgoingMessageStatsRepository.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/items/inputhint/InputHintSettings.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/api/model/WeChatMessage.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/api/model/WeChatMessageTypes.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/api/model/DatabaseChange.kt',
        ROOT / 'app/src/test/java/dev/yoo/stats/OutgoingMessageStatsAccumulatorTest.kt',
        ROOT / 'app/src/test/java/dev/yoo/hooks/items/inputhint/InputHintSettingsContractTest.kt',
    ]
    fixture_sources = sorted(FIXTURES.glob('*.kt'))
    if not fixture_sources:
        raise SystemExit(f'Missing outgoing-statistics fixtures: {FIXTURES}')
    for source in sources:
        if not source.is_file():
            raise SystemExit(f'Missing production/test source: {source}')
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    with tempfile.TemporaryDirectory(prefix='wxenh-outgoing-stats-') as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        java_sources = []
        for name, text in STUBS.items():
            source = temp / name
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text(text + '\n', encoding='utf-8')
            java_sources.append(source)
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-classpath', cp, '-d', str(classes)]
                       + list(map(str, java_sources)), check=True)
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                               '-jvm-target', '17', '-module-name', 'wxenh_outgoing_stats_contract',
                               '-classpath', cp, '-d', str(classes)]
                       + list(map(str, sources + fixture_sources)), check=True)
        subprocess.run(java + ['-cp', cp, 'fixtures.OutgoingStatsSuite',
                               'dev.yoo.stats.OutgoingMessageStatsAccumulatorTest',
                               'dev.yoo.hooks.items.inputhint.OutgoingMessageStatsRepositoryContractTest',
                                'dev.yoo.hooks.items.inputhint.InputHintSettingsContractTest'], check=True)


if __name__ == '__main__':
    main()
