#!/usr/bin/env python3
"""Verify the exact supplied WeChat 8.0.80 target and native binding evidence.

APK-only, standard library, one DEX resident; no network, Gradle or user data.
This checks native definitions/call edges/field writes, NOT ART hook behavior,
real sending, persistent insertion, UI correctness or server-side availability.
"""
import argparse
import gc
import hashlib
import json
from pathlib import Path
import re
import zipfile
import zlib
from apk_evidence.dex import Dex

TARGET_SHA256 = '024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152'
TARGET_BYTES = 286320088
APPMSG_LOGIC = 'Lcom/tencent/mm/pluginsdk/model/app/k0;'
APPMSG = 'Lxx0/r;'
APPMSG_BASE = APPMSG + 'Ljava/lang/String;' * 4 + '[B'
APPMSG_WRAPPERS = {
    'K': APPMSG_BASE + ')Landroid/util/Pair;',
    'L': APPMSG_BASE + 'Ljava/lang/String;)Landroid/util/Pair;',
    'M': APPMSG_BASE + 'Ljava/lang/String;' * 3 + 'Lcom/tencent/mm/plugin/msg/MsgIdTalker;)Landroid/util/Pair;',
    'N': APPMSG_BASE + 'Ljava/lang/String;' * 3 + 'Lcom/tencent/mm/plugin/msg/MsgIdTalker;ZLjava/lang/String;)Landroid/util/Pair;',
    'O': APPMSG_BASE + 'Ljava/lang/String;' * 3 + 'Lcom/tencent/mm/plugin/msg/MsgIdTalker;ZLjava/lang/String;Ljava/lang/String;)Landroid/util/Pair;',
}
APPMSG_SIGNATURES = {name: APPMSG_LOGIC + '->' + name + '(' + proto for name, proto in APPMSG_WRAPPERS.items()}
APPMSG_PARSER = APPMSG + '->v(Ljava/lang/String;)' + APPMSG
MSG = 'Lcom/tencent/mm/storage/f9;'
STORE = 'Lcom/tencent/mm/storage/g9;'
FOOTER = 'Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;'
ADAPTER = 'Lcom/tencent/mm/ui/chatting/adapter/k;'
TIME = 'Lcom/tencent/mm/protocal/protobuf/TimeLineObject;'
SNS = 'Lcom/tencent/mm/plugin/sns/storage/SnsInfo;'
LOCAL_ROOT = 'Lzx3/l;->a(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V'
RECALL = 'Lw41/u;->c(Ljava/lang/String;JLcom/tencent/mm/modelbase/p0;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V'
INSERT = STORE + '->Zb(' + MSG + ')J'
LOOKUP = STORE + '->U3(Ljava/lang/String;J)' + MSG
SEQUENCE = STORE + '->O3(Ljava/lang/String;J)' + MSG
QUOTE = FOOTER + '->I1(Ljava/lang/String;JLga5/i;)V'
QBAR = 'Lr84/v;->g(Landroid/app/Activity;Ljava/lang/String;IIILjava/lang/String;IILb84/d;Lcom/tencent/mm/plugin/scanner/view/s;Landroid/os/Bundle;ZIZLcom/tencent/qbar/ScanIdentifyReportInfo;Lgd5/tc0;)V'
ROUTER = 'Laj4/b;->c()Z'
GET_TIME = SNS + '->getTimeLine()' + TIME
SET_TIME = SNS + '->setTimeLine(' + TIME + ')V'
SERVICE = 'Lcom/tencent/mm/plugin/messenger/foundation/h2;->Oj()' + STORE
REGISTRY = 'Lzp0/j1;->v(Ljava/lang/Class;)Leq0/a;'
CLOCK = 'Lw41/ba;->o(Ljava/lang/String;J)J'
SETTERS = {'j1(I)V': 'field_isSend:I', 't1(Ljava/lang/String;)V': 'field_talker:Ljava/lang/String;',
           's1(I)V': 'field_status:I', 'a1(Ljava/lang/String;)V': 'field_content:Ljava/lang/String;',
           'd1(J)V': 'field_createTime:J', 'setType(I)V': 'field_type:I', 'f1(I)V': 'field_flag:I'}
