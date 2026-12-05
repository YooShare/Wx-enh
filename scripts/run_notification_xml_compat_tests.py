#!/usr/bin/env python3
"""Offline regression for CustomNotificationRuntime's XML detail rendering.

Compiles the real WeChatMessage parser and extracts the actual production
nativeLikeDetail/stripGroupSenderPrefix/sanitizeDetail/firstNotBlank functions
from CustomNotificationRuntime.kt into a tiny synthetic harness. No copied
formatting logic, Gradle, network, Android execution, database, user messages,
plugins or configuration are used. Only cached local Kotlin compiler jars are
accepted; all fixtures are synthetic XML/text.
"""
from pathlib import Path
import hashlib
import os
import re
import shlex
import subprocess
import tempfile

from run_notice_fix_tests import cached

ROOT = Path(__file__).resolve().parents[1]
RUNTIME = ROOT / "app/src/main/java/dev/yoo/hooks/items/customnotify/CustomNotificationRuntime.kt"
MODEL = ROOT / "app/src/main/java/dev/yoo/hooks/api/model/WeChatMessage.kt"
TYPES = ROOT / "app/src/main/java/dev/yoo/hooks/api/model/WeChatMessageTypes.kt"
RUNNER = Path(__file__).resolve()
FUNCTIONS = (
    "nativeLikeDetail",
    "stripGroupSenderPrefix",
    "sanitizeDetail",
    "firstNotBlank",
)

HARNESS = r'''package dev.yoo.hooks.items.customnotify.synthetic

import dev.yoo.hooks.api.model.WeChatMessage

class NativeDetailHarness {
__EXTRACTED_PRODUCTION_FUNCTIONS__
    fun render(raw: String): String = nativeLikeDetail(raw)
}

object NotificationXmlRegression {
    private var checks = 0

    private fun same(expected: String, actual: String, label: String) {
        checks++
        if (expected != actual) {
            throw AssertionError("$label expected=<$expected> actual=<$actual>")
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val harness = NativeDetailHarness()

        same("A & B <menu>", harness.render(
            "<msg><appmsg><title>A &amp; B &lt;menu&gt;</title><type>5</type></appmsg></msg>"
        ), "standard XML entities decode once")
        same("literal &lt;x&gt;", harness.render(
            "<msg><appmsg><title>literal &amp;lt;x&amp;gt;</title><type>5</type></appmsg></msg>"
        ), "double-escaped text is not decoded twice")
        same("literal &amp;lt;x&amp;gt;", harness.render(
            "<msg><appmsg><title><![CDATA[literal &amp;lt;x&amp;gt;]]></title><type>5</type></appmsg></msg>"
        ), "CDATA entity spelling remains literal")
        same("line1 & line2 part3", harness.render(
            "<msg><appmsg><title>  line1 \n  &amp; line2 <![CDATA[ \n part3   ]]></title>" +
                "<type>5</type></appmsg></msg>"
        ), "multi-part multiline XML text is whitespace-folded")
        same("description fallback", harness.render(
            "<msg><appmsg><des> description   fallback </des><type>5</type></appmsg></msg>"
        ), "des fallback")
        same("description fallback", harness.render(
            "<msg><appmsg><description> description   fallback </description><type>5</type></appmsg></msg>"
        ), "description fallback")
        same("content fallback", harness.render(
            "<msg><appmsg><content> content   fallback </content><type>5</type></appmsg></msg>"
        ), "content fallback")
        same("group title", harness.render(
            "synthetic_sender:\n<msg><appmsg><title> group   title </title><type>5</type></appmsg></msg>"
        ), "group sender prefix is removed before XML parsing")
        same("plain &lt; fallback", harness.render("  plain &amp;lt; fallback  "),
            "non-XML raw fallback retains one legacy sanitize pass")
        same("plain &lt; text", harness.render("  plain &amp;lt; text  "),
            "plain text path retains legacy entity decoding")
        same("[收到一条新消息]", harness.render(
            "<msg><appmsg><type>5</type></appmsg></msg>"
        ), "XML without readable detail retains placeholder")
        same("first title", harness.render(
            "<msg><appmsg><title> first   title </title><des>later description</des></appmsg></msg>"
        ), "title keeps priority over fallback fields")

        println("Notification XML compatibility PASS: checks=$checks; " +
            "real WeChatMessage parser + extracted production render/sanitize functions; synthetic inputs only")
    }
}
'''


