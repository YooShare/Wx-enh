#!/usr/bin/env python3
"""Explicit, reversible source-tree migration to the Yoo namespace (dry-run by default).

Only app source/test/resources, app build/keep/mapping and development scripts are
transformed. Build output, signing files, user data, third-party code/binaries and
historical release records are outside this operation. Current source bytes are
backed up before edits; moved source paths and both hashes are recorded.
"""
from pathlib import Path
import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
import re
import tempfile

ROOT = Path(__file__).resolve().parents[1]
REPLACEMENTS = (('h.Hchat', 'dev.yoo'), ('h/Hchat', 'dev/yoo'), ('h_Hchat', 'dev_yoo'),
                ('HCHAT', 'YOO'), ('Hchat', 'Yoo'), ('hchat', 'yoo'))
TEXT_SUFFIXES = {'.java', '.kt', '.kts', '.xml', '.c', '.h', '.pro', '.map', '.py', '.sh', '.cjs', '.js', '.json', '.prop', '.list', '.md', '.txt'}
CURRENT_DOCS = ('README.md', 'docs/SCRIPT_PLUGIN_API.md', 'docs/WXENH_NAMESPACE_REFACTOR.md',
                'docs/WXENH_LOCAL_PLUGINS.md')
PRESERVE_TOKENS = ('Hchat-alt-entry', 'Hchat_ci', 'Hchat_Group')
LEGACY_STORAGE = ROOT / 'app/src/main/java/h/Hchat/preferences/HchatStorage.kt'

def migrated_source(path):
    return path.suffix in TEXT_SUFFIXES or path.name.endswith('.kt.in')
# Real external URLs and upstream copyright/license statements are provenance, not local identity.
URL = re.compile(r'(?:https?://|git@)[^\s\"\'<>`)]*')

def transform(text):
    lines = []
    for line in text.splitlines(keepends=True):
        urls = []
        def mask(match):
            urls.append(match.group())
            return f'\x00URL{len(urls)-1}\x00'
        if re.search(r'copyright|spdx-license|licensed under', line, re.I):
            lines.append(line)
            continue
        line = URL.sub(mask, line)
        tokens = []
        for token in PRESERVE_TOKENS:
            if token in line:
                tokens.append((token, f'\x00KEEP{len(tokens)}\x00'))
                line = line.replace(token, tokens[-1][1])
        for old, new in REPLACEMENTS:
            line = line.replace(old, new)
        for index, token in enumerate(urls):
            line = line.replace(f'\x00URL{index}\x00', token)
        for original, marker in tokens:
            line = line.replace(marker, original)
        lines.append(line)
    return ''.join(lines)

def destination(relative):
    # Package roots are real filesystem paths, not forwarding aliases.
    parts = relative.as_posix()
    for old, new in REPLACEMENTS:
        parts = parts.replace(old, new)
    return ROOT / parts

def source_files():
    paths = set()
    for directory in ('app/src', 'scripts'):
        for path in (ROOT / directory).rglob('*'):
            if path.is_file() and not path.is_symlink() and migrated_source(path) and '__pycache__' not in path.parts:
                if path.resolve() == Path(__file__).resolve() or 'migration' in path.parts or 'tests/storage' in path.as_posix() or path.name in (
                    'run_yoo_migration_tests.py', 'YooNamespacePreprocess.java',
                    'YooNamespacePreprocessTest.java', 'run_yoo_namespace_tests.py', 'download_release_apk.sh',
                    'refactor_product_namespace.py', 'verify_public_compatibility.py', 'verify_yoo_abi.py'): 
                    continue
                if path == LEGACY_STORAGE or path == ROOT / 'app/src/main/java/dev/yoo/preferences/YooStorage.kt':
                    continue
                # Terminal/third-party assets retain their upstream identity and source.
                if 'third_party' in path.parts or 'terminal' in path.parts:
                    continue
                paths.add(path)
    for name in ('app/build.gradle.kts', 'app/proguard-rules.pro', 'settings.gradle.kts') + CURRENT_DOCS:
        path = ROOT / name
        if path.is_file(): paths.add(path)
    # Signed historical mappings are immutable. A new translated R8 mapping is generated separately.
    return sorted(paths)

