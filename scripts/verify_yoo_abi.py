#!/usr/bin/env python3
"""Verify renamed Yoo script contracts and native payloads, using only stdlib.

This is RENAMED contract preservation, NOT binary compatibility with h.Hchat.
Usage: python3 scripts/verify_yoo_abi.py BASELINE.apk NEW.apk --out report.json
       python3 scripts/verify_yoo_abi.py --self-test --out self-test.json
Self-test reads the historical 1.1.0 inventory and actual rebuilt crash ELF; it
never builds Gradle, loads a .so, or claims that an unbuilt APK was verified.
"""
import argparse
import hashlib
import json
import re
import runpy
import struct
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_BASELINE = ROOT / 'dist/Wx-enh-1.1.0-wx8078-api102.apk'
DEFAULT_NATIVE_REPORT = ROOT.parent / 'toolchain/yoo-native-tools/native-build-report.json'

# These OLD selectors are identical to the retained historical checker.
OLD_PREFIXES = (
    'Lh/Hchat/hooks/api/model/', 'Lme/yun/bsh/rust/', 'Lbshrs/',
    'Lme/hd/wauxv/plugin/api/callback/', 'Lme/hd/wauxv/data/bean/', 'Lme/yun/silk/',
)
OLD_NAMES = {'Lh/Hchat/hooks/items/script/' + name + ';' for name in (
    'ScriptPluginRuntime', 'ScriptPluginBridge', 'ScriptFloatingGlassBarHandle',
    'ScriptDexKitBridge', 'ScriptWaBridge', 'ScriptAudioBridge',
    'ScriptMessageBean', 'ScriptQuoteMsgBean',
)}
OLD_NAMES.update((
    'Lh/Hchat/hooks/api/core/WeChatApis;',
    'Lh/Hchat/hooks/api/runtime/WeChatDatabaseApi;',
    'Lh/Hchat/utils/KavaReflector;',
    'Lh/Hchat/loader/utils/NativeLibraryLoader;',
))
# Explicit NEW selectors: third-party descriptors deliberately do not change.
NEW_PREFIXES = (
    'Ldev/yoo/hooks/api/model/', 'Lme/yun/bsh/rust/', 'Lbshrs/',
    'Lme/hd/wauxv/plugin/api/callback/', 'Lme/hd/wauxv/data/bean/', 'Lme/yun/silk/',
)
NEW_NAMES = {'Ldev/yoo/hooks/items/script/' + name + ';' for name in (
    'ScriptPluginRuntime', 'ScriptPluginBridge', 'ScriptFloatingGlassBarHandle',
    'ScriptDexKitBridge', 'ScriptWaBridge', 'ScriptAudioBridge',
    'ScriptMessageBean', 'ScriptQuoteMsgBean',
)}
NEW_NAMES.update((
    'Ldev/yoo/hooks/api/core/WeChatApis;',
    'Ldev/yoo/hooks/api/runtime/WeChatDatabaseApi;',
    'Ldev/yoo/utils/KavaReflector;',
    'Ldev/yoo/loader/utils/NativeLibraryLoader;',
))
EXPECTED_OLD_COUNTS = (45, 1322)
CORE_LIBS = ('libbsh_rs.so', 'libdexkit.so', 'libsilk_codec.so')
OLD_CRASH = 'libhchat_crash.so'
NEW_CRASH = 'libyoo_crash.so'
EXPECTED_EXPORT = 'Java_dev_yoo_crash_NativeCrashBridge_nativeInstall'
# Exactly the original three synthetic/non-bridge helpers; no name-pattern ignore.
R8_BASELINE_HELPERS = {
    ('Lh/Hchat/hooks/items/script/ScriptPluginBridge;',
     'n(Lf0;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/Set;'),
    ('Lh/Hchat/hooks/items/script/ScriptPluginRuntime;',
     'A(Ls73;Landroid/content/Context;)V'),
    ('Lh/Hchat/hooks/items/script/ScriptPluginRuntime;',
     'b(Lg5;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Long;'),
}


def require(condition, message):
    # Do not use assert: verification must remain enabled under python -O.
    if not condition:
        raise ValueError(message)