REQUIRED = {LOCAL_ROOT, RECALL, INSERT, LOOKUP, SEQUENCE, SERVICE, REGISTRY, CLOCK, QUOTE, QBAR, ROUTER,
            *APPMSG_SIGNATURES.values(), APPMSG_PARSER,
            GET_TIME, SET_TIME, TIME + '->op(I[Ljava/lang/Object;)I',
            MSG + '-><init>()V', MSG + '->a1(Ljava/lang/String;)V', MSG + '->s1(I)V',
            ADAPTER + '->C0(Lqw5/s0;I)V', ADAPTER + '->getItem(I)Ljava/lang/Object;', ADAPTER + '->W0(I)' + MSG,
            FOOTER + '->onAttachedToWindow()V', FOOTER + '->getToSendEt()Lnu5/i;',
            FOOTER + '->setMode(I)V', FOOTER + '->setMsgQuoteRlVisibility(I)V',
            'Lcom/tencent/mm/ui/MMActivity;->addTextOptionMenu(ILjava/lang/String;Landroid/view/MenuItem$OnMenuItemClickListener;)V',
            'Lcom/tencent/mm/plugin/sns/storage/ADInfo;-><init>(Ljava/lang/String;)V',
            'Lcom/tencent/mm/plugin/sns/model/r2;->J()J'}
REQUIRED.update('Llm/d8;->' + signature for signature in SETTERS)


