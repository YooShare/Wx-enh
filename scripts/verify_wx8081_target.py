#!/usr/bin/env python3
"""Verify only the exact WeChat 8.0.81/3240 APK and audited static contracts.

Standard library, one DEX resident, no network or APK execution. Reads the compact
reviewable assertions in evidence/wx8081/contracts.json. This does not certify ART
hooks, sending, database persistence, account behavior, UI or server availability.
"""
import argparse
import gc
import hashlib
import json
from pathlib import Path
import re
import struct
import zipfile
import zlib
from apk_evidence.dex import Dex

TARGET_SHA256 = '60d653e1ab015a9f7a186771fcde6f9dfaccb20ef0de7f38bc7a917d157d83db'
TARGET_BYTES = 296719379
CONTRACTS = Path(__file__).resolve().parents[1] / 'evidence' / 'wx8081' / 'contracts.json'


def invocation_registers(dex, op, word, offset):
    if 0x74 <= op <= 0x78:
        start = dex.u16(offset + 4)
        return list(range(start, start + (word >> 8)))
    packed = dex.u16(offset + 4)
    return [packed & 15, (packed >> 4) & 15, (packed >> 8) & 15,
            packed >> 12, (word >> 8) & 15][:(word >> 12)]


def constants_and_wire(dex, code):
    """Read constant/field provenance in the serializer prefix, never execute it.

    Generated op's first branch writes all fields, with null skips around optional
    fields. We record only direct writer(tag, same-field-register) calls before
    its first return. Other protobuf roots are never interpreted as this DTO.
    """
    registers, wire = {}, {}
    returned = None
    for _, op, word, offset, _ in dex.instructions(code):
        if op == 0x12:
            number = word >> 12
            registers[(word >> 8) & 15] = number - 16 if number & 8 else number
        elif op == 0x13:
            number = dex.u16(offset + 2)
            registers[word >> 8] = number - 65536 if number & 32768 else number
        elif op in (0x01, 0x04, 0x07):
            registers[(word >> 8) & 15] = registers.get(word >> 12)
        elif op in (0x02, 0x05, 0x08):
            registers[word >> 8] = registers.get(dex.u16(offset + 2))
        elif 0x52 <= op <= 0x58:
            registers[(word >> 8) & 15] = dex.field(dex.u16(offset + 2))
        elif 0x6e <= op <= 0x72 or 0x74 <= op <= 0x78:
            target = dex.method(dex.u16(offset + 2))
            args = invocation_registers(dex, op, word, offset)
            if target.startswith('Lbk6/f;->') and target.split('->')[1] in {
                    'j(ILjava/lang/String;)V', 'e(II)V', 'h(IJ)V'}:
                tag, value = registers.get(args[1]), registers.get(args[2])
                if isinstance(tag, int) and isinstance(value, str):
                    if str(tag) in wire and wire[str(tag)] != value:
                        raise ValueError('ambiguous serializer tag ' + str(tag))
                    wire[str(tag)] = value
        elif op in (0x0e, 0x0f, 0x10, 0x11):
            returned = registers.get(word >> 8)
            break
    return returned, wire


