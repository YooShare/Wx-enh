#!/usr/bin/env python3
"""Compile complete production Finder v2 sources; test inert DEX, synthetic host metadata and full resolver.

No Gradle/download/signing/WeChat execution. Optional --verify-apks parses only the two supplied
APK containers using the production certificate. Generated files stay in finder-tests research.
Existing shared tests are imported read-only for Android/hook boundaries, never edited.
"""
from pathlib import Path
import argparse
import importlib.util
import os
import subprocess
import sys
import uuid
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/finder_dynamic_v2'
PROD = ROOT / 'app/src/main/java/dev/yoo'
TOOLS = ROOT.parent / '.dev-tools'


def load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def put(root, name, text):
    path = root / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf-8', newline='\n')
    return path


SUPPORT = {
'dev/yoo/dexkit/DexFinder.java': '''package dev.yoo.dexkit;
public class DexFinder {public dev.yoo.compat.WeChatHostProfile hostProfile;public Class<?> protobufNetSceneBaseClass;}
''',
'dev/yoo/hooks/core/FeatureContext.java': '''package dev.yoo.hooks.core;
public class FeatureContext {
 private final dev.yoo.dexkit.DexFinder finder=new dev.yoo.dexkit.DexFinder();
 private final org.luckypray.dexkit.DexKitBridge bridge; private final ClassLoader loader;
 public FeatureContext(org.luckypray.dexkit.DexKitBridge b,ClassLoader l)throws Exception{bridge=b;loader=l;finder.protobufNetSceneBaseClass=l.loadClass("fixture.SceneBase");}
 public dev.yoo.dexkit.DexFinder dexFinder(){return finder;}public ClassLoader hostClassLoader(){return loader;}
 public Object hostContext(){return this;}public org.luckypray.dexkit.DexKitBridge dexKitBridge(){return bridge;}
}''',
'dev/yoo/hooks/core/DexInstallScheduler.java': '''package dev.yoo.hooks.core;
public final class DexInstallScheduler {public static int depth,calls;public static void runDexKitTask(Runnable r){synchronized(DexInstallScheduler.class){calls++;depth++;try{r.run();}finally{depth--;}}}}''',
'dev/yoo/dexkit/DexMethodCache.java': '''package dev.yoo.dexkit;
import java.lang.reflect.*;import java.util.*;
public final class DexMethodCache {
 public static final Map<String,Object> values=new HashMap<>();public static String runtime="v1";public static int saves,reads;
 public static Object prefs(Object c,String n){return n;}public static String runtimeKey(Object c,ClassLoader l){return runtime+"|loader="+System.identityHashCode(l);}
 private static String key(Object p,String k,String n){return p+"|"+k+"|"+n;}
 public static Method load(Object p,String k,ClassLoader l,String n){reads++;Object v=values.get(key(p,k,n));return v instanceof Method?(Method)v:null;}
 public static Constructor<?> loadConstructor(Object p,String k,ClassLoader l,String n){reads++;Object v=values.get(key(p,k,n));return v instanceof Constructor?(Constructor<?>)v:null;}
 public static void save(Object p,String k,String n,Method v){saves++;values.put(key(p,k,n),v);}
 public static void saveConstructor(Object p,String k,String n,Constructor<?> v){saves++;values.put(key(p,k,n),v);}
 public static void clear(Object p,String k,String n){values.remove(key(p,k,n));}
 public static void reset(){values.clear();runtime="v1";reads=saves=0;}
 public static void corrupt(String slot,Object value){values.replaceAll((k,v)->k.endsWith("|"+slot)?value:v);}
}''',
'org/luckypray/dexkit/query/matchers/MethodMatcher.java': '''package org.luckypray.dexkit.query.matchers;
import java.util.*;public class MethodMatcher {public List<String> strings=new ArrayList<>();public MethodMatcher usingEqStrings(String... s){strings=Arrays.asList(s);return this;}}
''',
'org/luckypray/dexkit/query/FindMethod.java': '''package org.luckypray.dexkit.query;
public class FindMethod {public org.luckypray.dexkit.query.matchers.MethodMatcher matcher;public FindMethod matcher(org.luckypray.dexkit.query.matchers.MethodMatcher m){matcher=m;return this;}}''',
'org/luckypray/dexkit/result/MethodData.java': '''package org.luckypray.dexkit.result;
import java.lang.reflect.*;import java.util.*;
public class MethodData {
 public final Executable member;public final List<String> strings;public final List<MethodData> invokes=new ArrayList<>(),callers=new ArrayList<>();
 public MethodData(Executable m,String... s){member=m;strings=Arrays.asList(s);}public boolean isConstructor(){return member instanceof Constructor;}
 public Method getMethodInstance(ClassLoader l){return (Method)member;}public Constructor<?> getConstructorInstance(ClassLoader l){return (Constructor<?>)member;}
 public List<MethodData> getInvokes(){return invokes;}public List<MethodData> getCallers(){return callers;}public List<String> getUsingStrings(){return strings;}
}''',
'org/luckypray/dexkit/DexKitBridge.java': '''package org.luckypray.dexkit;
import java.util.*;import java.lang.reflect.*;import org.luckypray.dexkit.result.MethodData;import org.luckypray.dexkit.query.FindMethod;
public class DexKitBridge {
 public final List<MethodData> entries=new ArrayList<>();public int queries;public RuntimeException failure;
 public List<MethodData> findMethod(FindMethod q){if(dev.yoo.hooks.core.DexInstallScheduler.depth==0)throw new AssertionError("not in worker gate");queries++;if(failure!=null)throw failure;
 List<MethodData> found=new ArrayList<>();for(MethodData d:entries)if(d.strings.containsAll(q.matcher.strings))found.add(d);return found;}
 public MethodData getMethodData(Method m){if(dev.yoo.hooks.core.DexInstallScheduler.depth==0)throw new AssertionError("not in worker gate");return entries.stream().filter(d->d.member.equals(m)).findFirst().orElse(null);}
}''',
'dev/yoo/test/EvidenceLoader.java': '''package dev.yoo.test;
import java.net.*;import java.io.*;
public class EvidenceLoader extends URLClassLoader {
 public final Paths pathList;public EvidenceLoader(String classes,String... paths)throws Exception{super(new URL[]{new File(classes).toURI().toURL()},EvidenceLoader.class.getClassLoader());pathList=new Paths(paths);}
 public static class Paths {public final Element[] dexElements;Paths(String[] paths){dexElements=new Element[paths.length];for(int i=0;i<paths.length;i++)dexElements[i]=new Element(paths[i]);}}
 public static class Element {public final Source dexFile;Element(String path){dexFile=new Source(path);}}
 public static class Source {public static int reads;public static boolean available=true;private final String path;Source(String path){this.path=path;}public String getName(){reads++;return available?path:null;}}
}''',
'f06/g.java': 'package f06;public class g {}',
}


