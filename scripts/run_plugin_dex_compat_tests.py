#!/usr/bin/env python3
"""Fresh-compile production DEX relocation with synthetic fixtures, completely offline.

Only cached dexlib/Guava/JUnit dependencies are read. No Gradle, Android process,
ART, network, user plugin, source-tree mutation or native library execution occurs.
"""
from pathlib import Path
import hashlib
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path.home() / '.gradle/caches/modules-2/files-2.1'
PRODUCTION = [
    ROOT / 'app/src/main/java/dev/yoo/hooks/items/script/engine/LegacyPluginDexCompat.java',
    ROOT / 'app/src/main/java/bshrs/PluginCompatibility.java',
]
TEST = ROOT / 'app/src/test/java/dev/yoo/hooks/items/script/engine/LegacyPluginDexCompatTest.java'
EXPECTED = 10


def cached(group, artifact, version=None, required=True):
    pattern = f'{version}/**/*.jar' if version else '*/*/*.jar'
    candidates = sorted((CACHE / group / artifact).glob(pattern))
    candidates = [p for p in candidates if not p.name.endswith(('-sources.jar', '-javadoc.jar'))]
    if candidates:
        return candidates[-1]
    if required:
        raise SystemExit(f'Missing cached dependency {group}:{artifact}:{version or "cached"}; no download attempted')
    return None


def test_jar(environment, group, artifact, version):
    value = os.environ.get(environment)
    if value:
        path = Path(value)
        if not path.is_file():
            raise SystemExit(f'{environment} does not name an existing file')
        return path
    toolchain = ROOT.parent / 'toolchain' / f'{artifact}-{version}.jar'
    return toolchain if toolchain.is_file() else cached(group, artifact, version)


def main():
    jars = [cached('com.android.tools.smali', 'smali-dexlib2', '3.0.9'),
            cached('com.google.guava', 'guava', '33.5.0-android'),
            test_jar('JUNIT_JAR', 'junit', 'junit', '4.13.2'),
            test_jar('HAMCREST_JAR', 'org.hamcrest', 'hamcrest-core', '1.3')]
    for group, artifact in [('com.google.guava', 'failureaccess'),
                            ('com.google.code.findbugs', 'jsr305'),
                            ('org.checkerframework', 'checker-qual'),
                            ('com.google.errorprone', 'error_prone_annotations'),
                            ('com.google.j2objc', 'j2objc-annotations')]:
        jar = cached(group, artifact, required=False)
        if jar:
            jars.append(jar)
    sources = PRODUCTION + [TEST]
    before = {str(p.relative_to(ROOT)): hashlib.sha256(p.read_bytes()).hexdigest() for p in sources}
    print('Fresh production sources + synthetic DEX fixtures; no ART/device/plugin execution.', flush=True)
    for name, digest in before.items():
        print(f'SHA256 {name} {digest}', flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-plugin-dex-compat-') as temporary:
        temporary = Path(temporary)
        classes = temporary / 'classes'
        classes.mkdir()
        suite = temporary / 'PluginDexCompatibilitySuite.java'
        suite.write_text('''import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
public final class PluginDexCompatibilitySuite {
 public static void main(String[] args) throws Exception {
  Class<?> tests = Class.forName("dev.yoo.hooks.items.script.engine.LegacyPluginDexCompatTest");
  int declared = 0;
  for (java.lang.reflect.Method m : tests.getMethods()) {
   if (m.isAnnotationPresent(org.junit.Test.class)) declared++;
  }
  Result result = JUnitCore.runClasses(tests);
  for (org.junit.runner.notification.Failure failure : result.getFailures()) {
   System.err.println(failure.getTrace());
  }
  if (declared != 10 || result.getRunCount() != 10 || !result.wasSuccessful()
      || result.getIgnoreCount() != 0 || result.getAssumptionFailureCount() != 0) {
   throw new AssertionError("DEX compatibility suite incomplete: declared=" + declared
       + ", ran=" + result.getRunCount() + ", failed=" + result.getFailureCount());
  }
  System.out.println("Plugin DEX compatibility PASS: 10 tests; ignored=0; assumptions=0");
 }
}
''', encoding='utf-8')
        classpath = os.pathsep.join(map(str, [classes] + jars))
        subprocess.run([os.environ.get('JAVAC', 'javac'), '-encoding', 'UTF-8',
                        '--release', '17', '-classpath', classpath, '-d', str(classes)]
                       + list(map(str, sources + [suite])), cwd=ROOT, check=True)
        subprocess.run([os.environ.get('JAVA', 'java'), '-Xmx512m', '-classpath', classpath,
                        'PluginDexCompatibilitySuite'], cwd=ROOT, check=True)
    after = {str(p.relative_to(ROOT)): hashlib.sha256(p.read_bytes()).hexdigest() for p in sources}
    if after != before:
        raise SystemExit('Source bytes changed during fixture execution')
    print('Source bytes unchanged; synthetic input byte identity checked by fixtures.', flush=True)


if __name__ == '__main__':
    main()