def plan():
    result = []
    for source in source_files():
        data = source.read_bytes()
        text = data.decode('utf-8')
        target = destination(source.relative_to(ROOT))
        updated = transform(text).encode('utf-8')
        if source == target and data == updated:
            continue
        if target != source and target.exists():
            raise RuntimeError(f'Target already exists: {target}')
        assert source.resolve().is_relative_to(ROOT.resolve())
        assert target.resolve().is_relative_to(ROOT.resolve())
        result.append((source, target, data, updated))
    targets = [str(item[1]) for item in result]
    assert len(targets) == len(set(targets)), 'Target collision'
    for source, target, _, _ in result:
        if source != target:
            assert source.is_relative_to(ROOT / 'app/src') or source.is_relative_to(ROOT / 'scripts'), source
        assert source == source.resolve(), f'Symlink source: {source}'
        assert target == target.resolve(), f'Symlink target ancestor: {target}'
    return result

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    items = plan()
    summary = {'source_files': len(items), 'moved_files': sum(s != d for s,d,_,_ in items),
               'byte_changes': sum(a != b for _,_,a,b in items), 'status': 'plan'}
    if not args.apply:
        print(json.dumps(summary, indent=2))
        return
    stamp = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
    backup = ROOT.parent / 'toolchain' / ('yoo-140-source-backup-' + stamp)
    assert not backup.exists()
    backup.mkdir(parents=True)
    manifest = []
    # Capture every source before applying any edit, including pending UI work.
    for source, target, old, new in items:
        assert source.read_bytes() == old, f'Concurrent edit: {source}'
        saved = backup / source.relative_to(ROOT)
        saved.parent.mkdir(parents=True, exist_ok=True)
        saved.write_bytes(old)
        manifest.append({'source': str(source.relative_to(ROOT)), 'target': str(target.relative_to(ROOT)),
            'before_sha256': hashlib.sha256(old).hexdigest(), 'after_sha256': hashlib.sha256(new).hexdigest()})
    (backup / 'manifest.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n')
    # Revalidate both ends for the full plan before the first publication.
    for source, target, old, new in items:
        assert source == source.resolve() and source.read_bytes() == old, f'Concurrent source edit: {source}'
        if source != target:
            assert not target.exists() and not target.is_symlink(), f'Concurrent target creation: {target}'
        assert target == target.resolve(), f'Changed target ancestor: {target}'
    written, removed = [], []
    try:
        for source, target, old, new in items:
            assert source == source.resolve() and source.read_bytes() == old, source
            target.parent.mkdir(parents=True, exist_ok=True)
            assert target == target.resolve(), target
            if source != target:
                # Exclusive open protects a destination created after planning.
                with target.open('xb') as stream:
                    stream.write(new)
                    stream.flush()
                    os.fsync(stream.fileno())
            else:
                fd, temporary = tempfile.mkstemp(prefix='.yoo-stage-', dir=target.parent)
                try:
                    with os.fdopen(fd, 'wb') as stream:
                        stream.write(new); stream.flush(); os.fsync(stream.fileno())
                    assert source == source.resolve() and source.read_bytes() == old, source
                    os.chmod(temporary, source.stat().st_mode & 0o777)
                    os.replace(temporary, target)
                finally:
                    temp = Path(temporary)
                    if temp.exists():
                        assert temp.resolve().parent == target.parent.resolve()
                        temp.unlink()
            written.append((source, target, old, new))
        # Every copy exists and has the planned bytes before removing an original source.
        for source, target, old, new in items:
            assert target == target.resolve() and target.read_bytes() == new, target
            if source != target: assert source.read_bytes() == old, source
        for source, target, old, new in items:
            if source != target:
                assert source == source.resolve() and source.is_relative_to(ROOT), source
                assert source.read_bytes() == old and target.read_bytes() == new
                source.unlink()
                removed.append((source, old))
    except BaseException:
        # Restore only files still matching this transaction. A concurrent user's edit wins.
        for source, old in removed:
            if not source.exists():
                source.parent.mkdir(parents=True, exist_ok=True)
                with source.open('xb') as stream: stream.write(old)
        for source, target, old, new in reversed(written):
            if target == target.resolve() and target.is_file() and target.read_bytes() == new:
                if source == target:
                    target.write_bytes(old)
                else:
                    assert target.is_relative_to(ROOT), target
                    target.unlink()
        (backup / 'inspection_required').write_text('Migration rolled back; inspect concurrent changes before retry.\n')
        raise
    summary.update(status='applied', backup=str(backup))
    (ROOT.parent / 'toolchain/yoo-140-namespace-migration.json').write_text(json.dumps(summary, indent=2) + '\n')
    print(json.dumps(summary, indent=2))

if __name__ == '__main__':
    main()
