#!/usr/bin/env python3
"""Offline contract checks for extracted production SNS comment helpers.

Compiles the current private method bodies and field arrays verbatim, not a copy
of their implementation. Map-backed nodes and a tiny KavaReflector/config boundary
are synthetic fixtures, not WeChat/SnsObject data. Scope: field selection, strict
boxed Int/Long handling, comment keys and deletion marks ONLY. No DB/ART/hooks,
protobuf serialization, real accounts, Gradle or network; cached Kotlin jars only.
"""
from pathlib import Path
import os
import re
import shlex
import subprocess
import tempfile
from run_notice_fix_tests import cached

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'app/src/main/java/dev/yoo/hooks/items/moments/SnsAntiRecallFeature.kt'
METHODS = (
    'markCommentDeleted', 'commentKey', 'commentContentField', 'firstPositiveInt',
    'firstPositiveLong', 'stringField', 'intField', 'longField', 'markText',
)
ARRAYS = (
    'COMMENT_CONTENT_FIELDS', 'COMMENT_CREATE_TIME_FIELDS',
    'COMMENT_LOCAL_ID_FIELDS', 'COMMENT_SERVER_ID_FIELDS',
)
# Ignore braces inside strings/comments while locating these block-bodied methods.
TOKENS = re.compile(r'//[^\n]*|/\*[\s\S]*?\*/|"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[{}]')


def extract_method(source, name):
    signature = re.compile(r'^    private fun ' + re.escape(name) + r'\(', re.M)
    matches = list(signature.finditer(source))
    if len(matches) != 1:
        raise SystemExit(f'Expected exactly one production method: {name}')
    start = matches[0].start()
    opening = source.index('{', matches[0].end())
    depth = 0
    for token in TOKENS.finditer(source, opening):
        if token.group() == '{':
            depth += 1
        elif token.group() == '}':
            depth -= 1
            if depth == 0:
                return source[start:token.end()]
    raise SystemExit(f'Unbalanced production method: {name}')


def extract_array(source, name):
    matches = re.findall(r'^        private val ' + re.escape(name) + r' = [^\n]+$', source, re.M)
    if len(matches) != 1:
        raise SystemExit(f'Expected exactly one production array: {name}')
    return matches[0]


BOUNDARIES = r'''
package snscontract

class Node(val fields: MutableMap<String, Any?>) {
    val writes = mutableListOf<String>()
}

// Linking fixture only: no host reflection, classes, preferences or persistence.
object KavaReflector {
    fun readField(target: Any, name: String): Any? = (target as Node).fields[name]
    fun writeField(target: Any, name: String, value: Any?): Boolean {
        val node = target as Node
        if (!node.fields.containsKey(name)) return false
        node.fields[name] = value
        node.writes.add(name)
        return true
    }
}

class CommentContract(private val configuredMark: String) {
    private fun commentCustomMarkText(): String = configuredMark
    fun key(node: Node): String = commentKey(node)
    fun mark(node: Node): Boolean = markCommentDeleted(node)
'''

