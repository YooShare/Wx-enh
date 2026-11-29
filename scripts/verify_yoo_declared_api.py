#!/usr/bin/env python3
"""Audit actual renamed API contracts, explicitly separating R8-generated wrappers.

The strict comparator remains unchanged and its raw missing/additional lists are
retained. A drift is classified as optimizer-only ONLY when the exact method has
ACC_SYNTHETIC, is not a bridge, and its exact owner/name/residual signature is
identified by the corresponding build mapping as a synthesized $r8$lambda method.
No name-only wildcard waiver is applied to DEX members, $default or access$ APIs.
"""
from pathlib import Path
import argparse
import hashlib
import json
import re
import struct
import zipfile
import verify_yoo_abi as abi

ROOT = Path(__file__).resolve().parents[1]


def method_flags(data):
    u32 = lambda p: struct.unpack_from('<I', data, p)[0]
    def leb(p):
        value = shift = 0
        while True:
            b = data[p]; p += 1; value |= (b & 127) << shift
            if b < 128: return value, p
            shift += 7
    strings = []
    for i in range(u32(56)):
        _, p = leb(u32(u32(60) + i * 4))
        strings.append(data[p:data.index(b'\0', p)].decode('utf-8', 'replace'))
    types = [strings[u32(u32(68) + i * 4)] for i in range(u32(64))]
    protos = []
    for i in range(u32(72)):
        _, result, args = struct.unpack_from('<III', data, u32(76) + i * 12)
        params = [] if not args else [types[struct.unpack_from('<H', data, args + 4 + j * 2)[0]] for j in range(u32(args))]
        protos.append('(' + ''.join(params) + ')' + types[result])
    methods = []
    for i in range(u32(88)):
        _, proto, name = struct.unpack_from('<HHI', data, u32(92) + i * 8)
        methods.append(strings[name] + protos[proto])
    result = {}
    for i in range(u32(96)):
        p = u32(100) + i * 32
        owner, cd = types[u32(p)], u32(p + 24)
        if not cd: continue
        p = cd; counts = []
        for _ in range(4): n, p = leb(p); counts.append(n)
        for group, n in enumerate(counts):
            index = 0
            for _ in range(n):
                delta, p = leb(p); index += delta
                access, p = leb(p)
                if group >= 2:
                    _, p = leb(p)
                    signature = ('static ' if access & 8 else 'instance ') + methods[index]
                    result[(owner, signature)] = access
    return result


def actual_flags(apk):
    result = {}
    with zipfile.ZipFile(apk) as z:
        for name in z.namelist():
            if re.fullmatch(r'classes\d*\.dex', name): result.update(method_flags(z.read(name)))
    return result


def synthesized_wrappers(mapping):
    lines = mapping.read_text(encoding='utf-8').splitlines()
    classes = {}
    for line in lines:
        match = re.fullmatch(r'(\S+) -> (\S+):', line)
        if match: classes[match.group(1)] = match.group(2)
    primitive = dict(zip(('void','boolean','byte','short','char','int','long','float','double'), 'VZBSCIJFD'))
    def descriptor(name):
        if name.endswith('[]'): return '[' + descriptor(name[:-2])
        if name in primitive: return primitive[name]
        if '.' not in name and name not in classes:
            matches = [value for key, value in classes.items() if key.endswith('.' + name)]
            if len(set(matches)) != 1: raise ValueError('Unresolved mapping type: ' + name)
            name = matches[0]
        else: name = classes.get(name, name)
        return 'L' + name.replace('.', '/') + ';'
    owner = None
    candidate = None
    inferred = None
    synthesized = False
    result = set()
    def flush():
        if candidate and synthesized and inferred: result.add((owner, 'static ' + candidate + inferred))
    for line in lines:
        if line and not line[0].isspace() and not line.startswith('#'):
            flush()
            match = re.fullmatch(r'(\S+) -> (\S+):', line)
            if match: owner = 'L' + match.group(2).replace('.', '/') + ';'
            candidate = None; inferred = None
            continue
        if line.startswith('    ') and not line.lstrip().startswith('#'):
            flush()
            candidate = None; inferred = None; synthesized = False
            if '$r8$lambda$' in line:
                match = re.search(r'(?:\d+:\d+:)?(\S+) \$r8\$lambda\$[^ (]+\(([^)]*)\)(?::\d+(?::\d+)?)? -> (\S+)$', line.strip())
                if match:
                    candidate = match.group(3)
                    try:
                        inferred = '(' + ''.join(descriptor(t) for t in match.group(2).split(',') if t) + ')' + descriptor(match.group(1))
                    except ValueError: inferred = None
        elif candidate and '# {' in line:
            try: item = json.loads(line[line.index('{'):])
            except json.JSONDecodeError: continue
            if item.get('id') == 'com.android.tools.r8.synthesized': synthesized = True
            if item.get('id') == 'com.android.tools.r8.residualsignature' and synthesized:
                signature = item['signature']
                if signature.startswith('('):
                    inferred = signature
    flush()
    return result


