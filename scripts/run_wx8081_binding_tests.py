#!/usr/bin/env python3
"""Offline 8.0.81/3240 binding regression using actual Java/Kotlin module sources.

Synthetic host fixtures are deliberately not APK evidence. Fixed fixture names are
independent assertions against the reviewed 3240 contracts. No Gradle/APK/network.
Generated files are retained under scripts/tests/wx8081_binding/build (gitignored).
"""
from pathlib import Path
import argparse
import importlib.util
import os
import shutil
import subprocess
import sys
import uuid

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / 'scripts/tests/wx8081_binding'
JAVA_ROOT = ROOT / 'app/src/main/java'
TOOLS = ROOT.parent / '.dev-tools'
spec = importlib.util.spec_from_file_location('existing_local_boundaries', ROOT / 'scripts/run_wxenh_local_binding_tests.py')
boundaries = importlib.util.module_from_spec(spec)
spec.loader.exec_module(boundaries)

HOST = {
    'fixtures/Host81.java': '''package fixtures;
public final class Host81 {
 public static int initializations,constructed,services,storageGets,inserts,lookups,seqLookups,clocks,overrides,flags,decoys;
 public static Object current;
 public static void reset(){constructed=services=storageGets=inserts=lookups=seqLookups=clocks=overrides=flags=decoys=0;}
}''',
    'or0/a.java': 'package or0;public interface a {}',
    'gt3/c4.java': 'package gt3;public interface c4 extends or0.a {}',
    'tm/d8.java': '''package tm;
public class d8 {
 static {fixtures.Host81.initializations++;}
 public long field_msgId,field_msgSvrId,field_createTime;
 public String field_talker,field_content;
 public int field_isSend,field_status,field_type,field_flag=32;
 public boolean h,n,g,o,m,f,z;
 public void i1(int v){field_isSend=v;h=true;}
 public void r1(String v){field_talker=v;n=true;}
 public void q1(int v){field_status=v;g=true;}
 public void Y0(String v){field_content=v;o=true;}
 public void a1(long v){field_createTime=v;m=true;}
 public void setType(int v){field_type=v;f=true;}
 public int w0(){return field_flag;}
 public void d1(int v){field_flag=v;z=true;fixtures.Host81.flags++;}
 public void f1(int v){fixtures.Host81.decoys++;field_isSend=v;h=true;}
}''',
    'oz0/q3.java': 'package oz0;public class q3 extends tm.d8 {static {fixtures.Host81.initializations++;}}',
    'com/tencent/mm/storage/i9.java': '''package com.tencent.mm.storage;
public class i9 extends oz0.q3 {
 static {fixtures.Host81.initializations++;}
 public i9(){fixtures.Host81.constructed++;}
 @Override public void q1(int v){fixtures.Host81.overrides++;super.q1(v);}
 @Override public void Y0(String v){fixtures.Host81.overrides++;super.Y0(v);}
}''',
    'com/tencent/mm/storage/j9.java': '''package com.tencent.mm.storage;
public class j9 {
 static {fixtures.Host81.initializations++;}
 public i9 last,stored;public long result=3240;
 public long Dc(i9 m){fixtures.Host81.inserts++;last=m;m.field_msgId=result;return result;}
 public i9 S3(String s,long v){fixtures.Host81.lookups++;return stored;}
 public i9 R3(String s,long v){fixtures.Host81.seqLookups++;throw new AssertionError("msgSeq decoy invoked");}
}''',
    'com/tencent/mm/plugin/messenger/foundation/h2.java': '''package com.tencent.mm.plugin.messenger.foundation;
public class h2 implements gt3.c4 {
 static {fixtures.Host81.initializations++;}
 public final com.tencent.mm.storage.j9 storage=new com.tencent.mm.storage.j9();
 public com.tencent.mm.storage.j9 hk(){fixtures.Host81.storageGets++;return storage;}
}''',
    'jr0/i1.java': '''package jr0;
public class i1 {
 static {fixtures.Host81.initializations++;}
 public static or0.a v(Class<?> token){fixtures.Host81.services++;
  if(token!=gt3.c4.class)throw new AssertionError("wrong 3240 service token");
  return (or0.a)fixtures.Host81.current;}
}''',
    'o61/ba.java': '''package o61;
public class ba {static {fixtures.Host81.initializations++;}
 public static long p(String s,long seconds){fixtures.Host81.clocks++;return seconds*1000L+17;}
}''',
    'ym5/d0.java': '''package ym5;
public class d0 {static {fixtures.Host81.initializations++;}
 public long m(String a,String b,android.content.ContentValues c){throw new AssertionError("DB write executed");}
 public long n(String a,String b,android.content.ContentValues c){throw new AssertionError("DB write executed");}
 public long w(String a,String b,android.content.ContentValues c){throw new AssertionError("DB write executed");}
 public int q(String a,android.content.ContentValues b,String c,String[] d){throw new AssertionError("DB write executed");}
}''',
}