def sns_element_signature(dex):
    # Dex.classes yields class_data_off, while annotations live in class_def_item.
    definition = next(dex.class_off + index * 32 for index in range(dex.class_count)
                      if dex.types[dex.u32(dex.class_off + index * 32)] ==
                      'Lcom/tencent/mm/protocal/protobuf/SnsObject;')
    directory = dex.u32(definition + 20)
    if not directory:
        return None

    def value(cursor):
        first = dex.b[cursor]
        kind, size, cursor = first & 31, (first >> 5) + 1, cursor + 1
        if kind == 0x1c:
            count, cursor = dex.uleb(cursor)
            values = []
            for _ in range(count):
                item, cursor = value(cursor)
                values.append(item)
            return values, cursor
        if kind in (0x1e, 0x1f):
            return None, cursor
        number = int.from_bytes(dex.b[cursor:cursor + size], 'little')
        return (dex.strings[number] if kind == 0x17 else number), cursor + size

    for index in range(dex.u32(directory + 4)):
        field, annotation_set = struct.unpack_from('<II', dex.b, directory + 16 + index * 8)
        if dex.field(field) != 'Lcom/tencent/mm/protocal/protobuf/SnsObject;->CommentUserList:Ljava/util/LinkedList;':
            continue
        for annotation in range(dex.u32(annotation_set)):
            cursor = dex.u32(annotation_set + 4 + annotation * 4) + 1
            annotation_type, cursor = dex.uleb(cursor)
            count, cursor = dex.uleb(cursor)
            for _ in range(count):
                name, cursor = dex.uleb(cursor)
                result, cursor = value(cursor)
                if dex.types[annotation_type] == 'Ldalvik/annotation/Signature;' and dex.strings[name] == 'value':
                    return ''.join(result)
    return None


