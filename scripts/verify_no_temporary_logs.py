#!/usr/bin/env python3
"""Read-only guard for the two cleaned historical runtime diagnostics.

Only repository source is read. This does not build, use the network, inspect
user settings/plugins/logs, or prohibit normal failure logs, public log APIs,
explicit packet logging, crash reports or transaction journals.
"""

from pathlib import Path
import re
import sys


ROOT = Path(__file__).resolve().parent.parent
JAVA = ROOT / "app/src/main/java/dev/yoo"
MOMENTS = JAVA / "hooks/items/momentsfake/MomentsFakeForwardRuntime.kt"
LINK_PARSE = JAVA / "hooks/items/linkparse/LinkParseRuntime.kt"
SETTINGS_UI = JAVA / "ui/miuix/MiuixSettingsPage.kt"
DISABLED_VERBOSE_SOURCES = (
    JAVA / "dexkit/DexFinder.java",
    JAVA / "dexkit/SettingsDexFinder.java",
    JAVA / "hooks/api/ui/SettingsInjector.java",
)

TEMP_MARKERS = r"\b(?:ATMARK|ATDIAG)\b"
MOMENTS_DIAGNOSTICS = (
    r"\b(?:trace|debugLoggingEnabled|openDiagnosticWindow|"
    r"installImprovePageDiagnostic|logImprovePageDiagnostic|"
    r"scheduleReloadDiagnostics|logRegisteredState|installQueryDiagnostic|"
    r"logUserQueryDiagnostic|logTimelineQueryDiagnostic|diagnosticCaller|"
    r"scanDiagnosticCursor|findNestedDiagnosticValue|FakeForwardCursorDiagnostic|"
    r"loggedQueryDiagnostics|reloadDiagnosticSequence|diagnosticUntilElapsed|"
    r"MAX_DIAGNOSTIC_[A-Z_]+|DIAGNOSTIC_WINDOW_MS|"
    r"CACHE_USER_QUERY(?:_PREDICATE)?|CACHE_TIMELINE_QUERY|CACHE_IMPROVE_PAGE_QUERY)\b"
)
LINK_DIAGNOSTICS = (
    r"\b(?:info\s*\(|Log\s*\.\s*[vdi]\s*\(|"
    r"readVideoMetadata\b|VideoMetadata\b|MediaMetadataRetriever\b)|"
    r"\[Yoo:LinkParse\]\s+timing\b"
)


def label(path: Path) -> str:
    return path.relative_to(ROOT).as_posix()


def forbid(path: Path, text: str, pattern: str, rule: str, failures: list[str]) -> None:
    for match in re.finditer(pattern, text):
        line = text.count("\n", 0, match.start()) + 1
        failures.append(f"{label(path)}:{line}: {rule}")


def require(path: Path, text: str, pattern: str, rule: str, failures: list[str]) -> None:
    if re.search(pattern, text) is None:
        failures.append(f"{label(path)}: missing retained {rule}")


