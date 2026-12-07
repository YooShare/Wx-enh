"""Synthetic JVM boundaries only; no APK classes or production locator/policy copies."""
P16 = ['android.app.Activity', 'String', 'int', 'int', 'int', 'String', 'int', 'int',
       'fixture.Callback', 'com.tencent.mm.plugin.scanner.view.RenamedView', 'android.os.Bundle',
       'boolean', 'int', 'boolean', 'com.tencent.qbar.ScanIdentifyReportInfo', 'fixture.Result']
FORWARDED = [0, 1, 3, 5, 6, 7, 8, 9, 10, 11, 12, 13]


def parameters(types):
    return ','.join(f'{kind} a{i}' for i, kind in enumerate(types))


def handler(owner, callback='fixture.Callback', result='fixture.Result', scanner=None):
    package, name = owner.rsplit('.', 1)
    types = list(P16)
    types[8], types[15] = callback, result
    if scanner:
        types[9] = scanner
    wrapper = [types[i] for i in FORWARDED]
    args = 'new Object[]{' + ','.join(f'a{i}' for i in range(16)) + '}'
    return f'''package {package};
public class {name} {{
 public Object[] lastArgs;
 public void g({parameters(types)}){{lastArgs={args};}}
 public void alternate({parameters(types)}){{}}
 public static void staticNoise({parameters(types)}){{}}
 public native void nativeNoise({parameters(types)});
 public int wrongReturn({parameters(types)}){{return 0;}}
 public void unproven15({parameters(types[:-1])}){{}}
 public void shifted15({parameters(types[:2] + types[3:])}){{}}
 public void wrongSource({parameters(types[:3] + ['long'] + types[4:])}){{}}
 public void h({parameters(wrapper)}){{g(a0,a1,0,a2,z(a2),a3,a4,a5,a6,a7,a8,a9,a10,a11,null,null);}}
 public void renamedWrapper({parameters(wrapper)}){{alternate(a0,a1,0,a2,renamedMapper(a2),a3,a4,a5,a6,a7,a8,a9,a10,a11,null,null);}}
 public int renamedMapper(int source){{return z(source);}}
 public void wrongCallback({parameters(wrapper[:6] + ['fixture.Result'] + wrapper[7:])}){{}}
 public void fake15({parameters(['int'] * 15)}){{}}
 public int z(int source){{if(source==1)return 34;if(source==0)return 4;if(source==3)return 42;return 30;}}
 public static int staticMapper(int source){{return 0;}}
 public boolean wrongMapper(int source){{return false;}}
}}
'''


