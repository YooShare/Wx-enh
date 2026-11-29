#!/usr/bin/env python3
"""Compile real source-plugin namespace preprocessing; no interpreter/native/host execution."""
from pathlib import Path
import os, shlex, subprocess, tempfile
from run_notice_fix_tests import local_test_jar
ROOT=Path(__file__).resolve().parents[1]
LAUNCHER='''import org.junit.Test;
public final class NamespaceSuite {
 public static void main(String[] args) throws Exception {
  Class<?> type=Class.forName("dev.yoo.hooks.items.script.engine.preprocess.YooNamespacePreprocessTest");
  int discovered=0;
  for(java.lang.reflect.Method m:type.getDeclaredMethods()) if(m.isAnnotationPresent(Test.class)) discovered++;
  org.junit.runner.Result result=org.junit.runner.JUnitCore.runClasses(type);
  for(org.junit.runner.notification.Failure f:result.getFailures()) System.err.println(f.getTrace());
  if(discovered!=23 || !result.wasSuccessful() || result.getRunCount()!=discovered || result.getIgnoreCount()!=0 || result.getAssumptionFailureCount()!=0)
   throw new AssertionError("namespace suite incomplete");
  System.out.println("Yoo source namespace PASS: discovered=23; ran=23; ignored=0; assumptions=0");
 }
}'''
def main():
 java=shlex.split(os.environ.get('JAVA','java')); javac=shlex.split(os.environ.get('JAVAC','javac'))
 jars=[local_test_jar(None,'JUNIT_JAR','junit','junit','4.13.2'), local_test_jar(None,'HAMCREST_JAR','org.hamcrest','hamcrest-core','1.3')]
 with tempfile.TemporaryDirectory(prefix='yoo-namespace-') as temp:
  p=Path(temp); launcher=p/'NamespaceSuite.java'; launcher.write_text(LAUNCHER)
  cp=os.pathsep.join(map(str,[p]+jars))
  sources=[ROOT/'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java',
           ROOT/'app/src/test/java/dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocessTest.java',launcher]
  subprocess.run(javac+['-encoding','UTF-8','--release','17','-cp',cp,'-d',str(p)]+list(map(str,sources)),check=True)
  subprocess.run(java+['-cp',cp,'NamespaceSuite'],check=True)
if __name__=='__main__':main()