CHECKS = r'''
private var assertions = 0
private fun expect(expected: Any?, actual: Any?, label: String) {
    check(expected == actual) { "$label: expected=[$expected], actual=[$actual]" }
    assertions++
}

private fun node(vararg overrides: Pair<String, Any?>): Node {
    val fields = linkedMapOf<String, Any?>(
        "d" to "alice", "h" to "body", "i" to 42, "m" to 0, "r" to 0L,
        // Positive alternate fields must never become this comment's ID/time.
        "q" to 901L, "n" to 902, "p" to 903, "t" to 904,
        "j" to 905, "o" to "reply-user", "u" to listOf("rich-text")
    )
    fields.putAll(overrides)
    return Node(fields)
}

fun main() {
    val contract = CommentContract("[deleted]")
    val fallback = "fallback:alice:42:body"
    expect("svr:123", contract.key(node("r" to 123L, "m" to 456)), "r before m")
    expect("local:456", contract.key(node("m" to 456)), "m when r zero despite q decoy")
    expect(fallback, contract.key(node()), "all positive q/n/p/t/j decoys ignored")
    expect(fallback, contract.key(node("r" to -1L, "m" to -2)), "negative IDs still fall back")
    for (field in listOf("r", "m")) {
        val missing = node()
        missing.fields.remove(field)
        expect(fallback, contract.key(missing), "missing $field falls back")
    }
    for (bad in listOf<Any?>(123, 123.0, 123.toShort(), "123", null)) {
        expect(fallback, contract.key(node("r" to bad)), "r requires Long: $bad")
    }
    for (bad in listOf<Any?>(456L, 4294967297L, 456.0, 456.toShort(), "456", null)) {
        expect(fallback, contract.key(node("m" to bad)), "m requires Int: $bad")
    }
    for (bad in listOf<Any?>(42L, 42.0, 42.toShort(), "42", null)) {
        expect("fallback:alice:0:body", contract.key(node("i" to bad)), "i requires Int; never n: $bad")
    }
    expect("fallback:bob:42:body", contract.key(node("d" to "bob")), "username d retained")
    expect("fallback:alice:42:正文", contract.key(node("h" to "正文")), "Unicode body h")

    val ordinary = node("h" to "正文")
    val before = ordinary.fields.toMap()
    expect(true, contract.mark(ordinary), "normal mark succeeds")
    expect("[deleted] 正文", ordinary.fields["h"], "mark changes h")
    expect(before.filterKeys { it != "h" }, ordinary.fields.filterKeys { it != "h" }, "only h changed")
    expect(listOf("h"), ordinary.writes, "only h written")
    expect("fallback:alice:42:正文", contract.key(ordinary), "key stable after mark prefix")
    expect(true, contract.mark(ordinary), "second mark succeeds")
    expect("[deleted] 正文", ordinary.fields["h"], "second mark does not duplicate")
    expect(listOf("h"), ordinary.writes, "second mark performs no write")

    val embedded = node("h" to "text [deleted] already")
    expect(true, contract.mark(embedded), "existing mark anywhere retained")
    expect(emptyList<String>(), embedded.writes, "existing mark is not rewritten")
    val blank = node("h" to "")
    expect(true, contract.mark(blank), "blank content can be marked")
    expect("[deleted]", blank.fields["h"], "blank gets mark only")
    expect("fallback:alice:42:", contract.key(blank), "blank key ignores added prefix")

    // Deliberately malformed field values test rejection, not actual host schemas.
    val wrongContent = node("h" to null, "m" to "must-not-be-content")
    val wrongBefore = wrongContent.fields.toMap()
    expect(false, contract.mark(wrongContent), "no fallback from missing h to String m")
    expect("fallback:alice:42:", contract.key(wrongContent), "m String not ID or content")
    expect(wrongBefore, wrongContent.fields, "wrong content leaves every field intact")
    expect(emptyList<String>(), wrongContent.writes, "wrong content causes no writes")
    val absentContent = node("m" to "must-not-be-content")
    absentContent.fields.remove("h")
    expect(false, contract.mark(absentContent), "absent h rejects mark")
    val nonStringContent = node("h" to 7, "m" to "must-not-be-content")
    expect(false, contract.mark(nonStringContent), "non-String h rejects mark")

    println("PASS: $assertions SNS comment contract assertions; skipped=0")
    println("Scope: extracted production field/key/mark helpers; synthetic boundary only; DB/ART/protobuf/WeChat data=absent")
}
'''


def main():
    source = SOURCE.read_text(encoding='utf-8')
    methods = '\n\n'.join(extract_method(source, name) for name in METHODS)
    arrays = '\n'.join(extract_array(source, name) for name in ARRAYS)
    harness = (BOUNDARIES + methods + '\n    companion object {\n' + arrays
               + '\n    }\n}\n' + CHECKS)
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
    print('Offline: extracting current SNS comment helpers; no host data or Gradle.', flush=True)
    with tempfile.TemporaryDirectory(prefix='wx8080-sns-comment-') as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        kotlin = temp / 'SnsCommentContract.kt'
        kotlin.write_text(harness, encoding='utf-8')
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(java + ['-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                              'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect',
                              '-jvm-target', '17', '-classpath', cp, '-d', str(classes), str(kotlin)],
                       check=True, timeout=120)
        subprocess.run(java + ['-cp', cp, 'snscontract.SnsCommentContractKt'],
                       check=True, timeout=30)


if __name__ == '__main__':
    main()
