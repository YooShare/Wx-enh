#!/usr/bin/env python3
"""Read-only bounded APK DEX evidence scanner; Python stdlib only.
Usage: python3 /root/workspace/reverse8078/analyze.py
Only writes JSON under reverse8078; reads ZIP/DEX, never databases/app source.
"""
import argparse, gc, hashlib, json, os, re, struct, time, zipfile, zlib
from pathlib import Path

ANCHORS = {
 'recall_a1':'doRevokeMsg xmlSrvMsgId', 'recall_a2':'summerbadcr get a revoke',
 'recall_b1':'MM_DATA_SYSCMD_NEWXML_SUBTYPE_REVOKE', 'recall_b2':'.sysmsg.revokemsg.newmsgid',
 'recall_c1':'ashutest::[oneliang][xml parse]', 'recall_c2':'.sysmsg.revokemsg.replacemsg',
 'processing_tag':'MicroMsg.MsgProcessingManager', 'processing_parse':'chris: can not parse from mmkv data!',
 'revoke_tag':'MicroMsg.NetSceneRevokeMsg', 'revoke_end':'[oneliang][doSceneEnd.revokeMsg]',
 'revoke_missing':'cannot find the msg:%d after revoke.',
 'sns_flutter':'enableFlutterSNSPage', 'sns_router':'com.tencent.mm.plugin.sns.router.SnsRouter',
 'sns_storage_tag':'MicroMsg.SnsInfoStorage', 'sns_table':'CREATE TABLE SnsInfo',
 'sns_select':'select * from SnsInfo', 'sns_source':'sourceType',
 'settings_provider':'Repairer_Setting', 'settings_location':'SettingLocation(parentGroup=',
 'settings_front':', frontItem=', 'settings_account_key':'SettingGroup_Main_AccountInfo',
 'plus_tag':'MicroMsg.PlusSubMenuHelper',
 'addmsg_dk':'dkAddMsg', 'addmsg_process':'processAddMsg',
 'appmsg_content':'summerbig content url:', 'appmsg_tag':'MicroMsg.AppMsgLogic',
 'appmsg_raw':'summerbig sendAppMsg attachFilePath',
 'voice_start':'startRecord insert voicestg success', 'voice_path':'getAmrFullPath cost:',
 'voice_message_path':'[f11]getVoiceFullPath, businessType: ',
 'voice_info':'voiceinfo WHERE FileName= ?', 'voice_upload':'/cgi-bin/micromsg-bin/uploadvoice',
 'sqlite_tag':'MicroMsg.SqliteDB', 'sqlite_null':'sql is null ',
}
# sourceType is deliberately a pool prefilter only: record it only in Sns-related owners.
KNOWN = [
 'com.tencent.mm.plugin.setting.ui.setting.SettingsUI',
 'com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI',
 'com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingGroupMain',
 'com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingGroupAccountInfo',
 'com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingGroupPersonalInfo',
 'com.tencent.mm.plugin.setting.ui.setting_new.settings.SettingAdditionHeaderSearch',
 'com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingPrefUI',
 'com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingUI',
 'com.tencent.mm.ui.base.preference.Preference', 'com.tencent.mm.ui.base.preference.IconPreference',
 'com.tencent.mm.opensdk.modelmsg.WXMediaMessage', 'com.tencent.mm.opensdk.modelmsg.WXMusicObject',
 'com.tencent.mm.opensdk.modelmsg.WXMusicVideoObject',
 'com.tencent.wcdb.database.SQLiteDatabase', 'com.tencent.wcdb.compat.SQLiteDatabase',
 'com.tencent.mm.plugin.sns.storage.SnsInfo',
]
KNOWN = {'L'+x.replace('.','/')+';' for x in KNOWN}
W=[1]*256
for ops,w in [([2,5,8,0x13,0x15,0x16,0x19,0x1a,0x1c,0x1f,0x20,0x22,0x23,0x29],2),
 ([3,6,9,0x14,0x17,0x1b,0x24,0x25,0x26,0x2a,0x2b,0x2c],3),([0x18],5)]:
 for op in ops: W[op]=w
for a,b,w in [(0x2d,0x3d,2),(0x44,0x6d,2),(0x6e,0x72,3),(0x74,0x78,3),(0x90,0xaf,2),(0xd0,0xe2,2),(0xfa,0xfb,4),(0xfc,0xfd,3),(0xfe,0xff,2)]:
 for op in range(a,b+1): W[op]=w

