#!/usr/bin/env python3
"""Offline fixture tests for the real QQMusicOrderRuntime, settings and command gate.

No Gradle, network, WeChat process, real QQMusicClient HTTP stack, or device access.
Android/WeChat callback and send APIs plus QQMusicClient are isolated fixtures; the
production Runtime, QQMusicOrderSettings, and QQMusicCommandGate are compiled fresh.
"""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle')) / 'caches/modules-2/files-2.1'
FIXTURES = ROOT / 'scripts/tests/qq_music_runtime'


def cached(group, artifact, version='2.4.20', required=True):
    base = CACHE / group / artifact
    matches = sorted(base.glob(f'{version}/**/*.jar')) if version else sorted(base.glob('*/*/*.jar'))
    matches = [path for path in matches if not path.name.endswith(('-sources.jar', '-javadoc.jar'))]
    if matches:
        return matches[-1]
    if required:
        suffix = f':{version}' if version else ''
        raise SystemExit(f'Missing cached dependency {group}:{artifact}{suffix}; runner is offline')
    return None


def main():
    compiler_jar = cached('org.jetbrains.kotlin', 'kotlin-compiler-embeddable')
    compiler_version = compiler_jar.parents[1].name
    compiler_cp = [compiler_jar]
    for group, artifact in (
        ('org.jetbrains.kotlin', 'kotlin-stdlib'),
        ('org.jetbrains.kotlin', 'kotlin-script-runtime'),
        ('org.jetbrains.kotlin', 'kotlin-reflect'),
        ('org.jetbrains.kotlin', 'kotlin-daemon-embeddable'),
        ('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
        ('org.jetbrains.intellij.deps', 'trove4j'),
        ('org.jetbrains', 'annotations'),
    ):
        jar = (cached(group, artifact, compiler_version, required=False)
               or cached(group, artifact, version=None, required=False))
        if jar:
            compiler_cp.append(jar)
    runtime_stdlib = cached('org.jetbrains.kotlin', 'kotlin-stdlib', compiler_version)
    runtime_cp = [runtime_stdlib]
    annotations = cached('org.jetbrains', 'annotations', version=None, required=False)
    if annotations:
        runtime_cp.append(annotations)

    production = [
        ROOT / 'app/src/main/java/dev/yoo/feature/music/QQMusicOrderRuntime.kt',
        ROOT / 'app/src/main/java/dev/yoo/feature/music/QQMusicCommandGate.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/items/musicorder/QQMusicOrderSettings.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/api/model/WeChatMessage.kt',
        ROOT / 'app/src/main/java/dev/yoo/hooks/api/model/WeChatMessageTypes.kt',
    ]
    fixture_sources = sorted(FIXTURES.rglob('*.kt'))
    for source in production + fixture_sources:
        if not source.is_file():
            raise SystemExit(f'Missing source: {source}')
    print('Compiling production Runtime + settings + gate with host/API fixtures (offline).', flush=True)
    print(f'Fixture regression cases: 14; fixture source files: {len(fixture_sources)}.', flush=True)
    with tempfile.TemporaryDirectory(prefix='qq-music-runtime-') as temporary:
        classes = Path(temporary) / 'classes'
        classes.mkdir()
        classpath = os.pathsep.join(map(str, [classes] + runtime_cp))
        java = shlex.split(os.environ.get('JAVA', 'java'))
        subprocess.run(
            java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler_cp)),
                    'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                    '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                    '-module-name', 'qq_music_runtime_fixture',
                    '-classpath', classpath, '-d', str(classes)]
            + list(map(str, production + fixture_sources)),
            check=True,
        )
        subprocess.run(java + ['-cp', classpath, 'dev.yoo.feature.music.QQMusicRuntimeRegressionKt'], check=True)


if __name__ == '__main__':
    main()
