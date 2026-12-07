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


def java_block(source: str, marker: str) -> str:
    start = source.index("{", source.index(marker))
    tokens = re.finditer(r'//[^\n]*|/\*.*?\*/|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[{}]', source[start:], re.DOTALL)
    depth = 0
    for token in tokens:
        if token.group() == "{":
            depth += 1
        elif token.group() == "}":
            depth -= 1
            if depth == 0:
                return source[start + 1:start + token.start()]
    raise AssertionError("unterminated Java block: " + marker)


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
    host_policy = read_source("app/src/main/java/dev/yoo/compat/HostLoadPolicy.java")
    bootstrap = read_source("app/src/main/java/dev/yoo/runtime/YooModule.java")
    eligibility = java_block(host_policy, "public static boolean isEligible(")
    check(
        'TARGET_PACKAGE = "com.tencent.mm"' in host_policy
        and "TARGET_PACKAGE.equals(packageName)" in eligibility
        and "YooHostScope.isSupportedProcess(processName)" in eligibility
        and "is64Bit && hasVersionMetadata(versionName, versionCode)" in eligibility,
        "host eligibility lost exact package/process/64-bit/version metadata boundaries",
    )
    metadata = java_block(host_policy, "public static boolean hasVersionMetadata(")
    check(
        "versionName != null" in metadata and "!versionName.trim().isEmpty()" in metadata
        and "versionCode > 0L" in metadata,
        "host eligibility accepts missing version metadata",
    )
    check(
        "knownProfile" not in eligibility and "WeChatHostProfile" not in eligibility
        and "return WeChatHostProfile.forVersion(versionName, versionCode);"
        in java_block(host_policy, "public static WeChatHostProfile knownProfile("),
        "known profile contracts were coupled back into host eligibility",
    )
    runtime_gate = java_block(host_runtime, "public void onPackageReady(")
    check(
        re.search(r"!HostLoadPolicy\.isEligible\(host\.packageName,\s*host\.processName,\s*Process\.is64Bit\(\),\s*host\.versionName,\s*host\.versionCode\)", runtime_gate) is not None
        and "host == null" in runtime_gate
        and "entryInstalled.compareAndSet(false, true)" in runtime_gate
        and "isSupportedHostVersion(" not in runtime_gate and "knownProfile(" not in runtime_gate,
        "HostRuntime no longer uses metadata eligibility independently of known profiles",
    )
    bootstrap_gate = java_block(bootstrap, "@Override public void onPackageReady(")
    check(
        "extends XposedModule" in bootstrap
        and 'KavaReflector.findDeclaredMethod(Application.class, "attach", Context.class)' in bootstrap_gate
        and re.search(r"!HostLoadPolicy\.isEligible\(info\.packageName,\s*processName,\s*Process\.is64Bit\(\),\s*info\.versionName,\s*code\)", bootstrap_gate) is not None
        and "isSupportedHostVersion(" not in bootstrap_gate,
        "API102 attach lifecycle or host eligibility changed",
    )
    unknown_profile = java_block(bootstrap_gate, "if (HostLoadPolicy.knownProfile(")
    check(
        "尚未验证" in unknown_profile
        and re.search(r"\b(?:return|throw)\b", unknown_profile) is None
        and bootstrap_gate.index("HostLoadPolicy.knownProfile(") < bootstrap_gate.index("delegate.onPackageReady(host);"),
        "unknown profiles must log their validation boundary and still reach HostRuntime",
    )
    profile = read_source("app/src/main/java/dev/yoo/compat/WeChatHostProfile.java")
    check(
        'new WeChatHostProfile("8.0.78", 3180L)' in profile
        and 'new WeChatHostProfile("8.0.80", 3220L)' in profile
        and "return null;" in java_block(profile, "public static WeChatHostProfile forVersion("),
        "exact known profile contracts changed",
    )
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
        ("GAME_EMOJI", "game_emoji_result"),
        ("MESSAGE_TIME", "yoo_message_time"),
        ("CHAT_TIME_STYLE", "chat_time_style"),
        ("STATUS_TEXT_LIMIT", "status_text_limit"),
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