class Dex:
 def __init__(self,data,name):
  self.b=data;self.name=name
  if data[:4]!=b'dex\n': raise ValueError('Unsupported DEX magic '+repr(data[:8]))
  self.u32=lambda p: struct.unpack_from('<I',self.b,p)[0]
  self.u16=lambda p: struct.unpack_from('<H',self.b,p)[0]
  h=struct.unpack_from('<20I',data,32)
  self.file_size=h[0]; self.string_count=h[6]; self.string_off=h[7]
  self.type_count=h[8];self.type_off=h[9];self.proto_count=h[10];self.proto_off=h[11]
  self.field_count=h[12];self.field_off=h[13];self.method_count=h[14];self.method_off=h[15]
  self.class_count=h[16];self.class_off=h[17]
  self.strings=[]
  for i in range(self.string_count):
   p=self.u32(self.string_off+4*i);_,p=self.uleb(p);e=data.index(b'\0',p)
   self.strings.append(data[p:e].decode('utf8','replace'))
  self.types=[self.strings[self.u32(self.type_off+i*4)] for i in range(self.type_count)]
  self.protos=[]
  for i in range(self.proto_count):
   _,ret,off=struct.unpack_from('<III',data,self.proto_off+12*i)
   args=[] if off==0 else [self.types[self.u16(off+4+j*2)] for j in range(self.u32(off))]
   self.protos.append('('+''.join(args)+')'+self.types[ret])
  self.methods=[struct.unpack_from('<HHI',data,self.method_off+8*i) for i in range(self.method_count)]
  self.fields=[struct.unpack_from('<HHI',data,self.field_off+8*i) for i in range(self.field_count)]
 def uleb(self,p):
  v=s=0
  while True:
   n=self.b[p];p+=1;v|=(n&127)<<s
   if n<128:return v,p
   s+=7
   if s>35:raise ValueError('bad uleb')
 def method(self,i):
  c,p,n=self.methods[i];return self.types[c]+'->'+self.strings[n]+self.protos[p]
 def field(self,i):
  c,t,n=self.fields[i];return self.types[c]+'->'+self.strings[n]+':'+self.types[t]
 def classes(self):
  for i in range(self.class_count):
   vals=struct.unpack_from('<8I',self.b,self.class_off+32*i)
   c,flags,sup,ints,src,ann,cd,sv=vals
   yield {'descriptor':self.types[c], 'access':hex(flags),'super':None if sup==0xffffffff else self.types[sup],
    'interfaces':[] if not ints else [self.types[self.u16(ints+4+j*2)] for j in range(self.u32(ints))],
    'class_def_off':hex(self.class_off+32*i),'class_data_off':hex(cd)},cd
 def members(self,cd):
  if not cd:return [],[]
  p=cd;counts=[]
  for _ in range(4):v,p=self.uleb(p);counts.append(v)
  fields=[];methods=[]
  for count in counts[:2]:
   idx=0
   for _ in range(count):
    d,p=self.uleb(p);idx+=d;acc,p=self.uleb(p)
    fields.append({'signature':self.field(idx),'access':hex(acc)})
  for count in counts[2:]:
   idx=0
   for _ in range(count):
    d,p=self.uleb(p);idx+=d;acc,p=self.uleb(p);co,p=self.uleb(p)
    methods.append((idx,acc,co))
  return fields,methods
 def instructions(self,co):
  if not co:return
  n=self.u32(co+12);base=co+16;p=0
  while p<n:
   v=self.u16(base+p*2);op=v&255;w=W[op]
   if op==0 and v>>8:
    ident=v>>8
    if ident==1:w=4+self.u16(base+(p+1)*2)*2
    elif ident==2:w=2+self.u16(base+(p+1)*2)*4
    elif ident==3:w=4+(self.u16(base+(p+1)*2)*self.u32(base+(p+2)*2)+1)//2
    else:raise ValueError('Unknown payload')
   if p+w>n:raise ValueError('Instruction exceeds code_item '+hex(co))
   yield p,op,v,base+p*2,w
   p+=w
 def summary(self,idx,acc,co,verbose=True):
  r={'signature':self.method(idx),'method_idx':idx,'access':hex(acc),'code_off':hex(co)}
  if not co:return r
  r['registers']=self.u16(co);r['ins']=self.u16(co+2);r['insns_size']=self.u32(co+12)
  r['code_sha256']=hashlib.sha256(self.b[co+16:co+16+2*r['insns_size']]).hexdigest()
  if verbose:
   strings=[];invokes=[];fields=[];numbers=[]
   for pc,op,v,off,w in self.instructions(co):
    loc={'pc_units':pc,'dex_off':hex(off)}
    if op in (0x1a,0x1b):
     si=self.u16(off+2) if op==0x1a else self.u32(off+2)
     strings.append(dict(loc,op='const-string' if op==0x1a else 'const-string/jumbo',index=si,value=self.strings[si]))
    elif 0x6e<=op<=0x72 or 0x74<=op<=0x78:
     mi=self.u16(off+2);invokes.append(dict(loc,op=hex(op),target=self.method(mi)))
    elif 0x52<=op<=0x6d:
     fi=self.u16(off+2);fields.append(dict(loc,op=hex(op),target=self.field(fi)))
    elif op==0x12:
     x=v>>12;x=x-16 if x>=8 else x;numbers.append(dict(loc,op='const/4',value=x))
    elif op in (0x13,0x14,0x16,0x17):
     x=struct.unpack_from('<h' if op in (0x13,0x16) else '<i',self.b,off+2)[0]
     numbers.append(dict(loc,op=hex(op),value=x))
   r.update(strings=strings,invokes=invokes,fields=fields,numbers=numbers)
  return r