def run(apk):
    fixture = json.loads(CONTRACTS.read_text(encoding='utf-8'))
    checks, found, classes, parents, inventory = [], {}, {}, {}, []

    def check(condition, label):
        if not condition:
            raise ValueError(label)
        checks.append(label)

    check(fixture['target']['sha256'] == TARGET_SHA256 and fixture['target']['bytes'] == TARGET_BYTES,
          'fixture identifies the exact 3240 sample')
    digest = hashlib.sha256()
    with apk.open('rb') as stream:
        for block in iter(lambda: stream.read(1048576), b''):
            digest.update(block)
    check(apk.stat().st_size == TARGET_BYTES and digest.hexdigest() == TARGET_SHA256,
          'exact target APK SHA-256 and byte length')
    wanted = fixture['methods']
    owners = {signature.split('->')[0] for signature in wanted} | set(fixture['classes'])
    comment_signature = None
    with zipfile.ZipFile(apk) as archive:
        names = sorted((name for name in archive.namelist() if re.fullmatch(r'classes\d*\.dex', name)),
                       key=lambda name: int(re.search(r'\d+', name)[0]) if re.search(r'\d+', name) else 1)
        check(names == ['classes.dex'] + ['classes%d.dex' % index for index in range(2, 19)],
              'exact eighteen DEX entry names')
        check({name.split('/')[1] for name in archive.namelist()
               if name.startswith('lib/') and name.endswith('.so')} == {'arm64-v8a'}, 'ARM64 native libraries only')
        for name in names:
            raw = archive.read(name)
            check(raw[:4] == b'dex\n' and raw[7] == 0, name + ' DEX magic')
            dex = Dex(raw, name)
            check(dex.u32(32) == len(raw) and dex.u32(36) == 112 and dex.u32(40) == 0x12345678,
                  name + ' DEX size/header/endian')
            check(hashlib.sha1(raw[32:]).digest() == raw[12:32], name + ' header SHA-1')
            check(zlib.adler32(raw[12:]) & 0xffffffff == dex.u32(8), name + ' header Adler32')
            inventory.append({'name': name, 'bytes': len(raw), 'sha256': hashlib.sha256(raw).hexdigest()})
            for meta, definition in dex.classes():
                owner = meta['descriptor']
                check(owner not in parents, 'unique class ' + owner) if owner in owners else None
                parents[owner] = meta['super']
                if owner == 'Lcom/tencent/mm/protocal/protobuf/SnsObject;':
                    comment_signature = sns_element_signature(dex)
                if owner not in owners:
                    continue
                fields, methods = dex.members(definition)
                if owner in fixture['classes']:
                    classes[owner] = dict(meta, fields=fields)
                for index, access, code in methods:
                    signature = dex.method(index)
                    if signature not in wanted:
                        continue
                    expected = wanted[signature]
                    check(signature not in found, 'unique native definition ' + signature)
                    item = dex.evidence(index, access, code)
                    check(code != 0 and not access & (0x100 | 0x400), 'concrete native body ' + signature)
                    check((name, hex(code), access) == (expected['dex'], expected['code_off'], expected['access']),
                          'exact owner/access/DEX/code offset ' + signature)
                    check(set(expected['strings']) <= set(item['strings']), 'business strings ' + signature)
                    check(set(expected['calls']) <= set(item['invokes']), 'native call edges ' + signature)
                    actual_fields = {field['target'] for field in item['fields']}
                    check(set(expected['fields']) <= actual_fields, 'field provenance ' + signature)
                    if expected.get('dirty_write'):
                        check(any(field['opcode'] == 0x5c and field['target'].endswith(':Z')
                                  for field in item['fields']), 'ORM dirty-flag write ' + signature)
                        check(any(0x59 <= field['opcode'] <= 0x5f and field['target'] in expected['fields']
                                  for field in item['fields']), 'ORM value write ' + signature)
                    if expected.get('instructions'):
                        actual = {pc: [hex(dex.u16(offset + step * 2)) for step in range(width)]
                                  for pc, _, _, offset, width in dex.instructions(code)}
                        for instruction in expected['instructions']:
                            check(actual.get(instruction['pc']) == instruction['words'],
                                  'register/constant instruction pc%d ' % instruction['pc'] + signature)
                    if 'return_constant' in expected or signature in fixture['wire']:
                        returned, wire = constants_and_wire(dex, code)
                        if 'return_constant' in expected:
                            check(returned == expected['return_constant'], 'SDK media type constant ' + signature)
                        for tag, field in fixture['wire'].get(signature, {}).items():
                            check(wire.get(tag) == field, 'serializer wire tag %s -> %s' % (tag, field))
                    found[signature] = {'reason': expected['reason'], 'dex': name, 'code_off': hex(code),
                                        'access': access, 'code_sha256': item['code_sha256'],
                                        'strings': expected['strings'], 'calls': expected['calls'],
                                        'fields': [field for field in item['fields'] if field['target'] in expected['fields']
                                                   or expected.get('dirty_write') and field['opcode'] == 0x5c]}
            del dex, raw
            gc.collect()
    check(set(found) == set(wanted), 'all audited native method definitions present; missing=' + repr(sorted(set(wanted) - set(found))))
    check(comment_signature == 'Ljava/util/LinkedList<Lci5/dk6;>;', 'SNS comment generic element type ci5.dk6')
    for owner, expected in fixture['classes'].items():
        check(owner in classes, 'required class ' + owner)
        actual = classes[owner]
        check(actual['super'] == expected['super'] and actual['interfaces'] == expected['interfaces'],
              'class superclass/interfaces ' + owner)
        for field in expected['fields']:
            check(field in actual['fields'], 'declared field name/type/access ' + field['signature'])
    for owner, ancestors in fixture['ancestors'].items():
        current, actual = owner, []
        while parents.get(current) is not None and len(actual) < 64:
            current = parents[current]
            if current in actual:
                raise ValueError('cyclic ancestry ' + owner)
            actual.append(current)
        check(actual == ancestors, 'native inherited hook/dispatch chain ' + owner)
    return {'status': 'PASS', 'target': fixture['target'], 'check_count': len(checks), 'checks': checks,
            'dex_inventory': inventory, 'methods': found,
            'scope': 'Exact APK static declarations, call edges, wire tags and instruction provenance; not device or end-to-end verification'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', required=True, type=Path)
    parser.add_argument('--report', type=Path, help='Create a new JSON report; never overwrite a prior result')
    args = parser.parse_args()
    if args.report and args.report.exists():
        parser.error('report already exists; choose a new output path')
    result = run(args.apk.resolve(strict=True))
    if args.report:
        with args.report.open('x', encoding='utf-8') as stream:
            json.dump(result, stream, ensure_ascii=False, indent=2)
            stream.write('\n')
    print(json.dumps({'status': result['status'], 'checks': result['check_count'],
                      'methods': len(result['methods']), 'dex_files': len(result['dex_inventory'])}))
