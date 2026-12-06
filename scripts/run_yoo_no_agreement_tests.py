#!/usr/bin/env python3
"""Static contract for removing Yoo's first-use agreement gate safely."""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
JAVA_ROOT = ROOT / "app/src/main/java/dev/yoo"


def read_source(relative_path: str) -> str:
    return (ROOT / relative_path).read_text(encoding="utf-8")


def check(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def git_bytes(*args: str) -> bytes:
    result = subprocess.run(
        ["git", *args],
        cwd=ROOT,
        check=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    return result.stdout


def test_agreement_gate_removed() -> None:
    source_files = list(JAVA_ROOT.rglob("*.kt")) + list(JAVA_ROOT.rglob("*.java"))
    forbidden = (
        "TermsGate",
        "FirstUseAgreementDialog",
        "Yoo 使用协议与免责声明",
        "同意并继续",
        "terms_accepted",
        "terms_version",
    )
    leftovers = [
        f"{path.relative_to(ROOT)}: {marker}"
        for path in source_files
        for text in (path.read_text(encoding="utf-8"),)
        for marker in forbidden
        if marker in text
    ]
    check(not leftovers, "agreement gate remains in module sources: " + "; ".join(leftovers))


def test_host_process_boundaries_preserved() -> None:
    host_runtime = read_source("app/src/main/java/dev/yoo/runtime/HostRuntime.java")
    host_scope = read_source("app/src/main/java/dev/yoo/YooHostScope.java")
    entry_guard = """if (!YooModule.TARGET_PACKAGE.equals(host.packageName)
                || !YooHostScope.isSupportedProcess(host.processName)
                || !YooModule.isSupportedHostVersion(host.versionName, host.versionCode)
                || !Process.is64Bit() || !entryInstalled.compareAndSet(false, true)) return;"""
    check(entry_guard in host_runtime, "HostRuntime target/metadata/64-bit/process guard changed")
    module = read_source("app/src/main/java/dev/yoo/runtime/YooModule.java")
    check("WeChatHostCompatibility.canAttempt(versionName, versionCode)" in module,
          "loading gate must delegate to metadata eligibility, not exact verified profiles")
    check("WeChatHostProfile.supports(versionName, versionCode)" not in module,
          "exact profile support must not become the global loading gate again")
    check('TARGET_PACKAGE = "com.tencent.mm";' in module
          and "!TARGET_PACKAGE.equals(param.getPackageName())" in module
          and "!TARGET_PACKAGE.equals(param.getApplicationInfo().packageName)" in module
          and "!TARGET_PACKAGE.equals(param.getApplicationInfo().processName)" in module
          and "!param.isSystemServer()" in module
          and "&& Process.is64Bit()" in module,
          "API102 module package/process/64-bit boundaries changed")
    check(
        "final boolean appBrandProcess = YooHostScope.isAppBrandProcess(host.processName);" in host_runtime,
        "HostRuntime no longer distinguishes the AppBrand process",
    )
    after_hook = host_runtime.split("@Override protected void afterHookedMethod", 1)[1]
    app_brand = re.search(r"if \(appBrandProcess\) \{(?P<body>.*?)\n {24}\}", after_hook, re.DOTALL)
    check(
        app_brand is not None
        and "ScriptPluginRuntime.installAppBrandProcess(" in app_brand.group("body")
        and "return;" in app_brand.group("body")
        and "CrashReportRuntime.install(app, HostRuntime.this.getClass().getClassLoader());" in after_hook
        and "if (!appBrandProcess && YooModule.TARGET_PACKAGE.equals(app.getPackageName())) {" in host_runtime,
        "HostRuntime main/AppBrand initialization split changed",
    )
    check(
        'for (int index = 0; index <= 4; index++)' in host_scope
        and 'return "com.tencent.mm".equals(processName) || isAppBrandProcess(processName);' in host_scope
        and '("com.tencent.mm:appbrand" + index).equals(processName)' in host_scope,
        "YooHostScope supported process names changed",
    )


def test_feature_ids_and_enable_checks_preserved() -> None:
    manager = read_source("app/src/main/java/dev/yoo/hooks/core/FeatureManager.kt")
    feature = read_source("app/src/main/java/dev/yoo/hooks/core/Feature.kt")
    catalog = read_source("app/src/main/java/dev/yoo/product/FeatureCatalog.java")
    check("if (!feature.isEnabled(context))" in manager, "per-feature enabled check was removed")
    check("feature.install(context)" in manager, "enabled features are no longer installed")
    check("featureId != null && featureId != feature.featureId()" in manager,
          "feature-ID config-change filter was removed")
    check(
        'context.configStore().getGlobalBoolean(featureId() + "_enabled", true)' in feature,
        "default per-feature enable preference changed",
    )
    expected_ids = (
        ("ANTI_RECALL", "anti_recall"),
        ("SNS_ANTI_RECALL", "sns_anti_recall"),
        ("MUSIC", "qq_music_order"),
        ("SCHEDULE", "scheduled_task"),
        ("TERMINATE", "quick_terminate"),
        ("LOCAL_PLUGINS", "script_plugin"),
        ("GESTURES", "swipe_quote"),
        ("MOMENTS_ADS", "remove_moments_ads"),
        ("INPUT_HINT", "input_hint"),
        ("SCAN_CAMERA", "fake_scan_camera"),
        ("TYPING_REPORT_BLOCK", "block_typing_report"),
        ("EMOJI_SAVE", "emoji_save"),
        ("CALL_MEDIA_LIMIT", "call_media_limit"),
        ("PROFILE_ID", "profile_id"),
    )
    for name, value in expected_ids:
        check(f'public static final String {name} = "{value}";' in catalog,
              f"product feature ID changed: {name}")
    ids = re.search(
        r"private static final List<String> IDS = Collections.unmodifiableList\(Arrays.asList\((.*?)\)\);",
        catalog,
        re.DOTALL,
    )
    check(
        ids is not None
        and [name.strip() for name in ids.group(1).split(",") if name.strip()]
        == [name for name, _ in expected_ids],
        "product feature ID list changed",
    )


def test_tracked_license_bytes_unchanged() -> None:
    tracked = [item.decode("utf-8") for item in git_bytes("ls-files", "--cached", "-z").split(b"\0") if item]
    license_name = re.compile(r"^(?:LICENSE|LICENCE|NOTICE|COPYING)(?:[._-].*)?$", re.IGNORECASE)
    paths = [path for path in tracked if license_name.match(Path(path).name)]
    check(bool(paths), "no tracked license/notice files found for byte-preservation check")
    changed: list[str] = []
    missing: list[str] = []
    for relative_path in paths:
        current = ROOT / relative_path
        if not current.is_file():
            missing.append(relative_path)
            continue
        expected = git_bytes("show", f"HEAD:{relative_path}")
        if current.read_bytes() != expected:
            changed.append(relative_path)
    check(not missing, "tracked license/notice file missing: " + ", ".join(missing))
    check(not changed, "tracked license/notice bytes changed: " + ", ".join(changed))


def main() -> int:
    tests = (
        test_agreement_gate_removed,
        test_host_process_boundaries_preserved,
        test_feature_ids_and_enable_checks_preserved,
        test_tracked_license_bytes_unchanged,
    )
    for test in tests:
        test()
        print(f"PASS {test.__name__}")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (AssertionError, OSError, subprocess.CalledProcessError) as failure:
        print(f"FAIL {failure}", file=sys.stderr)
        raise SystemExit(1)