def main():
 ap=argparse.ArgumentParser();ap.add_argument('--apk',default='/sdcard/Download/wx8.0.78/微信_8.0.78.apk');ap.add_argument('--out',default='/root/workspace/reverse8078/evidence.json');args=ap.parse_args()
 out=Path(args.out);out.parent.mkdir(parents=True,exist_ok=True)
 h=hashlib.sha256()
 with open(args.apk,'rb') as f:
  for b in iter(lambda:f.read(1024*1024),b''):h.update(b)
 result={'apk':args.apk,'apk_size':os.path.getsize(args.apk),'apk_sha256':h.hexdigest(),
  'analysis_time':time.strftime('%Y-%m-%dT%H:%M:%S%z'),'method':'stdlib DEX parser; instruction-boundary const-string/invoke/field evidence; one DEX resident',
  'dex_inventory':[],'matches':[],'classes':[],'xref_callers':[],'errors':[]}
 selected=set(KNOWN); method_targets=set();all_class_meta={}
 with zipfile.ZipFile(args.apk) as z:
  names=sorted([n for n in z.namelist() if re.fullmatch(r'classes\d*\.dex',n)],key=lambda n:int(re.search(r'\d+',n).group()) if re.search(r'\d+',n) else 1)
  for name in names:
   print('SCAN',name,flush=True)
   data=z.read(name);d=Dex(data,name)
   hitstrings={i:[k for k,a in ANCHORS.items() if a in s] for i,s in enumerate(d.strings) if any(a in s for a in ANCHORS.values())}
   result['dex_inventory'].append({'name':name,'size':len(data),'sha256':hashlib.sha256(data).hexdigest(),'dex_signature_sha1':data[12:32].hex(),
    'sha1_valid':hashlib.sha1(data[32:]).digest()==data[12:32], 'adler32_valid':zlib.adler32(data[12:])&0xffffffff==d.u32(8),
    'strings':d.string_count,'methods':d.method_count,'classes':d.class_count,
    'anchor_pool_hits':[{'index':i,'anchors':ks,'value':d.strings[i]} for i,ks in hitstrings.items()]})
   for meta,cd in d.classes():
    owner=meta['descriptor'];all_class_meta[owner]=dict(meta,dex=name)
    fs,ms=d.members(cd)
    if owner in KNOWN:selected.add(owner)
    if not hitstrings:continue
    for idx,acc,co in ms:
     if not co:continue
     hits=set()
     try:
      for pc,op,v,off,w in d.instructions(co):
       if op in (0x1a,0x1b):
        si=d.u16(off+2) if op==0x1a else d.u32(off+2)
        ks=hitstrings.get(si,[])
        hits.update(k for k in ks if k!='sns_source' or ('/sns/' in owner.lower() or 'Sns' in owner))
      if hits:
       r=d.summary(idx,acc,co);r.update(dex=name,anchors=sorted(hits));result['matches'].append(r)
       selected.add(owner)
       if 'voice_info' in hits:method_targets.add(r['signature'])
       if any(k.startswith('recall_') for k in hits):
        selected.update(x['target'].split('->')[0] for x in r['invokes'] if x['target'].startswith('Lcom/tencent/mm/storage/'))
     except Exception as e:result['errors'].append({'dex':name,'signature':d.method(idx),'error':str(e)})
   del data,d;gc.collect()
  # Include superclasses and useful inferred AddMsg/voice-info types, then read member definitions.
  for r in result['matches']:
   if any(k.startswith('addmsg_') or k=='voice_info' for k in r['anchors']):
    for typ in re.findall(r'L[^;]+;',r['signature'].split('->')[1]):
     if not typ.startswith(('Ljava/','Landroid/','Landroidx/','Lkotlin/')): selected.add(typ)
  for _ in range(5):
   for owner in list(selected):
    sup=all_class_meta.get(owner,{}).get('super')
    if sup and not sup.startswith(('Ljava/','Landroid/','Landroidx/','Lkotlin/')):selected.add(sup)
  for name in names:
   print('DETAIL',name,flush=True);data=z.read(name);d=Dex(data,name)
   target_ids={i for i in range(d.method_count) if d.method(i) in method_targets}
   for meta,cd in d.classes():
    fs,ms=d.members(cd);owner=meta['descriptor']
    if owner in selected:
     result['classes'].append(dict(meta,dex=name,fields=fs,methods=[d.summary(i,a,c,False) for i,a,c in ms]))
    if target_ids:
     for idx,acc,co in ms:
      if not co:continue
      for pc,op,v,off,w in d.instructions(co):
       if (0x6e<=op<=0x72 or 0x74<=op<=0x78) and d.u16(off+2) in target_ids:
        r=d.summary(idx,acc,co);r.update(dex=name);result['xref_callers'].append(r);break
   del d,data;gc.collect()
 result['requested_classes']=[{'descriptor':x,'definition':all_class_meta.get(x)} for x in sorted(KNOWN)]
 out.write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf8')
 # Compact navigable text output for line-numbered reads.
 lines=['APK '+result['apk_sha256']+' size='+str(result['apk_size'])]
 for r in result['dex_inventory']:lines.append('DEX '+r['name']+' sha256='+r['sha256']+' classes='+str(r['classes']))
 for r in result['matches']:
  lines.append('\nMATCH '+','.join(r['anchors'])+' '+r['dex']+' '+r['signature']+' code='+r['code_off'])
  for s in r['strings']:
   ks=[k for k,v in ANCHORS.items() if v in s['value']]
   if ks:lines.append(' STRING '+s['dex_off']+' pc='+str(s['pc_units'])+' '+repr(s['value']))
  if any(k.startswith('recall_') or k.startswith('revoke_') or k.startswith('voice_') or k in ('sns_flutter','settings_account_key','settings_location','appmsg_raw') for k in r['anchors']):
   for x in r['invokes']:lines.append(' CALL '+x['dex_off']+' '+x['target'])
 for r in result['classes']:
  lines.append('\nCLASS '+r['dex']+' '+r['descriptor']+' super='+str(r['super'])+' interfaces='+','.join(r['interfaces']))
  for f in r['fields']:lines.append(' FIELD '+f['access']+' '+f['signature'])
  for m in r['methods']:lines.append(' METHOD '+m['access']+' '+m['signature']+' code='+m['code_off'])
 for r in result['xref_callers']:
  lines.append('\nXREF '+r['dex']+' '+r['signature'])
  for x in r['invokes']:
   if x['target'] in method_targets:lines.append(' CALL '+x['dex_off']+' '+x['target'])
 for e in result['errors']:lines.append('ERROR '+json.dumps(e))
 out.with_suffix('.txt').write_text('\n'.join(lines)+'\n',encoding='utf8')
 print(json.dumps({'output':str(out),'text':str(out.with_suffix('.txt')),'dex_count':len(names),'matches':len(result['matches']),'classes':len(result['classes']),'errors':len(result['errors'])}),flush=True)
if __name__=='__main__':main()
