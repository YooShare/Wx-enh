"""Read only the authorized reference APK's message-layout DEX methods, never execute them."""
from pathlib import Path
import argparse
import hashlib
import importlib.util
import json
import sys
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[3]
SPEC = importlib.util.spec_from_file_location('reference_message_dex', ROOT / 'scripts/apk_evidence/dex.py')
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)
SHA = '23945a1867efd473c58bd43961617d8767bc6bbecf4de563b08da83b8e05188e'
TARGETS = {
    'Lx02;->F(Lpx2;Landroid/view/View;Landroid/widget/TextView;Landroid/widget/TextView;Ljava/lang/Object;Ljava/lang/Object;)Z',
    'Lx02;->B(Ljava/lang/Object;Landroid/view/ViewGroup;)Landroid/view/View;',
    'Lx02;->A0(Landroid/widget/TextView;Landroid/view/ViewGroup;Landroid/view/View;ZI)V',
    'Lb02;->invoke()Ljava/lang/Object;',
}


def verify(apk, output):
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    assert digest == SHA, 'Reference APK SHA-256 differs from the explicitly authorized file'
    methods = {}
    with zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if not name.endswith('.dex'):
                continue
            dex = MODULE.Dex(archive.read(name), name)
            for cls, data in dex.classes():
                if cls['descriptor'] not in ('Lx02;', 'Lb02;'):
                    continue
                _, members = dex.members(data)
                for index, access, code in members:
                    signature = dex.method(index)
                    if signature not in TARGETS:
                        continue
                    evidence = dex.evidence(index, access, code)
                    instructions = []
                    for pc, op, _, offset, width in dex.instructions(code):
                        entry = {'pc': hex(pc), 'opcode': hex(op),
                                 'words': [hex(dex.u16(offset + i * 2)) for i in range(width)]}
                        if op in (0x1a, 0x1b):
                            entry['string'] = dex.strings[dex.u16(offset + 2) if op == 0x1a else dex.u32(offset + 2)]
                        elif 0x6e <= op <= 0x72 or 0x74 <= op <= 0x78:
                            entry['invoke'] = dex.method(dex.u16(offset + 2))
                        elif 0x52 <= op <= 0x6d:
                            entry['field'] = dex.field(dex.u16(offset + 2))
                        instructions.append(entry)
                    evidence['instructions'] = instructions
                    methods[signature] = evidence
    assert set(methods) == TARGETS
    binder = next(value for sig, value in methods.items() if '->F(' in sig)
    main = next(value for sig, value in methods.items() if '->B(' in sig)
    redraw = next(value for sig, value in methods.items() if '->invoke(' in sig)
    assert 'message_bottom' in binder['strings'] and 'getMainContainerView' in main['strings']
    assert 'Lx02;->B(Ljava/lang/Object;Landroid/view/ViewGroup;)Landroid/view/View;' in binder['invokes']
    assert 'Lx02;->A0(Landroid/widget/TextView;Landroid/view/ViewGroup;Landroid/view/View;ZI)V' in binder['invokes']
    assert 'Landroid/widget/RelativeLayout$LayoutParams;->addRule(II)V' in binder['invokes']
    assert any('->addView(Landroid/view/View;ILandroid/view/ViewGroup$LayoutParams;)' in call for call in binder['invokes'])
    assert 'Landroid/view/ViewGroup;->offsetDescendantRectToMyCoords(Landroid/view/View;Landroid/graphics/Rect;)V' in redraw['invokes']
    assert any('->setMarginStart(I)V' in call for call in redraw['invokes'])
    assert any('->setMarginEnd(I)V' in call for call in redraw['invokes'])
    output.mkdir(parents=True, exist_ok=True)
    (output / 'reference-message-layout.json').write_text(json.dumps(
        {'sha256': digest, 'methods': methods}, ensure_ascii=False, indent=2), encoding='utf8')
    for signature, evidence in methods.items():
        print(signature, evidence['code_off'], evidence['code_sha256'])
    print('Authorized reference message-bottom code/shape evidence: PASS', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    verify(args.apk, args.output)


if __name__ == '__main__':
    main()
