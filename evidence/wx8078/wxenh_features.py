#!/usr/bin/env python3
"""Bounded APK-only evidence for Wx-enh scheduler senders and QuickTerminate menu."""
import gc,json,re,zipfile
from pathlib import Path
from analyze import Dex
B=Path(__file__).resolve().parent
base=json.loads((B/'evidence.json').read_text())
anchors={
 'mass_scene':'MicroMsg.NetSceneMasSend',
 'mass_footer':'MicroMsg.MassSendFooterEventImpl',
 'retransmit_result':'sendResult',
 'retransmit_users':'SendMsgUsernames',
 'plus_menu':'MicroMsg.PlusSubMenuHelper',
 'multiselect_count':'FinalShareCountByType',
 'multiselect_work':'com.tencent.wework.api.WWAPIFactory',
}
known={'Lcom/tencent/mm/ui/transmit/MsgRetransmitUI;'}
selected=set(known);matches=[];classes=[];errors=[]
with zipfile.ZipFile(base['apk']) as z:
 for inventory in base['dex_inventory']:
  name=inventory['name'];print('SCAN',name,flush=True);d=Dex(z.read(name),name)
  hits={i:[key for key,value in anchors.items() if value in text]
        for i,text in enumerate(d.strings) if any(value in text for value in anchors.values())}
  if not hits:del d;gc.collect();continue
  for meta,cd in d.classes():
   owner=meta['descriptor'];fields,methods=d.members(cd)
   for idx,access,co in methods:
    if not co:continue
    found=set()
    try:
     for pc,op,value,offset,width in d.instructions(co):
      if op in (0x1a,0x1b):
       si=d.u16(offset+2) if op==0x1a else d.u32(offset+2)
       found.update(hits.get(si,[]))
     if not found:continue
     if found <= {'retransmit_result','retransmit_users'} and owner not in known:continue
     row=d.summary(idx,access,co);row.update(dex=name,anchors=sorted(found));matches.append(row)
     selected.add(owner)
     if 'mass_scene' in found:
      package=owner.rsplit('/',1)[0]
      selected.update(package+'/'+n+';' for n in ('z','k0','a0'))
      for constructor_index,_,_ in methods:
       signature=d.method(constructor_index)
       if '-><init>(' in signature:selected.update(re.findall(r'L[^;]+;',signature.split('->',1)[1]))
     selected.update(c['target'].split('->')[0] for c in row['invokes']
                     if c['target'].startswith(('Lcom/tencent/mm/plugin/masssend/','Lcom/tencent/mm/modelbase/')))
    except Exception as error:errors.append({'dex':name,'method':d.method(idx),'error':str(error)})
  del d;gc.collect()
 for inventory in base['dex_inventory']:
  name=inventory['name'];d=Dex(z.read(name),name)
  for meta,cd in d.classes():
   if meta['descriptor'] not in selected:continue
   fields,methods=d.members(cd)
   classes.append(dict(meta,dex=name,fields=fields,methods=[d.summary(i,a,c,False) for i,a,c in methods]))
  del d;gc.collect()
report={'apk_sha256':base['apk_sha256'],'matches':matches,'classes':classes,'errors':errors}
(B/'wxenh_features.json').write_text(json.dumps(report,ensure_ascii=False,indent=2))
lines=['APK SHA256 '+base['apk_sha256']]
for r in matches:
 lines.append('\nMATCH '+r['dex']+' '+r['signature']+' code='+r['code_off']+' anchors='+','.join(r['anchors']))
 for s in r['strings']:
  if any(v in s['value'] for v in anchors.values()):lines.append(' STRING '+s['dex_off']+' '+repr(s['value']))
 for call in r['invokes']:lines.append(' CALL '+call['dex_off']+' '+call['target'])
for c in classes:
 lines.append('\nCLASS '+c['dex']+' '+c['descriptor']+' super='+str(c['super']))
 lines.extend(' FIELD '+f['access']+' '+f['signature'] for f in c['fields'])
 lines.extend(' METHOD '+m['access']+' '+m['signature']+' code='+m['code_off'] for m in c['methods'])
(B/'wxenh_features.txt').write_text('\n'.join(lines)+'\n')
assert not errors,errors
assert any('plus_menu' in r['anchors'] for r in matches)
assert any('mass_scene' in r['anchors'] for r in matches)
assert any(set(('retransmit_result','retransmit_users')).issubset(r['anchors']) for r in matches)
print('DONE',len(matches),len(classes),'errors',len(errors),flush=True)