def extract_function(source: str, name: str) -> str:
    signature = re.compile(r"(?m)^\s*private\s+fun\s+" + re.escape(name) + r"\s*\(")
    matches = list(signature.finditer(source))
    if len(matches) != 1:
        raise SystemExit(f"Expected one production private function {name}, found {len(matches)}")
    start = matches[0].start()
    opening = source.find("{", matches[0].end())
    if opening < 0:
        raise SystemExit(f"Missing function body for production function {name}")

    depth = 0
    index = opening
    state = "code"
    while index < len(source):
        char = source[index]
        next_char = source[index + 1] if index + 1 < len(source) else ""
        if state == "line_comment":
            if char == "\n":
                state = "code"
        elif state == "block_comment":
            if char == "*" and next_char == "/":
                state = "code"
                index += 1
        elif state == "string":
            if char == "\\":
                index += 1
            elif char == '"':
                state = "code"
        elif state == "triple_string":
            if source.startswith('"""', index):
                state = "code"
                index += 2
        elif state == "char":
            if char == "\\":
                index += 1
            elif char == "'":
                state = "code"
        else:
            if char == "/" and next_char == "/":
                state = "line_comment"
                index += 1
            elif char == "/" and next_char == "*":
                state = "block_comment"
                index += 1
            elif source.startswith('"""', index):
                state = "triple_string"
                index += 2
            elif char == '"':
                state = "string"
            elif char == "'":
                state = "char"
            elif char == "{":
                depth += 1
            elif char == "}":
                depth -= 1
                if depth == 0:
                    return source[start:index + 1].strip()
        index += 1
    raise SystemExit(f"Unterminated body for production function {name}")


def kotlin_toolchain():
    # Keep compiler and stdlib matched, preferring the version used by the
    # already validated message-source runner, then other actual cache entries.
    compiler_jar = cached("org.jetbrains.kotlin", "kotlin-compiler-embeddable", "2.4.20", False)
    if compiler_jar is None:
        compiler_jar = cached("org.jetbrains.kotlin", "kotlin-compiler-embeddable")
    version = compiler_jar.parents[1].name
    stdlib = cached("org.jetbrains.kotlin", "kotlin-stdlib", version)
    compiler = [compiler_jar, stdlib]
    for artifact in ("kotlin-script-runtime", "kotlin-reflect", "kotlin-daemon-embeddable"):
        dependency = cached("org.jetbrains.kotlin", artifact, version, False)
        if dependency is None:
            dependency = cached("org.jetbrains.kotlin", artifact, required=False)
        if dependency is not None:
            compiler.append(dependency)
    for group, artifact in (
        ("org.jetbrains.kotlinx", "kotlinx-coroutines-core-jvm"),
        ("org.jetbrains.intellij.deps", "trove4j"),
        ("org.jetbrains", "annotations"),
    ):
        dependency = cached(group, artifact, required=False)
        if dependency is not None:
            compiler.append(dependency)
    runtime = [stdlib]
    annotations = cached("org.jetbrains", "annotations", required=False)
    if annotations is not None:
        runtime.append(annotations)
    return version, compiler, runtime


def main():
    for source in (RUNTIME, MODEL, TYPES):
        if not source.is_file():
            raise SystemExit(f"Missing production source: {source.relative_to(ROOT)}")
    production_text = RUNTIME.read_text(encoding="utf-8")
    extracted = "\n\n".join(extract_function(production_text, name) for name in FUNCTIONS)
    fixture_text = HARNESS.replace("__EXTRACTED_PRODUCTION_FUNCTIONS__", extracted)
    version, compiler, runtime = kotlin_toolchain()
    java = shlex.split(os.environ.get("JAVA", "java"))

    tracked = (RUNTIME, MODEL, TYPES, RUNNER)
    hashes = {str(path.relative_to(ROOT)): hashlib.sha256(path.read_bytes()).hexdigest() for path in tracked}
    print("Compiling actual WeChatMessage parser and extracting production CustomNotificationRuntime functions.", flush=True)
    print(f"Offline cached Kotlin compiler/stdlib: {version}", flush=True)
    print("No Gradle, network, device, real notification or user data.", flush=True)

    with tempfile.TemporaryDirectory(prefix="notification-xml-compat-") as temporary:
        temp = Path(temporary)
        classes = temp / "classes"
        classes.mkdir()
        generated = temp / "NativeDetailHarness.kt"
        generated.write_text(fixture_text, encoding="utf-8")
        classpath = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run(
            java + ["-Xmx384m", "-cp", os.pathsep.join(map(str, compiler)),
                    "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                    "-jvm-target", "17", "-module-name", "notification_xml_compat",
                    "-classpath", classpath, "-d", str(classes),
                    str(MODEL), str(TYPES), str(generated)],
            cwd=ROOT, check=True, timeout=90,
        )
        subprocess.run(
            java + ["-Xmx256m", "-cp", classpath,
                    "dev.yoo.hooks.items.customnotify.synthetic.NotificationXmlRegression"],
            cwd=ROOT, check=True, timeout=30,
        )

    for relative, expected in hashes.items():
        actual = hashlib.sha256((ROOT / relative).read_bytes()).hexdigest()
        if actual != expected:
            raise SystemExit("Source changed during notification XML fixture: " + relative)
        print("source_sha256=" + expected + " " + relative, flush=True)
    print("Boundary: source-bound formatter and actual parser only; no Android runtime acceptance.", flush=True)


if __name__ == "__main__":
    main()