def normalize_owned_name(value):
    """Normalize an owned internal/dotted class name, never a third-party name."""
    # Historical names are only normalized when inventorying the signed 1.1.0
    # baseline. New-package values remain literal so a leftover Hchat class or
    # prefix cannot be hidden by this comparison.
    for old, new, separator in (
        ('h/Hchat', 'dev/yoo', '/'), ('h.Hchat', 'dev.yoo', '.'),
    ):
        if value == old or value.startswith(old + separator):
            return new + value[len(old):].replace('Hchat', 'Yoo')
    return value


def normalize_new_name(value):
    """Reject legacy-package owners and stale owned class names on the new APK."""
    require(not (value == 'h/Hchat' or value.startswith('h/Hchat/')),
            'New APK contains legacy owned package owner: ' + value)
    require(not (value == 'h.Hchat' or value.startswith('h.Hchat.')),
            'New APK contains legacy owned package owner: ' + value)
    require(not (value.startswith('dev/yoo/') and 'Hchat' in value),
            'New APK contains stale owned class name: ' + value)
    require(not (value.startswith('dev.yoo.') and 'Hchat' in value),
            'New APK contains stale owned class name: ' + value)
    return value


def normalize_descriptor(value):
    """Normalize every object type, including arrays and types outside inventory."""
    return re.sub(r'L([^;]+);',
                  lambda match: 'L' + normalize_owned_name(match.group(1)) + ';', value)


def normalize_member(value):
    """Retain static/instance and member name; normalize only descriptor types."""
    positions = [value.index(token) for token in ('(', ':') if token in value]
    require(positions, 'Member lacks typed signature: ' + value)
    boundary = min(positions)
    return value[:boundary] + normalize_descriptor(value[boundary:])


def normalized_contracts(contracts):
    result = {}
    for owner, members in contracts.items():
        normalized = normalize_descriptor(owner)
        require(normalized not in result, 'Normalization owner collision: ' + normalized)
        converted = {normalize_member(member) for member in members}
        require(len(converted) == len(members), 'Normalization member collision: ' + owner)
        result[normalized] = converted
    return result


def public_contracts(data, side):
    """Same public/protected selection and static/instance ABI as old checker."""
    require(side in ('old', 'new'), 'Inventory side must be old or new')
    require(data[:4] == b'dex\n' and len(data) >= 112, 'Not a standard DEX file')
    names, prefixes = ((OLD_NAMES, OLD_PREFIXES) if side == 'old'
                       else (NEW_NAMES, NEW_PREFIXES))
    helpers = R8_BASELINE_HELPERS if side == 'old' else {
        (normalize_descriptor(owner), normalize_descriptor(signature))
        for owner, signature in R8_BASELINE_HELPERS
    }
    u32 = lambda offset: struct.unpack_from('<I', data, offset)[0]
    u16 = lambda offset: struct.unpack_from('<H', data, offset)[0]

    def leb(position):
        value = shift = 0
        for _ in range(5):
            byte = data[position]
            position += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value, position
            shift += 7
        raise ValueError('Invalid DEX uleb128')

    strings = []
    for index in range(u32(56)):
        _, position = leb(u32(u32(60) + 4 * index))
        end = data.index(b'\0', position)
        strings.append(data[position:end].decode('utf-8', 'replace'))
    types = [strings[u32(u32(68) + 4 * index)] for index in range(u32(64))]
    if side == 'new':
        for descriptor in types:
            if descriptor.startswith('L') and descriptor.endswith(';'):
                normalize_new_name(descriptor[1:-1])
    protos = []
    for index in range(u32(72)):
        _, ret, args = struct.unpack_from('<III', data, u32(76) + 12 * index)
        values = [] if not args else [types[u16(args + 4 + 2 * j)]
                                     for j in range(u32(args))]
        protos.append('(' + ''.join(values) + ')' + types[ret])

    def method(index):
        _, proto, name = struct.unpack_from('<HHI', data, u32(92) + 8 * index)
        return strings[name] + protos[proto]

    def field(index):
        _, typ, name = struct.unpack_from('<HHI', data, u32(84) + 8 * index)
        return strings[name] + ':' + types[typ]

    result = {}
    for index in range(u32(96)):
        position = u32(100) + 32 * index
        owner, cd = types[u32(position)], u32(position + 24)
        if side == 'new':
            normalize_new_name(owner)
        if not cd or not (owner in names or owner.startswith(prefixes)):
            continue
        if not u32(position + 4) & 1:
            continue
        position, counts, members = cd, [], set()
        for _ in range(4):
            count, position = leb(position)
            counts.append(count)
        for group, count in enumerate(counts):
            member_index = 0
            for _ in range(count):
                delta, position = leb(position)
                member_index += delta
                access, position = leb(position)
                if group >= 2:
                    _, position = leb(position)
                if access & 5:
                    signature = field(member_index) if group < 2 else method(member_index)
                    if (group >= 2 and access & 0x1000 and not access & 0x40
                            and (owner, signature) in helpers):
                        continue
                    members.add(('static ' if access & 8 else 'instance ') + signature)
        require(owner not in result, 'Duplicate selected class: ' + owner)
        result[owner] = members
    return result


