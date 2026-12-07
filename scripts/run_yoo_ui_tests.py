#!/usr/bin/env python3
"""Offline JUnit4 contracts for the production UI interaction policies.

Compiles the actual FeatureCatalog.java, feature/action/viewport policies
with UiInteractionPolicyTest.kt. The generated Java source is a JUnit launcher only;
there are no fixtures or replicas of catalog, routing, action or callback behavior.
Reuses the homepage runner's cached/local_test_jar dependency helpers, without
Gradle, downloads, Android, Compose, user plugins or WeChat host access.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached, local_test_jar

ROOT = Path(__file__).resolve().parents[1]
EXPECTED_TESTS = 32
SUITE = '''package contracts;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.junit.Test;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;
public final class UiInteractionSuite {
    private static final int EXPECTED_TESTS = __EXPECTED_TESTS__;
    public static void main(String[] names) throws Exception {
        if (names.length != 1) throw new AssertionError("Expected one UI interaction contract class");
        Class<?> type = Class.forName(names[0]);
        int discovered = 0;
        for (Method method : type.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(Test.class)) continue;
            discovered++;
            if (!Modifier.isPublic(method.getModifiers())
                    || Modifier.isStatic(method.getModifiers())
                    || method.getParameterCount() != 0 || method.getReturnType() != void.class) {
                throw new AssertionError("Invalid JUnit4 contract method: " + method);
            }
        }
        if (discovered != EXPECTED_TESTS) {
            throw new AssertionError("UI interaction contract count changed: discovered=" + discovered
                + ", expected=" + EXPECTED_TESTS);
        }
        Result result = JUnitCore.runClasses(type);
        for (Failure failure : result.getFailures()) System.err.println(failure.getTrace());
        if (!result.wasSuccessful() || result.getRunCount() != discovered
                || result.getRunCount() != EXPECTED_TESTS || result.getIgnoreCount() != 0
                || result.getAssumptionFailureCount() != 0) {
            throw new AssertionError("UI interaction contract failure: discovered=" + discovered
                + ", ran=" + result.getRunCount() + ", expected=" + EXPECTED_TESTS
                + ", ignored=" + result.getIgnoreCount()
                + ", assumptions=" + result.getAssumptionFailureCount());
        }
        System.out.println("Yoo UI interaction contracts PASS: discovered=" + discovered
            + "; ran=" + result.getRunCount() + "; ignored=" + result.getIgnoreCount()
            + "; assumptions=" + result.getAssumptionFailureCount()
            + "; production catalog/feature-policy/action-policy; Android/Compose/host=absent");
    }
}
'''


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    args = parser.parse_args()
    catalog = ROOT / 'app/src/main/java/dev/yoo/product/FeatureCatalog.java'
    kotlin_sources = [
        ROOT / 'app/src/main/java/dev/yoo/ui/FeatureUiPolicy.kt',
        ROOT / 'app/src/main/java/dev/yoo/ui/PageActionPolicy.kt',
        ROOT / 'app/src/main/java/dev/yoo/ui/PageViewportPolicy.kt',
        ROOT / 'app/src/test/java/dev/yoo/ui/UiInteractionPolicyTest.kt',
    ]
    for source in [catalog] + kotlin_sources:
        if not source.is_file():
            raise SystemExit(f'Missing production or contract source: {source}')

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
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    print('Testing production UI policies: 18 features, 8 direct switches, 10 detail routes and real action callbacks.',
          flush=True)
    with tempfile.TemporaryDirectory(prefix='yoo-ui-interaction-') as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        suite = temp / 'contracts/UiInteractionSuite.java'
        suite.parent.mkdir()
        suite.write_text(SUITE.replace('__EXPECTED_TESTS__', str(EXPECTED_TESTS)), encoding='utf-8')
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-classpath', cp,
                                '-d', str(classes), str(catalog), str(suite)], check=True)
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                               '-jvm-target', '17', '-module-name', 'yoo_ui_interaction_contract',
                               '-classpath', cp, '-d', str(classes)]
                       + list(map(str, kotlin_sources)), check=True)
        subprocess.run(java + ['-cp', cp, 'contracts.UiInteractionSuite',
                               'dev.yoo.ui.UiInteractionPolicyTest'], check=True)


if __name__ == '__main__':
    main()
