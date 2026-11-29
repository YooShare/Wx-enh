#!/usr/bin/env python3
"""Fresh-compile the real private-cache implementation with temporary filesystem fixtures."""
from pathlib import Path
import os,shlex,subprocess,tempfile
from run_plugin_dex_compat_tests import cached,test_jar
ROOT=Path(__file__).resolve().parents[1]
def main():
 jars=[cached('com.android.tools.smali','smali-dexlib2','3.0.9'),cached('com.google.guava','guava','33.5.0-android'),test_jar('JUNIT_JAR','junit','junit','4.13.2'),test_jar('HAMCREST_JAR','org.hamcrest','hamcrest-core','1.3')]
 for group,artifact in [('com.google.guava','failureaccess'),('com.google.code.findbugs','jsr305'),('org.checkerframework','checker-qual'),('com.google.errorprone','error_prone_annotations'),('com.google.j2objc','j2objc-annotations')]:
  jar=cached(group,artifact,required=False)
  if jar:jars.append(jar)
 sources=[ROOT/'app/src/main/java/bshrs/PluginCompatibility.java']+[ROOT/('app/src/main/java/dev/yoo/hooks/items/script/engine/'+n+'.java') for n in ['LegacyPluginDexCache','LegacyPluginDexCompat','RustScriptSnapshot']]+[ROOT/'scripts/tests/plugin_dex_cache/LegacyPluginDexCacheTest.java']
 with tempfile.TemporaryDirectory(prefix='plugin-dex-cache-tests-') as temp:
  p=Path(temp);classes=p/'classes';classes.mkdir();suite=p/'DexCacheSuite.java'
  suite.write_text('''import org.junit.runner.*;
public class DexCacheSuite { public static void main(String[] a) throws Exception {
 Class<?> c=Class.forName("dev.yoo.hooks.items.script.engine.LegacyPluginDexCacheTest");
 int discovered=0;for(java.lang.reflect.Method m:c.getMethods())if(m.isAnnotationPresent(org.junit.Test.class))discovered++;
 Result r=JUnitCore.runClasses(c);for(org.junit.runner.notification.Failure f:r.getFailures())System.err.println(f.getTrace());
 if(discovered!=6||r.getRunCount()!=6||!r.wasSuccessful()||r.getIgnoreCount()!=0||r.getAssumptionFailureCount()!=0)throw new AssertionError("cache suite incomplete");
 System.out.println("Plugin private DEX cache PASS: discovered=6; ran=6; ignored=0; assumptions=0"); }}''')
  cp=os.pathsep.join(map(str,[classes]+jars))
  subprocess.run(shlex.split(os.environ.get('JAVAC','javac'))+['-encoding','UTF-8','--release','17','-cp',cp,'-d',str(classes)]+list(map(str,sources+[suite])),check=True)
  subprocess.run(shlex.split(os.environ.get('JAVA','java'))+['-Xmx512m','-cp',cp,'DexCacheSuite'],check=True)
if __name__=='__main__':main()
