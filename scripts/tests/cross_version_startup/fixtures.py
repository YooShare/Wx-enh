"""Small JVM fixtures. They model boundaries, not Android/DexKit/Xposed internals."""
JAVA = {
    "android/content/Context.java": '''package android.content; public class Context {}''',
    "android/content/SharedPreferences.java": '''package android.content;
public interface SharedPreferences {
 String getString(String key, String fallback); Editor edit();
 interface Editor { Editor putString(String key,String value); void apply(); }
}''',
    "android/os/Bundle.java": '''package android.os; public class Bundle {}''',
    "android/app/Activity.java": '''package android.app;
public class Activity extends android.content.Context {
 protected void onCreate(android.os.Bundle bundle) {} protected void onResume() {}
}''',
    "android/view/MenuItem.java": '''package android.view;
public interface MenuItem { interface OnMenuItemClickListener { boolean onMenuItemClick(MenuItem item); } }''',
    "android/view/View.java": '''package android.view; public class View {}''',
    "android/widget/AdapterView.java": '''package android.widget; public class AdapterView extends android.view.View {}''',
    "android/widget/BaseAdapter.java": '''package android.widget; public abstract class BaseAdapter {}''',
    "android/util/SparseArray.java": '''package android.util; public class SparseArray<T> {}''',
    "dev/yoo/utils/HLog.java": '''package dev.yoo.utils;
import java.util.*; public final class HLog {
 public static final List<String> errors = new ArrayList<>();
 public static void e(String text) { errors.add(text); }
 public static void e(String text, Throwable error) { errors.add(text+":"+error); }
}''',
    "dev/yoo/utils/KavaReflector.java": '''package dev.yoo.utils;
import java.lang.reflect.*; import java.util.*;
public final class KavaReflector {
 public static final Set<String> hidden = new HashSet<>();
 public static final Map<String,Class<?>> aliases = new HashMap<>();
 public static Class<?> loadClass(String name,ClassLoader loader) {
  if(name==null || hidden.contains(name)) return null;
  if(aliases.containsKey(name)) return aliases.get(name);
  try { return Class.forName(name,false,loader); } catch(Throwable ignored) { return null; }
 }
 public static List<Method> declaredMethods(Class<?> type) { return type==null?List.of():Arrays.asList(type.getDeclaredMethods()); }
 public static List<Field> declaredFields(Class<?> type) { return type==null?List.of():Arrays.asList(type.getDeclaredFields()); }
 public static boolean isStatic(Method m) { return Modifier.isStatic(m.getModifiers()); }
 public static boolean isStatic(Field f) { return Modifier.isStatic(f.getModifiers()); }
 public static boolean isAbstract(Method m) { return Modifier.isAbstract(m.getModifiers()); }
 public static boolean isAbstract(int flags) { return Modifier.isAbstract(flags); }
}''',
    "org/luckypray/dexkit/query/matchers/ClassMatcher.java": '''package org.luckypray.dexkit.query.matchers;
public class ClassMatcher { public String parent; public String[] strings;
 public void superClass(String value) { parent=value; }
 public void usingEqStrings(String... values) { strings=values; }
}''',
    "org/luckypray/dexkit/query/FindClass.java": '''package org.luckypray.dexkit.query;
public class FindClass { public org.luckypray.dexkit.query.matchers.ClassMatcher matcher;
 public void matcher(org.luckypray.dexkit.query.matchers.ClassMatcher value) { matcher=value; }
}''',
    "org/luckypray/dexkit/result/ClassData.java": '''package org.luckypray.dexkit.result;
public class ClassData { private final String name; public ClassData(String value) { name=value; } public String getName() { return name; } }''',
    "org/luckypray/dexkit/DexKitBridge.java": '''package org.luckypray.dexkit;
import java.util.*; import org.luckypray.dexkit.query.*; import org.luckypray.dexkit.result.*;
public class DexKitBridge {
 public final List<Class<?>> activities=new ArrayList<>(), plus=new ArrayList<>();
 public int scans; public boolean failCore, failPlus;
 public List<ClassData> findClass(FindClass query) {
  scans++;
  boolean isPlus=query.matcher.strings!=null;
  if(isPlus?failPlus:failCore) throw new IllegalStateException("injected scan failure");
  List<ClassData> result=new ArrayList<>();
  for(Class<?> type:isPlus?plus:activities) {
   if(isPlus || type.getSuperclass()!=null && type.getSuperclass().getName().equals(query.matcher.parent)) result.add(new ClassData(type.getName()));
  }
  return result;
 }
}''',
    "dev/yoo/dexkit/DexMethodCache.java": '''package dev.yoo.dexkit;
import android.content.*; import java.lang.reflect.*; import java.util.*;
public final class DexMethodCache {
 public static final DexMethodCache INSTANCE=new DexMethodCache();
 public static String runtime="com.tencent.mm|8.1.0|4000|client|apk|patch|loader-A";
 public static final Map<String,MemoryPrefs> stores=new HashMap<>();
 public static final Map<String,Method> descriptors=new HashMap<>();
 public SharedPreferences prefs(Context c,String name) { return stores.computeIfAbsent(name,x->new MemoryPrefs()); }
 public String runtimeKey(Context c,ClassLoader l) { return runtime; }
 public Method load(SharedPreferences p,String key,ClassLoader l,String name) { return descriptors.get(System.identityHashCode(p)+"|"+key+"|"+name); }
 public void save(SharedPreferences p,String key,String name,Method method) {
  if(!name.contains("v4")) throw new AssertionError("feature schema missing");
  descriptors.put(System.identityHashCode(p)+"|"+key+"|"+name,method);
 }
 public static class MemoryPrefs implements SharedPreferences {
  final Map<String,String> values=new HashMap<>();
  public String getString(String k,String f) { return values.getOrDefault(k,f); }
  public Editor edit() { return new Editor() {
   public Editor putString(String k,String v) { values.put(k,v); return this; } public void apply() {}
  }; }
 }
}''',
    "com/tencent/mm/plugin/setting/ui/setting_new/base/BaseSettingPrefUI.java": '''package com.tencent.mm.plugin.setting.ui.setting_new.base;
public abstract class BaseSettingPrefUI extends android.app.Activity {
 public void addTextOptionMenu(int id,String title,android.view.MenuItem.OnMenuItemClickListener listener) {}
}''',
    "com/tencent/mm/plugin/setting/ui/setting_new/MainSettingsUI.java": '''package com.tencent.mm.plugin.setting.ui.setting_new;
public final class MainSettingsUI extends com.tencent.mm.plugin.setting.ui.setting_new.base.BaseSettingPrefUI {}''',
}

