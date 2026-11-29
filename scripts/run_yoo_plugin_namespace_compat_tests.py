#!/usr/bin/env python3
"""Fresh-compile source-token classic-Xposed alias contracts, entirely offline.

The production namespace preprocessor is compiled, not copied. These JUnit
contracts do not load Rust/JNI, run a plugin, hook ART, touch WeChat/user data,
or establish API support beyond the explicitly present facade owner names.
The existing 23-test namespace runner remains independent and unchanged.
"""
from pathlib import Path
import argparse
import hashlib
import os
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import local_test_jar

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_TESTS = 24
PRODUCTION = ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/engine/preprocess/YooNamespacePreprocess.java'
TEST = ROOT / 'app/src/test/java/dev/yoo/hooks/items/script/engine/preprocess/YooClassicXposedNamespaceCompatTest.java'
FACADE_ROOT = ROOT / 'app/src/main/java/dev/yoo/compat/xposed'
FACADE_OWNERS = (
    'XC_MethodHook.java', 'XC_MethodReplacement.java', 'XposedBridge.java',
    'XposedHelpers.java', 'callbacks/XCallback.java',
)
LAUNCHER = '''import org.junit.Test;
public final class PluginNamespaceCompatSuite {
 public static void main(String[] args) throws Exception {
  Class<?> type=Class.forName("dev.yoo.hooks.items.script.engine.preprocess.YooClassicXposedNamespaceCompatTest");
  int discovered=0;
  for(java.lang.reflect.Method method:type.getDeclaredMethods())
   if(method.isAnnotationPresent(Test.class)) discovered++;
  org.junit.runner.Result result=org.junit.runner.JUnitCore.runClasses(type);
  for(org.junit.runner.notification.Failure failure:result.getFailures())
   System.err.println(failure.getTrace());
  if(discovered!=24 || !result.wasSuccessful() || result.getRunCount()!=discovered
    || result.getIgnoreCount()!=0 || result.getAssumptionFailureCount()!=0)
   throw new AssertionError("Plugin namespace suite incomplete: discovered="+discovered
      +", ran="+result.getRunCount()+", ignored="+result.getIgnoreCount()
      +", assumptions="+result.getAssumptionFailureCount());
  System.out.println("Yoo plugin classic-Xposed namespace PASS: discovered=24; ran=24; ignored=0; assumptions=0");
 }
}
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    args = parser.parse_args()
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    jars = [
        local_test_jar(args.junit_jar, 'JUNIT_JAR', 'junit', 'junit', '4.13.2'),
        local_test_jar(args.hamcrest_jar, 'HAMCREST_JAR', 'org.hamcrest', 'hamcrest-core', '1.3'),
    ]
    for source in (PRODUCTION, TEST):
        if not source.is_file():
            raise SystemExit(f'Missing source: {source}')
    # Only owner existence is checked here; facade runtime behavior is out of scope.
    for relative in FACADE_OWNERS:
        if not (FACADE_ROOT / relative).is_file():
            raise SystemExit(f'Classic alias owner lacks a module facade source: {relative}')
    for source in (PRODUCTION, TEST):
        print(f'{source.relative_to(ROOT)} SHA-256: {hashlib.sha256(source.read_bytes()).hexdigest()}', flush=True)
    print(f'Expected independent JUnit tests: {EXPECTED_TESTS}; existing namespace suite unchanged.', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-plugin-namespace-compat-') as temporary:
        output = Path(temporary)
        launcher = output / 'PluginNamespaceCompatSuite.java'
        launcher.write_text(LAUNCHER, encoding='utf-8')
        classpath = os.pathsep.join(map(str, [output] + jars))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-cp', classpath,
                               '-d', str(output), str(PRODUCTION), str(TEST), str(launcher)], check=True)
        subprocess.run(java + ['-cp', classpath, 'PluginNamespaceCompatSuite'], check=True)


if __name__ == '__main__':
    main()
