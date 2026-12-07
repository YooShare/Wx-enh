#!/usr/bin/env python3
"""Offline production SNS wire-layout/resolver and key/mark/merge contract checks.

The Java/Kotlin fixtures are synthetic generated DTOs, a deterministic install queue
and descriptor preferences. No real WeChat classes are loaded or executed. No APK,
Gradle, signing, network, credentials, chat/plugin data, database, or ART access.
"""
from pathlib import Path
import os
import re
import shlex
import subprocess
import sys
import tempfile
sys.dont_write_bytecode = True
from run_notice_fix_tests import cached

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/sns_comment_dynamic_v2'
FEATURE = ROOT / 'app/src/main/java/dev/yoo/hooks/items/moments/SnsAntiRecallFeature.kt'
PRODUCTION = ROOT / 'app/src/main/java/dev/yoo'
TOKENS = re.compile(r'//[^\n]*|/\*[\s\S]*?\*/|"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[{}]')


def extract_method(source, name):
    signature = re.compile(r'^    private fun ' + re.escape(name) + r'\(', re.M)
    matches = list(signature.finditer(source))
    if len(matches) != 1:
        raise SystemExit(f'Expected one production method: {name}')
    opening = source.index('{', matches[0].end())
    depth = 0
    for token in TOKENS.finditer(source, opening):
        if token.group() == '{':
            depth += 1
        elif token.group() == '}':
            depth -= 1
            if depth == 0:
                return source[matches[0].start():token.end()]
    raise SystemExit(f'Unbalanced method: {name}')


def harness(source):
    methods = '\n\n'.join(extract_method(source, name) for name in
                           ('markCommentDeleted', 'commentKey', 'mergeDeletedComments', 'markText'))
    return r'''
package snscontractv2
import dev.yoo.compat.SnsCommentLayout
import dev.yoo.utils.HLog
class Bag(val nodes: MutableList<Any>, var count: Int = nodes.size)
class CommentHarness(private val mark: String) {
 private val objects = mutableMapOf<Int, Bag>()
 private fun commentCustomMarkText() = mark
 private fun parseSnsObject(bytes: ByteArray): Any? = objects[bytes[0].toInt()]
 private fun commentList(snsObject: Any): MutableList<Any> = (snsObject as Bag).nodes
 private fun writeCommentCount(snsObject: Any, count: Int) { (snsObject as Bag).count = count }
 private fun serializeSnsObject(snsObject: Any): ByteArray = byteArrayOf(99)
 fun key(node: Any, layout: SnsCommentLayout) = commentKey(node, layout)
 fun mark(node: Any, layout: SnsCommentLayout) = markCommentDeleted(node, layout)
 fun merge(old: List<Any>, fresh: MutableList<Any>, layout: SnsCommentLayout): Pair<ByteArray?, Bag> {
   val result = Bag(fresh)
   objects[1] = Bag(old.toMutableList()); objects[2] = result
   return mergeDeletedComments(byteArrayOf(1), byteArrayOf(2), layout) to result
 }
''' + methods + '\n}\n'


def main():
    sys.path.insert(0, str(FIXTURES))
    from support_sources import SOURCES
    source = FEATURE.read_text(encoding='utf-8')
    settings_gate = extract_method(source, 'isCommentAntiRecallEnabled')
    assert 'hostProfile' not in settings_gate, 'comments cannot require a version allowlist'
    assert 'COMMENT_CONTENT_FIELDS' not in source, 'remove guessed name arrays'
    assert 'MomentsFakeInteractionNodeIdentity' not in source, 'do not serialize live comment nodes in callbacks'
    restore = extract_method(source, 'restoreDeletedComments')
    assert 'observeCommentClass(types.single())' in restore and 'if (layout == null)' in restore
    assert 'hooker?.close()' in source, 'close pending resolver on feature destruction'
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
    runtime = [cached('org.jetbrains.kotlin', 'kotlin-stdlib', version)]
    annotations = cached('org.jetbrains', 'annotations', required=False)
    if annotations:
        runtime.append(annotations)
    java = shlex.split(os.environ.get('JAVA', 'java'))
    javac = shlex.split(os.environ.get('JAVAC', 'javac'))
    temporary_root = ROOT.parent / '.dev-tools/research/unknown-v2'
    temporary_root.mkdir(parents=True, exist_ok=True)
    print('Offline: production SNS layout/resolver + extracted key/mark/merge; synthetic DTOs only.', flush=True)
    with tempfile.TemporaryDirectory(prefix='sns-v2-tests-', dir=temporary_root) as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        fixtures = []
        for name, content in SOURCES.items():
            path = temp / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding='utf-8')
            fixtures.append(path)
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-cp', cp, '-d', str(classes)]
                       + list(map(str, fixtures + [PRODUCTION / 'compat/SnsCommentLayout.java'])),
                       check=True, timeout=60)
        extracted = temp / 'CommentHarness.kt'
        extracted.write_text(harness(source), encoding='utf-8')
        kotlin = [PRODUCTION / 'dexkit/SnsCommentLayoutResolver.kt', PRODUCTION / 'dexkit/DexCacheIdentity.kt',
                  FIXTURES / 'Scheduler.kt', FIXTURES / 'Suite.kt', extracted]
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                               '-jvm-target', '17', '-classpath', cp, '-d', str(classes)] + list(map(str, kotlin)),
                       check=True, timeout=120)
        subprocess.run(java + ['-cp', cp, 'snscontractv2.SuiteKt'], check=True, timeout=30)


if __name__ == '__main__':
    main()