# Kotlin fixtures let the real FeatureManager / SettingsFeature run without Android or
# a scheduler thread. The scheduler fixture records exactly what is registered and
# enforces that direct resolution/installation uses its serial gate.
KOTLIN = {
    "Fixtures.kt": '''package dev.yoo.hooks.core
import java.util.concurrent.CancellationException
class ConfigStore { fun getGlobalBoolean(key: String, fallback: Boolean) = fallback }
class EventBus { var fail: Throwable? = null; fun post(event: Any) { fail?.let { throw it } } }
class FeatureContext {
 val bus = EventBus()
 fun eventBus() = bus
 fun configStore() = ConfigStore()
 fun hostContext(): Any = this
 fun hostClassLoader(): ClassLoader = javaClass.classLoader
 fun dexKitBridge(): Any = this
}
object DexInstallScheduler {
 enum class Stage { EARLY, BRIDGE, WARMUP }
 data class Task(val key: String, val stage: Stage, val installer: () -> Boolean)
 val tasks=linkedMapOf<String,Task>(); val installed=mutableSetOf<String>()
 var inGate=false; var ready=0
 fun runDexKitTask(task: Runnable) { val previous=inGate; inGate=true; try { task.run() } finally { inGate=previous } }
 fun markInstalled(key: String) { installed+=key }
 fun schedule(key: String,label: String=key,stage: Stage=Stage.BRIDGE,priority: Int=0,installer: () -> Boolean) {
  tasks[key]=Task(key,stage,installer)
 }
 fun markDexBridgeReady() { ready++ }
 fun cancelAll() { tasks.clear() }
 fun reset() { tasks.clear(); installed.clear(); inGate=false; ready=0 }
 fun retry(key: String): Boolean { var ok=false; runDexKitTask { ok=tasks.getValue(key).installer() }; if(ok) installed+=key; return ok }
}
class HookRegistry private constructor() {
 var generation=0L
 fun installationGeneration()=generation
 fun unhookAll() { generation++ }
 companion object { private val instance=HookRegistry(); @JvmStatic fun get()=instance }
}
''',
    "Events.kt": '''package dev.yoo.event
object Events { data class FeatureInstalled(val name: String) }
''',
    "Projection.kt": '''package dev.yoo.hooks.items.conversationgroup
object ConversationGroupHomeProjection { fun resetAfterUnhookAll() {} }
''',
    "HLog.kt": '''package dev.yoo.utils
object HLog { val errors=mutableListOf<String>(); @JvmStatic fun e(text: String,error: Throwable) { errors+="$text:$error" } }
''',
    "SettingsDexFinder.kt": '''package dev.yoo.dexkit
import dev.yoo.hooks.core.DexInstallScheduler
class SettingsDexFinder(bridge: Any,loader: ClassLoader,context: Any) {
 fun resolveCore(): Boolean { check(DexInstallScheduler.inGate); coreCalls++; coreError?.let { throw it }; return coreReady }
 fun resolvePlusMenu(): Boolean { check(DexInstallScheduler.inGate); plusCalls++; plusError?.let { throw it }; return plusReady }
 companion object {
  var coreReady=true; var plusReady=true; var coreError: Throwable?=null; var plusError: Throwable?=null
  var coreCalls=0; var plusCalls=0
  fun reset() { coreReady=true; plusReady=true; coreError=null; plusError=null; coreCalls=0; plusCalls=0 }
 }
}
''',
    "SettingsInjector.kt": '''package dev.yoo.hooks.api.ui
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.dexkit.SettingsDexFinder
import dev.yoo.hooks.items.settings.SettingsEntrySettings
class SettingsInjector(context: Any,loader: ClassLoader,finder: SettingsDexFinder,settings: SettingsEntrySettings) {
 fun hookSettingsTopBar(): Boolean { check(DexInstallScheduler.inGate); coreCalls++; coreError?.let { throw it }; return coreOk }
 fun hookPlusMenu(): Boolean { check(DexInstallScheduler.inGate); plusCalls++; plusError?.let { throw it }; return plusOk }
 companion object {
  var coreOk=true; var plusOk=true; var coreError: Throwable?=null; var plusError: Throwable?=null
  var coreCalls=0; var plusCalls=0
  fun reset() { coreOk=true; plusOk=true; coreError=null; plusError=null; coreCalls=0; plusCalls=0 }
 }
}
''',
    "SettingsEntrySettings.kt": '''package dev.yoo.hooks.items.settings
class SettingsEntrySettings(context: Any)
''',
    "FeatureSettingsProvider.kt": '''package dev.yoo.ui
interface FeatureSettingsProvider {
 fun featureId(): String; fun title(): String; fun subtitle(): String; fun category(): String
 companion object { const val CATEGORY_PRACTICAL="practical" }
}
''',
}