def inventory(path, side):
    result = {}
    with zipfile.ZipFile(path) as archive:
        entries = archive.namelist()
        require(len(entries) == len(set(entries)), 'Duplicate APK ZIP entries: ' + str(path))
        dex_names = sorted(name for name in entries if re.fullmatch(r'classes\d*\.dex', name))
        if side == 'new':
            forbidden_old_crash = [name for name in entries if name.rsplit('/', 1)[-1] == OLD_CRASH]
            require(not forbidden_old_crash, 'New APK contains legacy crash JNI library: ' + str(forbidden_old_crash))
        require(dex_names, 'APK has no classes*.dex: ' + str(path))
        for name in dex_names:
            contracts = public_contracts(archive.read(name), side)
            require(not (set(contracts) & set(result)), 'Duplicate inventory classes across DEX')
            result.update(contracts)
    require(result and sum(map(len, result.values())) > 0,
            side + ' inventory is empty; refusing vacuous success')
    return result


def counts(contracts):
    return len(contracts), sum(map(len, contracts.values()))


def compare_contracts(old, new):
    require(counts(old) == EXPECTED_OLD_COUNTS,
            'Wrong historical baseline inventory: expected 45 classes/1322 members, got ' + str(counts(old)))
    require(new and counts(new)[1] > 0, 'New inventory is empty')
    old, new = normalized_contracts(old), normalized_contracts(new)
    absent = sorted(set(old) - set(new))
    missing = {owner: sorted(members - new.get(owner, set()))
               for owner, members in old.items() if members - new.get(owner, set())}
    matched_classes = len(set(old) & set(new))
    matched_members = sum(len(members & new.get(owner, set())) for owner, members in old.items())
    return {
        'status': 'PASS' if not absent and not missing and matched_classes and matched_members else 'FAIL',
        'old_classes': len(old), 'old_public_members': counts(old)[1],
        'new_classes': len(new), 'new_public_members': counts(new)[1],
        'matched_classes': matched_classes, 'matched_public_members': matched_members,
        'missing_classes': absent, 'missing_members': missing,
        'additional_classes': sorted(set(new) - set(old)),
        'additional_members': {owner: sorted(members - old.get(owner, set()))
                               for owner, members in new.items()
                               if members - old.get(owner, set())},
    }


