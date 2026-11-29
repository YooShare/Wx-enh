#!/usr/bin/env python3
"""Read-only local system-message evidence for WeChat 8.0.78.
Run on main side: python3 /root/workspace/reverse8078/notice.py
Output notice.json / notice.txt, one DEX resident; never opens databases.
"""
import gc,hashlib,json,re,struct,zipfile
from pathlib import Path
from analyze import Dex
B=Path('/root/workspace/reverse8078')
OLD=json.loads((B/'evidence.json').read_text());APK=OLD['apk']
ANCHORS=['will insert sysmsg from:','content null, cannot to insert sysmsg!','failed to insert sysmsg','sysmsg inserted']
MSG='Lcom/tencent/mm/storage/e9;'
F9='Lcom/tencent/mm/storage/f9;'
SETTER_PROTOS={'(Ljava/lang/String;)V','(I)V','(J)V'}
# Actual operand formatter, including register assignment and conditional targets.
N={0:'nop',1:'move',2:'move/from16',3:'move/16',4:'move-wide',5:'move-wide/from16',6:'move-wide/16',7:'move-object',8:'move-object/from16',9:'move-object/16',10:'move-result',11:'move-result-wide',12:'move-result-object',14:'return-void',15:'return',16:'return-wide',17:'return-object',18:'const/4',19:'const/16',20:'const',22:'const-wide/16',23:'const-wide/32',24:'const-wide',26:'const-string',27:'const-string/jumbo',28:'const-class',31:'check-cast',32:'instance-of',34:'new-instance',40:'goto',41:'goto/16',42:'goto/32',43:'packed-switch',44:'sparse-switch',110:'invoke-virtual',111:'invoke-super',112:'invoke-direct',113:'invoke-static',114:'invoke-interface',116:'invoke-virtual/range',117:'invoke-super/range',118:'invoke-direct/range',119:'invoke-static/range',120:'invoke-interface/range'}
for k,v in enumerate(['if-eq','if-ne','if-lt','if-ge','if-gt','if-le','if-eqz','if-nez','if-ltz','if-gez','if-gtz','if-lez'],0x32):N[k]=v
N.update({0x31:'cmp-long',0x9b:'add-long',0xbb:'add-long/2addr',0xbd:'mul-long/2addr',0xbe:'div-long/2addr',0xde:'or-int/lit8'})

def dis(d,co):
 lines=[]
 for pc,op,v,off,w in d.instructions(co):
  hi=v>>8;s='';raw=d.b[off:off+2*w].hex(' ')
  if op in (1,4,7):s=f'v{hi&15},v{hi>>4}'
  elif op in (2,5,8):s=f'v{hi},v{d.u16(off+2)}'
  elif op in (3,6,9):s=f'v{d.u16(off+2)},v{d.u16(off+4)}'
  elif op in (10,11,12,15,16,17):s=f'v{hi}'
  elif op==18:
   x=hi>>4;s=f'v{hi&15},{x if x<8 else x-16}'
  elif op in (19,20,22,23,24):
   s=f'v{hi},'+str(struct.unpack_from({19:'<h',20:'<i',22:'<h',23:'<i',24:'<q'}[op],d.b,off+2)[0])
  elif op in (26,27):s=f'v{hi},'+repr(d.strings[d.u16(off+2) if op==26 else d.u32(off+2)])
  elif op in (28,31,34):s=f'v{hi},'+d.types[d.u16(off+2)]
  elif op==32:s=f'v{hi&15},v{hi>>4},'+d.types[d.u16(off+2)]
  elif 0x52<=op<=0x6d:s=(f'v{hi&15},v{hi>>4},' if op<=0x5f else f'v{hi},')+d.field(d.u16(off+2))
  elif 0x6e<=op<=0x72:
   count=hi>>4;rr=d.u16(off+4);regs=[rr&15,(rr>>4)&15,(rr>>8)&15,(rr>>12)&15,hi&15][:count]
   s='{'+','.join('v'+str(x) for x in regs)+'},'+d.method(d.u16(off+2))
  elif 0x74<=op<=0x78:
   first=d.u16(off+4);s='{'+','.join('v'+str(x) for x in range(first,first+hi))+'},'+d.method(d.u16(off+2))
  elif 0x32<=op<=0x3d:
   br=struct.unpack_from('<h',d.b,off+2)[0];s=(f'v{hi&15},v{hi>>4},' if op<0x38 else f'v{hi},')+f'pc{pc+br}'
  elif op in (40,41,42):
   br=(hi-256 if hi>127 else hi) if op==40 else struct.unpack_from('<h' if op==41 else '<i',d.b,off+2)[0];s=f'pc{pc+br}'
  elif op in (43,44):s=f'v{hi},payload_pc{pc+struct.unpack_from("<i",d.b,off+2)[0]}'
  elif op in (0x31,0x9b):
   r=d.u16(off+2);s=f'v{hi},v{r&255},v{r>>8}'
  elif op in (0xbb,0xbd,0xbe):s=f'v{hi&15},v{hi>>4}'
  elif op==0xde:
   r=d.u16(off+2);v8=r>>8;s=f'v{hi},v{r&255},{v8 if v8<128 else v8-256}'
  lines.append(f'{off:#010x} pc={pc:5} {raw:30} {N.get(op,hex(op)):25} {s}')
 return lines

