#!/usr/bin/env python3
"""Check both exact supported APKs and the per-version native binding definitions.

Read-only APK analysis; no Android execution, Gradle, network or user data.
This is a native-contract check, not end-to-end device certification.
"""
import argparse
import gc
import hashlib
import json
from pathlib import Path
import re
import zipfile
from apk_evidence.dex import Dex

TARGETS = {
    '8.0.78': {'code': 3180, 'sha256': '41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba',
               'message': 'e9', 'store': 'f9', 'insert': 'yb', 'lookup': 'O3', 'storage_getter': 'lj',
               'clock': 'b41/aa', 'clock_method': 'n', 'bind': 'E0', 'payload': 'F0', 'holder': 'vv5/s0',
               'item': 'X0', 'quote': 'V1', 'quote_extra': 'p95/i', 'router': 'hi4/b',
               'qbar': 'v74/v', 'callback': 'f74/d', 'qbar_result': 'pc5/kc0', 'comment': 'pc5/uf6'},
    '8.0.80': {'code': 3220, 'sha256': '024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152',
               'message': 'f9', 'store': 'g9', 'insert': 'Zb', 'lookup': 'U3', 'storage_getter': 'Oj',
               'clock': 'w41/ba', 'clock_method': 'o', 'bind': 'C0', 'payload': 'D0', 'holder': 'qw5/s0',
               'item': 'W0', 'quote': 'I1', 'quote_extra': 'ga5/i', 'router': 'aj4/b',
               'qbar': 'r84/v', 'callback': 'b84/d', 'qbar_result': 'gd5/tc0', 'comment': 'gd5/mg6'},
}


def verify(apk, version):
    p = TARGETS[version]
    checks, methods, comment_fields, inventory = [], {}, {}, []
    def check(condition, label):
        if not condition:
            raise ValueError(version + ': ' + label)
        checks.append(label)
    digest = hashlib.sha256()
    with apk.open('rb') as stream:
        for block in iter(lambda: stream.read(1048576), b''):
            digest.update(block)
    check(digest.hexdigest() == p['sha256'], 'exact supported target SHA-256')
    msg, store = 'Lcom/tencent/mm/storage/' + p['message'] + ';', 'Lcom/tencent/mm/storage/' + p['store'] + ';'
    adapter = 'Lcom/tencent/mm/ui/chatting/adapter/k;'
    base = 'Lcom/tencent/mm/view/recyclerview/WxRecyclerAdapter;'
    footer = 'Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;'
    holder = 'L' + p['holder'] + ';'
    comment = 'L' + p['comment'] + ';'
    lookup = store + '->' + p['lookup'] + '(Ljava/lang/String;J)' + msg
    required = {
        msg + '-><init>()V': False,
        store + '->' + p['insert'] + '(' + msg + ')J': False,
        lookup: False,
        'Lcom/tencent/mm/plugin/messenger/foundation/h2;->' + p['storage_getter'] + '()' + store: False,
        'L' + p['clock'] + ';->' + p['clock_method'] + '(Ljava/lang/String;J)J': True,
        adapter + '->' + p['bind'] + '(' + holder + 'I)V': False,
        base + '->' + p['payload'] + '(' + holder + 'ILjava/util/List;)V': False,
        adapter + '->' + p['item'] + '(I)' + msg: False,
        adapter + '->getItem(I)Ljava/lang/Object;': False,
        footer + '->' + p['quote'] + '(Ljava/lang/String;JL' + p['quote_extra'] + ';)V': False,
        'L' + p['router'] + ';->c()Z': False,
        'L' + p['qbar'] + ';->g(Landroid/app/Activity;Ljava/lang/String;IIILjava/lang/String;IIL' + p['callback'] + ';Lcom/tencent/mm/plugin/scanner/view/s;Landroid/os/Bundle;ZIZLcom/tencent/qbar/ScanIdentifyReportInfo;L' + p['qbar_result'] + ';)V': False,
        comment + '->op(I[Ljava/lang/Object;)I': False,
        'Lcom/tencent/mm/plugin/sns/ui/widget/q2;->m(' + comment + ')Z': False,
        'Lcom/tencent/mm/plugin/sns/model/r2;->J()J': False,
    }
    with zipfile.ZipFile(apk) as archive:
        names = sorted(n for n in archive.namelist() if re.fullmatch(r'classes\d*\.dex', n))
        for name in names:
            raw = archive.read(name)
            inventory.append({'name': name, 'sha256': hashlib.sha256(raw).hexdigest()})
            d = Dex(raw, name)
            ids = {i for i in range(d.method_count) if d.method(i) in required}
            for cm, cd in d.classes():
                if cm['descriptor'] != comment and not ids:
                    continue
                fields, members = d.members(cd)
                if cm['descriptor'] == comment:
                    comment_fields.update({f['signature']: f['access'] for f in fields})
                for i, access, code in members:
                    if i in ids:
                        signature = d.method(i)
                        check(signature not in methods, 'unique definition ' + signature)
                        methods[signature] = d.evidence(i, access, code)
            del d, raw
            gc.collect()
    check(set(methods) == set(required), 'all native per-version contracts present: missing=' + repr(sorted(set(required) - set(methods))))
    for signature, is_static in required.items():
        item = methods[signature]
        check(item['code_off'] != '0x0' and not item['access'] & 0x400, 'concrete ' + signature)
        check(bool(item['access'] & 8) == is_static, 'static/instance ' + signature)
    check(any('msgSvrId' in s or 'getBySvrId' in s for s in methods[lookup]['strings']), 'server-ID lookup semantics, not message sequence')
    check(adapter + '->' + p['item'] + '(I)' + msg in methods[adapter + '->getItem(I)Ljava/lang/Object;']['invokes'], 'public getItem delegates to native profile accessor')
    for name, kind in [('d', 'Ljava/lang/String;'), ('h', 'Ljava/lang/String;'), ('i', 'I'), ('m', 'I'), ('r', 'J')]:
        check(comment + '->' + name + ':' + kind in comment_fields, 'comment field and exact type ' + name + ':' + kind)
    check(any(f['target'] == comment + '->h:Ljava/lang/String;' for f in methods['Lcom/tencent/mm/plugin/sns/ui/widget/q2;->m(' + comment + ')Z']['fields']), 'hasNormalContent reads the exact comment text field')
    check(any(f['target'] == comment + '->r:J' for f in methods['Lcom/tencent/mm/plugin/sns/model/r2;->J()J']['fields']), 'native comment-ID path reads CommentId2')
    return {'status': 'PASS', 'version': version, 'version_code': p['code'], 'sha256': p['sha256'],
            'checks': len(checks), 'methods': methods, 'dex_inventory': inventory,
            'scope': 'APK native definitions and selected business strings/edges/fields; not ART, UI or real sending'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--wx8078-apk', required=True, type=Path)
    parser.add_argument('--wx8080-apk', required=True, type=Path)
    parser.add_argument('--report', required=True, type=Path)
    args = parser.parse_args()
    results = [verify(args.wx8078_apk.resolve(strict=True), '8.0.78'), verify(args.wx8080_apk.resolve(strict=True), '8.0.80')]
    with args.report.open('x', encoding='utf-8') as stream:
        json.dump({'status': 'PASS', 'profiles': results}, stream, ensure_ascii=False, indent=2)
        stream.write('\n')
    print(json.dumps({'status': 'PASS', 'profiles': [{'version': r['version'], 'checks': r['checks'], 'methods': len(r['methods'])} for r in results]}))
