#!/usr/bin/env python3
"""Offline JVM tests for the real local-message API and notice-delivery helper.

Compiles production Kotlin, not copies of its insertion/delivery logic. Native-shaped
Java fixtures replace the WeChat host, logging, reflection boundary and DexFinder
field bindings only. These tests DO NOT establish production locator/cache validity,
DEX identity, ART behavior, native notifications, or database persistence.

No Gradle, network downloads, Android account access or precompiled app classes.
Use --junit-jar/--hamcrest-jar (or JUNIT_JAR/HAMCREST_JAR) for local jars outside
Gradle's cache. JAVA/JAVAC may include wrapper arguments.
"""
from pathlib import Path
import argparse
import os
import shlex
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT.parent / '.dev-tools'
DEFAULT_GRADLE_HOME = TOOLS / 'gradle-user-home'
if not DEFAULT_GRADLE_HOME.is_dir():
    DEFAULT_GRADLE_HOME = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle')))
CACHE = DEFAULT_GRADLE_HOME / 'caches/modules-2/files-2.1'
FIXTURES = ROOT / 'scripts/tests/noticefix'


def cached(group, artifact, version=None, required=True):
    base = CACHE / group / artifact
    matches = sorted((base / version).glob('*/*.jar')) if version else sorted(base.glob('*/*/*.jar'))
    matches = [path for path in matches if not path.name.endswith(('-sources.jar', '-javadoc.jar'))]
    if matches:
        return matches[-1]
    if required:
        suffix = f':{version}' if version else ''
        raise SystemExit(f'Missing cached dependency: {group}:{artifact}{suffix}; this runner stays offline')
    return None


def local_test_jar(argument, environment, group, artifact, version):
    explicit = argument or os.environ.get(environment)
    if explicit:
        path = Path(explicit).expanduser().resolve(strict=True)
        if not path.is_file():
            raise SystemExit(f'Expected a local jar file: {path}')
        return path
    local = TOOLS / 'test-libs' / f'{artifact}-{version}.jar'
    return local if local.is_file() else cached(group, artifact, version)


def main():
    global CACHE
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--junit-jar')
    parser.add_argument('--hamcrest-jar')
    parser.add_argument('--gradle-cache', type=Path, default=DEFAULT_GRADLE_HOME)
    args = parser.parse_args()
    CACHE = args.gradle_cache / 'caches/modules-2/files-2.1'
    compiler_jar = (cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '2.4.20', False)
                    or cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', required=False))
    if compiler_jar is None:
        wrappers = sorted((args.gradle_cache / 'wrapper/dists').glob('**/lib/kotlin-compiler-embeddable-*.jar'))
        if not wrappers:
            raise SystemExit('Missing existing Kotlin compiler; this runner stays offline')
        compiler_jar = wrappers[-1]
    compiler_version = compiler_jar.name.removeprefix('kotlin-compiler-embeddable-').removesuffix('.jar')
    compiler = [compiler_jar]
    for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
        jar = (cached('org.jetbrains.kotlin', artifact, compiler_version, False)
               or cached('org.jetbrains.kotlin', artifact, required=False))
        if jar is None:
            bundled = sorted(compiler_jar.parent.glob(artifact + '-*.jar'))
            jar = bundled[-1] if bundled else None
        if jar:
            compiler.append(jar)
    for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                            ('org.jetbrains.intellij.deps', 'trove4j'),
                            ('org.jetbrains', 'annotations')):
        jar = cached(group, artifact, required=False)
        if jar is None:
            bundled = sorted(compiler_jar.parent.glob(artifact + '-*.jar'))
            jar = bundled[-1] if bundled else None
        if jar:
            compiler.append(jar)
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', compiler_version),
               local_test_jar(args.junit_jar, 'JUNIT_JAR', 'junit', 'junit', '4.13.2'),
               local_test_jar(args.hamcrest_jar, 'HAMCREST_JAR', 'org.hamcrest', 'hamcrest-core', '1.3')]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    sources = [
        ROOT / 'app/src/main/java/dev/yoo/hooks/api/message/WeChatLocalMessageApi.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/api/model/WeChatMessageTypes.kt',
        ROOT / 'app/src/main/java/dev/yoo/feature/antirecall/RecallNoticeDelivery.kt',
        ROOT / 'app/src/test/java/dev/yoo/hooks/api/message/WeChatLocalMessageApiTest.kt',
        ROOT / 'app/src/test/java/dev/yoo/feature/antirecall/RecallNoticeDeliveryTest.kt',
    ]
    fixture_sources = sorted(FIXTURES.rglob('*.java'))
    fixture_sources.extend(ROOT / ('app/src/main/java/dev/yoo/compat/' + name + '.java')
                           for name in ('WeChatHostProfile', 'LocalMessageBinding'))
    if not fixture_sources:
        raise SystemExit(f'Missing native-shaped Java fixtures: {FIXTURES}')
    for source in sources:
        if not source.is_file():
            raise SystemExit(f'Missing production or test source: {source}')
    print('Testing real WeChatLocalMessageApi + RecallNoticeDelivery + LocalMessageBinding; DexFinder publishes prebuilt fixture contracts.', flush=True)
    print('Offline fixtures do not prove the production locator/cache, ART or persistent native insertion.', flush=True)
    with tempfile.TemporaryDirectory(prefix='run-', dir=FIXTURES) as temporary:
        classes = Path(temporary) / 'classes'
        classes.mkdir()
        runtime_cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17',
                                '-classpath', runtime_cp, '-d', str(classes)]
                       + list(map(str, fixture_sources)), check=True)
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                               '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                               '-module-name', 'notice_fix_contract',
                               '-classpath', runtime_cp, '-d', str(classes)]
                       + list(map(str, sources)), check=True)
        subprocess.run(java + ['-cp', runtime_cp, 'noticefix.NoticeFixSuite',
                               'dev.yoo.hooks.api.message.WeChatLocalMessageApiTest',
                               'dev.yoo.feature.antirecall.RecallNoticeDeliveryTest'], check=True)


if __name__ == '__main__':
    main()