def write_source(directory, relative, content):
    target = directory / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding='utf-8')
    return target


def compile_kotlin(args, temp, classes):
    compiler = boundaries.cached_jars(args.gradle_cache, 'kotlin-compiler-embeddable')
    if not compiler:
        compiler = sorted((args.gradle_cache / 'wrapper/dists').glob('**/lib/kotlin-compiler-embeddable-*.jar'))
    if not compiler:
        raise SystemExit('Existing Kotlin compiler required; no downloads or Gradle')
    compiler = compiler[-1]
    compiler_cp, runtime = [compiler], [classes]
    for group, artifact in (
        ('org.jetbrains.kotlin', 'kotlin-stdlib'),
        ('org.jetbrains.kotlin', 'kotlin-script-runtime'),
        ('org.jetbrains.kotlin', 'kotlin-reflect'),
        ('org.jetbrains.kotlin', 'kotlin-daemon-embeddable'),
        ('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'),
        ('org.jetbrains.intellij.deps', 'trove4j'),
        ('org.jetbrains', 'annotations'),
    ):
        found = sorted((args.gradle_cache / 'caches/modules-2/files-2.1' / group / artifact).glob('*/*/*.jar'))
        found = [p for p in found if not p.name.endswith(('-sources.jar', '-javadoc.jar'))]
        if not found:
            found = sorted(compiler.parent.glob(artifact + '-*.jar'))
        if found:
            compiler_cp.append(found[-1])
            if artifact in ('kotlin-stdlib', 'annotations'):
                runtime.append(found[-1])
    subprocess.run([args.java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler_cp)),
                    'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17',
                    '-module-name', 'wx8081_binding', '-classpath', os.pathsep.join(map(str, runtime)),
                    '-d', str(classes), str(JAVA_ROOT / 'dev/yoo/hooks/api/message/WeChatLocalMessageApi.kt'),
                    str(JAVA_ROOT / 'dev/yoo/hooks/api/model/WeChatMessageTypes.kt')], check=True, timeout=60)
    return runtime


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java', default=shutil.which('java'))
    parser.add_argument('--javac', default=shutil.which('javac'))
    parser.add_argument('--gradle-cache', type=Path, default=TOOLS / 'gradle-user-home')
    args = parser.parse_args()
    if not args.java or not args.javac:
        raise SystemExit('Existing java/javac required; no downloads')
    temp = FIXTURES / 'build' / ('run-' + uuid.uuid4().hex[:12])
    classes = temp / 'classes'
    classes.mkdir(parents=True)
    production = [JAVA_ROOT / ('dev/yoo/compat/' + n + '.java') for n in
                  ('WeChatHostProfile', 'DatabaseWrapperContract', 'LocalMessageBinding')]
    production.append(JAVA_ROOT / 'dev/yoo/dexkit/WxEnhLocalMessageLocator.java')
    generated = [write_source(temp / 'src', n, c) for n, c in boundaries.STUBS.items()]
    subprocess.run([args.javac, '--release', '17', '-encoding', 'UTF-8', '-proc:none', '-d', str(classes)]
                   + list(map(str, generated + production + sorted(FIXTURES.glob('*.java')))), check=True, timeout=60)
    runtime = compile_kotlin(args, temp, classes)
    roots = []
    for variant in ('known81', 'missingFlag81', 'incomplete81', 'noClock81'):
        directory = temp / variant
        output = directory / 'classes'
        output.mkdir(parents=True)
        sources = dict(HOST)
        if variant == 'missingFlag81':
            sources['tm/d8.java'] = sources['tm/d8.java'].replace('public void d1(', 'public void missingD1(')
        elif variant == 'incomplete81':
            sources['com/tencent/mm/storage/j9.java'] = sources['com/tencent/mm/storage/j9.java'].replace(
                'public long Dc(i9 m)', 'public int Dc(i9 m)').replace('return result;', 'return (int)result;')
        elif variant == 'noClock81':
            del sources['o61/ba.java']
        source_paths = [write_source(directory / 'src', n, c) for n, c in sources.items()]
        subprocess.run([args.javac, '--release', '17', '-encoding', 'UTF-8', '-proc:none', '-cp', str(classes),
                        '-d', str(output)] + list(map(str, source_paths)), check=True, timeout=60)
        roots.append(str(output))
    subprocess.run([args.java, '-ea', '-cp', os.pathsep.join(map(str, runtime)), 'fixtures.Binding81Suite',
                    *roots], check=True, timeout=60)
    print('PASS 3240 actual Java contracts/locator and Kotlin local API; synthetic host only', flush=True)
    print('Artifacts retained: ' + str(temp), flush=True)


if __name__ == '__main__':
    main()