def all_sources():
    sources = {
        'android/app/Activity.java': 'package android.app;public class Activity {}',
        'android/os/Bundle.java': 'package android.os;public class Bundle {}',
        'com/tencent/mm/plugin/scanner/view/RenamedView.java': 'package com.tencent.mm.plugin.scanner.view;public class RenamedView {}',
        'com/tencent/mm/plugin/scanner/view/s.java': 'package com.tencent.mm.plugin.scanner.view;public class s {}',
        'com/tencent/qbar/ScanIdentifyReportInfo.java': 'package com.tencent.qbar;public class ScanIdentifyReportInfo {}',
        'fixture/Callback.java': 'package fixture;public class Callback {}',
        'fixture/Result.java': 'package fixture;public class Result {}',
        'fixture/SchedulerProbe.java': 'package fixture;public class SchedulerProbe {public static int depth,calls;}',
        'dev/yoo/dexkit/DexFinder.java': '''package dev.yoo.dexkit;
public class DexFinder {public dev.yoo.compat.WeChatHostProfile hostProfile;}''',
        'dev/yoo/hooks/core/FeatureContext.java': '''package dev.yoo.hooks.core;
public class FeatureContext {
 private final dev.yoo.dexkit.DexFinder finder=new dev.yoo.dexkit.DexFinder();
 private final org.luckypray.dexkit.DexKitBridge bridge; private final ClassLoader loader;
 public FeatureContext(org.luckypray.dexkit.DexKitBridge b){this(b,FeatureContext.class.getClassLoader());}
 public FeatureContext(org.luckypray.dexkit.DexKitBridge b,ClassLoader l){bridge=b;loader=l;}
 public Object hostContext(){return this;} public ClassLoader hostClassLoader(){return loader;}
 public dev.yoo.dexkit.DexFinder dexFinder(){return finder;}
 public org.luckypray.dexkit.DexKitBridge dexKitBridge(){return bridge;}
}''',
        'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils;
import java.lang.reflect.*;import java.util.*;
public class KavaReflector {
 public static final Set<String> blocked=new HashSet<>();
 public static Class<?> loadClass(String name,ClassLoader loader){if(blocked.contains(name))return null;try{return Class.forName(name,false,loader);}catch(ClassNotFoundException e){return null;}}
 public static List<Method> declaredMethods(Class<?> type){return Arrays.asList(type.getDeclaredMethods());}
 public static List<Field> declaredFields(Class<?> type){return Arrays.asList(type.getDeclaredFields());}
 public static Method findMethod(Class<?> type,String name,Class<?>... args){try{return type.getDeclaredMethod(name,args);}catch(NoSuchMethodException e){return null;}}
}''',
        'dev/yoo/utils/HLog.java': '''package dev.yoo.utils;
public class HLog {public static int errors;public static void e(String text){errors++;}public static void e(String text,Throwable failure){errors++;}}
''',
        'dev/yoo/dexkit/DexMethodCache.java': '''package dev.yoo.dexkit;
import java.lang.reflect.*;import java.util.*;
public class DexMethodCache {
 public static final Map<String,Object> values=new LinkedHashMap<>();public static String runtime="com.tencent.mm|8.0.81|3220|apk81|patch0";public static int saves,reads;
 public static Object prefs(Object context,String name){return name;}
 public static String runtimeKey(Object context,ClassLoader loader){return runtime.isEmpty()?"":runtime+"|loader="+System.identityHashCode(loader);}
 public static String key(Object prefs,String runtime,String name){return prefs+"|"+runtime+"|"+name;}
 public static Method load(Object prefs,String runtime,ClassLoader loader,String name){reads++;Object v=runtime.isEmpty()?null:values.get(key(prefs,runtime,name));return v instanceof Method?(Method)v:null;}
 @SuppressWarnings("unchecked") public static List<Method> loadList(Object prefs,String runtime,ClassLoader loader,String name){Object v=runtime.isEmpty()?null:values.get(key(prefs,runtime,name));return v instanceof List?(List<Method>)v:Collections.emptyList();}
 public static void save(Object prefs,String runtime,String name,Method method){if(!runtime.isEmpty()){saves++;values.put(key(prefs,runtime,name),method);}}
 public static void saveList(Object prefs,String runtime,String name,List<Method> methods){if(!runtime.isEmpty()){saves++;values.put(key(prefs,runtime,name),methods);}}
 public static void clear(Object prefs,String runtime,String name){values.remove(key(prefs,runtime,name));}
 public static void reset(){values.clear();saves=reads=0;runtime="com.tencent.mm|8.0.81|3220|apk81|patch0";}
}''',
        'org/luckypray/dexkit/query/matchers/MethodMatcher.java': '''package org.luckypray.dexkit.query.matchers;
import java.util.*;public class MethodMatcher {public List<String> strings=new ArrayList<>();public boolean exact;
 public MethodMatcher usingEqStrings(String... s){strings=Arrays.asList(s);exact=true;return this;}
 public MethodMatcher usingStrings(Collection<String> s){strings=new ArrayList<>(s);exact=false;return this;}}
''',
        'org/luckypray/dexkit/query/FindMethod.java': '''package org.luckypray.dexkit.query;
public class FindMethod {public org.luckypray.dexkit.query.matchers.MethodMatcher matcher;public FindMethod matcher(org.luckypray.dexkit.query.matchers.MethodMatcher m){matcher=m;return this;}}''',
        'org/luckypray/dexkit/result/MethodData.java': '''package org.luckypray.dexkit.result;
import java.util.*;import java.lang.reflect.*;
public class MethodData {public final Method member;public final List<String> strings;public final List<MethodData> invokes=new ArrayList<>(),callers=new ArrayList<>();
 public MethodData(Method m,String... s){member=m;strings=Arrays.asList(s);}
 public boolean isConstructor(){return false;}public Method getMethodInstance(ClassLoader loader){return member;}
 public List<String> getUsingStrings(){return strings;}public List<MethodData> getInvokes(){return invokes;}public List<MethodData> getCallers(){return callers;}}
''',
        'org/luckypray/dexkit/DexKitBridge.java': '''package org.luckypray.dexkit;
import java.util.*;import org.luckypray.dexkit.result.MethodData;import org.luckypray.dexkit.query.FindMethod;
public class DexKitBridge {public final List<MethodData> entries=new ArrayList<>();public int queries;public RuntimeException failure;
 public List<MethodData> findMethod(FindMethod q){if(fixture.SchedulerProbe.depth==0)throw new AssertionError("query outside serial gate");queries++;if(failure!=null)throw failure;
 List<MethodData> out=new ArrayList<>();for(MethodData d:entries)if(q.matcher.strings.stream().allMatch(s->d.strings.stream().anyMatch(t->q.matcher.exact?s.equals(t):t.contains(s))))out.add(d);return out;}
 public MethodData getMethodData(java.lang.reflect.Method m){if(fixture.SchedulerProbe.depth==0)throw new AssertionError("metadata outside serial gate");for(MethodData d:entries)if(d.member.equals(m))return d;return null;}}
''',
        'dev/yoo/compat/xposed/XC_MethodHook.java': '''package dev.yoo.compat.xposed;
public abstract class XC_MethodHook {public static class MethodHookParam {public Object[] args;public MethodHookParam(Object[] a){args=a;}}
 protected void beforeHookedMethod(MethodHookParam param){}public void fire(Object[] args){beforeHookedMethod(new MethodHookParam(args));}}''',
        'dev/yoo/hooks/core/HookRegistry.java': '''package dev.yoo.hooks.core;
import java.lang.reflect.Method;import dev.yoo.compat.xposed.XC_MethodHook;
public class HookRegistry {private static final HookRegistry SELF=new HookRegistry();public static Method method;public static XC_MethodHook callback;public static boolean returnHandle=true;public static int calls;
 public static HookRegistry get(){return SELF;}public Object hook(Method m,XC_MethodHook c){calls++;if(!returnHandle)return null;method=m;callback=c;return new Object();}
 public static void reset(){method=null;callback=null;returnHandle=true;calls=0;}}
''',
        'dev/yoo/hooks/core/BaseFeature.java': '''package dev.yoo.hooks.core;
import java.util.*;import java.util.function.Consumer;
public abstract class BaseFeature {private static final List<Consumer<Object>> listeners=new ArrayList<>();
 public abstract String featureId();public abstract String name();public void onFeatureInit(FeatureContext c){}public void onFeatureInstall(FeatureContext c){}public void onFeatureDestroy(FeatureContext c){}
 protected void registerSettingsProvider(Object provider){}
 @SuppressWarnings("unchecked") protected <T> void subscribe(Class<T> type,Consumer<T> callback){listeners.add((Consumer<Object>)(Consumer<?>)callback);}
 public static void emit(Object event){for(Consumer<Object> callback:new ArrayList<>(listeners))callback.accept(event);}public static void reset(){listeners.clear();}}
''',
        'dev/yoo/preferences/YooStorage.java': '''package dev.yoo.preferences;
public class YooStorage {public static Boolean enabled;public static class Preferences {public boolean getBoolean(String key,boolean fallback){return enabled==null?fallback:enabled;}}
 public static Preferences preferences(Object context,String name){return new Preferences();}}
''',
        'dev/yoo/event/Events.java': 'package dev.yoo.event;public class Events {public static class DexReady {}}',
        'dev/yoo/feature/scan/FakeScanCameraSettingsProvider.java': 'package dev.yoo.feature.scan;public class FakeScanCameraSettingsProvider {}',
    }
    for owner in ('fixture.Handler', 'fixture.OtherHandler'):
        sources[owner.replace('.', '/') + '.java'] = handler(owner)
    for owner, callback, result in [('r84.v', 'b84.d', 'gd5.tc0'), ('xc4.v', 'ic4.d', 'ci5.cd0')]:
        for ref in (callback, result):
            package, name = ref.rsplit('.', 1)
            sources[ref.replace('.', '/') + '.java'] = f'package {package};public class {name} {{}}'
        sources[owner.replace('.', '/') + '.java'] = handler(owner, callback, result, 'com.tencent.mm.plugin.scanner.view.s')
    return sources


SCHEDULER = '''package dev.yoo.hooks.core
object DexInstallScheduler {
 @JvmField var schedules = 0
 @JvmField var lastSuccess = false
 @JvmStatic fun runDexKitTask(task: Runnable) { synchronized(this) {fixture.SchedulerProbe.calls++;fixture.SchedulerProbe.depth++;try {task.run()} finally {fixture.SchedulerProbe.depth--}} }
 fun schedule(key: String, label: String = key, priority: Int = 0, installer: () -> Boolean) {schedules++;lastSuccess=installer()}
}
'''
