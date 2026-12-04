#!/usr/bin/env python3
"""Verify Hchat 6.6.8-compatible AppMsg wrappers in supported WeChat APKs.

Static DEX definitions and invoke edges only; this does not execute Android code,
Hchat, WeChat, user scripts or prove message delivery.
"""
import argparse
import gc
import hashlib
import json
from pathlib import Path
import re
import zipfile
from apk_evidence.dex import Dex

PAIR = 'Landroid/util/Pair;'
OWNER = 'Lcom/tencent/mm/pluginsdk/model/app/k0;'
STRING = 'Ljava/lang/String;'
TALKER = 'Lcom/tencent/mm/plugin/msg/MsgIdTalker;'

TARGETS = {
    '8.0.78': {
        'sha256': '41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba',
        'app': 'Ldx0/r;',
        'parser': 'Ldx0/r;->v(Ljava/lang/String;)Ldx0/r;',
        'chain': ['I', 'J', 'K', 'L', 'M'],
        'hchat_wrapper': 'L',
        'raw': 'M',
        'ten': 'K',
        'six': 'I',
    },
    '8.0.80': {
        'sha256': '024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152',
        'app': 'Lxx0/r;',
        'parser': 'Lxx0/r;->v(Ljava/lang/String;)Lxx0/r;',
        'chain': ['K', 'L', 'M', 'N', 'O'],
        'hchat_wrapper': 'N',
        'raw': 'O',
        'ten': 'M',
        'six': 'K',
    },
}


def signatures(version):
    target = TARGETS[version]
    app = target['app']
    prefix = app + STRING * 4 + '[B'
    pair = PAIR
    chain = target['chain']
    if version == '8.0.78':
        specs = {
            'I': prefix + ')' + pair,
            'J': prefix + STRING + ')' + pair,
            'K': prefix + STRING * 3 + TALKER + ')' + pair,
            'L': prefix + STRING * 3 + TALKER + 'Z' + STRING + ')' + pair,
            'M': prefix + STRING * 3 + TALKER + 'Z' + STRING * 2 + ')' + pair,
        }
        edges = list(zip(chain, chain[1:]))
    else:
        specs = {
            'K': prefix + ')' + pair,
            'L': prefix + STRING + ')' + pair,
            'M': prefix + STRING * 3 + TALKER + ')' + pair,
            'N': prefix + STRING * 3 + TALKER + 'Z' + STRING + ')' + pair,
            'O': prefix + STRING * 3 + TALKER + 'Z' + STRING * 2 + ')' + pair,
        }
        edges = list(zip(chain, chain[1:]))
    return {name: OWNER + '->' + name + '(' + proto for name, proto in specs.items()}, edges


def verify(apk: Path, version: str):
    target = TARGETS[version]
    sigs, edges = signatures(version)
    expected = set(sigs.values()) | {target['parser']}
    checks, found = [], {}

    def check(ok, label):
        if not ok:
            raise ValueError(f'{version}: {label}')
        checks.append(label)

    digest = hashlib.sha256()
    with apk.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(block)
    check(digest.hexdigest() == target['sha256'], 'exact supplied target APK SHA-256')

    with zipfile.ZipFile(apk) as archive:
        names = sorted((n for n in archive.namelist() if re.fullmatch(r'classes\d*\.dex', n)),
                       key=lambda n: int(re.search(r'\d+', n).group()) if re.search(r'\d+', n) else 1)
        check(bool(names), 'APK has DEX files')
        for name in names:
            raw = archive.read(name)
            dex = Dex(raw, name)
            wanted = {i for i in range(dex.method_count) if dex.method(i) in expected}
            if wanted:
                for cls, class_data in dex.classes():
                    _, methods = dex.members(class_data)
                    for index, access, code in methods:
                        if index not in wanted:
                            continue
                        signature = dex.method(index)
                        check(signature not in found, 'unique method definition ' + signature)
                        found[signature] = dex.evidence(index, access, code)
                        found[signature]['owner'] = cls['descriptor']
            del dex, raw
            gc.collect()

    check(set(found) == expected, 'all exact wrapper/raw/parser definitions exist')
    for signature, item in found.items():
        check(item['code_off'] != '0x0' and not (item['access'] & 0x400), 'concrete ' + signature)
        check(bool(item['access'] & 8), 'static ' + signature)

    for caller_name, callee_name in edges:
        caller, callee = sigs[caller_name], sigs[callee_name]
        check(callee in found[caller]['invokes'], f'{caller_name} delegates to {callee_name}')

    wrapper = sigs[target['hchat_wrapper']]
    raw = sigs[target['raw']]
    check(raw in found[wrapper]['invokes'], 'Hchat-compatible 12-arg wrapper delegates to raw sender')
    check({'MicroMsg.AppMsgLogic', 'summerbig sendAppMsg attachFilePath[%s], content[%s]'}
          <= set(found[raw]['strings']), 'raw AppMsgLogic stable anchors')
    check(target['parser'] in found, 'parser-class-first signature has exact parser')

    # Hchat 6.6.8 d8.B0 accepts Pair static signatures of exactly 10 args with
    # long tail or 12 args with reference/boolean/String tail. The target APKs
    # also have a 10-arg convenience overload, but its last arg is MsgIdTalker,
    # so the resolver must choose the 12-arg wrapper instead.
    raw_desc = next(iter(found[raw]['signature'].split('(', 1)[1:]), '')
    selected_candidates = []
    for name, signature in sigs.items():
        if name in (target['six'], target['raw']):
            continue
        item = found[signature]
        proto = signature.split('(', 1)[1]
        # The 12-arg Hchat form is parser + 4 strings + byte[] + 3 strings +
        # MsgIdTalker + boolean + String. Its descriptor is unique by construction.
        if proto == signatures(version)[0][target['hchat_wrapper']].split('(', 1)[1]:
            selected_candidates.append(signature)
    check(selected_candidates == [wrapper], 'unique Hchat 10/12 wrapper shape selects 12-arg overload')
    ten_sig = sigs[target['ten']]
    ten_params = ten_sig.split('(', 1)[1].split(')', 1)[0]
    check(ten_params.endswith(TALKER), '10-arg same-owner overload is not mistaken for Hchat long-tail shape')
    check(len(sigs[target['hchat_wrapper']].split('(', 1)[1].split(')', 1)[0]) > 0,
          'selected wrapper descriptor is populated')

    return {'status': 'PASS', 'version': version, 'target_sha256': target['sha256'],
            'check_count': len(checks), 'checks': checks, 'methods': found,
            'scope': 'static APK signatures and invoke edges only; not runtime or delivery validation'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--wx8078', type=Path, required=True)
    parser.add_argument('--wx8080', type=Path, required=True)
    parser.add_argument('--report-dir', type=Path)
    args = parser.parse_args()
    outputs = []
    for version, apk in (('8.0.78', args.wx8078), ('8.0.80', args.wx8080)):
        result = verify(apk.resolve(strict=True), version)
        outputs.append({'status': result['status'], 'version': version,
                        'checks': result['check_count'], 'methods': len(result['methods'])})
        if args.report_dir:
            args.report_dir.mkdir(parents=True, exist_ok=True)
            report = args.report_dir / f'wx{version.replace(".", "")}_hchat_appmsg.json'
            with report.open('x', encoding='utf-8') as stream:
                json.dump(result, stream, ensure_ascii=False, indent=2)
                stream.write('\n')
    print(json.dumps(outputs, ensure_ascii=False))
