"""Tiny, inert DEX tables/code for the production Finder caller certificate.

These bytes are parsed as data only. They are never loaded by Android/JVM or executed.
"""
import struct
import hashlib
import zlib

PARAMETERS = ['J', 'Ljava/lang/String;', 'I', 'I', 'Ljava/lang/String;', 'Z',
              'Lcom/tencent/mm/protobuf/g;', 'Lcom/tencent/mm/plugin/finder/storage/RenamedItem;',
              'J', 'Ljava/lang/String;', 'Z', 'Z', 'Ljava/lang/String;', 'Lrenamed/Proto0;', 'I',
              'Lrenamed/Proto1;', 'Z', 'Lrenamed/Proto2;', 'Lcom/tencent/mm/protobuf/g;',
              'Ljava/lang/String;', 'Lrenamed/Proto3;', 'Ljava/lang/String;', 'I', 'I',
              'Ljava/lang/String;', 'Ljava/lang/Integer;', 'Lcom/tencent/mm/protobuf/g;',
              'Lrenamed/Proto4;', 'Z', 'Ljava/lang/String;', 'Lrenamed/Proto5;', 'Lrenamed/Proto6;',
              'I', 'Lkotlin/jvm/internal/j;']


def uleb(value):
    result = bytearray()
    while value >= 128:
        result.append((value & 127) | 128)
        value >>= 7
    result.append(value)
    return result


def signatures(suffix='A'):
    dispatch, callback, route = ('sendZ', 'respondZ', 'endZ') if suffix == 'A' else ('sendQ', 'respondQ', 'endQ')
    owner = f'Lfixture/Request{suffix};'
    native = f'Lfixture/Native{suffix};->fetch(JLjava/lang/String;I)Lfixture/Tuple;'
    constructor = owner + '-><init>(' + ''.join(PARAMETERS) + ')V'
    return native, constructor, owner + '->' + dispatch + '()Lrenamed/Promise;', dispatch, callback, route


def build(suffix='A', variant='valid'):
    native, constructor, dispatch, *_ = signatures(suffix)
    owner = native.split('->')[0]
    target = constructor.split('->')[0]
    native_name = 'absent' if variant == 'owner-without-method' else 'fetch'
    specs = [(owner, native_name, ('Lfixture/Tuple;', ['J', 'Ljava/lang/String;', 'I'])),
             (target, '<init>', ('V', PARAMETERS)), (target, dispatch.split('->')[1].split('(')[0], ('Lrenamed/Promise;', []))]
    protos = []
    for _, _, p in specs:
        if p not in protos:
            protos.append(p)
    types = sorted({owner, target, 'Ljava/lang/Object;'} | {t for r, ps in protos for t in [r] + ps})
    shorties = [''.join('L' if p.startswith(('L', '[')) else p for p in [r] + ps) for r, ps in protos]
    strings = sorted(set(types + shorties + [name for _, name, _ in specs] + ['', 'tryGetFinderObject ',
                     'requestFinderObject wait ', 'requestFinderObject notify ']))
    si = {s: i for i, s in enumerate(strings)}
    ti = {s: i for i, s in enumerate(types)}
    ordered_methods = sorted(specs, key=lambda m: (ti[m[0]], si[m[1]], protos.index(m[2])))
    mi = {(o, n): i for i, (o, n, p) in enumerate(ordered_methods)}
    string_off = 112
    type_off = string_off + len(strings) * 4
    proto_off = type_off + len(types) * 4
    method_off = proto_off + len(protos) * 12
    class_off = method_off + len(specs) * 8
    data_off = class_off + 32
    blob = bytearray(data_off)
    string_positions = []
    for text in strings:
        string_positions.append(len(blob))
        blob += uleb(len(text)) + text.encode() + b'\0'
    def align():
        while len(blob) % 4:
            blob.append(0)
    proto_params = []
    for _, ps in protos:
        align()
        proto_params.append(len(blob) if ps else 0)
        if ps:
            blob.extend(struct.pack('<I', len(ps)))
            blob.extend(struct.pack('<' + 'H' * len(ps), *[ti[t] for t in ps]))
    align()
    code_off = len(blob)
    code = []
    def emit(*values):
        code.extend(v & 65535 for v in values)
    for reg, text in enumerate(('tryGetFinderObject ', 'requestFinderObject wait ', 'requestFinderObject notify '), 20):
        emit(0x1a | reg << 8, si[text])
    emit(0x22 | 38 << 8, ti[target], 0x08 | 1 << 8, 38)
    emit(0x05 | 2 << 8, 43, 0x08 | 4 << 8, 45, 0x02 | 5 << 8, 46)
    emit(0x12 | 6 << 8 | 2 << 12, 0x1a | 7 << 8, si[''], 0x12 | 8 << 8 | 1 << 12)
    for reg in range(9, 38):
        if reg == 12:
            continue
        if reg == 11:
            emit(0x16 | reg << 8, 0)
        else:
            emit(0x13 | reg << 8, -8255 if variant == 'wrong-mask' and reg == 36 else -8256 if reg == 36 else 0)
    if variant == 'wrong-scene':
        emit(0x02 | 5 << 8, 42)
    if variant == 'wrong-id':
        emit(0x05 | 2 << 8, 42)
    if variant == 'wrong-get-id-scene':
        emit(0x13 | 6 << 8, 3)
    if variant == 'context-object':
        emit(0x22 | 17 << 8, ti['Ljava/lang/Object;'])
    if variant == 'branch':
        emit(0x38 | 5 << 8, 2)
    emit(0x76 | 37 << 8, mi[(target, '<init>')], 1)
    if variant == 'wrong-receiver':
        emit(0x22 | 39 << 8, ti[target])
    emit(0x74 | 1 << 8, mi[(target, dispatch.split('->')[1].split('(')[0])], 39 if variant == 'wrong-receiver' else 38)
    emit(0x11)
    blob += struct.pack('<HHHHII', 47, 5, 37, 0, 0, len(code))
    blob += struct.pack('<' + 'H' * len(code), *code)
    class_data = len(blob)
    blob += uleb(0) + uleb(0) + uleb(0) + uleb(1)
    blob += uleb(mi[(owner, native_name)]) + uleb(1) + uleb(code_off)
    for i, p in enumerate(string_positions):
        struct.pack_into('<I', blob, string_off + i * 4, p)
    for i, t in enumerate(types):
        struct.pack_into('<I', blob, type_off + i * 4, si[t])
    for i, ((ret, ps), shorty) in enumerate(zip(protos, shorties)):
        struct.pack_into('<III', blob, proto_off + i * 12, si[shorty], ti[ret], proto_params[i])
    for i, (o, n, p) in enumerate(ordered_methods):
        struct.pack_into('<HHI', blob, method_off + i * 8, ti[o], protos.index(p), si[n])
    struct.pack_into('<8I', blob, class_off, ti[owner], 1, ti['Ljava/lang/Object;'], 0, 0xffffffff, 0, class_data, 0)
    blob[:8] = b'dex\n035\0'
    struct.pack_into('<20I', blob, 32, len(blob), 112, 0x12345678, 0, 0, 0, len(strings), string_off,
                     len(types), type_off, len(protos), proto_off, 0, 0, len(specs), method_off, 1, class_off,
                     len(blob) - data_off, data_off)
    blob[12:32] = hashlib.sha1(blob[32:]).digest()
    struct.pack_into('<I', blob, 8, zlib.adler32(blob[12:]) & 0xffffffff)
    return bytes(blob)