def audit(baseline, apk, old_map, new_map):
    old = abi.inventory(baseline, 'old'); new = abi.inventory(apk, 'new')
    raw = abi.compare_contracts(old, new)
    of, nf = actual_flags(baseline), actual_flags(apk)
    om, nm = synthesized_wrappers(old_map), synthesized_wrappers(new_map)
    old_helpers = {key for key in om if of.get(key, 0) & 0x1000 and not of.get(key, 0) & 0x40}
    new_helpers = {key for key in nm if nf.get(key, 0) & 0x1000 and not nf.get(key, 0) & 0x40}
    clean_old = {owner: {member for member in members if (owner, member) not in old_helpers} for owner, members in old.items()}
    clean_new = {owner: {member for member in members if (owner, member) not in new_helpers} for owner, members in new.items()}
    old_normal = abi.normalized_contracts(clean_old)
    new_normal = abi.normalized_contracts(clean_new)
    missing = {owner: sorted(members - new_normal.get(owner, set())) for owner, members in old_normal.items()
               if members - new_normal.get(owner, set())}
    absent = sorted(set(old_normal) - set(new_normal))
    normalized_old_helpers = {(abi.normalize_descriptor(o), abi.normalize_member(m)) for o, m in old_helpers}
    missing_raw = {(o, m) for o, members in raw['missing_members'].items() for m in members}
    added_raw = {(o, m) for o, members in raw['additional_members'].items() for m in members}
    all_drift_proven = missing_raw <= normalized_old_helpers and added_raw <= new_helpers
    native = abi.compare_native(baseline, apk)
    passed = not absent and not missing and all_drift_proven and native['status'] == 'PASS'
    return {
        'status': 'PASS' if passed else 'FAIL',
        'scope': 'Renamed declared API preservation; NOT old binary ABI compatibility. Strict optimizer name drift is retained below.',
        'baseline': str(baseline), 'apk': str(apk),
        'baseline_public_classes': len(old), 'baseline_inventory_members': abi.counts(old)[1],
        'new_public_classes': len(new), 'new_inventory_members': abi.counts(new)[1],
        'declared_members_checked': sum(map(len, clean_old.values())),
        'matching_declared_members': sum(len(m & new_normal.get(o, set())) for o, m in old_normal.items()),
        'missing_declared_classes': absent, 'missing_declared_members': missing,
        'all_raw_drift_proven_r8_lambda_wrappers': all_drift_proven,
        'old_wrapper_inventory': sorted([list(x) for x in old_helpers if x[0] in old]),
        'new_wrapper_inventory': sorted([list(x) for x in new_helpers if x[0] in new]),
        'strict_raw_contract': raw, 'native': native,
        'mapping_evidence': {str(p): hashlib.sha256(p.read_bytes()).hexdigest() for p in (old_map, new_map)}
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('baseline', type=Path); p.add_argument('apk', type=Path)
    p.add_argument('--old-map', type=Path, required=True); p.add_argument('--new-map', type=Path, required=True)
    p.add_argument('--out', type=Path, required=True)
    a = p.parse_args()
    result = audit(a.baseline, a.apk, a.old_map, a.new_map)
    a.out.write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
    print(json.dumps({k:v for k,v in result.items() if k not in ('old_wrapper_inventory','new_wrapper_inventory','strict_raw_contract','native')}, ensure_ascii=False, indent=2))
    return 0 if result['status'] == 'PASS' else 1

if __name__ == '__main__': raise SystemExit(main())