def elf64_info(data):
    """Parse actual ELF bytes without invoking readelf or executing the library."""
    def region(offset, size):
        require(0 <= offset <= len(data) and 0 <= size <= len(data) - offset,
                'ELF region outside file')
        return data[offset:offset + size]

    def unpack(fmt, offset):
        size = struct.calcsize(fmt)
        return struct.unpack(fmt, region(offset, size))

    require(region(0, 7) == b'\x7fELF\x02\x01\x01', 'Expected ELF64 little-endian v1')
    header = unpack('<HHIQQQIHHHHHH', 16)
    typ, machine, version, _, phoff, shoff, _, ehsize, phsize, phnum, shsize, shnum, _ = header
    require(typ == 3 and machine == 183 and version == 1 and ehsize == 64,
            'Expected ET_DYN ELF64/AArch64')
    require(phsize == 56 and phnum > 0 and shsize == 64 and shnum > 0,
            'Missing/unsupported ELF program or section table')
    programs = [unpack('<IIQQQQQQ', phoff + index * phsize) for index in range(phnum)]
    sections = [unpack('<IIQQQQIIQQ', shoff + index * shsize) for index in range(shnum)]
    dynamic_segments = [program for program in programs if program[0] == 2]
    require(len(dynamic_segments) == 1, 'Expected one PT_DYNAMIC')
    dynamic = dynamic_segments[0]
    require(dynamic[5] % 16 == 0, 'Malformed PT_DYNAMIC')
    tags = {}
    terminated = False
    for offset in range(dynamic[2], dynamic[2] + dynamic[5], 16):
        tag, value = unpack('<qQ', offset)
        if tag == 0:
            terminated = True
            break
        tags.setdefault(tag, []).append(value)
    require(terminated, 'Unterminated ELF dynamic table')

    def only_tag(tag):
        values = tags.get(tag, [])
        require(len(values) == 1, 'Missing/duplicate ELF dynamic tag: ' + str(tag))
        return values[0]

    str_address, str_size = only_tag(5), only_tag(10)  # DT_STRTAB / DT_STRSZ
    mapped = [program[2] + str_address - program[3] for program in programs
              if program[0] == 1 and program[3] <= str_address
              and str_address + str_size <= program[3] + program[5]]
    require(len(mapped) == 1, 'DT_STRTAB not uniquely mapped by PT_LOAD')
    string_table = region(mapped[0], str_size)

    def cstring(table, offset):
        require(0 <= offset < len(table), 'ELF string offset outside table')
        end = table.find(b'\0', offset)
        require(end >= 0, 'Unterminated ELF string')
        return table[offset:end].decode('utf-8', 'strict')

    soname = cstring(string_table, only_tag(14))
    needed = [cstring(string_table, offset) for offset in tags.get(1, [])]
    rpaths = [cstring(string_table, offset) for tag in (15, 29) for offset in tags.get(tag, [])]
    bind_now = (24 in tags or any(value & 8 for value in tags.get(30, []))
                or any(value & 1 for value in tags.get(0x6ffffffb, [])))
    exports = []
    dynamic_symbols = [section for section in sections if section[1] == 11]  # SHT_DYNSYM
    require(len(dynamic_symbols) == 1, 'Expected one SHT_DYNSYM')
    symbols = dynamic_symbols[0]
    require(symbols[9] == 24 and symbols[5] % 24 == 0, 'Malformed ELF64 dynsym')
    require(symbols[6] < len(sections), 'Invalid dynsym string-table link')
    strings_section = sections[symbols[6]]
    require(strings_section[1] == 3, 'Dynsym link is not SHT_STRTAB')
    symbol_strings = region(strings_section[4], strings_section[5])
    for offset in range(symbols[4], symbols[4] + symbols[5], 24):
        name, info, other, shndx, _, _ = unpack('<IBBHQQ', offset)
        if name and shndx and info >> 4 in (1, 2, 10) and other & 3 in (0, 3):
            exports.append(cstring(symbol_strings, name))
    old_markers = [pattern for pattern in (b'hchat', 'hchat'.encode('utf-16le'),
                                          'hchat'.encode('utf-16be'))
                   if pattern in data.lower()]
    return {
        'elf_class': 'ELF64', 'machine': 'AArch64', 'type': 'ET_DYN',
        'soname': soname, 'needed': needed, 'defined_dynamic_exports': sorted(exports),
        'bind_now': bool(bind_now), 'rpath_runpath': rpaths,
        'has_rpath_runpath_tag': 15 in tags or 29 in tags,
        'old_hchat_binary_markers_present': bool(old_markers),
        'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest(),
    }


def check_crash(data):
    info = elf64_info(data)
    checks = {
        'soname_is_libyoo_crash': info['soname'] == NEW_CRASH,
        'only_expected_export': info['defined_dynamic_exports'] == [EXPECTED_EXPORT],
        'only_libc_needed': info['needed'] == ['libc.so'],
        'bind_now': info['bind_now'],
        'no_rpath_runpath': not info['has_rpath_runpath_tag'],
        'no_old_hchat_binary_markers': not info['old_hchat_binary_markers_present'],
    }
    info.update(checks=checks, status='PASS' if all(checks.values()) else 'FAIL')
    return info


