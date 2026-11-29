#!/usr/bin/env python3
"""Compare retained script-facing DEX ABI and required JNI payloads against a signed baseline."""
import argparse,hashlib,json,re,struct,zipfile
from pathlib import Path

PREFIXES=('Lh/Hchat/hooks/api/model/','Lme/yun/bsh/rust/','Lbshrs/',
          'Lme/hd/wauxv/plugin/api/callback/','Lme/hd/wauxv/data/bean/','Lme/yun/silk/')
NAMES={ 'Lh/Hchat/hooks/items/script/'+n+';' for n in (
    'ScriptPluginRuntime','ScriptPluginBridge','ScriptFloatingGlassBarHandle',
    'ScriptDexKitBridge','ScriptWaBridge','ScriptAudioBridge','ScriptMessageBean','ScriptQuoteMsgBean')}
NAMES.update(('Lh/Hchat/hooks/api/core/WeChatApis;','Lh/Hchat/hooks/api/runtime/WeChatDatabaseApi;',
              'Lh/Hchat/utils/KavaReflector;','Lh/Hchat/loader/utils/NativeLibraryLoader;'))
CORE_LIBS=('libbsh_rs.so','libdexkit.so','libsilk_codec.so','libhchat_crash.so')
# Exactly three optimizer-injected methods in the signed 1.1.0 baseline; each is
# synthetic/non-bridge and absent from source. All other public members stay checked.
R8_BASELINE_HELPERS={
 ('Lh/Hchat/hooks/items/script/ScriptPluginBridge;', 'n(Lf0;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/Set;'),
 ('Lh/Hchat/hooks/items/script/ScriptPluginRuntime;', 'A(Ls73;Landroid/content/Context;)V'),
 ('Lh/Hchat/hooks/items/script/ScriptPluginRuntime;', 'b(Lg5;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Long;'),
}

def public_contracts(data):
    u32=lambda o:struct.unpack_from('<I',data,o)[0]
    u16=lambda o:struct.unpack_from('<H',data,o)[0]
    def leb(p):
        value=shift=0
        while True:
            b=data[p];p+=1;value|=(b&127)<<shift
            if b<128:return value,p
            shift+=7
    strings=[]
    for i in range(u32(56)):
        _,p=leb(u32(u32(60)+4*i));end=data.index(b'\0',p)
        strings.append(data[p:end].decode('utf-8','replace'))
    types=[strings[u32(u32(68)+4*i)] for i in range(u32(64))]
    protos=[]
    for i in range(u32(72)):
        _,ret,args=struct.unpack_from('<III',data,u32(76)+12*i)
        values=[] if not args else [types[u16(args+4+2*j)] for j in range(u32(args))]
        protos.append('('+''.join(values)+')'+types[ret])
    def method(i):
        owner,proto,name=struct.unpack_from('<HHI',data,u32(92)+8*i)
        return strings[name]+protos[proto]
    def field(i):
        owner,typ,name=struct.unpack_from('<HHI',data,u32(84)+8*i)
        return strings[name]+':'+types[typ]
    result={}
    for i in range(u32(96)):
        p=u32(100)+32*i;owner=types[u32(p)];cd=u32(p+24)
        if not cd or not (owner in NAMES or owner.startswith(PREFIXES)):continue
        if not u32(p+4)&1:continue
        p=cd;counts=[];members=set()
        for _ in range(4):c,p=leb(p);counts.append(c)
        for group,count in enumerate(counts):
            index=0
            for _ in range(count):
                delta,p=leb(p);index+=delta;access,p=leb(p)
                if group>=2:_,p=leb(p)
                if access&5:
                    signature = field(index) if group<2 else method(index)
                    # R8 may inject public synthetic outline/lambda helpers named a/b/A/etc.
                    # They are optimizer artifacts, not declared script API. Keep genuine bridge
                    # methods and Kotlin $default/access$ ABI methods in the comparison.
                    optimizer_helper = (group >= 2 and access&0x1000 and not access&0x40
                                        and (owner, signature) in R8_BASELINE_HELPERS)
                    if optimizer_helper:
                        continue
                    # Static/instance is part of the invocation ABI.
                    members.add(('static ' if access&8 else 'instance ')+signature)
        result[owner]=members
    return result

def inventory(path):
    result={}
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            if re.fullmatch(r'classes\d*\.dex',name):result.update(public_contracts(z.read(name)))
        native={name:hashlib.sha256(z.read('lib/arm64-v8a/'+name)).hexdigest() for name in CORE_LIBS}
    return result,native

def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('baseline',type=Path);ap.add_argument('apk',type=Path);ap.add_argument('--out',type=Path)
    args=ap.parse_args();old,oldnative=inventory(args.baseline);new,newnative=inventory(args.apk)
    missing={name:sorted(values-new.get(name,set())) for name,values in old.items() if values-new.get(name,set())}
    absent=sorted(set(old)-set(new))
    report={'baseline':str(args.baseline),'apk':str(args.apk),'classes_checked':len(old),
            'public_members_checked':sum(map(len,old.values())),'missing_classes':absent,
            'missing_members':missing,'core_jni_unchanged':oldnative==newnative,'core_jni':newnative}
    if args.out:args.out.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
    assert not absent and not missing,json.dumps(report,ensure_ascii=False)
    assert oldnative==newnative,'Required JNI payload changed'
    print('Public compatibility PASS:',len(old),'classes,',sum(map(len,old.values())),'members; required Rust/DexKit/Silk/crash JNI unchanged')

if __name__=='__main__':main()
