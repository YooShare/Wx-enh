"""Read-only, instruction-boundary DEX evidence parser (Python standard library).

Derived from this project's reviewed offline 8.0.78 evidence parser. It is not
an Android runtime, a bytecode executor or a general-purpose DEX rewriter.
"""
import hashlib
import struct

WIDTH = [1] * 256
for ops, width in [([2, 5, 8, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20, 0x22, 0x23, 0x29], 2),
                   ([3, 6, 9, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c], 3), ([0x18], 5)]:
    for op in ops:
        WIDTH[op] = width
for first, last, width in [(0x2d, 0x3d, 2), (0x44, 0x6d, 2), (0x6e, 0x72, 3), (0x74, 0x78, 3),
                           (0x90, 0xaf, 2), (0xd0, 0xe2, 2), (0xfa, 0xfb, 4), (0xfc, 0xfd, 3), (0xfe, 0xff, 2)]:
    for op in range(first, last + 1):
        WIDTH[op] = width


class Dex:
    def __init__(self, data, name):
        self.b, self.name = data, name
        if data[:4] != b'dex\n':
            raise ValueError('Unsupported DEX magic')
        self.u32 = lambda p: struct.unpack_from('<I', self.b, p)[0]
        self.u16 = lambda p: struct.unpack_from('<H', self.b, p)[0]
        h = struct.unpack_from('<20I', data, 32)
        self.string_count, self.string_off = h[6:8]
        self.type_count, self.type_off = h[8:10]
        self.proto_count, self.proto_off = h[10:12]
        self.field_count, self.field_off = h[12:14]
        self.method_count, self.method_off = h[14:16]
        self.class_count, self.class_off = h[16:18]
        self.strings = []
        for i in range(self.string_count):
            p = self.u32(self.string_off + 4 * i)
            _, p = self.uleb(p)
            end = data.index(b'\0', p)
            self.strings.append(data[p:end].decode('utf8', 'replace'))
        self.types = [self.strings[self.u32(self.type_off + i * 4)] for i in range(self.type_count)]
        self.protos = []
        for i in range(self.proto_count):
            _, ret, off = struct.unpack_from('<III', data, self.proto_off + 12 * i)
            args = [] if off == 0 else [self.types[self.u16(off + 4 + j * 2)] for j in range(self.u32(off))]
            self.protos.append('(' + ''.join(args) + ')' + self.types[ret])
        self.methods = [struct.unpack_from('<HHI', data, self.method_off + 8 * i) for i in range(self.method_count)]
        self.fields = [struct.unpack_from('<HHI', data, self.field_off + 8 * i) for i in range(self.field_count)]

    def uleb(self, p):
        value = shift = 0
        while True:
            n = self.b[p]
            p += 1
            value |= (n & 127) << shift
            if n < 128:
                return value, p
            shift += 7
            if shift > 35:
                raise ValueError('Malformed ULEB128')

    def method(self, index):
        owner, proto, name = self.methods[index]
        return self.types[owner] + '->' + self.strings[name] + self.protos[proto]

    def field(self, index):
        owner, kind, name = self.fields[index]
        return self.types[owner] + '->' + self.strings[name] + ':' + self.types[kind]

    def classes(self):
        for i in range(self.class_count):
            owner, flags, parent, interfaces, _, _, cd, _ = struct.unpack_from('<8I', self.b, self.class_off + 32 * i)
            yield {'descriptor': self.types[owner], 'access': flags,
                   'super': None if parent == 0xffffffff else self.types[parent],
                   'interfaces': [] if not interfaces else [self.types[self.u16(interfaces + 4 + j * 2)] for j in range(self.u32(interfaces))]}, cd

    def members(self, cd):
        if not cd:
            return [], []
        p, counts = cd, []
        for _ in range(4):
            value, p = self.uleb(p)
            counts.append(value)
        fields, methods = [], []
        for count in counts[:2]:
            idx = 0
            for _ in range(count):
                delta, p = self.uleb(p)
                idx += delta
                access, p = self.uleb(p)
                fields.append({'signature': self.field(idx), 'access': access})
        for count in counts[2:]:
            idx = 0
            for _ in range(count):
                delta, p = self.uleb(p)
                idx += delta
                access, p = self.uleb(p)
                code, p = self.uleb(p)
                methods.append((idx, access, code))
        return fields, methods

    def instructions(self, code):
        if not code:
            return
        count, base, pc = self.u32(code + 12), code + 16, 0
        while pc < count:
            value = self.u16(base + pc * 2)
            op, width = value & 255, WIDTH[value & 255]
            if op == 0 and value >> 8:
                kind = value >> 8
                if kind == 1:
                    width = 4 + self.u16(base + (pc + 1) * 2) * 2
                elif kind == 2:
                    width = 2 + self.u16(base + (pc + 1) * 2) * 4
                elif kind == 3:
                    width = 4 + (self.u16(base + (pc + 1) * 2) * self.u32(base + (pc + 2) * 2) + 1) // 2
                else:
                    raise ValueError('Unsupported DEX payload')
            if pc + width > count:
                raise ValueError('Instruction exceeds code item')
            yield pc, op, value, base + pc * 2, width
            pc += width

    def evidence(self, index, access, code):
        result = {'signature': self.method(index), 'access': access, 'code_off': hex(code),
                  'dex': self.name, 'strings': [], 'invokes': [], 'fields': []}
        if code:
            count = self.u32(code + 12)
            result['code_sha256'] = hashlib.sha256(self.b[code + 16:code + 16 + count * 2]).hexdigest()
            for pc, op, _, off, _ in self.instructions(code):
                if op in (0x1a, 0x1b):
                    result['strings'].append(self.strings[self.u16(off + 2) if op == 0x1a else self.u32(off + 2)])
                elif 0x6e <= op <= 0x72 or 0x74 <= op <= 0x78:
                    result['invokes'].append(self.method(self.u16(off + 2)))
                elif 0x52 <= op <= 0x6d:
                    result['fields'].append({'pc': pc, 'opcode': op, 'target': self.field(self.u16(off + 2))})
        return result
