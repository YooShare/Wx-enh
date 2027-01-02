#!/usr/bin/env python3
"""Offline regression for the actual message-details sources; no Gradle/APK/app execution.

State/template/preference migration, observer cleanup, type labels and the dedicated
locator run against explicit Android/cache/DexKit boundaries. --project-abi also
compiles the complete changed hooker/feature and shared locator/scheduler sources
against the real bundled Android/DexKit API and existing project dependency classes.
It does not constitute ART, actual SharedPreferences, device UI or WeChat validation.
All temporary outputs stay under the outer .dev-tools/research/wx308/message-time-*.
"""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile
import zipfile
import sys

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
PROD = ROOT / 'app/src/main/java/dev/yoo'
FIX = ROOT / 'scripts/tests/wx308_message_time'
TOOLS = ROOT.parent / '.dev-tools'


def run(command):
    subprocess.run(list(map(str, command)), check=True, timeout=180)


def put(root, name, text):
    path = root / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf8', newline='\n')
    return path


STUBS = {
'android/content/Context.java': 'package android.content; public class Context {}',
'dev/yoo/preferences/YooStorage.java': '''package dev.yoo.preferences;
import android.content.*;import java.util.*;
public final class YooStorage {
 private static final Map<String,SharedPreferences> stores=new HashMap<>();
 public static void reset(){stores.clear();}
 public static SharedPreferences preferences(Context c,String n){return stores.computeIfAbsent(n,k->new Prefs());}
 static final class Prefs implements SharedPreferences {
  final Map<String,Object> values=new HashMap<>();
  final Set<OnSharedPreferenceChangeListener> listeners=new HashSet<>();
  public Map<String,?> getAll(){return new HashMap<>(values);}
  public boolean contains(String k){return values.containsKey(k);}
  public String getString(String k,String d){return values.containsKey(k)?(String)values.get(k):d;}
  public boolean getBoolean(String k,boolean d){return values.containsKey(k)?(Boolean)values.get(k):d;}
  public int getInt(String k,int d){return values.containsKey(k)?(Integer)values.get(k):d;}
  public long getLong(String k,long d){return values.containsKey(k)?(Long)values.get(k):d;}
  public float getFloat(String k,float d){return values.containsKey(k)?(Float)values.get(k):d;}
  @SuppressWarnings("unchecked") public Set<String> getStringSet(String k,Set<String>d){return values.containsKey(k)?(Set<String>)values.get(k):d;}
  public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listeners.add(l);}
  public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listeners.remove(l);}
  public Editor edit(){return new Editor(){
   final Map<String,Object> changes=new HashMap<>(); boolean clear;
   public Editor putString(String k,String v){changes.put(k,v);return this;}
   public Editor putBoolean(String k,boolean v){changes.put(k,v);return this;}
   public Editor putInt(String k,int v){changes.put(k,v);return this;}
   public Editor putLong(String k,long v){changes.put(k,v);return this;}
   public Editor putFloat(String k,float v){changes.put(k,v);return this;}
   public Editor putStringSet(String k,Set<String> v){changes.put(k,v);return this;}
   public Editor remove(String k){changes.put(k,null);return this;}
   public Editor clear(){clear=true;return this;}
   public boolean commit(){apply();return true;}
   public void apply(){if(clear)values.clear();changes.forEach((k,v)->{if(v==null)values.remove(k);else values.put(k,v);});
    for(String k:changes.keySet())for(var l:new ArrayList<>(listeners))l.onSharedPreferenceChanged(Prefs.this,k);}
  };}
 }
}''',
'dev/yoo/utils/HLog.java': 'package dev.yoo.utils;public class HLog {public static void e(String m,Throwable t){} public static void e(String m){}}',
'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils; import java.lang.reflect.*;import java.util.*;
public class KavaReflector { public static List<Field> declaredFields(Class<?> c){return Arrays.asList(c.getDeclaredFields());}
 public static List<Method> declaredMethods(Class<?> c){return Arrays.asList(c.getDeclaredMethods());} }''',
'dev/yoo/hooks/core/DexInstallScheduler.java': '''package dev.yoo.hooks.core;
public class DexInstallScheduler { public static int depth;
 public static void runDexKitTask(Runnable r){synchronized(DexInstallScheduler.class){depth++;try{r.run();}finally{depth--;}}}
 public static void rethrowIfCancelled(Throwable t){dev.yoo.compat.DynamicFeatureContracts.rethrowCancellation(t);} }''',
'dev/yoo/dexkit/DexMethodCache.java': '''package dev.yoo.dexkit;import java.lang.reflect.*;import java.util.*;
public class DexMethodCache {public static String runtime="host-v1";static final Map<String,List<Method>> values=new HashMap<>();
 public static Object prefs(Object c,String n){return n;}
 public static String runtimeKey(Object c,ClassLoader l){return runtime+":"+System.identityHashCode(l);}
 static String key(Object p,String k,String n){return p+"|"+k+"|"+n;}
 public static List<Method> loadList(Object p,String k,ClassLoader l,String n){return values.getOrDefault(key(p,k,n),List.of());}
 public static void saveList(Object p,String k,String n,List<Method> v){values.put(key(p,k,n),v);}
 public static void clear(Object p,String k,String n){values.remove(key(p,k,n));}
 public static void poison(Method m){values.replaceAll((k,v)->List.of(m));}
 public static void reset(){values.clear();runtime="host-v1";}}''',
'dev/yoo/dexkit/WxEnhFeatureLocator.java': '''package dev.yoo.dexkit;import java.lang.reflect.*;
public class WxEnhFeatureLocator {
 public static class SwipeBinding {private final Method full,payload,item,bridge;
  public SwipeBinding(Method f,Method p,Method i,Method b){full=f;payload=p;item=i;bridge=b;}
  public Method getFull(){return full;} public Method getPayload(){return payload;}public Method getItem(){return item;}public Method getBridge(){return bridge;}}
 public static SwipeBinding swipeBinding(dev.yoo.hooks.core.FeatureContext c){return c.binding;}}
''',
'dev/yoo/hooks/core/FeatureContext.java': '''package dev.yoo.hooks.core;
import dev.yoo.dexkit.WxEnhFeatureLocator;import org.luckypray.dexkit.DexKitBridge;
public class FeatureContext {public final WxEnhFeatureLocator.SwipeBinding binding;private final DexKitBridge bridge;
 public ClassLoader loader=getClass().getClassLoader();
 public FeatureContext(DexKitBridge b,WxEnhFeatureLocator.SwipeBinding s){bridge=b;binding=s;}
 public Object hostContext(){return this;}public ClassLoader hostClassLoader(){return loader;}public DexKitBridge dexKitBridge(){return bridge;}}
''',
'org/luckypray/dexkit/query/matchers/MethodMatcher.java': '''package org.luckypray.dexkit.query.matchers;
import java.util.*;public class MethodMatcher {public List<String> strings=List.of();
 public MethodMatcher usingStrings(Collection<String>s){strings=new ArrayList<>(s);return this;}}
''',
'org/luckypray/dexkit/query/FindMethod.java': '''package org.luckypray.dexkit.query;
public class FindMethod {public org.luckypray.dexkit.query.matchers.MethodMatcher matcher;
 public FindMethod matcher(org.luckypray.dexkit.query.matchers.MethodMatcher m){matcher=m;return this;}}
''',
'org/luckypray/dexkit/result/FieldData.java': '''package org.luckypray.dexkit.result;public class FieldData {
 final String name,type;public FieldData(String n,String t){name=n;type=t;}public String getName(){return name;}public String getTypeName(){return type;}}''',
'org/luckypray/dexkit/result/FieldUse.java': '''package org.luckypray.dexkit.result;public class FieldUse {
 final FieldData field;public FieldUse(String n,String t){field=new FieldData(n,t);}public FieldData getField(){return field;}}
''',
'org/luckypray/dexkit/result/MethodData.java': '''package org.luckypray.dexkit.result;
import java.lang.reflect.*;import java.util.*;public class MethodData {
 final Method method;public final List<String> strings;public final List<FieldUse> usingFields=new ArrayList<>(); public boolean cancelReflection;
 public MethodData(Method m,String...s){method=m;strings=Arrays.asList(s);}public List<FieldUse> getUsingFields(){return usingFields;}
 public Method getMethodInstance(ClassLoader l)throws Exception {if(cancelReflection)throw new InvocationTargetException(new java.util.concurrent.CancellationException("wrapped"));return method;}}
''',
'org/luckypray/dexkit/DexKitBridge.java': '''package org.luckypray.dexkit;import java.util.*;
import org.luckypray.dexkit.result.*;import org.luckypray.dexkit.query.*;
public class DexKitBridge {public List<MethodData> entries=new ArrayList<>();public int queries;public RuntimeException failure;
 public List<MethodData> findMethod(FindMethod f){if(dev.yoo.hooks.core.DexInstallScheduler.depth==0)throw new AssertionError("off serial lane");
  queries++;if(failure!=null)throw failure;return entries.stream().filter(m->f.matcher.strings.stream().allMatch(s->m.strings.stream().anyMatch(v->v.contains(s)))).toList();}}
''',
'fixture/Host.java': '''package fixture; import java.util.*;
public class Host {public static class Holder {public android.view.View itemView;}public static class Wrapper {}
 public static class Adapter {public void full(Holder h,int p){}public void payload(Holder h,int p,List<?> a){}
 public Object item(int p){return null;}public void onViewRecycled(Holder h){}}
 public static class ItemOne {public void bind(Holder h,Wrapper m,int p,int t,boolean b,List<?> a){}}
 public static class ItemTwo {public void bind(Holder h,Wrapper m,int p,int t,boolean b,List<?> a){}}
 public static class Invalid {public void bind(String s){}}}
''',
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project-abi', action='store_true')
    options = parser.parse_args()
    java_home = Path(os.environ.get('WXENH_JAVA_HOME', TOOLS / 'jdk-21.0.10'))
    suffix = '.exe' if os.name == 'nt' else ''
    java, javac = java_home / ('bin/java' + suffix), java_home / ('bin/javac' + suffix)
    compilers = list((TOOLS / 'gradle-user-home/wrapper/dists').glob('**/lib/kotlin-compiler-embeddable-*.jar'))
    if not compilers:
        raise SystemExit('Missing offline Kotlin compiler; no download attempted')
    lib = compilers[-1].parent
    compiler = list(lib.glob('kotlin*.jar')) + list(lib.glob('annotations*.jar')) + list(lib.glob('trove4j*.jar'))
    runtime = list(lib.glob('kotlin-stdlib-*.jar')) + list(lib.glob('annotations*.jar'))
    xml = list((TOOLS / 'gradle-user-home/caches/modules-2/files-2.1/net.sf.kxml/kxml2').glob('*/*/*.jar'))
    if not xml:
        raise SystemExit('Missing offline kxml2; no download attempted')
    android = TOOLS / 'android-sdk/platforms/android-37.0/android.jar'
    if not android.is_file():
        raise SystemExit('Missing existing Android API jar; no download attempted')
    research = TOOLS / 'research/wx308'
    research.mkdir(parents=True, exist_ok=True)
    output = Path(tempfile.mkdtemp(prefix='message-time-tests-', dir=research))
    classes = output / 'classes'; classes.mkdir()
    cp = os.pathsep.join(map(str, [classes, xml[-1], android] + runtime))
    sources = [put(output / 'sources', name, text) for name, text in STUBS.items()]
    sources.append(PROD / 'compat/DynamicFeatureContracts.java')
    run([javac, '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-cp', cp, '-d', classes] + sources)
    command = [java, '-Xmx512m', '-cp', os.pathsep.join(map(str, compiler)),
               'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17']
    actual = [PROD / 'hooks/items/yooextra' / name for name in (
        'MessageDetailsState.kt', 'MessageDetailsTemplate.kt', 'YooExtraSettings.kt', 'MessageDetailsPreDrawQueue.kt',
        'MessageDetailsVisibility.kt', 'MessageTypeLabels.kt')]
    actual += [PROD / 'hooks/api/model/WeChatMessageTypes.kt', PROD / 'dexkit/MessageDetailsLocator.kt']
    actual += [PROD / 'hooks/items/yooextra/RecalledBadgePlacement.kt']
    fixtures = [FIX / 'MessageDetailsRegression.kt', FIX / 'MessageDetailsLocatorRegression.kt',
                FIX / 'RecalledBadgePlacementRegression.kt',
                ROOT / 'scripts/tests/message_details_predraw/AndroidStub.kt',
                ROOT / 'scripts/tests/message_details_predraw/PreDrawRegression.kt',
                ROOT / 'scripts/tests/message_type_labels/MessageTypeLabelsRegression.kt']
    run(command + ['-classpath', cp, '-d', classes] + actual + fixtures)
    for main_class in ('dev.yoo.hooks.items.yooextra.MessageDetailsRegressionKt',
                       'dev.yoo.dexkit.MessageDetailsLocatorRegressionKt',
                       'dev.yoo.hooks.items.yooextra.RecalledBadgePlacementRegressionKt',
                       'dev.yoo.hooks.items.yooextra.PreDrawRegressionKt',
                       'dev.yoo.hooks.items.yooextra.MessageTypeLabelsRegressionKt'):
        run([java, '-cp', cp, main_class])
    if options.project_abi:
        full_compile(output, android, runtime, command, javac)
    print('Artifacts: ' + str(output), flush=True)


def full_compile(output, android, runtime, command, javac):
    """Compilation only: existing project classes link unrelated APIs, never run them."""
    kotlin_classes = ROOT / 'app/build/intermediates/built_in_kotlinc/release/compileReleaseKotlin/classes'
    java_classes = ROOT / 'app/build/intermediates/javac/release/compileReleaseJavaWithJavac/classes'
    if not (kotlin_classes / 'dev/yoo/hooks/core/FeatureContext.class').is_file() or not java_classes.is_dir():
        raise SystemExit('--project-abi needs existing project boundary classes; no Gradle was started')
    full = output / 'project-abi'; full.mkdir()
    with zipfile.ZipFile(ROOT / 'app/libs/dexkit-2.2.0-76551eb.aar') as archive:
        (full / 'dexkit.jar').write_bytes(archive.read('classes.jar'))
    cp = os.pathsep.join(map(str, [full, android, full / 'dexkit.jar', kotlin_classes, java_classes] + runtime))
    run([javac, '-encoding', 'UTF-8', '-cp', cp, '-d', full, PROD / 'compat/DynamicFeatureContracts.java'])
    source = [PROD / 'hooks/items/yooextra' / name for name in (
        'MessageDetailsHooker.kt', 'YooExtraSettings.kt', 'MessageDetailsFeature.kt',
        'MessageDetailsState.kt', 'MessageDetailsTemplate.kt', 'MessageDetailsSettingsProvider.kt',
        'MessageDetailsImeCoordinator.kt', 'MessageDetailsLayout.kt', 'MessageDetailsAnchorSelection.kt', 'MessageDetailsClickBinding.kt', 'MessageDetailsGeometry.kt',
        'MessageDetailsPreDrawQueue.kt', 'MessageDetailsVisibility.kt', 'MessageTypeLabels.kt', 'ForwardedRecordTypeLabels.kt')]
    source += [PROD / 'event/Events.kt',
                PROD / 'hooks/items/antirecall/AntiRecallSettings.kt',
                PROD / 'hooks/items/antirecall/AntiRecallRowMarkers.kt',
                PROD / 'hooks/items/antirecall/AntiRecallRowBadgeController.kt',
                PROD / 'hooks/items/yooextra/RecalledRowBadge.kt',
                PROD / 'hooks/items/yooextra/RecalledBadgePlacement.kt',
               PROD / 'feature/antirecall/RecallNoticeDelivery.kt',
               PROD / 'feature/antirecall/AntiRecallFeature.kt']
    source += [PROD / 'hooks/items/chattime/ChatTimeStyleSettings.kt',
               PROD / 'hooks/items/chattime/ChatTimeStyleAccess.kt',
               PROD / 'hooks/items/chattime/ChatTimeStyleLocator.kt',
               PROD / 'hooks/items/chattime/ChatTimeStyleFeature.kt']
    source += [PROD / 'dexkit/MessageDetailsLocator.kt', PROD / 'dexkit/WxEnhFeatureLocator.kt',
               PROD / 'hooks/core/DexInstallScheduler.kt', PROD / 'hooks/core/HookRegistry.kt']
    run(command + ['-classpath', cp, '-d', full] + source)
    print('Complete message feature/hooker and current locators compile against real Android/DexKit ABI: PASS', flush=True)


if __name__ == '__main__':
    main()
