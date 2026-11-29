#!/usr/bin/env python3
"""Verify final modern-module packaging and DEX namespace boundaries."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import zipfile


def dex_types_and_classes(data):
    if data[:4] != b'dex\n':
        raise ValueError('Expected a standard DEX')
    u32 = lambda off: struct.unpack_from('<I', data, off)[0]
    count, offset = u32(56), u32(60)
    strings = []
    for index in range(count):
        pos = u32(offset + 4 * index)
        while data[pos] & 128:
            pos += 1
        pos += 1
        end = data.index(b'\0', pos)
        strings.append(data[pos:end].decode('utf-8', 'replace'))
    types = [strings[u32(u32(68) + 4 * index)] for index in range(u32(64))]
    classes = {}
    for index in range(u32(96)):
        pos = u32(100) + 32 * index
        own, parent = u32(pos), u32(pos + 8)
        classes[types[own]] = None if parent == 0xffffffff else types[parent]
    return types, classes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--out', type=Path)
    args = parser.parse_args()
    path = args.apk.resolve(strict=True)
    report = {'apk': str(path), 'size': path.stat().st_size,
              'sha256': hashlib.sha256(path.read_bytes()).hexdigest()}
    with zipfile.ZipFile(path) as archive:
        bad = archive.testzip()
        assert bad is None, f'Corrupt ZIP member: {bad}'
        names = archive.namelist()
        assert 'assets/xposed_init' not in names, 'Legacy entry remains'
        metadata = {}
        for name in ('java_init.list', 'scope.list', 'module.prop'):
            metadata[name] = archive.read('META-INF/xposed/' + name).decode().strip()
        entry = metadata['java_init.list']
        assert entry == 'dev.yoo.runtime.YooModule', f'Unexpected module entry: {entry}'
        assert metadata['scope.list'] == 'com.tencent.mm'
        props = dict(line.split('=', 1) for line in metadata['module.prop'].splitlines()
                     if line.strip() and not line.lstrip().startswith('#') and '=' in line)
        assert props['minApiVersion'].strip() == '102'
        assert props['targetApiVersion'].strip() == '102'
        assert props['staticScope'].strip() == 'true'
        report['metadata'] = metadata
        assert 'classes.dex' in names, 'Primary classes.dex is missing'
        classes, types, dex_files = {}, set(), []
        for name in names:
            if re.fullmatch(r'classes\d*\.dex', name):
                current_types, current_classes = dex_types_and_classes(archive.read(name))
                types.update(current_types)
                classes.update(current_classes)
                dex_files.append(name)
        entry_descriptor = 'L' + entry.replace('.', '/') + ';'
        assert classes.get(entry_descriptor) == 'Lio/github/libxposed/api/XposedModule;', 'YooModule must directly extend XposedModule'
        assert classes.get('Ldev/yoo/ModernEntry;') == entry_descriptor, 'Compatibility entry alias drifted'
        old_owned_types = sorted(t for t in types
                                 if t.lstrip('[').startswith(('Ldev/wxenh/', 'Lh/Hchat/')))
        assert not old_owned_types, f'Old owned type namespace remains: {old_owned_types[:10]}'
        for required in ('Ldev/yoo/ModuleEntry;', 'Ldev/yoo/dexkit/DexFinder;',
                         'Ldev/yoo/utils/KavaReflector;', 'Lorg/luckypray/dexkit/DexKitBridge;',
                         'Ldev/yoo/loader/utils/NativeLibraryLoader;'):
            assert required in classes, f'Missing required module class: {required}'
        assert not any(t.startswith('Lde/robv/android/xposed/') for t in types), 'Legacy API reference remains'
        assert not any(t.startswith('Lio/github/libxposed/api/') for t in classes), 'compileOnly API classes were packaged'
        assert any(t.startswith('Lio/github/libxposed/api/XposedInterface') for t in types)
        libraries = [name for name in names if name.startswith('lib/') and name.endswith('.so')]
        assert libraries and all(name.startswith('lib/arm64-v8a/') for name in libraries)
        report.update(dex_files=dex_files, defined_class_count=len(classes),
                      abis=['arm64-v8a'], native_libraries=libraries,
                      checks='PASS: ZIP, YooModule entry/ModernEntry alias, scope, API102, no old owned type namespaces or legacy API refs, compileOnly boundary, ARM64')
    text = json.dumps(report, ensure_ascii=False, indent=2)
    if args.out:
        args.out.write_text(text + '\n', encoding='utf-8')
    print(text)


if __name__ == '__main__':
    main()
