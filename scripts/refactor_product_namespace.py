#!/usr/bin/env python3
"""Reviewed, collision-checked Wx-enh feature namespace migration; default is dry-run.

This script never invokes Gradle, tests, Android, a network client or user plugins.
Only the explicit implementation/test moves and references below are changed.
Run after the UI editor finishes saving, so its import-only updates are coherent.
"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sys
import uuid

ROOT = Path(__file__).resolve().parents[1]
BACKUP_ROOT = ROOT.parent / 'toolchain' / 'wxenh-130-refactor-backup'

# Each file listed here was read before adding this mapping. Settings/schema
# classes, the shared statistics repository and public scripting ABI stay put.
FILE_MOVES = {
    'app/src/main/java/h/Hchat/hooks/items/antirecall/AntiRecallFeature.kt':
        'app/src/main/java/dev/wxenh/feature/antirecall/AntiRecallFeature.kt',
    'app/src/main/java/h/Hchat/hooks/items/antirecall/AntiRecallSettingsProvider.kt':
        'app/src/main/java/dev/wxenh/feature/antirecall/AntiRecallSettingsProvider.kt',
    'app/src/main/java/h/Hchat/hooks/items/antirecall/RecallNoticeDelivery.kt':
        'app/src/main/java/dev/wxenh/feature/antirecall/RecallNoticeDelivery.kt',
    'app/src/main/java/h/Hchat/hooks/items/musicorder/QQMusicOrderFeature.kt':
        'app/src/main/java/dev/wxenh/feature/music/QQMusicOrderFeature.kt',
    'app/src/main/java/h/Hchat/hooks/items/musicorder/QQMusicOrderRuntime.kt':
        'app/src/main/java/dev/wxenh/feature/music/QQMusicOrderRuntime.kt',
    'app/src/main/java/h/Hchat/hooks/items/musicorder/QQMusicClient.kt':
        'app/src/main/java/dev/wxenh/feature/music/QQMusicClient.kt',
    'app/src/main/java/h/Hchat/hooks/items/musicorder/QQMusicSongMatcher.kt':
        'app/src/main/java/dev/wxenh/feature/music/QQMusicSongMatcher.kt',
    'app/src/main/java/h/Hchat/hooks/items/musicorder/QQMusicOrderSettingsProvider.kt':
        'app/src/main/java/dev/wxenh/feature/music/QQMusicOrderSettingsProvider.kt',
    'app/src/main/java/h/Hchat/hooks/items/quickterminate/QuickTerminateFeature.kt':
        'app/src/main/java/dev/wxenh/feature/terminate/QuickTerminateFeature.kt',
    'app/src/main/java/h/Hchat/hooks/items/quickterminate/QuickTerminateSettingsProvider.kt':
        'app/src/main/java/dev/wxenh/feature/terminate/QuickTerminateSettingsProvider.kt',
    'app/src/main/java/h/Hchat/hooks/items/swipequote/SwipeQuoteFeature.kt':
        'app/src/main/java/dev/wxenh/feature/gesture/SwipeQuoteFeature.kt',
    'app/src/main/java/h/Hchat/hooks/items/swipequote/SwipeQuoteSettingsProvider.kt':
        'app/src/main/java/dev/wxenh/feature/gesture/SwipeQuoteSettingsProvider.kt',
    'app/src/main/java/h/Hchat/hooks/items/swipequote/SwipeQuoteWorkScope.kt':
        'app/src/main/java/dev/wxenh/feature/gesture/SwipeQuoteWorkScope.kt',
    'app/src/main/java/h/Hchat/hooks/items/fakescancamera/FakeScanCameraFeature.kt':
        'app/src/main/java/dev/wxenh/feature/scan/FakeScanCameraFeature.kt',
    'app/src/main/java/h/Hchat/hooks/items/fakescancamera/FakeScanCameraSettingsProvider.kt':
        'app/src/main/java/dev/wxenh/feature/scan/FakeScanCameraSettingsProvider.kt',
    'app/src/main/java/h/Hchat/hooks/items/inputhint/InputHintFeature.kt':
        'app/src/main/java/dev/wxenh/feature/input/InputHintFeature.kt',
    'app/src/main/java/h/Hchat/hooks/items/inputhint/InputHintSettingsProvider.kt':
        'app/src/main/java/dev/wxenh/feature/input/InputHintSettingsProvider.kt',
    'app/src/test/java/h/Hchat/hooks/items/antirecall/RecallNoticeDeliveryTest.kt':
        'app/src/test/java/dev/wxenh/feature/antirecall/RecallNoticeDeliveryTest.kt',
    'app/src/test/java/h/Hchat/hooks/items/musicorder/QQMusicClientTest.kt':
        'app/src/test/java/dev/wxenh/feature/music/QQMusicClientTest.kt',
    'app/src/test/java/h/Hchat/hooks/items/musicorder/QQMusicSongMatcherTest.kt':
        'app/src/test/java/dev/wxenh/feature/music/QQMusicSongMatcherTest.kt',
    'app/src/test/java/h/Hchat/hooks/items/swipequote/SwipeQuoteWorkScopeTest.kt':
        'app/src/test/java/dev/wxenh/feature/gesture/SwipeQuoteWorkScopeTest.kt',
}
PACKAGE_MOVES = {
    'h.Hchat.hooks.items.antirecall': 'dev.wxenh.feature.antirecall',
    'h.Hchat.hooks.items.musicorder': 'dev.wxenh.feature.music',
    'h.Hchat.hooks.items.quickterminate': 'dev.wxenh.feature.terminate',
    'h.Hchat.hooks.items.swipequote': 'dev.wxenh.feature.gesture',
    'h.Hchat.hooks.items.fakescancamera': 'dev.wxenh.feature.scan',
    'h.Hchat.hooks.items.inputhint': 'dev.wxenh.feature.input',
}
# Explicit top-level types: a package-prefix replacement would also rename
# deliberately retained Settings/data types and therefore is inappropriate.
TYPE_GROUPS = {
    'h.Hchat.hooks.items.antirecall': (
        'AntiRecallFeature', 'AntiRecallSettingsProvider', 'RecallNoticeDelivery',
        'RecallNoticeDeliveryTest'),
    'h.Hchat.hooks.items.musicorder': (
        'QQMusicOrderFeature', 'QQMusicOrderRuntime', 'QQMusicClient',
        'QQMusicSongMatcher', 'QQMusicOrderSettingsProvider', 'QQMusicTrack',
        'QQMusicSearchResult', 'QQMusicClientTest', 'QQMusicSongMatcherTest',
        'QQMusicLiveSmoke'),
    'h.Hchat.hooks.items.quickterminate': (
        'QuickTerminateFeature', 'QuickTerminateRuntime', 'QuickTerminateSettingsProvider'),
    'h.Hchat.hooks.items.swipequote': (
        'SwipeQuoteFeature', 'SwipeQuoteSettingsProvider', 'SwipeQuoteWorkScope',
        'SwipeQuoteWorkScopeTest'),
    'h.Hchat.hooks.items.fakescancamera': (
        'FakeScanCameraFeature', 'FakeScanCameraSettingsProvider'),
    'h.Hchat.hooks.items.inputhint': (
        'InputHintFeature', 'InputHintSettingsProvider'),
}
RETAINED_PEERS = {
    'h.Hchat.hooks.items.antirecall': ('AntiRecallSettings',),
    'h.Hchat.hooks.items.musicorder': ('QQMusicOrderSettings',),
    'h.Hchat.hooks.items.quickterminate': ('QuickTerminateSettings',),
    'h.Hchat.hooks.items.swipequote': ('SwipeQuoteSettings',),
    'h.Hchat.hooks.items.fakescancamera': ('FakeScanCameraSettings',),
    'h.Hchat.hooks.items.inputhint': (
        'InputHintSettings', 'InputHintStats', 'OutgoingMessageStatsRepository'),
}
FEATURE_IDS = {
    'antirecall/AntiRecallFeature.kt': 'anti_recall',
    'music/QQMusicOrderFeature.kt': 'qq_music_order',
    'terminate/QuickTerminateFeature.kt': 'quick_terminate',
    'gesture/SwipeQuoteFeature.kt': 'swipe_quote',
    'scan/FakeScanCameraFeature.kt': 'fake_scan_camera',
    'input/InputHintFeature.kt': 'input_hint',
}
TYPE_MOVES = {
    f'{old}.{name}': f'{PACKAGE_MOVES[old]}.{name}'
    for old, names in TYPE_GROUPS.items() for name in names
}
PACKAGE_RE = re.compile(r'(?m)^package\s+([A-Za-z_][\w.]*)\s*;?[^\S\n]*$')


def safe_path(relative: str) -> Path:
    candidate = ROOT / relative
    resolved = candidate.resolve()
    if not resolved.is_relative_to(ROOT):
        raise ValueError(f'Path escapes repository: {relative}')
    if candidate.is_symlink():
        raise ValueError(f'Symlink target requires review: {relative}')
    return candidate


def digest(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def read_text(path: Path) -> str:
    return path.read_bytes().decode('utf-8')


def replace_type_references(text: str) -> str:
    for old, new in sorted(TYPE_MOVES.items(), key=lambda pair: -len(pair[0])):
        text = re.sub(r'(?<![\w.])' + re.escape(old) + r'(?![\w])', new, text)
    return text


def add_imports(text: str, names: list[str], java: bool = False) -> str:
    if not names:
        return text
    match = PACKAGE_RE.search(text)
    if not match:
        raise ValueError('Expected a native source package declaration')
    existing = set(re.findall(r'(?m)^import\s+([\w.]+)', text))
    missing = sorted(set(names) - existing)
    if not missing:
        return text
    suffix = ';' if java else ''
    imports = '\n\n' + '\n'.join('import ' + name + suffix for name in missing)
    return text[:match.end()] + imports + text[match.end():]


def rewrite_native(text: str, relative: str, moved: bool) -> str:
    match = PACKAGE_RE.search(text)
    package = match.group(1) if match else None
    result = replace_type_references(text)
    if moved:
        if package not in PACKAGE_MOVES:
            raise ValueError(f'Unexpected package for reviewed move: {relative}: {package}')
        result, count = re.subn(
            r'(?m)^package\s+' + re.escape(package) + r'(?=\s|;|$)',
            'package ' + PACKAGE_MOVES[package], result, count=1)
        if count != 1:
            raise ValueError(f'Package declaration drifted: {relative}')
        retained = [f'{package}.{name}' for name in RETAINED_PEERS[package]
                    if re.search(r'\b' + re.escape(name) + r'\b', result)]
        result = add_imports(result, retained, relative.endswith('.java'))
    elif package in TYPE_GROUPS:
        # Retained old-package source with a same-package dependency on a moved
        # implementation receives an explicit import; its package stays stable.
        imports = [f'{PACKAGE_MOVES[package]}.{name}' for name in TYPE_GROUPS[package]
                   if re.search(r'\b' + re.escape(name) + r'\b', result)]
        result = add_imports(result, imports, relative.endswith('.java'))
    return result


def rewrite_runner(text: str) -> str:
    result = replace_type_references(text)
    for old, new in sorted(FILE_MOVES.items(), key=lambda pair: -len(pair[0])):
        result = result.replace(old, new)
    # This one inspected runner embeds an optional Kotlin smoke source. Its
    # package moves with QQMusicClient; retained InputHint fixture packages stay.
    result = result.replace("live.write_text('''package h.Hchat.hooks.items.musicorder\n",
                            "live.write_text('''package dev.wxenh.feature.music\n")
    return result


def candidate_files() -> list[Path]:
    paths = set()
    for prefix in ('app/src', 'scripts'):
        for path in (ROOT / prefix).rglob('*'):
            if path.is_file() and path != Path(__file__).resolve() and (
                    path.suffix in {'.kt', '.java', '.py', '.cjs', '.sh'}
                    or path.name.endswith(('.kt.in', '.java.in'))):
                paths.add(path)
    return sorted(paths)


def protected_files() -> list[Path]:
    fixed = [
        'app/build.gradle.kts', 'build.gradle.kts', 'app/proguard-rules.pro',
        'app/compat/public-api-1.1.0.map', 'app/src/main/AndroidManifest.xml',
        'app/src/main/java/h/Hchat/preferences/ConfigStore.kt',
        'app/src/main/java/h/Hchat/preferences/HchatStorage.kt',
        'app/src/main/java/h/Hchat/preferences/TermsGate.kt',
        'app/src/main/java/h/Hchat/loader/utils/NativeLibraryLoader.java',
        'app/src/main/java/h/Hchat/crash/NativeCrashBridge.java',
        'app/src/main/cpp/hchat_crash.c',
        'app/src/main/java/h/Hchat/ModernEntry.java',
        'app/src/main/java/h/Hchat/ModuleEntry.java',
        'app/src/main/java/h/Hchat/hooks/core/FeatureRegistry.kt',
        'app/src/main/java/h/Hchat/hooks/items/inputhint/OutgoingMessageStatsRepository.kt',
        'app/src/main/java/h/Hchat/hooks/items/scheduledtask/ScheduledTaskFeature.kt',
        'app/src/main/java/h/Hchat/hooks/items/scheduledtask/ScheduledTaskSettings.kt',
    ]
    paths = {safe_path(path) for path in fixed}
    for prefix in ('app/src/main/jniLibs', 'app/src/main/resources', 'app/src/main/res',
                   'app/src/main/java/h/Hchat/hooks/items/script'):
        paths.update(path for path in (ROOT / prefix).rglob('*') if path.is_file())
    paths.update((ROOT / 'app/src/main/java/h/Hchat/hooks/items').rglob('*Settings.kt'))
    return sorted(path for path in paths if path.is_file())


def assert_contract_roots() -> None:
    required = {
        'app/build.gradle.kts': ('applicationId = "h.Hchat.wx8078"',),
        'app/src/main/java/h/Hchat/preferences/HchatStorage.kt': ('"Hchat8078"',),
        'app/src/main/java/h/Hchat/preferences/ConfigStore.kt':
            ('"Hchat_global_config"', '"Hchat_feature_"'),
        'app/src/main/resources/META-INF/xposed/java_init.list':
            ('dev.wxenh.runtime.WxEnhModule',),
        'app/src/main/java/h/Hchat/hooks/items/script/ScriptPluginRuntime.kt':
            ('"Hchat/脚本插件"',),
    }
    for relative, tokens in required.items():
        text = read_text(safe_path(relative))
        for token in tokens:
            if token not in text:
                raise ValueError(f'Compatibility root changed: {relative}: {token}')
    rules = read_text(safe_path('app/proguard-rules.pro'))
    mapping = read_text(safe_path('app/compat/public-api-1.1.0.map'))
    for old in TYPE_MOVES:
        # A class-root keep or owner mapping means an overlooked binary contract.
        if re.search(r'(?m)^\s*-keep\b[^\n]*\b' + re.escape(old) + r'(?:\s|\{|$)', rules):
            raise ValueError(f'Moved type has a keep root: {old}')
        if re.search(r'(?m)^' + re.escape(old) + r'\s+->', mapping):
            raise ValueError(f'Moved type owns retained API mapping: {old}')


def migration_plan() -> tuple[dict[str, bytes], dict[str, bytes]]:
    originals: dict[str, bytes] = {}
    changed: dict[str, bytes] = {}
    destinations = list(FILE_MOVES.values())
    if len(destinations) != len(set(destinations)):
        raise ValueError('Duplicate destination in explicit move table')
    for old, new in FILE_MOVES.items():
        source, destination = safe_path(old), safe_path(new)
        if not source.is_file():
            raise ValueError(f'Reviewed source missing: {old}')
        if destination.exists():
            raise ValueError(f'Destination collision: {new}')
    for path in candidate_files():
        relative = path.relative_to(ROOT).as_posix()
        raw = path.read_bytes()
        text = raw.decode('utf-8')
        if relative.startswith('app/src/'):
            result = rewrite_native(text, relative, relative in FILE_MOVES)
        else:
            result = rewrite_runner(text)
        target = FILE_MOVES.get(relative, relative)
        encoded = result.encode('utf-8')
        if encoded != raw or target != relative:
            originals[relative] = raw
            changed[target] = encoded
    missing = set(FILE_MOVES) - set(originals)
    if missing:
        raise ValueError(f'Explicit moves omitted from candidate scan: {sorted(missing)}')
    # Edited UI files get import/FQN updates only; an AST/body redesign is outside
    # this migration. A concurrent editor is detected again immediately before apply.
    for relative in originals:
        if '/ui/' in relative and relative.startswith('app/src/'):
            expected = replace_type_references(originals[relative].decode('utf-8')).encode('utf-8')
            if changed[relative] != expected:
                raise ValueError(f'Unexpected UI change beyond type references: {relative}')
    protected = {path.relative_to(ROOT).as_posix() for path in protected_files()}
    overlap = (set(originals) | set(changed)) & protected
    if overlap:
        raise ValueError(f'Plan edits a retained contract file: {sorted(overlap)}')
    return originals, changed


def verify_applied() -> dict[str, int]:
    assert_contract_roots()
    for old, new in FILE_MOVES.items():
        if safe_path(old).exists() or not safe_path(new).is_file():
            raise ValueError(f'Move incomplete: {old} -> {new}')
        expected = PACKAGE_MOVES['.'.join(Path(old).parts[4:-1])]
        actual = PACKAGE_RE.search(read_text(safe_path(new)))
        if not actual or actual.group(1) != expected:
            raise ValueError(f'Wrong new package: {new}')
    stale = []
    patterns = [re.compile(r'(?<![\w.])' + re.escape(old) + r'(?![\w])')
                for old in TYPE_MOVES]
    for path in candidate_files():
        text = read_text(path)
        if any(pattern.search(text) for pattern in patterns):
            stale.append(path.relative_to(ROOT).as_posix())
        if path.is_relative_to(ROOT / 'scripts') and any(old in text for old in FILE_MOVES):
            stale.append(path.relative_to(ROOT).as_posix() + ': stale source path')
    if stale:
        raise ValueError(f'Stale moved references: {stale}')
    assembly = read_text(safe_path('app/src/main/java/dev/wxenh/product/FeatureAssembly.kt'))
    for suffix, stable_id in FEATURE_IDS.items():
        feature = read_text(safe_path('app/src/main/java/dev/wxenh/feature/' + suffix))
        if f'const val ID = "{stable_id}"' not in feature:
            raise ValueError(f'Feature ID changed: {suffix}')
        domain, name = suffix.split('/')
        if f'import dev.wxenh.feature.{domain}.{name[:-3]}' not in assembly:
            raise ValueError(f'Product assembly misses new implementation: {suffix}')
    return {'production_files': sum('/main/' in path for path in FILE_MOVES),
            'test_files': sum('/test/' in path for path in FILE_MOVES),
            'feature_domains': len(PACKAGE_MOVES)}


def apply_plan(originals: dict[str, bytes], changed: dict[str, bytes]) -> Path:
    # Preserve the current working tree, rather than a Git baseline, including
    # someone else's existing changes to a reference file.
    protected_before = {path: digest(path.read_bytes()) for path in protected_files()}
    for relative, original in originals.items():
        if safe_path(relative).read_bytes() != original:
            raise ValueError(f'Concurrent edit detected; regenerate plan: {relative}')
    for destination in FILE_MOVES.values():
        if safe_path(destination).exists():
            raise ValueError(f'Concurrent destination collision: {destination}')
    stamp = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ') + '-' + uuid.uuid4().hex[:8]
    backup = BACKUP_ROOT / stamp
    backup.mkdir(parents=True, exist_ok=False)
    manifest = {'root': str(ROOT), 'file_moves': FILE_MOVES,
                'before_sha256': {name: digest(data) for name, data in originals.items()},
                'after_sha256': {name: digest(data) for name, data in changed.items()},
                'protected_sha256': {path.relative_to(ROOT).as_posix(): value
                                     for path, value in protected_before.items()},
                'state': 'prepared'}
    for relative, original in originals.items():
        target = backup / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(original)
    log = backup / 'manifest.json'
    log.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    try:
        # All destinations are prepared before removing old paths. Every updated
        # file has its current bytes in the backup; atomic replace limits partial files.
        for relative, data in changed.items():
            target = safe_path(relative)
            target.parent.mkdir(parents=True, exist_ok=True)
            temporary = target.with_name(target.name + '.wxenh-refactor-' + stamp)
            try:
                with temporary.open('xb') as output:
                    output.write(data)
                    output.flush()
                    os.fsync(output.fileno())
                os.replace(temporary, target)
            finally:
                if temporary.exists():
                    temporary.unlink()
        for old, new in FILE_MOVES.items():
            source = safe_path(old)
            if source.read_bytes() != originals[old]:
                raise ValueError(f'Source changed during migration: {old}')
            if not safe_path(new).is_file():
                raise ValueError(f'Destination missing before source removal: {new}')
            source.unlink()
        summary = verify_applied()
        for path, value in protected_before.items():
            if digest(path.read_bytes()) != value:
                raise ValueError(f'Retained contract changed: {path.relative_to(ROOT)}')
        manifest['state'] = 'applied'
        manifest['verification'] = summary
        log.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        print(json.dumps({'status': 'applied', 'backup': str(backup),
                          'changed_files': len(changed), **summary}, ensure_ascii=False))
        return backup
    except Exception as error:
        # Stop for inspection, retaining the prepared manifest and original bytes.
        # Blind retries/automatic rollback could overwrite another editor's new work.
        manifest['state'] = 'inspection_required'
        manifest['error'] = str(error)
        log.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        raise RuntimeError(f'Inspect partial migration and backup before another write: {backup}') from error


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--apply', action='store_true', help='apply the reviewed migration once')
    mode.add_argument('--check', action='store_true', help='read-only verification after migration')
    args = parser.parse_args()
    if args.check:
        print(json.dumps({'status': 'verified', **verify_applied()}, ensure_ascii=False))
        return
    assert_contract_roots()
    originals, changed = migration_plan()
    print(json.dumps({'status': 'planned', 'file_moves': FILE_MOVES,
                      'reference_files': sorted(set(originals) - set(FILE_MOVES)),
                      'protected_file_count': len(protected_files()),
                      'backup_root': str(BACKUP_ROOT)}, ensure_ascii=False, indent=2))
    if args.apply:
        apply_plan(originals, changed)


if __name__ == '__main__':
    main()