def compare_native(baseline, apk):
    with zipfile.ZipFile(baseline) as old, zipfile.ZipFile(apk) as new:
        old_names, new_names = old.namelist(), new.namelist()
        require(len(old_names) == len(set(old_names)) and len(new_names) == len(set(new_names)),
                'Duplicate APK ZIP entries')
        core = {}
        for name in CORE_LIBS:
            entry = 'lib/arm64-v8a/' + name
            before, after = old.read(entry), new.read(entry)
            core[name] = {
                'byte_identical': before == after,
                'old_sha256': hashlib.sha256(before).hexdigest(),
                'new_sha256': hashlib.sha256(after).hexdigest(),
            }
        old_payload = old.read('lib/arm64-v8a/' + OLD_CRASH)
        new_payload = new.read('lib/arm64-v8a/' + NEW_CRASH)
        crash = check_crash(new_payload)
        forbidden = [name for name in new_names if name.rsplit('/', 1)[-1] == OLD_CRASH]
        new_crash_entries = [name for name in new_names if name.rsplit('/', 1)[-1] == NEW_CRASH]
        crash.update(old_library=OLD_CRASH, new_library=NEW_CRASH,
                     payload_changed=old_payload != new_payload,
                     old_sha256=hashlib.sha256(old_payload).hexdigest(),
                     forbidden_old_crash_entries=forbidden,
                     only_arm64_crash=new_crash_entries == ['lib/arm64-v8a/' + NEW_CRASH])
        passed = (all(value['byte_identical'] for value in core.values())
                  and crash['status'] == 'PASS' and crash['payload_changed']
                  and not forbidden and crash['only_arm64_crash'])
        return {'status': 'PASS' if passed else 'FAIL', 'core_jni': core, 'renamed_crash_jni': crash}


