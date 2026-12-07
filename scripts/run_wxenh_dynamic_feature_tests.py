#!/usr/bin/env python3
"""Offline production locator/contract/resolver tests; synthetic metadata is NOT an APK or ART test.

Compiles the complete WxEnhFeatureLocator, WxEnhFinderDetailLocator and Finder resolver,
plus actual Java contracts. Existing finder test boundary fixtures are read without editing.
No Gradle, downloads, signatures, credentials, WeChat process or external data is used.
"""
from pathlib import Path
import importlib.util
import os
import subprocess
import sys
import tempfile
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/wxenh_dynamic_feature'
PROD = ROOT / 'app/src/main/java/dev/yoo'
TOOLS = ROOT.parent / '.dev-tools'


def put(root, name, text):
    path = root / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf-8', newline='\n')
    return path


def main():
    spec = importlib.util.spec_from_file_location('finder_test_boundaries', ROOT / 'scripts/run_finder_detail_contract_tests.py')
    boundaries = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(boundaries)
    common = {k: v for k, v in boundaries.COMMON.items() if k not in (
        'dev/yoo/dexkit/DexFinder.java', 'dev/yoo/hooks/core/FeatureContext.java', 'dev/yoo/dexkit/DexMethodCache.java')}
    common['dev/yoo/utils/KavaReflector.java'] = common['dev/yoo/utils/KavaReflector.java'].replace(
        '    public static void reset()', '''    public static Method findMethod(Class<?> type, String name, Class<?>... args) { return findMethodRecursive(type,name,args); }
    public static Method accessible(Method method) { if(method!=null) method.trySetAccessible(); return method; }
    public static void reset()''')
    common['dev/yoo/utils/KavaReflector.java'] = common['dev/yoo/utils/KavaReflector.java'].replace(
        '    public static int classLoads', '    public static final java.util.Set<String> blocked = new java.util.HashSet<>();\n    public static int classLoads').replace(
        '        classLoads++;', '        classLoads++; if(blocked.contains(name)) return null;')
    if 'installationGeneration' not in common['dev/yoo/hooks/core/HookRegistry.java']:
        common['dev/yoo/hooks/core/HookRegistry.java'] = common['dev/yoo/hooks/core/HookRegistry.java'].replace(
            '    public static boolean returnHandle',
            '    private static long generation; public long installationGeneration(){return generation;}\n    public static boolean returnHandle').replace(
            '    public static void reset() { callbacks.clear();', '    public static void reset() { generation++; callbacks.clear();')
    common.update(SUPPORT)
    common['android/content/Context.java'] = 'package android.content;public class Context {public java.io.File getCacheDir(){return new java.io.File(System.getProperty("java.io.tmpdir"));}}'
    common['dev/yoo/utils/KavaReflector.java'] = common['dev/yoo/utils/KavaReflector.java'].replace(
        '    public static void reset()', '''    public static Object invoke(Method method,Object receiver,Object... args) {try{return invokeOrThrow(method,receiver,args);}catch(Exception failure){return null;}}
    public static void reset()''')
    if ' tasks()' not in common['dev/yoo/hooks/api/core/WeChatApis.java']:
        common['dev/yoo/hooks/api/core/WeChatApis.java'] = common['dev/yoo/hooks/api/core/WeChatApis.java'].replace(
            '    public static Network network()', '    public static Tasks tasks(){return new Tasks();} public static class Tasks {public void runOnMain(Runnable task){task.run();}}\n    public static Network network()')
    java_home = Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    java = str(java_home / 'bin/java.exe') if os.name == 'nt' else str(java_home / 'bin/java')
    javac = str(java_home / 'bin/javac.exe') if os.name == 'nt' else str(java_home / 'bin/javac')
    compiler_candidates = list((TOOLS / 'gradle-user-home').glob('wrapper/dists/**/lib/kotlin-compiler-embeddable-*.jar'))
    if not compiler_candidates:
        raise SystemExit('Missing offline Kotlin compiler; no download attempted')
    lib = compiler_candidates[-1].parent
    compiler = list(lib.glob('kotlin*.jar')) + list(lib.glob('annotations*.jar'))
    compiler += list(lib.glob('trove4j*.jar'))
    runtime = list(lib.glob('kotlin-stdlib-*.jar')) + list(lib.glob('annotations*.jar'))
    with tempfile.TemporaryDirectory(prefix='wxenh-dynamic-feature-') as temp:
        temp = Path(temp)
        classes = temp / 'classes'
        classes.mkdir()
        sources = [put(temp / 'sources', name, text) for name, text in common.items()]
        sources += [put(temp / 'sources', name, text) for name, text in host_sources(boundaries).items()]
        sources += [PROD / 'compat/WeChatHostProfile.java', PROD / 'compat/FinderDetailContract.java',
                    PROD / 'compat/DynamicFeatureContracts.java']
        cp = os.pathsep.join(map(str, [classes] + runtime))
        subprocess.run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-cp', cp,
                        '-d', str(classes)] + list(map(str, sources)), check=True, timeout=120)
        production = [PROD / 'dexkit/WxEnhFeatureLocator.kt', PROD / 'dexkit/WxEnhFinderDetailLocator.kt',
                      PROD / 'dexkit/FinderCgiDexEvidenceReader.kt',
                      PROD / 'hooks/items/shortvideo/FinderFeedDetailResolver.kt']
        command = [java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                   'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                   '-classpath', cp, '-d', str(classes)]
        subprocess.run(command + list(map(str, production)) + [str(FIXTURES / 'DynamicFeatureSuite.kt')], check=True, timeout=180)
        subprocess.run([java, '-cp', cp, 'dev.yoo.hooks.items.shortvideo.DynamicFeatureSuiteKt'], check=True, timeout=60)
        # Also compile complete locators against the real bundled DexKit Java ABI.
        # Synthetic query/bridge/result classes are excluded from this independent classpath.
        with zipfile.ZipFile(ROOT / 'app/libs/dexkit-2.2.0-76551eb.aar') as aar:
            dexjar = temp / 'dexkit.jar'
            dexjar.write_bytes(aar.read('classes.jar'))
        realclasses = temp / 'real-boundaries'
        realclasses.mkdir()
        real_sources = [p for p in sources if 'org/luckypray/dexkit/' not in p.as_posix()]
        subprocess.run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-cp', os.pathsep.join(map(str, [dexjar] + runtime)),
                        '-d', str(realclasses)] + list(map(str, real_sources)), check=True, timeout=120)
        realcp = os.pathsep.join(map(str, [dexjar, realclasses] + runtime))
        realout = temp / 'real-locator-compile'
        realout.mkdir()
        realcmd = [java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
                   'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                   '-classpath', realcp, '-d', str(realout)]
        public_safety = [PROD / 'hooks/api/media/FavoriteVoiceResolver.kt', PROD / 'hooks/api/sns/SnsInteractionLocator.kt']
        subprocess.run(realcmd + list(map(str, production + public_safety)), check=True, timeout=180)
        print('Actual complete locators/resolver + Favorite/SNS public safety fixes compile against bundled DexKit ABI: PASS', flush=True)


SUPPORT = {
'dev/yoo/dexkit/DexFinder.java': '''package dev.yoo.dexkit;
import dev.yoo.compat.WeChatHostProfile;
public class DexFinder { public WeChatHostProfile hostProfile; public Class<?> protobufNetSceneBaseClass = fixture.SceneBase.class; }
''',
'dev/yoo/hooks/core/FeatureContext.java': '''package dev.yoo.hooks.core;
import dev.yoo.dexkit.DexFinder; import org.luckypray.dexkit.DexKitBridge;
public class FeatureContext {
 private final DexFinder finder=new DexFinder(); private final DexKitBridge bridge;
 public FeatureContext(DexKitBridge b){bridge=b;}
 public Object hostContext(){return this;} public ClassLoader hostClassLoader(){return getClass().getClassLoader();}
 public DexFinder dexFinder(){return finder;} public DexKitBridge dexKitBridge(){return bridge;}
}''',
'dev/yoo/hooks/core/DexInstallScheduler.java': '''package dev.yoo.hooks.core;
public final class DexInstallScheduler {
 public static int depth,calls; public static void runDexKitTask(Runnable task){ synchronized(DexInstallScheduler.class){calls++;depth++;try{task.run();}finally{depth--;}} }
}''',
'dev/yoo/dexkit/DexMethodCache.java': '''package dev.yoo.dexkit;
import java.lang.reflect.*; import java.util.*;
public final class DexMethodCache {
 static final Map<String,Object> values=new HashMap<>(); public static String runtime="host-v1"; public static int reads,saves;
 public static Object prefs(Object c,String n){return n;} public static String runtimeKey(Object c,ClassLoader l){return runtime;}
 static String key(Object p,String k,String n){return p+"|"+k+"|"+n;}
 public static Method load(Object p,String k,ClassLoader l,String n){reads++;Object v=values.get(key(p,k,n));return v instanceof Method?(Method)v:null;}
 public static Constructor<?> loadConstructor(Object p,String k,ClassLoader l,String n){reads++;Object v=values.get(key(p,k,n));return v instanceof Constructor?(Constructor<?>)v:null;}
 @SuppressWarnings("unchecked") public static List<Method> loadList(Object p,String k,ClassLoader l,String n){reads++;Object v=values.get(key(p,k,n));return v instanceof List?(List<Method>)v:Collections.emptyList();}
 public static void save(Object p,String k,String n,Method v){saves++;values.put(key(p,k,n),v);}
 public static void saveConstructor(Object p,String k,String n,Constructor<?> v){saves++;values.put(key(p,k,n),v);}
 public static void saveList(Object p,String k,String n,List<Method> v){saves++;values.put(key(p,k,n),v);}
 public static void clear(Object p,String k,String n){values.remove(key(p,k,n));}
 public static void poison(Method bad){values.replaceAll((k,v)->v instanceof Method?bad:v);}
 public static void reset(){values.clear();runtime="host-v1";reads=saves=0;}
}''',
'org/luckypray/dexkit/query/matchers/MethodMatcher.java': '''package org.luckypray.dexkit.query.matchers;
import java.util.*; public class MethodMatcher {
 public List<String> strings=new ArrayList<>(); public boolean exact;
 public MethodMatcher usingEqStrings(String... s){strings=Arrays.asList(s);exact=true;return this;}
 public MethodMatcher usingStrings(Collection<String> s){strings=new ArrayList<>(s);exact=false;return this;}
}''',
'org/luckypray/dexkit/query/FindMethod.java': '''package org.luckypray.dexkit.query;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
public class FindMethod {public MethodMatcher matcher;public FindMethod matcher(MethodMatcher m){matcher=m;return this;}}''',
'org/luckypray/dexkit/result/MethodData.java': '''package org.luckypray.dexkit.result;
import java.lang.reflect.*;import java.util.*;
public class MethodData {
 public final Executable member; public final List<String> strings;
 public final List<MethodData> invokes=new ArrayList<>(),callers=new ArrayList<>();
 public MethodData(Executable m,String... s){member=m;strings=Arrays.asList(s);}
 public boolean isConstructor(){return member instanceof Constructor;}
 public Method getMethodInstance(ClassLoader l){return (Method)member;}
 public Constructor<?> getConstructorInstance(ClassLoader l){return (Constructor<?>)member;}
 public List<MethodData> getInvokes(){return invokes;} public List<MethodData> getCallers(){return callers;}
 public List<String> getUsingStrings(){return strings;}
}''',
'org/luckypray/dexkit/DexKitBridge.java': '''package org.luckypray.dexkit;
import java.util.*;import java.lang.reflect.*;import org.luckypray.dexkit.result.MethodData;import org.luckypray.dexkit.query.FindMethod;
public class DexKitBridge {
 public final List<MethodData> entries=new ArrayList<>();public int queries;public RuntimeException failure;
 public List<MethodData> findMethod(FindMethod q){
  if(dev.yoo.hooks.core.DexInstallScheduler.depth==0)throw new AssertionError("DexKit escaped serial gate");
  queries++;if(failure!=null)throw failure;List<MethodData> result=new ArrayList<>();
  for(MethodData d:entries)if(q.matcher.strings.stream().allMatch(s->d.strings.stream().anyMatch(v->q.matcher.exact?v.equals(s):v.contains(s))))result.add(d);return result;
 }
 public MethodData getMethodData(Method m){if(dev.yoo.hooks.core.DexInstallScheduler.depth==0)throw new AssertionError("DexKit escaped serial gate");return entries.stream().filter(d->d.member.equals(m)).findFirst().orElse(null);}
}''',
}


def host_sources(boundaries):
    sources = {
        'android/app/Activity.java': 'package android.app; public class Activity {}',
        'android/os/Bundle.java': 'package android.os; public class Bundle {}',
        'android/view/View.java': 'package android.view; public class View {}',
        'androidx/recyclerview/widget/RecyclerView.java': 'package androidx.recyclerview.widget; public class RecyclerView {public static class ViewHolder {public android.view.View itemView;}}',
        'com/tencent/mm/view/recyclerview/WxRecyclerAdapter.java': 'package com.tencent.mm.view.recyclerview;public class WxRecyclerAdapter {public void base(fixture.Holder h,int p){} public void payload(fixture.Holder h,int p,java.util.List<?> l){}}',
        'com/tencent/mm/plugin/scanner/view/RenamedView.java': 'package com.tencent.mm.plugin.scanner.view;public class RenamedView {}',
        'com/tencent/qbar/ScanIdentifyReportInfo.java': 'package com.tencent.qbar;public class ScanIdentifyReportInfo {}',
        'com/tencent/mm/pluginsdk/ui/chat/ChatFooter.java': 'package com.tencent.mm.pluginsdk.ui.chat;public class ChatFooter {public void renamed(String talker,long id,fixture.Extra extra){} public static void noise(String talker,long id,fixture.Extra extra){} public void alternate(String talker,long id,fixture.Extra extra){}}',
        'fixture/Extra.java': 'package fixture;public class Extra {}',
        'fixture/Holder.java': 'package fixture;public class Holder extends androidx.recyclerview.widget.RecyclerView.ViewHolder {}',
        'fixture/Message.java': 'package fixture;public class Message {public long field_msgId;public String field_content,field_talker;public int field_type;}',
        'fixture/SceneBase.java': 'package fixture;public class SceneBase {}',
        'fixture/Emoji.java': 'package fixture;public class Emoji {public static int renamed(){return 300;}public static int alternate(){return 300;}public static String noise(){return "x";}}',
        'fixture/Router.java': 'package fixture;public class Router {public static final Router SELF=new Router(); public final boolean renamed(){return true;} public final boolean alternate(){return true;} public final boolean inlined(){return true;}}',
        'fixture/Detail.java': 'package fixture;public class Detail extends SceneBase {public Detail(long id,String n,int s,int r){dev.yoo.test.HostSignals.constructed(this,new Object[]{id,n,s,r});}public void renamed(int a,int b,int c,String msg,com.tencent.mm.network.y0 response,byte[] raw){}}',
        'fixture/OtherDetail.java': 'package fixture;public class OtherDetail extends SceneBase {public OtherDetail(long id,String n,int s,int r){}public void renamed(int a,int b,int c,String msg,com.tencent.mm.network.y0 response,byte[] raw){}}',
        'fixture/ModernUnproven.java': 'package fixture;public class ModernUnproven extends SceneBase {public ModernUnproven(long id,String n,int s,int r,String extra){}public void renamed(int a,int b,String msg,Object response,Object context){}}',
        'f06/g.java': 'package f06; public class g {}',
    }
    for name in ('Chat', 'OtherChat'):
        sources[f'fixture/{name}.java'] = f'package fixture;public class {name} extends com.tencent.mm.view.recyclerview.WxRecyclerAdapter {{public void renamed(Holder h,int p){{}}public Message item(int p){{return new Message();}} public Object getItem(int p){{return item(p);}}}}'
    p16 = ['android.app.Activity', 'String', 'int', 'int', 'int', 'String', 'int', 'int', 'fixture.Extra',
           'com.tencent.mm.plugin.scanner.view.RenamedView', 'android.os.Bundle', 'boolean', 'int', 'boolean',
           'com.tencent.qbar.ScanIdentifyReportInfo', 'fixture.Message']
    args = ','.join(f'{t} a{i}' for i,t in enumerate(p16))
    wrapper_types = ['android.app.Activity', 'String', 'int', 'String', 'int', 'int', 'fixture.Extra',
                     'com.tencent.mm.plugin.scanner.view.RenamedView', 'android.os.Bundle', 'boolean', 'int', 'boolean']
    wrap = ','.join(f'{kind} a{index}' for index, kind in enumerate(wrapper_types))
    sources['fixture/Handler.java'] = f'package fixture;public class Handler {{public void renamed({args}){{}}public void alternate({args}){{}}public static void noise({args}){{}}public void wrapper({wrap}){{}} public int scene(int source){{return source==1?34:source==0?4:source==3?42:30;}}}}'
    # Independent exact 78/80 fixtures also verify that established fast paths need no DexKit query.
    exact_refs = ['vv5.s0', 'qw5.s0', 'p95.i', 'ga5.i', 'f74.d', 'b84.d', 'pc5.kc0', 'gd5.tc0',
                  'com.tencent.mm.plugin.scanner.view.s', 'com.tencent.mm.storage.e9', 'com.tencent.mm.storage.f9']
    for type_ in exact_refs:
        package, name = type_.rsplit('.', 1)
        parent = (' extends androidx.recyclerview.widget.RecyclerView.ViewHolder' if type_.endswith('.s0') else
                  ' extends fixture.Message' if type_.startswith('com.tencent.mm.storage.') else '')
        sources[type_.replace('.', '/') + '.java'] = f'package {package};public class {name}{parent} {{}}'
    sources['com/tencent/mm/view/recyclerview/WxRecyclerAdapter.java'] = sources['com/tencent/mm/view/recyclerview/WxRecyclerAdapter.java'].replace(
        'public void base(', 'public void F0(vv5.s0 h,int p,java.util.List<?> l){}public void D0(qw5.s0 h,int p,java.util.List<?> l){}public void base(')
    sources['com/tencent/mm/ui/chatting/adapter/k.java'] = '''package com.tencent.mm.ui.chatting.adapter;
public class k extends com.tencent.mm.view.recyclerview.WxRecyclerAdapter {
public void E0(vv5.s0 h,int p){}public void C0(qw5.s0 h,int p){}
public com.tencent.mm.storage.e9 X0(int p){return null;}public com.tencent.mm.storage.f9 W0(int p){return null;}
public Object getItem(int p){return null;}}
'''
    sources['com/tencent/mm/pluginsdk/ui/chat/ChatFooter.java'] = sources['com/tencent/mm/pluginsdk/ui/chat/ChatFooter.java'].replace(
        'public void renamed(', 'public void V1(String t,long id,p95.i x){}public void I1(String t,long id,ga5.i x){}public void renamed(')
    for modern in (False, True):
        owner = 'r84.v' if modern else 'v74.v'
        types = list(p16)
        types[8] = 'b84.d' if modern else 'f74.d'
        types[9] = 'com.tencent.mm.plugin.scanner.view.s'
        types[15] = 'gd5.tc0' if modern else 'pc5.kc0'
        package, name = owner.rsplit('.', 1)
        args = ','.join(f'{t} a{i}' for i,t in enumerate(types))
        sources[owner.replace('.', '/') + '.java'] = f'package {package};public class {name} {{public void g({args}){{}}}}'
        router = 'aj4.b' if modern else 'hi4.b'
        package, name = router.rsplit('.', 1)
        sources[router.replace('.', '/') + '.java'] = f'package {package};public class {name} {{public static final {name} SELF=new {name}();public final boolean c(){{return true;}}}}'
        name, text = boundaries.host_source(modern, 'valid')
        sources[name] = text
    sources['tr/a0.java'] = 'package tr;public class a0 {public static int a(){return 300;}}'
    placeholder = set(boundaries.MODERN_TYPES + boundaries.CALLBACK_80)
    placeholder -= {'long', 'int', 'boolean', 'java.lang.String', 'java.lang.Integer', 'com.tencent.mm.protobuf.f'}
    for type_ in placeholder:
        path = type_.replace('.', '/') + '.java'
        if path not in sources:
            package, name = type_.rsplit('.', 1)
            sources[path] = f'package {package};public class {name} {{}}'
    return sources


if __name__ == '__main__':
    main()
