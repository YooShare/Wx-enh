#!/usr/bin/env python3
"""APK-only bounded evidence for four Wx-enh 1.2.0 feature contracts.
Reads the supplied APK; writes only this reverse8078 directory. No app/database access.
Uses analyze.Dex, instruction-boundary strings/invokes/fields, one raw DEX resident.
"""
import gc,hashlib,json,re,struct,time,zipfile
from pathlib import Path
from analyze import Dex
B=Path(__file__).resolve().parent
BASE=json.loads((B/'evidence.json').read_text())
ANCHORS={
 'adapter_tag':'MicroMsg.ChattingDataAdapterV3',
 'adapter_bind':'_onBindViewHolder[', 'adapter_msg':'msgInfo',
 'adapter_holder':'holder', 'adapter_item':'itemView',
 'quote_invalid':'invalid quote msg id',
 'scan_tag':'MicroMsg.QBarStringHandler', 'scan_offline':'key_offline_scan_show_tips',
 'retransmit_result':'sendResult', 'retransmit_users':'SendMsgUsernames',
 'menu_tag':'MicroMsg.ChattingItem', 'menu_null':'msg is null!',
 'menu_click':'context item select failed, null dataTag',
}
FOOTER='Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;'
AD='Lcom/tencent/mm/plugin/sns/storage/ADInfo;'
ADCTOR=AD+'-><init>(Ljava/lang/String;)V'
KNOWN={FOOTER,AD,'Landroidx/recyclerview/widget/RecyclerView;',
 'Landroid/support/v7/widget/RecyclerView;','Lrb4/i1;',
 'Lcom/tencent/mm/ui/transmit/MsgRetransmitUI;'}
FOOTER_METHODS={'onAttachedToWindow','onDetachedFromWindow','getChattingContext',
 'setLastQuoteMsgInfo','setLastQuoteMsgId','setMsgQuoteRlVisibility','getLastText',
 'getLastQuoteMsgInfo','getLastQuoteMsgId','setMode','U0'}
TOUCH={'onInterceptTouchEvent','onTouchEvent','dispatchTouchEvent'}
N={0:'nop',1:'move',2:'move/from16',3:'move/16',4:'move-wide',5:'move-wide/from16',6:'move-wide/16',7:'move-object',8:'move-object/from16',9:'move-object/16',10:'move-result',11:'move-result-wide',12:'move-result-object',14:'return-void',15:'return',16:'return-wide',17:'return-object',18:'const/4',19:'const/16',20:'const',21:'const/high16',22:'const-wide/16',23:'const-wide/32',24:'const-wide',25:'const-wide/high16',26:'const-string',27:'const-string/jumbo',28:'const-class',31:'check-cast',32:'instance-of',34:'new-instance',40:'goto',41:'goto/16',42:'goto/32',110:'invoke-virtual',111:'invoke-super',112:'invoke-direct',113:'invoke-static',114:'invoke-interface',116:'invoke-virtual/range',117:'invoke-super/range',118:'invoke-direct/range',119:'invoke-static/range',120:'invoke-interface/range'}
for i,n in enumerate(('if-eq','if-ne','if-lt','if-ge','if-gt','if-le','if-eqz','if-nez','if-ltz','if-gez','if-gtz','if-lez'),0x32):N[i]=n

def params(signature):
 return re.findall(r'\[*(?:L[^;]+;|[ZBSCIJFD])',signature.split('(',1)[1].split(')',1)[0])

def fmt(d,it):
 pc,op,v,off,w=it;hi=v>>8;s='';raw=d.b[off:off+2*w].hex(' ')
 if op in (1,4,7):s=f'v{hi&15},v{hi>>4}'
 elif op in (2,5,8):s=f'v{hi},v{d.u16(off+2)}'
 elif op in (3,6,9):s=f'v{d.u16(off+2)},v{d.u16(off+4)}'
 elif op in (10,11,12,15,16,17):s=f'v{hi}'
 elif op==18:
  n=hi>>4;s=f'v{hi&15},{n if n<8 else n-16}'
 elif op in (19,20,22,23,24):s=f'v{hi},'+str(struct.unpack_from({19:'<h',20:'<i',22:'<h',23:'<i',24:'<q'}[op],d.b,off+2)[0])
 elif op in (26,27):s=f'v{hi},'+repr(d.strings[d.u16(off+2) if op==26 else d.u32(off+2)])
 elif op in (28,31,34):s=f'v{hi},'+d.types[d.u16(off+2)]
 elif op==32:s=f'v{hi&15},v{hi>>4},'+d.types[d.u16(off+2)]
 elif 0x52<=op<=0x6d:s=(f'v{hi&15},v{hi>>4},' if op<=0x5f else f'v{hi},')+d.field(d.u16(off+2))
 elif 0x6e<=op<=0x72:
  rr=d.u16(off+4);regs=[rr&15,(rr>>4)&15,(rr>>8)&15,(rr>>12)&15,hi&15][:hi>>4]
  s='{'+','.join('v'+str(x) for x in regs)+'},'+d.method(d.u16(off+2))
 elif 0x74<=op<=0x78:
  start=d.u16(off+4);s='{'+','.join('v'+str(x) for x in range(start,start+hi))+'},'+d.method(d.u16(off+2))
 elif 0x32<=op<=0x3d:
  branch=struct.unpack_from('<h',d.b,off+2)[0];s=(f'v{hi&15},v{hi>>4},' if op<0x38 else f'v{hi},')+f'pc{pc+branch}'
 elif op==0xd8 or op==0xde:
  x=d.u16(off+2);lit=x>>8;lit=lit-256 if lit>=128 else lit;s=f'v{hi},v{x&255},{lit}'
 return f'{off:#010x} pc={pc:5} {raw:30} {N.get(op,hex(op)):24} {s}'