def host_sources(boundaries, dex):
    sources = {
        'fixture/SceneBase.java': 'package fixture;public class SceneBase {}',
        'fixture/Tuple.java': 'package fixture;public class Tuple {}',
        'fixture/Legacy.java': '''package fixture;public class Legacy extends SceneBase {
public Legacy(long id,String nonce,int scene,int request){dev.yoo.test.HostSignals.constructed(this,new Object[]{id,nonce,scene,request});}
public void renamedOld(int a,int b,int c,String m,com.tencent.mm.network.y0 r,byte[] raw){}
}''',
        'com/tencent/mm/protobuf/e.java': 'package com.tencent.mm.protobuf;public class e extends f {}',
        'renamed/Promise.java': 'package renamed;public class Promise {}',
        'com/tencent/mm/plugin/finder/storage/RenamedItem.java': 'package com.tencent.mm.plugin.finder.storage;public class RenamedItem {}',
    }
    for i in range(7):
        sources[f'renamed/Proto{i}.java'] = f'package renamed;public class Proto{i} extends com.tencent.mm.protobuf.e {{}}'
    root_methods = []
    def java_type(t):
        return {'J': 'long', 'I': 'int', 'Z': 'boolean'}.get(t, t[1:-1].replace('/', '.'))
    parameters = [java_type(t) for t in dex.PARAMETERS]
    response = 'int a,int b,String msg,com.tencent.mm.protobuf.f response,fixture.SceneBase scene'
    for suffix in ('A', 'B'):
        _, _, _, send, callback, route = dex.signatures(suffix)
        root_methods += [f'public renamed.Promise {send}(){{return new renamed.Promise();}}', f'public void {route}({response}){{}}']
        sources[f'fixture/Parent{suffix}.java'] = f'''package fixture;public class Parent{suffix} extends com.tencent.mm.modelbase.RenamedCgi {{
public void {callback}({response}){{}}
public void bridge{suffix}({response},boolean flag){{{callback}(a,b,msg,response,scene);}}
@Override public void {route}({response}){{bridge{suffix}(a,b,msg,response,scene,false);}}
}}'''
        declaration = ','.join(f'{t} p{i}' for i, t in enumerate(parameters))
        values = ','.join(f'p{i}' for i in range(len(parameters)))
        sources[f'fixture/Request{suffix}.java'] = f'''package fixture;public class Request{suffix} extends Parent{suffix} {{
public Request{suffix}({declaration}){{dev.yoo.test.HostSignals.constructed(this,new Object[]{{{values}}});}}
@Override public void {callback}({response}){{super.{callback}(a,b,msg,response,scene);}}
@Override public renamed.Promise {send}()throws RuntimeException {{try{{return dev.yoo.test.HostSignals.runCgi(this)==null?null:new renamed.Promise();}}catch(Exception e){{throw new RuntimeException(e);}}}}
public void wrongCallback(int a,int b,String m,Object response,fixture.SceneBase scene){{}}
public renamed.Promise wrongDispatch(int n){{return null;}}
}}'''
        sources[f'fixture/Native{suffix}.java'] = f'''package fixture;public class Native{suffix} {{public fixture.Tuple fetch(long id,String nonce,int scene){{return null;}}}}'''
    sources['com/tencent/mm/modelbase/RenamedCgi.java'] = 'package com.tencent.mm.modelbase;public class RenamedCgi {' + ''.join(root_methods) + '}'
    for modern in (False, True):
        name, text = boundaries.host_source(modern, 'valid')
        sources[name] = text
    for t in set(boundaries.MODERN_TYPES + boundaries.CALLBACK_80):
        if t in ('long', 'int', 'boolean', 'java.lang.String', 'java.lang.Integer', 'com.tencent.mm.protobuf.f'):
            continue
        path = t.replace('.', '/') + '.java'
        if path not in sources:
            package, name = t.rsplit('.', 1)
            sources[path] = f'package {package};public class {name} {{}}'
    return sources


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('--verify-apks', action='store_true')
    options = args.parse_args()
    boundaries = load('finder_boundaries', ROOT / 'scripts/run_finder_detail_contract_tests.py')
    dex = load('finder_dex_fixture', FIXTURES / 'dex_fixture.py')
    common = {k: v for k, v in boundaries.COMMON.items() if k not in (
        'dev/yoo/dexkit/DexFinder.java', 'dev/yoo/hooks/core/FeatureContext.java', 'dev/yoo/dexkit/DexMethodCache.java')}
    common.update(SUPPORT)
    scratch = TOOLS / 'research/unknown-v2/finder-tests' / ('run-' + uuid.uuid4().hex[:12])
    scratch.mkdir(parents=True)
    classes, hosts = scratch / 'classes', scratch / 'hosts'
    classes.mkdir(); hosts.mkdir()
    java_home = Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    java, javac = [str(java_home / ('bin/' + n + ('.exe' if os.name == 'nt' else ''))) for n in ('java', 'javac')]
    compiler_candidates = sorted((TOOLS / 'gradle-user-home').glob('wrapper/dists/**/lib/kotlin-compiler-embeddable-*.jar'))
    if not compiler_candidates:
        raise SystemExit('Missing cached Kotlin compiler; offline only')
    lib = compiler_candidates[-1].parent
    compiler = list(lib.glob('kotlin*.jar')) + list(lib.glob('annotations*.jar')) + list(lib.glob('trove4j*.jar'))
    runtime = list(lib.glob('kotlin-stdlib-*.jar')) + list(lib.glob('annotations*.jar'))
    cp = os.pathsep.join(map(str, [classes] + runtime))
    sources = [put(scratch / 'sources', n, t) for n, t in common.items()]
    sources += [PROD / 'compat/WeChatHostProfile.java', PROD / 'compat/FinderDetailContract.java', PROD / 'compat/DynamicFeatureContracts.java']
    subprocess.run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-cp', cp, '-d', str(classes)] + list(map(str, sources)), check=True, timeout=120)
    host_files = [put(scratch / 'host-sources', n, t) for n, t in host_sources(boundaries, dex).items()]
    subprocess.run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-cp', cp, '-d', str(hosts)] + list(map(str, host_files)), check=True, timeout=120)
    production = [PROD / 'dexkit/FinderCgiDexEvidenceReader.kt', PROD / 'dexkit/WxEnhFinderDetailLocator.kt', PROD / 'hooks/items/shortvideo/FinderFeedDetailResolver.kt']
    command = [java, '-Xmx768m', '-cp', os.pathsep.join(map(str, compiler)), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
               '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', cp, '-d', str(classes)]
    subprocess.run(command + list(map(str, production)) + [str(FIXTURES / 'FinderDynamicV2Suite.kt')], check=True, timeout=180)
    for suffix in ('A', 'B'):
        for variant in ('valid', 'wrong-mask', 'wrong-scene', 'wrong-id', 'wrong-get-id-scene', 'context-object', 'branch', 'wrong-receiver', 'owner-without-method'):
            (scratch / f'{suffix}-{variant}.dex').write_bytes(dex.build(suffix, variant))
    (scratch / 'A-duplicate.dex').write_bytes(dex.build('A', 'valid'))
    suite_args = [str(hosts), str(scratch)] + (['--verify-apks'] if options.verify_apks else [])
    subprocess.run([java, '-Xmx768m', '-cp', cp, 'dev.yoo.hooks.items.shortvideo.FinderDynamicV2SuiteKt'] + suite_args, check=True, timeout=120)
    with zipfile.ZipFile(ROOT / 'app/libs/dexkit-2.2.0-76551eb.aar') as aar:
        dexjar = scratch / 'dexkit.jar'; dexjar.write_bytes(aar.read('classes.jar'))
    realclasses = scratch / 'real-boundaries'; realclasses.mkdir()
    real_sources = [p for p in sources if 'org/luckypray/dexkit/' not in p.as_posix()]
    subprocess.run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-cp', os.pathsep.join(map(str, [dexjar] + runtime)), '-d', str(realclasses)] + list(map(str, real_sources)), check=True, timeout=120)
    realcp = os.pathsep.join(map(str, [dexjar, realclasses] + runtime))
    realout = scratch / 'real-dexkit'; realout.mkdir()
    realcmd = [java, '-Xmx768m', '-cp', os.pathsep.join(map(str, compiler)), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
               '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', realcp, '-d', str(realout)]
    subprocess.run(realcmd + list(map(str, production)), check=True, timeout=180)
    print('Production Finder contract/locator/reader/resolver compile against bundled real DexKit ABI: PASS', flush=True)
    print('Research output:', scratch, flush=True)


if __name__ == '__main__':
    main()
