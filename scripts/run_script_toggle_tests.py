#!/usr/bin/env python3
"""Freshly compile the production plugin toggle controller and test lifecycle boundaries.

Uses the existing JDK/Kotlin distribution, exact Android/runtime seams and synthetic
state only. Does not run Gradle, an APK, user plugins, WeChat, accounts, DB or network.
Generated sources, logs and report stay under build/script-toggle-tests/run-*.
"""
from pathlib import Path
import argparse
import hashlib
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT.parent / ".dev-tools"
FIXTURES = ROOT / "scripts/tests/script_toggle"
PRODUCTION = [ROOT / ("app/src/main/java/dev/yoo/hooks/items/script/" + name)
              for name in ("ScriptPluginToggleController.kt", "ScriptPluginSettings.kt")]
UI = ROOT / "app/src/main/java/dev/yoo/ui/miuix/MiuixSettingsPagePages.kt"
RUNTIME = ROOT / "app/src/main/java/dev/yoo/hooks/items/script/ScriptPluginRuntime.kt"
EXPECTED_CASES = 33
MIN_ASSERTIONS = 497


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def run(command, log):
    with log.open("w", encoding="utf-8", newline="\n") as output:
        completed = subprocess.run(list(map(str, command)), stdout=output, stderr=subprocess.STDOUT, timeout=180)
    text = log.read_text(encoding="utf-8", errors="replace")
    if completed.returncode:
        print(text, file=sys.stderr)
        raise subprocess.CalledProcessError(completed.returncode, command)
    return text


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path, default=Path(os.environ.get("WXENH_JAVA_HOME", TOOLS / "jdk-21.0.10")))
    parser.add_argument("--gradle-user-home", type=Path, default=Path(os.environ.get("GRADLE_USER_HOME", TOOLS / "gradle-user-home")))
    args = parser.parse_args()
    suffix = ".exe" if os.name == "nt" else ""
    java = args.java_home / "bin" / ("java" + suffix)
    if not java.is_file():
        installed = shutil.which("java")
        if not installed:
            parser.error("Existing local JDK required; no download attempted")
        java = Path(installed)
    compilers = sorted(args.gradle_user_home.glob("wrapper/dists/**/lib/kotlin-compiler-embeddable-*.jar"))
    if not compilers:
        parser.error("Existing local bundled Kotlin compiler required; no download attempted")
    compiler = compilers[-1]
    version = re.fullmatch(r"kotlin-compiler-embeddable-(.+)\.jar", compiler.name).group(1)
    stdlib = compiler.parent / f"kotlin-stdlib-{version}.jar"
    annotations = sorted(compiler.parent.glob("annotations-*.jar"))
    if not stdlib.is_file() or not annotations:
        parser.error("Bundled Kotlin stdlib and annotations are required")
    suite = FIXTURES / "ScriptPluginToggleSuite.kt"
    support_file = FIXTURES / "support_sources.py"
    tracked = PRODUCTION + [UI, RUNTIME, suite, support_file, Path(__file__).resolve()]
    digests = {path: sha256(path) for path in tracked}
    ui_source = UI.read_text(encoding="utf-8")
    settings_page = ui_source.split("fun ScriptPluginSettingsContent(", 1)[1].split("fun ScriptPluginManagerPage(", 1)[0]
    for forbidden in ("ScriptPluginManager.listForDisplay", "ScriptPluginRuntime.listPlugins",
                      "ScriptPluginRuntime.isPluginEnabled", "ScriptPluginRuntime.canOpenSettings",
                      "ScriptPluginRuntime.scriptDir", "ScriptPluginRuntime.subscribePluginCatalog",
                      "YooStorage.preferences", "Thread("):
        if forbidden in settings_page:
            raise AssertionError("Settings page retains a main-thread I/O/lifecycle boundary: " + forbidden)
    for required in ("ScriptPluginToggleController.create(context)", "toggleController.start(",
                      "onDispose { toggleController.close() }", "toggleController.setGlobalEnabled(next)",
                      "toggleController.setPluginEnabled(plugin.id, next)", "ScriptPluginRuntime.callOpenSettings(plugin.id)",
                      "!toggleState.globalPending", "enabled = !pending", "summary = summary",
                      "onFailure(message: String, error: Throwable)"):
        if required not in settings_page:
            raise AssertionError("Missing production settings wiring: " + required)
    if "正在切换" in settings_page:
        raise AssertionError("Plugin toggles must not insert a transient switching subtitle")
    global_body = RUNTIME.read_text(encoding="utf-8").split("fun setGlobalEnabled(", 1)[1].split("fun setPluginEnabled(", 1)[0]
    if "notifyPluginCatalogChanged()\n        return result" not in global_body:
        raise AssertionError("Global final preferences must be visible through the existing catalog observer")
    spec = importlib.util.spec_from_file_location("script_toggle_support", support_file)
    support = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(support)
    parent = ROOT / "build/script-toggle-tests"
    parent.mkdir(parents=True, exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix="run-", dir=parent)).resolve()
    sources = []
    for name, text in support.all_sources().items():
        source = work / "sources" / name
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_text(text, encoding="utf-8", newline="\n")
        sources.append(source)
    classes = work / "classes"
    classes.mkdir()
    cp = os.pathsep.join(map(str, [classes, stdlib, annotations[-1]]))
    command = [java, "-Xmx512m", "-cp", str(compiler.parent / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
               "-no-stdlib", "-no-reflect", "-jvm-target", "17", "-classpath", cp, "-d", classes]
    run(command + PRODUCTION + sources + [suite], work / "compile-production-suite.log")
    output = run([java, "-Xmx256m", "-cp", cp, "dev.yoo.hooks.items.script.ScriptPluginToggleSuiteKt"], work / "suite.log")
    cases = [line.removeprefix("PASS ") for line in output.splitlines() if line.startswith("PASS ")]
    reports = [json.loads(line.split("=", 1)[1]) for line in output.splitlines() if line.startswith("SCRIPT_TOGGLE_RESULT=")]
    if len(reports) != 1 or reports[0].get("status") != "PASS" or reports[0].get("cases") != EXPECTED_CASES:
        raise AssertionError("Incomplete suite result: " + repr(reports))
    if len(cases) != EXPECTED_CASES or len(set(cases)) != EXPECTED_CASES or reports[0].get("assertions", 0) < MIN_ASSERTIONS:
        raise AssertionError("Incomplete unique cases/assertions: " + repr(reports))
    for path, digest in digests.items():
        if sha256(path) != digest:
            raise AssertionError("Source changed during regression: " + str(path))
    report = {
        "schema": "script-toggle/offline-regression/v1", **reports[0], "test_cases": cases,
        "production_controller_compile": "PASS", "settings_ui_wiring": "PASS", "global_catalog_wiring": "PASS",
        "source_frozen": True, "source_sha256": {str(path.relative_to(ROOT)): value for path, value in digests.items()},
        "boundaries": [
            "Real production ScriptPluginToggleController.kt and ScriptPluginSettings.kt freshly compiled, no source extraction",
            "Explicit synthetic Android Looper/Handler, storage, manager and runtime boundary seams; factory backend is exercised",
            "Real serial executor, latches and completion barriers; every blocking boundary asserts a non-UI thread",
            "UI source wiring checked for direct list/source/settings/preference reads and raw lifecycle threads",
            "No Gradle/APK/native build, user plugin execution, WeChat, account, DB, network or device/ART validation",
        ],
    }
    report_path = work / "report.json"
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"Script toggle PASS: cases={len(cases)}; assertions={reports[0]['assertions']}; production controller=PASS; wiring=PASS")
    print("Report: " + str(report_path))


if __name__ == "__main__":
    main()