def record(d,idx,access,co):
 r=d.summary(idx,access,co);r['dex']=d.name;r['params']=params(r['signature'])
 if co:
  start=d.u16(co)-d.u16(co+2);register=start+(0 if access&8 else 1)
  r['argument_registers']=[]
  for index,typ in enumerate(r['params']):
   r['argument_registers'].append({'index':index,'type':typ,'register':register})
   register+=2 if typ in ('J','D') else 1
 return r

def chosen(keys,owner):
 k=set(keys)
 return ('adapter_tag' in k or 'quote_invalid' in k or
         {'scan_tag','scan_offline'}<=k or
         owner=='Lcom/tencent/mm/ui/transmit/MsgRetransmitUI;' and {'retransmit_result','retransmit_users'}<=k or
         {'menu_tag','menu_null'}<=k or {'menu_tag','menu_click'}<=k)

def main():
 selected=set(KNOWN);matches=[];classes=[];details=[];callers=[];errors=[];inventory=[];known={}
 adapters=set();scan_sigs=set();quote_sigs=set();first_details={}
 with zipfile.ZipFile(BASE['apk']) as z:
  for inv in BASE['dex_inventory']:
   name=inv['name'];print('SCAN',name,flush=True);raw=z.read(name)
   sha=hashlib.sha256(raw).hexdigest()
   if sha!=inv['sha256']:raise ValueError('DEX hash changed: '+name)
   inventory.append({'dex':name,'sha256':sha,'matches_baseline':True});d=Dex(raw,name)
   pool={i:[k for k,a in ANCHORS.items() if a in s] for i,s in enumerate(d.strings) if any(a in s for a in ANCHORS.values())}
   adids={i for i in range(d.method_count) if d.method(i)==ADCTOR}
   for cm,cd in d.classes():
    owner=cm['descriptor'];fs,ms=d.members(cd)
    if owner in KNOWN:known[owner]=dict(cm,dex=name)
    if 'Lrb4/i1;' in cm['interfaces']:selected.add(owner)
    if owner==FOOTER:
     selected.update(f['signature'].split(':',1)[1] for f in fs if f['signature'].split(':',1)[1].startswith('Lcom/tencent/mm/'))
    for idx,access,co in ms:
     if not co:continue
     sig=d.method(idx);hits=set();ad_edges=[]
     try:
      for pc,op,v,off,w in d.instructions(co):
       if op in (26,27):
        si=d.u16(off+2) if op==26 else d.u32(off+2);hits.update(pool.get(si,[]))
       elif (0x6e<=op<=0x72 or 0x74<=op<=0x78) and d.u16(off+2) in adids:
        ad_edges.append({'pc_units':pc,'dex_off':hex(off),'target':ADCTOR})
      if chosen(hits,owner):
       r=record(d,idx,access,co);r['anchors']=sorted(hits);matches.append(r);selected.add(owner)
       if 'adapter_tag' in hits:adapters.add(owner)
       if {'scan_tag','scan_offline'}<=hits:
        scan_sigs.add(sig);r['disassembly']=[fmt(d,x) for x in d.instructions(co)]
       if 'quote_invalid' in hits:quote_sigs.add(sig);r['disassembly']=[fmt(d,x) for x in d.instructions(co)]
      if ad_edges:
       r=record(d,idx,access,co);r['edges']=ad_edges;r['kind']='ADInfo_constructor';callers.append(r)
     except Exception as error:errors.append({'dex':name,'signature':sig,'error':str(error)})
   del d,raw;gc.collect()
  targets=scan_sigs|quote_sigs
  for inv in BASE['dex_inventory']:
   name=inv['name'];print('DETAIL',name,flush=True);d=Dex(z.read(name),name)
   target_ids={i for i in range(d.method_count) if d.method(i) in targets}
   for cm,cd in d.classes():
    owner=cm['descriptor'];fs,ms=d.members(cd)
    if owner in selected:
     classes.append(dict(cm,dex=name,fields=fs,methods=[d.summary(i,a,c,False) for i,a,c in ms]))
    for idx,access,co in ms:
     if not co:continue
     sig=d.method(idx);mn=d.strings[d.methods[idx][2]]
     full=(owner in adapters and (mn in ('J0','K0','getItem','get') or params(sig)==['I']) or
           owner==AD and mn=='<init>' or owner==FOOTER and mn in FOOTER_METHODS or
           owner in KNOWN and mn in TOUCH or
           'Lrb4/i1;' in cm['interfaces'] and mn=='M0')
     if full:
      r=record(d,idx,access,co);r['disassembly']=[fmt(d,x) for x in d.instructions(co)];details.append(r)
     if target_ids:
      instructions=list(d.instructions(co));positions=[j for j,x in enumerate(instructions) if (0x6e<=x[1]<=0x72 or 0x74<=x[1]<=0x78) and d.u16(x[3]+2) in target_ids]
      if positions:
       r=record(d,idx,access,co);r['kind']='scan_or_quote_direct';r['call_windows']=[]
       for j in positions:
        r['call_windows'].append({'target':d.method(d.u16(instructions[j][3]+2)),'call_off':hex(instructions[j][3]),'disassembly':[fmt(d,x) for x in instructions[max(0,j-64):j+5]]})
       callers.append(r)
   del d;gc.collect()
 report={'apk':BASE['apk'],'apk_sha256':BASE['apk_sha256'],'created':time.strftime('%Y-%m-%dT%H:%M:%S%z'),
  'method':'one raw DEX resident; verified prior DEX hashes; instruction-boundary string/invoke/field records',
  'dex_inventory':inventory,'matches':matches,'classes':classes,'details':details,'callers':callers,
  'requested_classes':[{'descriptor':c,'definition':known.get(c)} for c in sorted(KNOWN)],'errors':errors}
 (B/'wxenh120_features.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
 lines=['APK SHA256 '+BASE['apk_sha256'],'ERRORS '+str(len(errors))]
 for r in matches:
  lines.append('\nMATCH '+r['dex']+' '+r['signature']+' access='+r['access']+' code='+r['code_off']+' anchors='+','.join(r['anchors']))
  lines.append(' PARAMS '+json.dumps(r.get('argument_registers',[])))
  for s in r.get('strings',[]):
   if any(a in s['value'] for a in ANCHORS.values()):lines.append(' STRING '+s['dex_off']+' '+repr(s['value']))
  for x in r.get('invokes',[]):lines.append(' CALL '+x['dex_off']+' '+x['target'])
  lines.extend(r.get('disassembly',[]))
 for c in classes:
  lines.append('\nCLASS '+c['dex']+' '+c['descriptor']+' super='+str(c['super'])+' interfaces='+','.join(c['interfaces']))
  lines.extend(' FIELD '+f['access']+' '+f['signature'] for f in c['fields'])
  lines.extend(' METHOD '+m['access']+' '+m['signature']+' code='+m['code_off'] for m in c['methods'])
 for r in details:
  lines.append('\nDETAIL '+r['dex']+' '+r['signature']+' access='+r['access']+' code='+r['code_off']);lines.extend(r['disassembly'])
 for r in callers:
  lines.append('\nCALLER '+r['kind']+' '+r['dex']+' '+r['signature']+' code='+r['code_off'])
  if r['kind']=='ADInfo_constructor':
   lines.extend(' EDGE '+json.dumps(x) for x in r['edges'])
   lines.extend(' FIELD '+x['dex_off']+' '+x['target'] for x in r['fields'])
   lines.extend(' CALL '+x['dex_off']+' '+x['target'] for x in r['invokes'])
  else:
   for w in r['call_windows']:
    lines.append(' TARGET '+w['target']+' @'+w['call_off']);lines.extend(w['disassembly'])
 for c in report['requested_classes']:lines.append('REQUESTED '+json.dumps(c))
 for e in errors:lines.append('ERROR '+json.dumps(e))
 (B/'wxenh120_features.txt').write_text('\n'.join(lines)+'\n',encoding='utf-8')
 print('DONE matches',len(matches),'classes',len(classes),'details',len(details),'callers',len(callers),'errors',len(errors),flush=True)
 if errors:raise SystemExit(1)
if __name__=='__main__':main()