def relevant(sig):
 owner,tail=sig.split('->',1)
 if owner.startswith(('Ljava/','Landroid/','Lkotlin/','Lcom/tencent/mars/')):return False
 if 'notify' in tail.lower():return True
 if tail.endswith(')J') and (MSG in tail or 'Ljava/lang/String;J)' in tail or 'Landroid/content/ContentValues;' in tail):return True
 if owner==F9 and (tail.startswith(('yb(','<init>','P5(','W9(')) or 'insert' in tail.lower()):return True
 return False

def run():
 meta={};roots=[];classes=[];candidates=[];errors=[]
 with zipfile.ZipFile(APK) as z:
  names=[x['name'] for x in OLD['dex_inventory']]
  for name in names:
   print('POOL',name,flush=True);d=Dex(z.read(name),name)
   hs={i:[a for a in ANCHORS if a in s] for i,s in enumerate(d.strings) if any(a in s for a in ANCHORS)}
   for cm,cd in d.classes():
    meta[cm['descriptor']]=dict(cm,dex=name);fs,ms=d.members(cd)
    for idx,acc,co in ms:
     sig=d.method(idx);c,p,n=d.methods[idx];proto=d.protos[p]
     if acc&8 and re.fullmatch(r'\(Lcom/tencent/mm/storage/[^;]+;\)J',proto):
      candidates.append(dict(dex=name,signature=sig,access=hex(acc),code_off=hex(co),name_x=d.strings[n]=='x'))
     if hs and co:
      hits=[]
      try:
       for pc,op,v,off,w in d.instructions(co):
        if op in (26,27):
         si=d.u16(off+2) if op==26 else d.u32(off+2)
         if si in hs:hits.extend(hs[si])
       if hits:
        s=d.summary(idx,acc,co);s.update(dex=name,anchor_hits=sorted(set(hits)),disassembly=dis(d,co));roots.append(s)
      except Exception as e:errors.append(dict(dex=name,signature=sig,error=str(e)))
   del d;gc.collect()
  msgchain=set();cur=MSG
  while cur and cur not in msgchain:
   msgchain.add(cur);cur=meta.get(cur,{}).get('super')
   if cur=='Ljava/lang/Object;':break
  targets={x['target'] for s in roots for x in s['invokes'] if not x['target'].startswith(('Ljava/','Landroid/','Lkotlin/','Lcom/tencent/mars/'))}
  targets.update(s['signature'] for s in roots)
  targets.update(x['signature'] for x in candidates)
  targets.update(x['signature'] for x in OLD['matches'] if x['signature'].startswith('Lb41/t;->') and ('recall_a1' in x.get('anchors',[]) or 'recall_b1' in x.get('anchors',[])))
  details=[];seen=set();present=set()
  for depth in range(3):
   nxt=set()
   for name in names:
    print('TRACE',depth,name,flush=True);d=Dex(z.read(name),name)
    mids={i for i in range(d.method_count) if d.method(i) in targets}
    if not mids and depth>0:del d;gc.collect();continue
    for cm,cd in d.classes():
     owner=cm['descriptor'];fs,ms=d.members(cd)
     if depth==0 and (owner in msgchain or owner==F9 or owner in {s['signature'].split('->')[0] for s in roots} or owner in {s['signature'].split('->')[0] for s in candidates}):
      classes.append(dict(cm,dex=name,fields=fs,methods=[d.summary(i,a,c,False) for i,a,c in ms]))
     for idx,acc,co in ms:
      sig=d.method(idx);_,pi,ni=d.methods[idx];pn=d.strings[ni]
      setter=(depth==0 and owner in msgchain and d.protos[pi] in SETTER_PROTOS)
      notify=(depth==0 and owner in msgchain.union({F9}) and 'notify' in pn.lower())
      getter=(depth==0 and owner in msgchain and (pn in ('getMsgId','getType','getCreateTime','L1','convertTo') or (owner=='Lim/c8;' and d.protos[pi] in ('()I','()J'))))
      insert=(depth==0 and owner==F9 and MSG in d.protos[pi] and d.protos[pi].endswith(')J'))
      if sig in seen or not co or not (idx in mids or setter or getter or notify or insert):continue
      seen.add(sig);present.add(sig)
      try:
       s=d.summary(idx,acc,co);dump=dis(d,co)
       if owner=='Lb41/t;':
        points=[x['pc_units'] for x in s['strings'] if '.sysmsg.revokemsg.' in x['value']]
        points += [x['pc_units'] for x in s['invokes'] if x['target'].startswith('Lb41/t;->c(') or x['target'].startswith(F9+'->O3(')]
        dump=[line for line in dump if any(abs(int(re.search(r'pc=\s*(\d+)',line).group(1))-p)<=65 for p in points) or (pn=='c' and int(re.search(r'pc=\s*(\d+)',line).group(1))<100)]
       s.update(dex=name,depth=depth,setter_candidate=setter,disassembly=dump);details.append(s)
       # Root direct callees inspected already. Follow only insertion/time/notification edges.
       if not setter:
        nxt.update(x['target'] for x in s['invokes'] if relevant(x['target']))
      except Exception as e:errors.append(dict(dex=name,signature=sig,error=str(e)))
    del d;gc.collect()
   targets=nxt-seen
  out={'apk':APK,'apk_sha256':OLD['apk_sha256'],'anchors':ANCHORS,'roots':roots,'static_storage_to_long_candidates':candidates,
   'message_class_chain':[meta[x] for x in msgchain if x in meta],'classes':classes,'details':details,'unresolved_last_targets':sorted(targets),'errors':errors}
  (B/'notice.json').write_text(json.dumps(out,ensure_ascii=False,indent=2))
  lines=['APK SHA256 '+OLD['apk_sha256'],'ROOTS '+str(len(roots)),'ERRORS '+str(len(errors))]
  for s in roots:
   lines.append('\nROOT '+s['dex']+' '+s['signature']+' code='+s['code_off']+' anchors='+repr(s['anchor_hits']))
   lines.extend(s['disassembly'])
  lines.append('\nSTATIC MESSAGE->LONG CANDIDATES')
  lines.extend(json.dumps(x,ensure_ascii=False) for x in candidates)
  for c in classes:
   lines.append('\nCLASS '+c['dex']+' '+c['descriptor']+' super='+str(c['super']))
   lines.extend('FIELD '+f['access']+' '+f['signature'] for f in c['fields'])
   lines.extend('MEMBER '+m['access']+' '+m['signature']+' code='+m['code_off'] for m in c['methods'])
  for s in details:
   lines.append('\nDETAIL depth='+str(s['depth'])+' '+s['dex']+' '+s['signature']+' code='+s['code_off']+' access='+s['access']+' registers='+str(s.get('registers'))+' ins='+str(s.get('ins')))
   lines.extend(s['disassembly'])
  lines.extend('ERROR '+json.dumps(e) for e in errors)
  (B/'notice.txt').write_text('\n'.join(lines)+'\n')
  print('DONE roots',len(roots),'candidates',len(candidates),'details',len(details),'errors',len(errors),flush=True)
if __name__=='__main__':run()
