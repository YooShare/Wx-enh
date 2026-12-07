"""Read-only 78/80 message-time ABI assertions using the project's DEX parser.

Input is only the two APKs supplied for this task. Never opens app/user data and
never writes next to the APK. Outputs sanitized code metadata under --output.
"""
from pathlib import Path
import hashlib
import importlib.util
import json
import re
import sys
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[3]
SPEC = importlib.util.spec_from_file_location('message_time_dex', ROOT / 'scripts/apk_evidence/dex.py')
DEX = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(DEX)

EXPECTED = {
    '78': {
        'sha256': '41f7dc1f720767fa78fa20dd13ea034b817bbf6ebd23dfd1324c647499c9c1ba',
        'holder': 'Lvv5/s0;', 'item': 'Lxl5/g;', 'arg': 'Lvv5/c;',
        'full': 'E0', 'payload': 'F0', 'getter': 'X0', 'message': 'Lcom/tencent/mm/storage/e9;',
        'wrapper': 'Lam5/d;', 'data': 'Lhn5/a;', 'dispatch': 'Lvv5/r;',
    },
    '80': {
        'sha256': '024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152',
        'holder': 'Lqw5/s0;', 'item': 'Lnm5/g;', 'arg': 'Lqw5/c;',
        'full': 'C0', 'payload': 'D0', 'getter': 'W0', 'message': 'Lcom/tencent/mm/storage/f9;',
        'wrapper': 'Lqm5/d;', 'data': 'Lxn5/a;', 'dispatch': 'Lqw5/r;',
    },
}


def verify(apk, version, output):
    expected = EXPECTED[version]
    sha = hashlib.sha256()
    with apk.open('rb') as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b''):
            sha.update(chunk)
    assert sha.hexdigest() == expected['sha256'], f'{version}: unexpected APK SHA-256'
    owner = 'Lcom/tencent/mm/ui/chatting/adapter/k;'
    base = 'Lcom/tencent/mm/view/recyclerview/WxRecyclerAdapter;'
    holder = expected['holder']
    time_field = 'Lcom/tencent/mm/ui/chatting/viewitems/h0;->timeTV:Landroid/widget/TextView;'
    target_owners = {owner, base, expected['item'], expected['wrapper'], expected['data'],
                     'Lcom/tencent/mm/ui/chatting/viewitems/h0;', expected['message']}
    methods, class_info, time_users = {}, {}, []
    full_scan_bodies = {}
    with zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            dex = DEX.Dex(archive.read(name), name)
            field_ids = {index for index in range(dex.field_count) if dex.field(index) == time_field}
            for cls, data in dex.classes():
                fields, members = dex.members(data)
                # Class declarations and field names establish inherited message schema independently.
                class_info[cls['descriptor']] = {**cls, 'dex': name, 'fields': fields}
                for index, access, code in members:
                    if cls['descriptor'] in target_owners:
                        evidence = dex.evidence(index, access, code)
                        methods[evidence['signature']] = evidence
                    elif field_ids and code:
                        for _, op, _, offset, _ in dex.instructions(code):
                            if 0x52 <= op <= 0x6d and dex.u16(offset + 2) in field_ids:
                                evidence = dex.evidence(index, access, code)
                                full_scan_bodies[evidence['signature']] = evidence
                                break
        # Keep every reference to the base time view, including unrelated initializers/notifications.
        time_users = sorted({m['signature'] for m in list(methods.values()) + list(full_scan_bodies.values())
                             if any(field['target'] == time_field for field in m['fields'])})
    full = owner + '->' + expected['full'] + '(' + holder + 'I)V'
    parent_full = base + '->' + expected['full'] + '(' + holder + 'I)V'
    payload = base + '->' + expected['payload'] + '(' + holder + 'ILjava/util/List;)V'
    item = expected['item'] + '->h(' + holder + expected['arg'] + 'IIZLjava/util/List;)V'
    dispatch = expected['dispatch'] + '->h(' + holder + expected['arg'] + 'IIZLjava/util/List;)V'
    getter = owner + '->' + expected['getter'] + '(I)' + expected['message']
    bridge = owner + '->getItem(I)Ljava/lang/Object;'
    assert parent_full in methods[full]['invokes']
    assert dispatch in methods[parent_full]['invokes'] and dispatch in methods[payload]['invokes']
    assert getter in methods[bridge]['invokes']
    assert 'MicroMsg.MvvmChattingItem' in methods[item]['strings']
    assert any('[onBindView]' in text for text in methods[item]['strings'])
    assert any(field['target'] == time_field for field in methods[item]['fields'])
    assert expected['wrapper'] + '->d:' + expected['data'] in {f['target'] for f in methods[item]['fields']}
    assert expected['data'] + '->b:' + expected['message'] in {f['target'] for f in methods[item]['fields']}
    # getView exists for interface compatibility; neither APK implements a legacy binder here.
    stub = methods[owner + '->getView(ILandroid/view/View;Landroid/view/ViewGroup;)Landroid/view/View;']
    assert not stub['strings'] and not stub['invokes'] and not stub['fields']
    schema = {}
    current = expected['message']
    while current in class_info:
        cls = class_info[current]
        for field in cls['fields']:
            schema[field['signature'].split('->')[1].split(':')[0]] = field['signature']
        current = cls['super']
    required = {'field_msgId', 'field_msgSvrId', 'field_type', 'field_content', 'field_talker',
                'field_createTime', 'field_isSend'}
    assert required.issubset(schema), f'{version}: missing native message fields {required - schema.keys()}'
    roles = {'full': full, 'parent_full': parent_full, 'payload': payload, 'item': item,
             'get_item': getter, 'bridge': bridge}
    result = {'apk': apk.name, 'sha256': sha.hexdigest(),
              'roles': {role: methods[sig] for role, sig in roles.items()},
              'native_message_fields': {key: schema[key] for key in sorted(required)},
              'native_time_users': time_users, 'adapter_getView_stub': stub}
    output.mkdir(parents=True, exist_ok=True)
    (output / f'message-time-{version}-checked.json').write_text(
        json.dumps(result, ensure_ascii=False, indent=2), encoding='utf8')
    print(f'APK {version}: full/payload/item/wrapper/message schema and {len(time_users)} native time users: PASS', flush=True)
    return result


def main():
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk-dir', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    options = parser.parse_args()
    for version in EXPECTED:
        verify(options.apk_dir / f'微信_8.0.{version}.apk', version, options.output)


if __name__ == '__main__':
    main()