def run(apk):
    checks, found, inventory = [], {}, []
    def check(ok, label):
        if not ok:
            raise ValueError(label)
        checks.append(label)
    digest = hashlib.sha256()
    with apk.open('rb') as stream:
        for block in iter(lambda: stream.read(1048576), b''):
            digest.update(block)
    check(apk.stat().st_size == TARGET_BYTES and digest.hexdigest() == TARGET_SHA256,
          'exact user-supplied target APK SHA-256 and length')
    with zipfile.ZipFile(apk) as archive:
        names = sorted((n for n in archive.namelist() if re.fullmatch(r'classes\d*\.dex', n)),
                       key=lambda n: int(re.search(r'\d+', n).group()) if re.search(r'\d+', n) else 1)
        check(len(names) == 18, 'eighteen expected DEX files')
        check({n.split('/')[1] for n in archive.namelist() if n.startswith('lib/') and n.endswith('.so')} == {'arm64-v8a'}, 'ARM64 native libraries only')
        for name in names:
            raw = archive.read(name)
            check(hashlib.sha1(raw[32:]).digest() == raw[12:32], name + ' header SHA-1')
            d = Dex(raw, name)
            check((zlib.adler32(raw[12:]) & 0xffffffff) == d.u32(8), name + ' header Adler32')
            inventory.append({'name': name, 'bytes': len(raw), 'sha256': hashlib.sha256(raw).hexdigest()})
            ids = {i for i in range(d.method_count) if d.method(i) in REQUIRED}
            if ids:
                for meta, cd in d.classes():
                    _, methods = d.members(cd)
                    for i, access, code in methods:
                        if i in ids:
                            signature = d.method(i)
                            check(signature not in found, 'unique definition ' + signature)
                            found[signature] = d.evidence(i, access, code)
            del d, raw
            gc.collect()
    check(set(found) == REQUIRED, 'all exact native binding definitions present; missing=' + repr(sorted(REQUIRED - set(found))))
    for signature, item in found.items():
        check(item['code_off'] != '0x0' and not item['access'] & 0x400, 'concrete method ' + signature)
    for signature in (INSERT, LOOKUP, QUOTE, QBAR, ROUTER, SERVICE):
        check(not found[signature]['access'] & 8, 'instance method ' + signature)
    for signature in (REGISTRY, CLOCK, *APPMSG_SIGNATURES.values(), APPMSG_PARSER):
        check(bool(found[signature]['access'] & 8), 'static method ' + signature)
    hchat_chain = ('K', 'L', 'M', 'N', 'O')
    for caller_name, callee_name in zip(hchat_chain, hchat_chain[1:]):
        check(APPMSG_SIGNATURES[callee_name] in found[APPMSG_SIGNATURES[caller_name]]['invokes'],
              'Hchat AppMsg overload delegate ' + caller_name + ' -> ' + callee_name)
    check(any(APPMSG_SIGNATURES['O'] == edge for edge in found[APPMSG_SIGNATURES['N']]['invokes']),
          '12-parameter Hchat wrapper delegates to raw 13-parameter sender')
    for callee in (SERVICE, REGISTRY, INSERT, CLOCK):
        check(callee in found[LOCAL_ROOT]['invokes'], 'native system-message root calls ' + callee)
    check(LOOKUP in found[RECALL]['invokes'], 'native recall uses server-ID lookup U3')
    check('getBySvrId' in found[LOOKUP]['strings'] and 'msgSvrId=?' in found[LOOKUP]['strings'], 'U3 server-ID query semantics')
    check('getByMsgSeq' in found[SEQUENCE]['strings'] and ' AND msgSeq=?' in found[SEQUENCE]['strings'], 'same-signature O3 is sequence query, not a substitute')
    for method, field in SETTERS.items():
        item = found['Llm/d8;->' + method]
        check(any(x['target'] == 'Llm/d8;->' + field and 0x59 <= x['opcode'] <= 0x5f for x in item['fields']), 'native setter writes ' + field)
        check(any(x['target'].endswith(':Z') and x['opcode'] == 0x5c for x in item['fields']), 'native setter dirty flag ' + method)
    check(ADAPTER + '->W0(I)' + MSG in found[ADAPTER + '->getItem(I)Ljava/lang/Object;']['invokes'], 'public adapter getItem delegates to W0')
    check({'MicroMsg.ChattingDataAdapterV3', '_onBindViewHolder[', 'holder', 'itemView', 'msgInfo'} <= set(found[ADAPTER + '->C0(Lqw5/s0;I)V']['strings']), 'adapter binding business anchors')
    check(any('invalid quote msg id' in x for x in found[QUOTE]['strings']), 'quote binding business anchor')
    check({'MicroMsg.QBarStringHandler', 'key_offline_scan_show_tips'} <= set(found[QBAR]['strings']), 'QBar exact double anchor and full signature')
    check({'enableFlutterSNSPage', 'com.tencent.mm.plugin.sns.router.SnsRouter'} <= set(found[ROUTER]['strings']), 'SNS router exact double anchor')
    check(any(x['target'] == 'Llm/ua;->field_content:[B' for x in found[GET_TIME]['fields']) and any('parseFrom([B)' in x for x in found[GET_TIME]['invokes']), 'SnsInfo content parsed into TimeLineObject')
    check(any(x['target'] == 'Llm/ua;->field_content:[B' and x['opcode'] == 0x5b for x in found[SET_TIME]['fields']) and any('toByteArray()' in x for x in found[SET_TIME]['invokes']), 'TimeLineObject serialized into SnsInfo content')
    check(any(x['target'] == 'Lgd5/mg6;->r:J' for x in found['Lcom/tencent/mm/plugin/sns/model/r2;->J()J']['fields']), 'native comment-ID accessor reads 64-bit r')
    return {'status': 'PASS', 'target_sha256': TARGET_SHA256, 'checks': checks, 'check_count': len(checks),
            'dex_inventory': inventory, 'methods': found,
            'scope': 'APK definitions, instruction-boundary strings/calls/field writes only; not device or end-to-end verification'}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', required=True, type=Path)
    parser.add_argument('--report', type=Path, help='Create a new JSON report; do not overwrite a prior result')
    args = parser.parse_args()
    result = run(args.apk.resolve(strict=True))
    if args.report:
        with args.report.open('x', encoding='utf-8') as stream:
            json.dump(result, stream, ensure_ascii=False, indent=2)
            stream.write('\n')
    print(json.dumps({'status': result['status'], 'checks': result['check_count'], 'methods': len(result['methods']), 'dex_files': len(result['dex_inventory'])}))