def main() -> int:
    failures: list[str] = []
    texts: dict[Path, str] = {}
    for path in (MOMENTS, LINK_PARSE, SETTINGS_UI):
        if not path.is_file():
            failures.append(f"{label(path)}: required source missing")
        else:
            texts[path] = path.read_text(encoding="utf-8")

    for path in (MOMENTS, LINK_PARSE):
        if path in texts:
            forbid(path, texts[path], TEMP_MARKERS, "temporary message marker", failures)

    for path in DISABLED_VERBOSE_SOURCES:
        if not path.is_file():
            failures.append(f"{label(path)}: required source missing")
            continue
        text = path.read_text(encoding="utf-8")
        forbid(path, text, r"\bVERBOSE\s*=\s*false\b|\blogDetail\s*\(",
               "removed compile-time-disabled verbose diagnostic code", failures)

    if MOMENTS in texts:
        text = texts[MOMENTS]
        forbid(MOMENTS, text, MOMENTS_DIAGNOSTICS, "removed fake-forward diagnostic helper", failures)
        for pattern, rule in (
            (r"val idLookupHit = snsApi\.cachedNativeSnsInfoLookup\(idText\)\.nativeInfo != null\s+"
             r"if \(!idLookupHit\)\s*\{\s*return fail\(\"校验朋友圈本地查询\"", "ID-lookup failure gate"),
            (r"if \(!seqMatchesId \|\| !aboveOlder \|\| !belowNewer\)", "pagination validation"),
            (r"if \(rewrittenSourceType != TIMELINE_SOURCE_TYPE\)", "source-type validation"),
            (r"values\.remove\(\"rowid\"\)", "cloned row-ID removal"),
            (r"snsApi\.getSnsPostList\(ID_POSITION_QUERY_LIMIT\)", "real timeline ID positioning"),
            (r"if \(!lookup\.querySucceeded\)", "ID collision-query failure gate"),
            (r"requested and TIMELINE_SOURCE_TYPE\.inv\(\)", "source-type guard mask"),
            (r"snsApi\.updateCachedNativeSnsInfo\(info, notifyObservers = false\)", "source-type repair write"),
            (r"logger\(\"朋友圈伪转发创建异常:", "creation error logger"),
            (r"logger\(\"朋友圈伪转发创建失败 \[", "required-stage error logger"),
            (r"logger\(\"朋友圈伪转发本地删除失败，已阻止服务端删除\"", "local-delete error logger"),
            (r"param\.result = null\s+val numericId", "failed-delete server guard"),
        ):
            require(MOMENTS, text, pattern, rule, failures)
        for name in (
            "reloadCurrentTimeline", "reloadTimelineAdapter", "refreshImproveMvvmList",
            "locateTimelineLocalReloadMethod", "installTimelineAdapterTracker",
            "installSourceTypeGuard", "repairRegisteredSourceTypes", "installDeleteGuard",
        ):
            require(MOMENTS, text, rf"\bfun {name}\s*\(", name, failures)

    if LINK_PARSE in texts:
        text = texts[LINK_PARSE]
        forbid(LINK_PARSE, text, LINK_DIAGNOSTICS, "removed link-parser info/timing helper", failures)
        for pattern, rule in (
            (r"pendingUploads\.computeIfAbsent\(key\).*\.addLast\(upload\)", "pending-upload registration"),
            (r"MessageDigest\.getInstance\(\"MD5\"\)", "upload MD5 calculation"),
            (r"queue\.removeIf \{ now - it\.createdAt > CACHE_TTL \}", "pending-upload TTL"),
            (r"if \(status == 5 && upload\.file\.exists\(\)\) upload\.file\.delete\(\)", "failed-upload file deletion"),
            (r"if \(!submitted && target\.exists\(\)\) target\.delete\(\)", "rejected-video cleanup"),
            (r"images\.drop\(submittedCount\).*image\.file\.delete\(\)", "unsent-gallery cleanup"),
            (r"LinkParseGallerySupport\.isVerified\(match\.platform\)", "gallery verification gate"),
            (r"HLog\.e\(\"\[Yoo:LinkParse\] 发送失败\"", "send failure log"),
            (r"HLog\.e\(\"\[Yoo:LinkParse\] 消息写入观察失败\"", "message-write failure log"),
        ):
            require(LINK_PARSE, text, pattern, rule, failures)
        for name in ("registerUpload", "md5File", "observeUploadCompletion", "cleanupPendingUploads"):
            require(LINK_PARSE, text, rf"\bfun {name}\s*\(", name, failures)

    if SETTINGS_UI in texts:
        text = texts[SETTINGS_UI]
        forbid(
            SETTINGS_UI, text,
            r"\b(?:forwardDebugLog|KEY_FAKE_FORWARD_DEBUG_LOG|DEFAULT_FAKE_FORWARD_DEBUG_LOG)\b|"
            r"输出伪转发创建、分页、刷新和清理诊断",
            "removed fake-forward diagnostic UI", failures,
        )
        # Historical schema constants elsewhere are not user settings to erase.
        require(SETTINGS_UI, text, r"confirmClearMomentsFakeForwards", "clear-fake-forwards action", failures)

    if failures:
        print("FAIL: temporary-log cleanup contract", file=sys.stderr)
        for failure in sorted(set(failures)):
            print(f"  {failure}", file=sys.stderr)
        return 1
    print("PASS: temporary helpers/UI removed; ID/reload/guards/errors/upload cleanup retained")
    print("Scope: two runtime sources and their obsolete UI entry; no device/build verification.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
