#!/usr/bin/env python3
"""Offline tests for production gesture work scope, feature masters and input-hint settings.

Compiles the actual source files. Android Context/SharedPreferences, YooStorage and
OutgoingMessageStatsRepository are minimal linking fixtures; statistics queries,
ART/View hooks, touch injection, sending and user plugins are absent.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached, local_test_jar

ROOT = Path(__file__).resolve().parents[1]
STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/content/SharedPreferences.java': '''package android.content;
public interface SharedPreferences {
 String getString(String key, String defaultValue);
 boolean getBoolean(String key, boolean defaultValue);
 boolean contains(String key);
}''',
    'dev/yoo/preferences/YooStorage.java': '''package dev.yoo.preferences;
import android.content.Context; import android.content.SharedPreferences;
public final class YooStorage {
 public static SharedPreferences preferences(Context context, String name) {
  throw new AssertionError("This contract never opens a preferences store");
 }
}''',
    'fixtures/GesturesHintsSuite.java': '''package fixtures;
import org.junit.runner.JUnitCore; import org.junit.runner.Result; import org.junit.runner.notification.Failure;
import java.lang.reflect.Method;
public final class GesturesHintsSuite {
 public static void main(String[] names) throws Exception {
  Class<?>[] types = new Class<?>[names.length]; int expected=0;
  for(int i=0;i<names.length;i++) {
   types[i]=Class.forName(names[i]);
   for(Method method:types[i].getMethods()) if(method.isAnnotationPresent(org.junit.Test.class)) expected++;
  }
  Result result=JUnitCore.runClasses(types);
  for(Failure failure:result.getFailures()) System.err.println(failure.getTrace());
  if(!result.wasSuccessful() || result.getIgnoreCount()!=0 || result.getAssumptionFailureCount()!=0 || result.getRunCount()!=expected)
   throw new AssertionError("Contract failure: ran="+result.getRunCount()+", expected="+expected+", ignored="+result.getIgnoreCount());
  System.out.println("Gestures/hints/home-master contracts fully executed: "+expected+" tests; skipped=0; Android/sending/database/plugin execution=absent");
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
        jar = cached('org.jetbrains.kotlin', artifact, version, False) or cached('org.jetbrains.kotlin', artifact, required=False)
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
    sources = [ROOT/'app/src/main/java/dev/yoo/feature/gesture/SwipeQuoteWorkScope.kt',
               ROOT/'app/src/main/java/dev/yoo/hooks/items/swipequote/SwipeQuoteSettings.kt',
               ROOT/'app/src/main/java/dev/yoo/hooks/items/moments/SnsAntiRecallSettings.kt',
               ROOT/'app/src/main/java/dev/yoo/hooks/items/inputhint/InputHintSettings.kt',
               ROOT/'app/src/test/java/dev/yoo/feature/gesture/SwipeQuoteWorkScopeTest.kt',
               ROOT/'app/src/test/java/dev/yoo/hooks/items/inputhint/InputHintSettingsContractTest.kt',
               ROOT/'app/src/test/java/dev/yoo/ui/HomeFeatureMasterSettingsTest.kt']
    for source in sources:
        if not source.is_file():
            raise SystemExit(f'Missing contract source: {source}')
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    with tempfile.TemporaryDirectory(prefix='wxenh-gestures-hints-') as temporary:
        temp = Path(temporary)
        classes = temp/'classes'
        classes.mkdir()
        java_sources=[]
        for name, text in STUBS.items():
            source=temp/name
            source.parent.mkdir(parents=True,exist_ok=True)
            source.write_text(text+'\n',encoding='utf-8')
            java_sources.append(source)
        stats=temp/'OutgoingMessageStatsRepository.kt'
        stats.write_text('''package dev.yoo.hooks.items.inputhint
object OutgoingMessageStatsRepository {
 fun current(): InputHintStats = error("This contract never queries a statistics repository")
}
''',encoding='utf-8')
        cp=os.pathsep.join(map(str,[classes]+runtime))
        subprocess.run(javac+['-encoding','UTF-8','--release','17','-classpath',cp,'-d',str(classes)]+list(map(str,java_sources)),check=True)
        subprocess.run(java+['-Xmx512m','-cp',os.pathsep.join(map(str,compiler)),
                             'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect',
                             '-jvm-target','17','-classpath',cp,'-d',str(classes)]
                       +list(map(str,sources+[stats])),check=True)
        subprocess.run(java+['-cp',cp,'fixtures.GesturesHintsSuite',
                             'dev.yoo.feature.gesture.SwipeQuoteWorkScopeTest',
                             'dev.yoo.hooks.items.inputhint.InputHintSettingsContractTest',
                              'dev.yoo.ui.HomeFeatureMasterSettingsTest'],check=True)


if __name__=='__main__':
    main()
