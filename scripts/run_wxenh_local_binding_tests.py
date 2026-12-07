#!/usr/bin/env python3
"""Compile real local-binding Java/Kotlin sources against counted offline host/DexKit boundaries.

No Gradle/APK/signing/network. All generated files stay below scripts/tests/wxenh_local_binding.
Also checks Java linkage against the existing real DexKit AAR + SDK37 when present.
"""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/wxenh_local_binding'
JAVA_ROOT = ROOT / 'app/src/main/java'
TOOLS = ROOT.parent / '.dev-tools'

STUBS = {
'android/content/Context.java': '''package android.content;
public class Context { public final java.util.Map<String,SharedPreferences> prefs=new java.util.HashMap<>(); }''',
'android/content/SharedPreferences.java': 'package android.content; public interface SharedPreferences {}',
'android/content/ContentValues.java': 'package android.content; public class ContentValues {}',
'android/os/Looper.java': '''package android.os;
public final class Looper {
 private static final Looper MAIN=new Looper();
 private static final ThreadLocal<Looper> CURRENT=new ThreadLocal<>();
 public static Looper getMainLooper(){return MAIN;}
 public static Looper myLooper(){return CURRENT.get();}
 public static void setMain(boolean value){if(value) CURRENT.set(MAIN); else CURRENT.remove();}
}''',
'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils;
import java.lang.reflect.*; import java.util.*;
public final class KavaReflector {
 public static int loads;
 public static Class<?> loadClass(String n,ClassLoader l){loads++;try{return Class.forName(n,false,l);}catch(Exception e){return null;}}
 public static Constructor<?> findConstructor(Class<?> c,Class<?>...p){if(c==null)return null;try{Constructor<?> v=c.getDeclaredConstructor(p);v.trySetAccessible();return v;}catch(Exception e){return null;}}
 public static Method findDeclaredMethod(Class<?> c,String n,Class<?>...p){if(c==null)return null;try{Method m=c.getDeclaredMethod(n,p);m.trySetAccessible();return m;}catch(Exception e){return null;}}
 public static Method findMethodRecursive(Class<?> c,String n,Class<?>...p){for(;c!=null;c=c.getSuperclass()){Method m=findDeclaredMethod(c,n,p);if(m!=null)return m;}return null;}
 public static Field findFieldRecursive(Class<?> c,String n){for(;c!=null;c=c.getSuperclass())try{Field f=c.getDeclaredField(n);f.trySetAccessible();return f;}catch(Exception e){}return null;}
 public static List<Method> declaredMethods(Class<?> c){return Arrays.asList(c.getDeclaredMethods());}
 public static Object newInstance(Constructor<?> c,Object...args)throws Exception{return c.newInstance(args);}
 public static Object invokeOrThrow(Method m,Object receiver,Object...args)throws Exception{return m.invoke(receiver,args);}
 public static Object readField(Object receiver,String n)throws Exception{return findFieldRecursive(receiver.getClass(),n).get(receiver);}
}''',
'dev/yoo/utils/HLog.java': '''package dev.yoo.utils;
public final class HLog { public static int errors; public static void e(String m,Throwable t){errors++;} }''',
'dev/yoo/hooks/core/DexInstallScheduler.java': '''package dev.yoo.hooks.core;
public final class DexInstallScheduler {
 public static int active,calls;
 public static synchronized void runDexKitTask(Runnable r){calls++;active++;try{r.run();}finally{active--;}}
 public static void rethrowIfCancelled(Throwable e){
  for(Throwable c=e;c!=null;c=c.getCause()){
   if(c instanceof java.util.concurrent.CancellationException)throw (java.util.concurrent.CancellationException)c;
   if(c instanceof InterruptedException){Thread.currentThread().interrupt();throw new java.util.concurrent.CancellationException("interrupted");}
  }
 }
}''',
'dev/yoo/dexkit/DexFinder.java': '''package dev.yoo.dexkit;
import dev.yoo.compat.*;
public final class DexFinder {
 public volatile LocalMessageBinding localMessageBinding;
 public WeChatHostProfile hostProfile;
 public int resolveCalls;
 public boolean hasLocalMessageApi(){return localMessageBinding!=null && localMessageBinding.isValid();}
 public void resolveLocalMessageApi(){resolveCalls++;throw new AssertionError("API started discovery");}
}''',
'dev/yoo/dexkit/DexMethodCache.java': '''package dev.yoo.dexkit;
import android.content.*; import java.lang.reflect.*; import java.util.*;
public final class DexMethodCache {
 public static final DexMethodCache INSTANCE=new DexMethodCache();
 public static int saves,loads,clears;
 public static class Prefs implements SharedPreferences { public final Map<String,List<String>> values=new HashMap<>(); }
 public SharedPreferences prefs(Context c,String name){return c.prefs.computeIfAbsent(name,n->new Prefs());}
 public List<Method> loadList(SharedPreferences p,String runtime,ClassLoader loader,String name){
  loads++;List<String> ds=((Prefs)p).values.get(runtime+"/"+name);if(ds==null)return List.of();
  List<Method> out=new ArrayList<>();
  try{for(String d:ds){String[] v=d.split("\\\\|",-1);Class<?> owner=Class.forName(v[0],false,loader);
   Class<?>[] params=v.length==3?new Class<?>[0]:Arrays.stream(v[3].split(",")).map(n->type(n,loader)).toArray(Class<?>[]::new);
   Method m=owner.getDeclaredMethod(v[1],params);if(!m.getReturnType().getName().equals(v[2]))return List.of();out.add(m);
  }}catch(Exception e){return List.of();}return out;
 }
 private static Class<?> type(String n,ClassLoader l){switch(n){case "int":return int.class;case "long":return long.class;default:try{return Class.forName(n,false,l);}catch(Exception e){throw new IllegalArgumentException(e);}}}
 public void saveList(SharedPreferences p,String runtime,String name,List<Method> ms){
  saves++;List<String> ds=new ArrayList<>();for(Method m:ms){String d=m.getDeclaringClass().getName()+"|"+m.getName()+"|"+m.getReturnType().getName();
  if(m.getParameterCount()>0)d+="|"+String.join(",",Arrays.stream(m.getParameterTypes()).map(Class::getName).toList());ds.add(d);}
  ((Prefs)p).values.put(runtime+"/"+name,ds);
 }
 public void clear(SharedPreferences p,String runtime,String name){clears++;((Prefs)p).values.remove(runtime+"/"+name);}
}''',
'org/luckypray/dexkit/query/FindMethod.java': '''package org.luckypray.dexkit.query;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
public final class FindMethod {public MethodMatcher matcher;public FindMethod matcher(MethodMatcher m){matcher=m;return this;}}''',
'org/luckypray/dexkit/query/matchers/MethodMatcher.java': '''package org.luckypray.dexkit.query.matchers;
public final class MethodMatcher {public java.util.Collection<String> anchors;public MethodMatcher usingStrings(java.util.Collection<String> a){anchors=a;return this;}}''',
'org/luckypray/dexkit/result/FieldUsingType.java': '''package org.luckypray.dexkit.result;
public enum FieldUsingType {Read,Write;public boolean isWrite(){return this==Write;}}''',
'org/luckypray/dexkit/result/FieldData.java': '''package org.luckypray.dexkit.result;
public final class FieldData {public java.lang.reflect.Field field;public FieldData(java.lang.reflect.Field f){field=f;}
 public java.lang.reflect.Field getFieldInstance(ClassLoader l){return field;}}''',
'org/luckypray/dexkit/result/UsingFieldData.java': '''package org.luckypray.dexkit.result;
public final class UsingFieldData {
 private final FieldData field;private final FieldUsingType type;
 public UsingFieldData(java.lang.reflect.Field f,boolean w){field=new FieldData(f);type=w?FieldUsingType.Write:FieldUsingType.Read;}
 public FieldData getField(){return field;}public FieldUsingType getUsingType(){return type;}
}''',
'org/luckypray/dexkit/result/MethodData.java': '''package org.luckypray.dexkit.result;
import java.lang.reflect.*;import java.util.*;
public final class MethodData {
 public final Method method;public final Constructor<?> ctor;
 public final List<MethodData> invokes=new ArrayList<>();public final List<UsingFieldData> fields=new ArrayList<>();
 public MethodData(Method m){method=m;ctor=null;}public MethodData(Constructor<?> c){method=null;ctor=c;}
 public boolean isMethod(){return method!=null;}public boolean isConstructor(){return ctor!=null;}
 public Method getMethodInstance(ClassLoader l){return method;}
 public Constructor<?> getConstructorInstance(ClassLoader l){return ctor;}
 public List<MethodData> getInvokes(){return invokes;}public List<UsingFieldData> getUsingFields(){return fields;}
 public String getDescriptor(){return method==null?ctor.toString():method.toString();}
}''',
'org/luckypray/dexkit/DexKitBridge.java': '''package org.luckypray.dexkit;
import java.util.*;import org.luckypray.dexkit.query.FindMethod;import org.luckypray.dexkit.result.MethodData;
public final class DexKitBridge {
 public final List<MethodData> roots=new ArrayList<>(),lookups=new ArrayList<>();
 public int queries;public RuntimeException failure;
 public List<MethodData> findMethod(FindMethod q){
  if(dev.yoo.hooks.core.DexInstallScheduler.active!=1)throw new AssertionError("query outside shared lane");
  queries++;if(failure!=null)throw failure;
  if(q.matcher.anchors.contains("will insert sysmsg from:"))return roots;
  if(q.matcher.anchors.contains("getBySvrId") && q.matcher.anchors.contains("msgSvrId=?"))return lookups;
  throw new AssertionError("unanchored query");
 }
}''',
}


def write_source(directory, relative, content):
    target = directory / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding='utf-8')
    return target


def cached_jars(home, artifact):
    matches = sorted((home / 'caches/modules-2/files-2.1/org.jetbrains.kotlin' / artifact).glob('*/*/*.jar'))
    return [p for p in matches if not p.name.endswith(('-sources.jar', '-javadoc.jar'))]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java', default=shutil.which('java'))
    parser.add_argument('--javac', default=shutil.which('javac'))
    parser.add_argument('--gradle-cache', type=Path, default=TOOLS / 'gradle-user-home')
    parser.add_argument('--android-jar', type=Path, default=TOOLS / 'android-sdk/platforms/android-37.0/android.jar')
    parser.add_argument('--skip-kotlin', action='store_true', help='Report Java-only boundary verification')
    args = parser.parse_args()
    if not args.java or not args.javac:
        raise SystemExit('Existing JDK21 java/javac required; no downloads')
    production = [JAVA_ROOT / ('dev/yoo/compat/' + n + '.java') for n in
                  ('WeChatHostProfile', 'DatabaseWrapperContract', 'LocalMessageBinding')]
    production.append(JAVA_ROOT / 'dev/yoo/dexkit/WxEnhLocalMessageLocator.java')
    with tempfile.TemporaryDirectory(prefix='run-', dir=FIXTURES) as temporary:
        temp = Path(temporary)
        classes = temp / 'classes'
        classes.mkdir()
        generated = [write_source(temp / 'src', n, c) for n, c in STUBS.items()]
        java_sources = generated + production + sorted(FIXTURES.glob('*.java'))
        subprocess.run([args.javac, '--release', '17', '-encoding', 'UTF-8', '-proc:none', '-d', str(classes)]
                       + list(map(str, java_sources)), check=True, timeout=60)
        print('PASS real Java contract/locator compiled with counted offline boundaries', flush=True)
        runtime = [classes]
        if not args.skip_kotlin:
            compilers = cached_jars(args.gradle_cache, 'kotlin-compiler-embeddable')
            if not compilers:
                compilers = sorted((args.gradle_cache / 'wrapper/dists').glob('**/lib/kotlin-compiler-embeddable-*.jar'))
            if not compilers:
                raise SystemExit('Missing existing Kotlin compiler; use --skip-kotlin only for explicitly Java-only checks')
            compiler = compilers[-1]
            compiler_cp = [compiler]
            for artifact in ('kotlin-stdlib', 'kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable'):
                found = cached_jars(args.gradle_cache, artifact)
                if not found:
                    found = sorted(compiler.parent.glob(artifact + '-*.jar'))
                if found:
                    compiler_cp.append(found[-1])
                    if artifact == 'kotlin-stdlib':
                        runtime.append(found[-1])
            for group, artifact in (('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
                                    ('org.jetbrains.intellij.deps', 'trove4j'), ('org.jetbrains', 'annotations')):
                found = sorted((args.gradle_cache / 'caches/modules-2/files-2.1' / group / artifact).glob('*/*/*.jar'))
                if not found:
                    found = sorted(compiler.parent.glob(artifact + '-*.jar'))
                if found:
                    compiler_cp.append(found[-1])
                    if artifact == 'annotations':
                        runtime.append(found[-1])
            runtime_cp = os.pathsep.join(map(str, runtime))
            subprocess.run([args.java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler_cp)),
                            'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                            '-module-name', 'wxenh_local_binding', '-classpath', runtime_cp, '-d', str(classes),
                            str(JAVA_ROOT / 'dev/yoo/hooks/api/message/WeChatLocalMessageApi.kt'),
                            str(JAVA_ROOT / 'dev/yoo/hooks/api/model/WeChatMessageTypes.kt')], check=True, timeout=60)
            print('PASS actual Kotlin local-message API compiled, including unknown-profile path', flush=True)
        known_roots = []
        for newer, incomplete in ((False, False), (True, False), (True, True)):
            p = temp / ('incomplete80' if incomplete else 'known80' if newer else 'known78')
            out = p / 'classes'
            out.mkdir(parents=True)
            msg, storage = ('f9', 'g9') if newer else ('e9', 'f9')
            token, registry = ('gp3', 'zp0') if newer else ('tn3', 'gp0')
            setters = ('j1', 't1', 's1', 'a1', 'd1', 's0') if newer else ('k1', 'u1', 't1', 'b1', 'e1', 'r0')
            methods = ''.join('public void ' + name + '(' + typ + ' v){' + parent + '(v);}'
                              for name, typ, parent in zip(setters[:5], ('int', 'String', 'int', 'String', 'long'),
                                                          ('received', 'recipient', 'state', 'body', 'timestamp')))
            methods += 'public void setType(int v){category(v);}public void f1(int v){flagBits(v);}public int ' + setters[5] + '(){return flags();}'
            sources = {
                f'com/tencent/mm/storage/{msg}.java': f'package com.tencent.mm.storage;public class {msg} extends fixtures.Host.Fields {{public {msg}(){{}}{methods}}}',
                f'com/tencent/mm/storage/{storage}.java': f'package com.tencent.mm.storage;public class {storage} {{public long {"Zb" if newer else "yb"}({msg} m){{throw new AssertionError("locator invoked insert");}}public {msg} {"U3" if newer else "O3"}(String s,long v){{throw new AssertionError("locator invoked lookup");}}}}',
                f'{token}/c4.java': f'package {token};public interface c4 extends fixtures.Host.ServiceBase {{}}',
                'com/tencent/mm/plugin/messenger/foundation/h2.java': f'package com.tencent.mm.plugin.messenger.foundation;public class h2 implements {token}.c4 {{public com.tencent.mm.storage.{storage} {"Oj" if newer else "lj"}(){{throw new AssertionError("locator invoked storage");}}}}',
                f'{registry}/j1.java': f'package {registry};public class j1 {{public static fixtures.Host.ServiceBase v(Class<?> c){{throw new AssertionError("locator invoked service");}}}}',
            }
            if incomplete:
                name = f'com/tencent/mm/storage/{storage}.java'
                sources[name] = sources[name].replace('public long Zb(', 'public int Zb(')
            known = [write_source(p / 'src', n, c) for n, c in sources.items()]
            subprocess.run([args.javac, '--release', '17', '-encoding', 'UTF-8', '-cp', str(classes), '-d', str(out)]
                           + list(map(str, known)), check=True, timeout=60)
            known_roots.append(str(out))
        subprocess.run([args.java, '-ea', '-cp', os.pathsep.join(map(str, runtime)), 'fixtures.LocalBindingSuite',
                        *known_roots, 'java-only' if args.skip_kotlin else 'with-kotlin'], check=True, timeout=60)
        aar = ROOT / 'app/libs/dexkit-2.2.0-76551eb.aar'
        if args.android_jar.is_file() and aar.is_file():
            real_jar = temp / 'dexkit.jar'
            with zipfile.ZipFile(aar) as archive:
                real_jar.write_bytes(archive.read('classes.jar'))
            adapters = temp / 'adapters'
            signatures = {
                'dev/yoo/dexkit/DexMethodCache.java': '''package dev.yoo.dexkit;
import android.content.*;import java.lang.reflect.*;import java.util.*;
public class DexMethodCache{public static final DexMethodCache INSTANCE=new DexMethodCache();public SharedPreferences prefs(Context c,String n){return null;}public List<Method> loadList(SharedPreferences p,String r,ClassLoader l,String n){return List.of();}public void saveList(SharedPreferences p,String r,String n,List<Method> m){}public void clear(SharedPreferences p,String r,String n){}}''',
            }
            adapted = [write_source(adapters, n, c) for n, c in signatures.items()]
            adapted += [temp / 'src' / n for n in ('dev/yoo/utils/KavaReflector.java', 'dev/yoo/utils/HLog.java',
                                                   'dev/yoo/hooks/core/DexInstallScheduler.java')]
            output = temp / 'real-api'
            output.mkdir()
            subprocess.run([args.javac, '--release', '17', '-encoding', 'UTF-8', '-proc:none', '-cp',
                            os.pathsep.join(map(str, [args.android_jar, real_jar] + runtime[1:])), '-d', str(output)]
                           + list(map(str, adapted + production)), check=True, timeout=60)
            print('PASS real DexKit 2.2.0 + SDK37 Java API linkage (host bodies unexecuted)', flush=True)
        else:
            print('SKIP real DexKit/SDK linkage: existing SDK37 jar not found', flush=True)
    print('PASS offline local-message binding tests; no Gradle/APK/network/signing accessed', flush=True)


if __name__ == '__main__':
    main()
