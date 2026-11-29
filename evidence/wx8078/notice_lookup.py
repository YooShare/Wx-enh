#!/usr/bin/env python3
"""Single-DEX supplementary server-id lookup and notification evidence."""
import json,zipfile
from notice import Dex,dis,B,APK
T={'Lcom/tencent/mm/storage/f9;':{'O3','G7','Z0'},'Lqf5/s0;':{'doNotify'},'Lvn3/l0;':{'<init>'}}
rows=[];lines=[]
with zipfile.ZipFile(APK) as z:
 d=Dex(z.read('classes11.dex'),'classes11.dex')
 for cm,cd in d.classes():
  if cm['descriptor'] not in T:continue
  fs,ms=d.members(cd)
  for idx,a,c in ms:
   _,_,ni=d.methods[idx]
   if d.strings[ni] not in T[cm['descriptor']] or not c:continue
   s=d.summary(idx,a,c);s['dex']='classes11.dex';s['disassembly']=dis(d,c);rows.append(s)
   lines.append('\nMETHOD '+s['signature']+' access='+hex(a)+' code='+hex(c)+' registers='+str(s['registers'])+' ins='+str(s['ins']))
   lines.extend(s['disassembly'])
(B/'notice_lookup.json').write_text(json.dumps(rows,ensure_ascii=False,indent=2));(B/'notice_lookup.txt').write_text('\n'.join(lines)+'\n');print('DONE',len(rows))