def self_test(baseline, native_report_path):
    tests = []

    def check(label, condition):
        require(condition, 'Self-test failed: ' + label)
        tests.append(label)

    check('owned dotted namespace and Hchat class name',
          normalize_owned_name('h.Hchat.preferences.HchatStorage') == 'dev.yoo.preferences.YooStorage')
    check('owned internal namespace and Hchat class name',
          normalize_owned_name('h/Hchat/preferences/HchatStorage') == 'dev/yoo/preferences/YooStorage')
    check('all parameter/return/array types, including non-inventory owned types',
          normalize_member('static x([Lh/Hchat/preferences/HchatStorage;Lvendor/HchatThing;)Lh/Hchat/Hchat;')
          == 'static x([Ldev/yoo/preferences/YooStorage;Lvendor/HchatThing;)Ldev/yoo/Yoo;')
    check('field descriptor and instance modifier',
          normalize_member('instance storage:Lh/Hchat/preferences/HchatStorage;')
          == 'instance storage:Ldev/yoo/preferences/YooStorage;')
    check('third-party types remain byte-for-byte named',
          normalize_descriptor('x(Lvendor/HchatStorage;Lh/Hchatish/Foo;Lbshrs/Value;)Lme/yun/silk/Hchat;')
          == 'x(Lvendor/HchatStorage;Lh/Hchatish/Foo;Lbshrs/Value;)Lme/yun/silk/Hchat;')
    check('member names and invocation mode are not normalized away',
          normalize_member('static getLast(Lh/Hchat/hooks/api/model/WeChatMessage;)I')
          == 'static getLast(Ldev/yoo/hooks/api/model/WeChatMessage;)I'
          and normalize_member('instance x()V') != normalize_member('static x()V'))
    try:
        normalize_new_name('dev/yoo/preferences/HchatStorage')
    except ValueError:
        tests.append('new stale owned Hchat class name is rejected')
    else:
        raise ValueError('new stale owned Hchat class name was accepted')
    try:
        normalize_new_name('h/Hchat/hooks/api/model/WeChatMessage')
    except ValueError:
        tests.append('new legacy namespace descriptor is rejected')
    else:
        raise ValueError('new legacy namespace descriptor was accepted')
    check('new selectors are exact renamed old selectors',
          {normalize_descriptor(name) for name in OLD_NAMES} == NEW_NAMES
          and tuple(normalize_descriptor(prefix + 'X;')[:-2] for prefix in OLD_PREFIXES) == NEW_PREFIXES)
    historical = runpy.run_path(str(ROOT / 'scripts/verify_public_compatibility.py'))
    check('historical selectors and exactly three R8 exceptions unchanged',
          historical['NAMES'] == OLD_NAMES and historical['PREFIXES'] == OLD_PREFIXES
          and historical['R8_BASELINE_HELPERS'] == R8_BASELINE_HELPERS
          and len(R8_BASELINE_HELPERS) == 3)
    old = inventory(baseline, 'old')
    legacy, _ = historical['inventory'](baseline)
    check('old inventory equals historical checker and is exactly 45/1322 nonempty',
          old == legacy and counts(old) == EXPECTED_OLD_COUNTS)
    renamed = normalized_contracts(old)
    comparison = compare_contracts(old, renamed)
    check('positive renamed comparison has 45 classes and 1322 matching members',
          comparison['status'] == 'PASS' and comparison['matched_classes'] == 45
          and comparison['matched_public_members'] == 1322)
    broken = {owner: set(members) for owner, members in renamed.items()}
    owner = next(owner for owner, members in broken.items() if members)
    member = next(iter(broken[owner]))
    broken[owner].remove(member)
    check('missing member is detected', compare_contracts(old, broken)['status'] == 'FAIL')
    changed = {key: set(members) for key, members in renamed.items()}
    changed[owner].remove(member)
    changed[owner].add(('instance ' if member.startswith('static ') else 'static ') + member.split(' ', 1)[1])
    check('static/instance mutation is detected', compare_contracts(old, changed)['status'] == 'FAIL')
    try:
        compare_contracts({}, {})
    except ValueError:
        tests.append('empty old/new comparison is rejected')
    else:
        raise ValueError('Self-test accepted empty inventories')
    report = json.loads(native_report_path.read_text(encoding='utf-8'))
    output = Path(report['output'])
    if not output.is_absolute():
        output = native_report_path.parent / output
    actual = check_crash(output.read_bytes())
    check('actual rebuilt ELF passes all new crash checks', actual['status'] == 'PASS')
    check('actual ELF matches build report bytes/hash/ABI/dynamic contract',
          report.get('status') == 'PASS' and report.get('abi') == 'arm64-v8a'
          and report.get('bytes') == actual['bytes'] and report.get('sha256') == actual['sha256']
          and report.get('soname') == actual['soname'] and report.get('needed') == actual['needed']
          and report.get('jni_exports') == actual['defined_dynamic_exports']
          and report.get('bind_now') == actual['bind_now']
          and report.get('rpath_runpath') == actual['rpath_runpath']
          and report.get('old_owned_brand_present') is False)
    return {
        'status': 'PASS', 'mode': 'self-test', 'tests': tests,
        'baseline': str(baseline), 'old_classes': len(old), 'old_public_members': counts(old)[1],
        'native_build_report': str(native_report_path), 'actual_native_output': str(output),
        'actual_elf': actual, 'new_apk_verified': False,
        'scope': 'Normalization, historical nonempty inventory and actual ELF only; no APK build/runtime test.',
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('baseline', nargs='?', type=Path,
                        help='Signed 1.1.0 baseline (45 classes/1322 members)')
    parser.add_argument('apk', nargs='?', type=Path, help='Actually built renamed Yoo APK')
    parser.add_argument('--out', type=Path, help='Write JSON report, including failures')
    parser.add_argument('--self-test', action='store_true')
    parser.add_argument('--native-build-report', type=Path, default=DEFAULT_NATIVE_REPORT,
                        help='Self-test reads its actual output .so; never executes it')
    args = parser.parse_args()
    if not args.self_test and (args.baseline is None or args.apk is None):
        parser.error('baseline and apk are required unless --self-test is used')
    if args.self_test and args.apk is not None:
        parser.error('--self-test does not verify a candidate APK; omit apk')
    baseline = args.baseline or DEFAULT_BASELINE
    report = {
        'status': 'FAIL', 'mode': 'self-test' if args.self_test else 'renamed-contract',
        'baseline': str(baseline), 'apk': str(args.apk) if args.apk else None,
        'compatibility_claim': 'Renamed contract preservation, NOT old h.Hchat binary ABI compatibility.',
    }
    try:
        if args.self_test:
            report.update(self_test(baseline, args.native_build_report))
        else:
            old, new = inventory(baseline, 'old'), inventory(args.apk, 'new')
            dex = compare_contracts(old, new)
            native = compare_native(baseline, args.apk)
            report.update(dex=dex, native=native,
                          status='PASS' if dex['status'] == native['status'] == 'PASS' else 'FAIL')
    except (OSError, ValueError, KeyError, IndexError, struct.error, zipfile.BadZipFile) as error:
        report['error'] = str(error)
    rendered = json.dumps(report, ensure_ascii=False, indent=2) + '\n'
    if args.out:
        args.out.write_text(rendered, encoding='utf-8')
    print(rendered, end='')
    return 0 if report['status'] == 'PASS' else 1


if __name__ == '__main__':
    sys.exit(main())
