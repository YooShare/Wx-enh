"""Read-only APK checks using instruction boundaries, definitions and invoke edges."""
from pathlib import Path
import hashlib
import json
import re
import subprocess
import sys
import zipfile

EXPECTED = {
    '78': '41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba',
    '80': '024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152',
}
BINDERS = {
    '78': 'Lxl5/g;->h(Lvv5/s0;Lvv5/c;IIZLjava/util/List;)V',
    '80': 'Lnm5/g;->h(Lqw5/s0;Lqw5/c;IIZLjava/util/List;)V',
}


def verify(root, scratch):
    sys.path.insert(0, str(root / 'scripts'))
    from apk_evidence.dex import Dex
    aapt = root.parent / '.dev-tools/android-sdk/build-tools/36.0.0/aapt2.exe'
    for version, expected in EXPECTED.items():
        apk = Path(r'E:\deepseek\Own\WX') / ('微信_8.0.' + version + '.apk')
        with apk.open('rb') as stream:
            actual = hashlib.file_digest(stream, 'sha256').hexdigest()
        assert actual == expected, (apk.name, actual)
        report = {'apk': apk.name, 'sha256': actual, 'binders': [], 'time_users': [],
                  'adapter_dispatch': [], 'adapter_getviews': [], 'holder_definition': None}
        if aapt.is_file():
            badging = subprocess.run([str(aapt), 'dump', 'badging', str(apk)], check=True,
                                     capture_output=True, text=True, encoding='utf-8', errors='replace',
                                     timeout=60).stdout.splitlines()
            report['badging'] = [line for line in badging if line.startswith(('package:', 'native-code:'))]
            assert any("name='com.tencent.mm'" in line and "versionName='8.0." + version + "'" in line
                       for line in report['badging'])
        parents = {}
        with zipfile.ZipFile(apk) as archive:
            for name in archive.namelist():
                if not re.fullmatch(r'classes\d*\.dex', name):
                    continue
                dex = Dex(archive.read(name), name)
                tag_ids = {i for i, s in enumerate(dex.strings) if s == 'MicroMsg.MvvmChattingItem'}
                time_ids = {i for i in range(dex.field_count) if dex.field(i) ==
                            'Lcom/tencent/mm/ui/chatting/viewitems/h0;->timeTV:Landroid/widget/TextView;'}
                for cls, cd in dex.classes():
                    parents[cls['descriptor']] = cls['super']
                    fields, methods = dex.members(cd)
                    if cls['descriptor'] == 'Lcom/tencent/mm/ui/chatting/viewitems/h0;':
                        report['holder_definition'] = dict(cls, dex=name, fields=fields)
                    adapter = cls['descriptor'] == 'Lcom/tencent/mm/view/recyclerview/WxRecyclerAdapter;'
                    for idx, access, code in methods:
                        if not code:
                            continue
                        signature = dex.method(idx)
                        instructions = list(dex.instructions(code))
                        tag = bool(tag_ids) and any(op in (0x1a, 0x1b) and
                            (dex.u16(off+2) if op == 0x1a else dex.u32(off+2)) in tag_ids
                            for _, op, _, off, _ in instructions)
                        time = bool(time_ids) and any(0x52 <= op <= 0x6d and dex.u16(off+2) in time_ids
                            for _, op, _, off, _ in instructions)
                        getview = cls['descriptor'].startswith('Lcom/tencent/mm/ui/chatting/adapter/') and \
                            '->getView(ILandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;' in signature
                        if not (tag or time or adapter or getview):
                            continue
                        evidence = dex.evidence(idx, access, code)
                        if tag and any(s.startswith('[onBindView]') for s in evidence['strings']):
                            report['binders'].append(evidence)
                        if time:
                            report['time_users'].append(evidence)
                        if adapter and any('->h(' in invoke and 'IIZLjava/util/List;)V' in invoke
                                           for invoke in evidence['invokes']):
                            report['adapter_dispatch'].append(evidence)
                        if getview:
                            evidence['opcodes'] = [op for _, op, _, _, _ in instructions]
                            report['adapter_getviews'].append(evidence)
        assert [m['signature'] for m in report['binders']] == [BINDERS[version]]
        binder = report['binders'][0]
        assert not binder['access'] & 0x400, 'native binder must have a concrete body'
        owner = binder['signature'].split('->')[0]
        report['binder_subclasses'] = [child for child, parent in parents.items() if parent == owner]
        assert not report['binder_subclasses'], 'new converter overrides need their own reachability evidence'
        assert any(f['target'].endswith('->timeTV:Landroid/widget/TextView;') for f in binder['fields'])
        assert any('->getCreateTime()J' in call for call in binder['invokes'])
        assert 'Lcom/tencent/mm/view/recyclerview/WxRecyclerAdapter;->getData()Ljava/util/List;' in binder['invokes']
        assert 'Ljava/util/List;->get(I)Ljava/lang/Object;' in binder['invokes']
        assert any('->n(Lcom/tencent/mm/ui/chatting/viewitems/h0;' in call for call in binder['invokes']), \
            'native legacy ChattingItem rendering must still be dispatched by the common binder'
        dispatch = report['adapter_dispatch']
        holder = 'Lvv5/s0;' if version == '78' else 'Lqw5/s0;'
        full = [m for m in dispatch if m['signature'].endswith('(' + holder + 'I)V')]
        payload = [m for m in dispatch if m['signature'].endswith('(' + holder + 'ILjava/util/List;)V')]
        assert len(full) == len(payload) == 1, 'both bind routes must reach common converter'
        assert len(report['adapter_getviews']) == 1
        stub = report['adapter_getviews'][0]
        assert stub['opcodes'] == [0x12, 0x11] and not stub['invokes'], 'getView must be the inert null stub'
        assert not any('ChattingListAdapter' in s or 'ChattingAdapterV2' in s
                       for m in report['time_users'] for s in m['strings'])
        destination = scratch / ('chat-time-' + version + '-apk-evidence.json')
        destination.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8', newline='\n')
        print('APK 8.0.' + version + ': SHA/definition/concrete chat binder/full+payload/legacy-item dispatch/null getView PASS', flush=True)
        print('Evidence: ' + str(destination), flush=True)
