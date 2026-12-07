#!/usr/bin/env python3
"""Offline wrapper contracts: real Java contract/listener and extracted production repair.

No Gradle, network, APK execution, Android process, real preferences or device access.
Only a TemporaryDirectory is written. JAVA/JAVAC accept executable-plus-arguments.
Production WeChatHostProfile, DatabaseWrapperContract and CapabilityResolutionPolicy
compile unchanged; wrapper repair and per-capability gate methods are extracted unchanged
from DexFinder. Snapshot I/O, readiness cases for other capabilities, anchored DexKit query
results, preferences, Android clock/looper, owner-lane/deferred scheduling and KavaReflector
are counted boundaries.
The real WeChatDatabaseListenerApi also compiles
unchanged, against Java Android/Xposed/DatabaseChange boundary fixtures; the production
Kotlin DatabaseChange model, ART hooks and complete Android lifecycle are NOT executed.
Static ordering guards do not claim to execute the surrounding Android/Kotlin methods.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import shlex
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA_ROOT = ROOT / 'app/src/main/java'


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def braced(text, opening):
    """Return one brace-delimited Java/Kotlin block, ignoring literals/comments."""
    require(text[opening] == '{', 'Expected opening brace')
    depth, state, escaped, i = 0, 'code', False, opening
    while i < len(text):
        c, following = text[i], text[i:i + 2]
        if state == 'line':
            if c == '\n':
                state = 'code'
        elif state == 'block':
            if following == '*/':
                state = 'code'
                i += 1
        elif state in ('"', "'"):
            if escaped:
                escaped = False
            elif c == '\\':
                escaped = True
            elif c == state:
                state = 'code'
        elif following == '//':
            state = 'line'
            i += 1
        elif following == '/*':
            state = 'block'
            i += 1
        elif c in ('"', "'"):
            state = c
        elif c == '{':
            depth += 1
        elif c == '}':
            depth -= 1
            if depth == 0:
                return text[opening:i + 1]
        i += 1
    raise AssertionError('Unterminated source block')


def method(text, declaration):
    require(text.count(declaration) == 1, 'Unique production declaration: ' + declaration)
    begin = text.index(declaration)
    opening = text.index('{', begin)
    return text[begin:opening] + braced(text, opening)


def source_guards(sources):
    finder = sources['finder']
    database = method(finder, 'public void resolveDatabaseApi()')
    prefix = database[:database.index('try {')]
    require(prefix.index('ensureSnapshotLoaded("resolveDatabaseApi")')
            < prefix.index('resolveDatabaseWrapperApi()'),
            'Database calls must use their own capability gate and then repair the wrapper')
    require('if (snapshotLoaded) return;' not in database,
            'A global snapshot must not skip missing database members')
    all_method = method(finder, 'public synchronized void resolveAll()')
    require('if (!cacheLoadAttempted) loadCache();' in all_method
            and not re.search(r'if\s*\(\s*loadCache\(\)\s*\)', all_method),
            'Cache restoration must not become a global all-capabilities early return')
    require(all_method.index('loadCache();')
            < all_method.index('resolveCapability("resolveDatabaseApi", this::resolveDatabaseApi);')
            < all_method.index('resolveCapability("resolveMessageClearApi", this::resolveMessageClearApi);')
            < all_method.index('resolvedAll = true;'),
            'Database must be independently attempted before later siblings and scan completion')
    begin = method(finder, 'private boolean beginCapability(String capability)')
    require('isCapabilityReady(capability)' in begin and 'resolutionPolicy.tryAcquire(capability,' in begin
            and 'resolvedAll' not in begin and 'cache.complete' not in begin,
            'Capability readiness and retry budget must not depend on the global scan-complete bit')
    resolve = method(finder, 'private void resolveCapability(String capability, Runnable resolver)')
    require('throwIfCancelled(failure);' in resolve and 'resolutionPolicy.fail(capability);' in resolve
            and 'resolutionPolicy.complete(capability, isCapabilityReady(capability));' in resolve,
            'Each resolver must isolate failure, propagate cancellation and report its actual readiness')
    ready = method(finder, 'private boolean isCapabilityReady(String capability)')
    require('case "resolveDatabaseApi": return coreStorageGetter != null && configStorageClass != null && sqliteDbWrapperClass != null;' in ready
            and 'case "resolveDatabaseWrapperApi": return dev.yoo.compat.DatabaseWrapperContract.acceptsShape(sqliteDbWrapperClass);' in ready,
            'Database readiness must validate its own complete member set and wrapper shape')
    api_install = method(sources['api'], 'public void install(FeatureContext context)')
    require(api_install.index('installers.put("databaseWrapper", checked(context.dexFinder()::resolveDatabaseWrapperApi,')
            < api_install.index('installers.put("databaseChanges", checked(databaseListenerApi::install, databaseListenerApi::isOperational))')
            < api_install.index('installers.forEach(this::installApiHook)'),
            'Initial independently guarded database listener install must follow wrapper repair')
    require('installers.put("databaseResolve",' in api_install
            and 'if (!databaseApi.isAvailable()) context.dexFinder().resolveDatabaseApi();' in api_install
            and 'return databaseApi.isAvailable();' in api_install,
            'Missing database capability must retain its own result-checked bounded repair task')
    scheduling = method(sources['input'], 'private fun scheduleStatistics()')
    require('DexInstallScheduler.schedule(' in scheduling and 'DexInstallScheduler.Stage.WARMUP' in scheduling,
            'Input statistics must use shared WARMUP scheduler')
    install = method(sources['input'], 'private fun installStatistics(): Boolean')
    require('if (statisticsInstalled) return true' in install,
            'Statistics subscription must be idempotent')
    require(install.index('runtime?.installStatistics() ?: return false')
            < install.index('trackSubscription(subscription)')
            < install.index('statisticsInstalled = true') < install.rindex('return true'),
            'Failed statistics install must not publish subscription/installed flag')
    require('&& !hookedWrapperInsertMethods.isEmpty()' in sources['listener'],
            'Do not weaken the actual-wrapper-insert readiness requirement')
    repair = method(finder, 'public synchronized void resolveDatabaseWrapperApi()')
    exact = repair[:repair.index('if (ensureSnapshotLoaded("resolveDatabaseWrapperApi")) return;')]
    require('dexKit.' not in exact and 'KavaReflector.loadClass(name, classLoader)' in exact,
            'Verified exact-profile wrapper repair must remain reflection-only before the scan gate')
    require('mkClassUsingStrings("MicroMsg.SqliteDB", "sql is null ")' in repair
            and 'DatabaseWrapperContract.acceptsShape(candidate)' in repair
            and 'if (unique != null && unique != candidate)' in repair,
            'Dynamic wrapper repair must require native anchors, mutation shape and uniqueness')
    return repair


STUBS = {
    'android/content/ContentValues.java': r'''package android.content;
import java.util.HashMap;
public class ContentValues {
 private final HashMap<String,Object> values = new HashMap<>();
 public ContentValues() {}
 public ContentValues(ContentValues other) { values.putAll(other.values); }
 public void put(String key, String value) { values.put(key,value); }
 public void put(String key, Long value) { values.put(key,value); }
 public void put(String key, Integer value) { values.put(key,value); }
 public boolean containsKey(String key) { return values.containsKey(key); }
 public Object get(String key) { return values.get(key); }
 public String getAsString(String key) { Object value=get(key); return value==null?null:value.toString(); }
 public byte[] getAsByteArray(String key) { return (byte[])get(key); }
}''',
    'android/content/SharedPreferences.java': r'''package android.content;
public interface SharedPreferences {
 Editor edit();
 interface Editor { Editor putString(String key,String value); void apply(); }
}''',
    'android/database/Cursor.java': 'package android.database; public interface Cursor {}',
    'android/os/Looper.java': r'''package android.os;
public final class Looper {
 private static final Looper MAIN=new Looper(); public static boolean onMain;
 public static Looper getMainLooper(){return MAIN;}
 public static Looper myLooper(){return onMain?MAIN:null;}
}''',
    'android/os/SystemClock.java': r'''package android.os;
public final class SystemClock { public static long now=1000L; public static long elapsedRealtime(){return now;} }''',
    'dev/yoo/hooks/core/DexInstallScheduler.java': r'''package dev.yoo.hooks.core;
/** This suite runs extracted repairs in the owner lane; off-lane scheduling has a separate regression. */
public final class DexInstallScheduler { public static boolean isInDexKitTask(){return true;} }''',
    'org/luckypray/dexkit/result/ClassData.java': r'''package org.luckypray.dexkit.result;
public final class ClassData { private final String name; public ClassData(String name){this.name=name;} public String getName(){return name;} }''',
    'fixtures/DexKitBoundary.java': r'''package fixtures;
import java.util.*; import org.luckypray.dexkit.result.ClassData;
/** Synthetic anchored query output only; no APK/native DexKit engine executes. */
public final class DexKitBoundary {
 public int queries; public Throwable failure; public final List<ClassData> candidates=new ArrayList<>();
 public List<ClassData> findClass(List<String> anchors) {
  queries++;
  if(!anchors.equals(Arrays.asList("MicroMsg.SqliteDB","sql is null ")))throw new AssertionError("Native wrapper anchors changed");
  if(failure!=null)DexKitBoundary.<RuntimeException>raise(failure);
  return new ArrayList<>(candidates);
 }
 public void candidates(String... names){candidates.clear();for(String name:names)candidates.add(new ClassData(name));}
 @SuppressWarnings("unchecked") private static <T extends Throwable> void raise(Throwable failure)throws T{throw (T)failure;}
}''',
    'android/text/TextUtils.java': r'''package android.text;
public final class TextUtils {
 public static boolean isEmpty(CharSequence value) { return value==null || value.length()==0; }
}''',
    'dev/yoo/utils/KavaReflector.java': r'''package dev.yoo.utils;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
public final class KavaReflector {
 public static int loads, scans;
 public static Class<?> loadClass(String name,ClassLoader loader) {
  loads++;
  try { return Class.forName(name,false,loader); } catch(Throwable missing) { return null; }
 }
 public static List<Method> declaredMethods(Class<?> owner) {
  scans++;
  return Arrays.asList(owner.getDeclaredMethods());
 }
}''',
    'dev/yoo/utils/HLog.java': r'''package dev.yoo.utils;
public final class HLog {
 public static int errors;
 public static void e(String message) { errors++; }
 public static void e(String message,Throwable failure) { errors++; }
}''',
    'fixtures/MemoryPreferences.java': r'''package fixtures;
import android.content.SharedPreferences;
import java.util.LinkedHashMap;
import java.util.Map;
public final class MemoryPreferences implements SharedPreferences {
 public final Map<String,String> values = new LinkedHashMap<>();
 public int edits, puts, applies;
 public Editor edit() {
  edits++;
  return new Editor() {
   private final Map<String,String> pending = new LinkedHashMap<>();
   public Editor putString(String key,String value) { puts++; pending.put(key,value); return this; }
   public void apply() { applies++; values.putAll(pending); }
  };
 }
}''',
    'dev/yoo/compat/xposed/callbacks/XCallback.java': r'''package dev.yoo.compat.xposed.callbacks;
public class XCallback { public static final int PRIORITY_LOWEST=-10000; }''',
    'dev/yoo/compat/xposed/XC_MethodHook.java': r'''package dev.yoo.compat.xposed;
public class XC_MethodHook {
 public XC_MethodHook(int priority) {}
 protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}
 protected void afterHookedMethod(MethodHookParam param) throws Throwable {}
 public final void fireBefore(MethodHookParam param) throws Throwable { beforeHookedMethod(param); }
 public final void fireAfter(MethodHookParam param) throws Throwable { afterHookedMethod(param); }
 public static final class MethodHookParam {
  public Object thisObject;
  public Object[] args;
  private Object result;
  public Object getResult() { return result; }
  public void setResult(Object value) { result=value; }
 }
}''',
    'dev/yoo/hooks/core/HookRegistry.java': r'''package dev.yoo.hooks.core;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import dev.yoo.compat.xposed.XC_MethodHook;
public final class HookRegistry {
 private static final HookRegistry INSTANCE = new HookRegistry();
 public final Map<Method,XC_MethodHook> hooks = new LinkedHashMap<>();
 public static HookRegistry get() { return INSTANCE; }
 public void hook(Method method,XC_MethodHook callback) {
  if(hooks.putIfAbsent(method,callback)!=null) throw new AssertionError("Duplicate native hook "+method);
 }
 public void clear() { hooks.clear(); }
}''',
    'dev/yoo/hooks/api/model/DatabaseChange.java': r'''package dev.yoo.hooks.api.model;
// Java MODEL BOUNDARY fixture; the production Kotlin model is not compiled here.
import android.content.ContentValues;
public final class DatabaseChange {
 public static final String INSERT="insert", UPDATE="update", DELETE="delete";
 public final String operation,table,nullColumnHack,whereClause,methodName;
 public final ContentValues values;
 public final String[] whereArgs;
 public final long result;
 public DatabaseChange(String operation,String table,String nullColumnHack,ContentValues values,
                       String whereClause,String[] whereArgs,long result,String methodName) {
  this.operation=operation; this.table=table; this.nullColumnHack=nullColumnHack;
  this.values=values==null?null:new ContentValues(values);
  this.whereClause=whereClause; this.whereArgs=whereArgs==null?null:whereArgs.clone();
  this.result=result; this.methodName=methodName;
 }
 public boolean isInsert() { return INSERT.equals(operation); }
 public boolean isUpdate() { return UPDATE.equals(operation); }
 public boolean isDelete() { return DELETE.equals(operation); }
}''',
}


SUITE = r'''package fixtures;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import android.content.ContentValues;
import dev.yoo.compat.DatabaseWrapperContract;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.compat.xposed.XC_MethodHook;
import dev.yoo.compat.xposed.XC_MethodHook.MethodHookParam;
import dev.yoo.dexkit.DexFinder;
import dev.yoo.hooks.api.model.DatabaseChange;
import dev.yoo.hooks.api.runtime.WeChatDatabaseListenerApi;
import dev.yoo.hooks.core.HookRegistry;
import dev.yoo.utils.KavaReflector;
public final class WrapperSuite {
 private static int checks;
 private static void check(boolean condition,String message) {
  checks++; if(!condition) throw new AssertionError(message);
 }
 private static URLClassLoader loader(String path) throws Exception {
  return new URLClassLoader(new URL[]{Path.of(path).toUri().toURL()},WrapperSuite.class.getClassLoader());
 }
 private static Method insert(Class<?> owner) throws Exception {
  return owner.getDeclaredMethod("l",String.class,String.class,ContentValues.class);
 }
 private static Method update(Class<?> owner,boolean newer) throws Exception {
  return owner.getDeclaredMethod(newer?"p":"q",String.class,ContentValues.class,String.class,String[].class);
 }
 private static MethodHookParam before(Method method,Object receiver,Object[] args) throws Throwable {
  XC_MethodHook callback=HookRegistry.get().hooks.get(method);
  check(callback!=null,"Actual production listener registered "+method);
  MethodHookParam param=new MethodHookParam(); param.thisObject=receiver; param.args=args;
  callback.fireBefore(param); return param;
 }
 private static void after(Method method,MethodHookParam param,Object result) throws Throwable {
  param.setResult(result); HookRegistry.get().hooks.get(method).fireAfter(param);
 }
 private static void listener(DexFinder finder,Class<?> owner,boolean newer) throws Throwable {
  HookRegistry.get().clear();
  Class<?> saved=finder.sqliteDbWrapperClass;
  finder.sqliteDbWrapperClass=null;
  WeChatDatabaseListenerApi api=new WeChatDatabaseListenerApi(finder,finder.loader(),message -> {});
  api.install();
  check(api.hookedMethodCount()==31,"Synthetic 31 bottom-layer hooks installed");
  check(!api.isOperational() && !api.isInstalled(),"31 lower hooks without wrapper must remain not-ready");
  check(api.hookedWrapperMutationMethodCount()==0 && api.hookedWrapperInsertMethodCount()==0,
        "Lower-layer hooks are not counted as wrapper hooks");
  finder.sqliteDbWrapperClass=saved;
  api.install();
  check(api.isInstalled() && api.isOperational(),"Late wrapper installation becomes operational");
  check(api.hookedWrapperInsertMethodCount()==3,"All three real-signature wrapper insert methods hook");
  check(api.hookedWrapperMutationMethodCount()==5,"Three insert, one update and one delete wrapper hooks");
  check(api.hookedMethodCount()==36,"Late installation adds five wrapper hooks, not lower duplicates");
  int installed=HookRegistry.get().hooks.size(); api.install();
  check(HookRegistry.get().hooks.size()==installed,"Operational listener install is idempotent");
  List<DatabaseChange> events=new ArrayList<>(); api.subscribe(events::add);
  ContentValues values=new ContentValues(); values.put("msgId",11L); values.put("isSend",1);
  Object receiver=owner.getDeclaredConstructor().newInstance();
  Method outer=insert(owner);
  Method middle=Class.forName("com.tencent.wcdb.database.SQLiteDatabase").getMethod(
      "insert",String.class,String.class,ContentValues.class);
  Method inner=Class.forName("android.database.sqlite.SQLiteDatabase").getMethod(
      "insert",String.class,String.class,ContentValues.class);
  Object[] args={"message",null,values};
  for(int n=0;n<2;n++) {
   MethodHookParam p1=before(outer,receiver,args), p2=before(middle,null,args), p3=before(inner,null,args);
   after(inner,p3,11L); after(middle,p2,11L); after(outer,p1,11L);
   check(events.size()==n+1,"Nested wrapper/WCDB/SQLite produces exactly one callback per operation");
  }
  check(events.get(0).isInsert() && "l".equals(events.get(0).methodName),"Outermost wrapper owns insertion event");
  Method changed=update(owner,newer);
  MethodHookParam p=before(changed,receiver,new Object[]{"message",values,"msgId=?",new String[]{"11"}});
  after(changed,p,1);
  check(events.size()==3 && events.get(2).isUpdate(),"Update remains update, not a new-message insertion");
  p=before(outer,receiver,args); after(outer,p,-1L);
  p=before(changed,receiver,new Object[]{"message",values,"msgId=?",new String[]{"11"}}); after(changed,p,0);
  check(events.size()==3,"Failed insert and zero-row update produce no callbacks");
 }
 private static void positive(String path,WeChatHostProfile profile,WeChatHostProfile other) throws Throwable {
  try(URLClassLoader loader=loader(path)) {
   String name=DatabaseWrapperContract.className(profile);
   Class<?> owner=loader.loadClass(name);
   check(owner.getClassLoader()==loader,"Fixture shape is isolated, not inherited from parent classpath");
   check(DatabaseWrapperContract.accepts(owner,profile),"Exact profile accepts its verified wrapper shape");
   check(DatabaseWrapperContract.acceptsShape(owner),"Verified wrapper also passes name-independent mutation shape");
   check(!DatabaseWrapperContract.accepts(owner,other),"Other host profile rejects wrapper owner");
   check(!DatabaseWrapperContract.accepts(String.class,profile),"Wrong owner rejected");
   check(!DatabaseWrapperContract.acceptsShape(String.class),"Wrong mutation shape rejected independently of owner map");
   check(!DatabaseWrapperContract.accepts(owner,null),"Unknown host rejected by exact-profile contract");
   check(!DatabaseWrapperContract.accepts(null,profile),"Null wrapper rejected");
   check(!DatabaseWrapperContract.acceptsShape(null),"Null mutation shape rejected");
   // A global-complete bit and old sharedprofile key are boundary inputs, not a real cache loader.
   MemoryPreferences prefs=new MemoryPreferences();
   prefs.values.put("sqliteDbWrapperClass",""); prefs.values.put("cache.snapshot.version","2");
   prefs.values.put("cache.complete","true");
   prefs.values.put("cache.key","com.tencent.mm|"+profile.versionName+"|"+profile.versionCode+"|cv|tinker|patch|123|sharedprofile");
   DexFinder finder=new DexFinder(profile,loader,prefs); finder.resolvedAll=true;
   int loads=KavaReflector.loads;
   finder.resolveDatabaseWrapperApi();
   check(finder.sqliteDbWrapperClass==owner,"Empty old wrapper repairs even when all-complete=true");
   check(KavaReflector.loads==loads+1,"Repair loads exact wrapper once");
   check(finder.dexKit.queries==0 && !finder.cacheLoadAttempted,
         "Exact-profile repair does not start DexKit or capability snapshot work");
   check(finder.putCalls==0 && prefs.edits==0 && prefs.puts==0 && prefs.applies==0,
         "Exact-profile repair binds memory without unrelated snapshot writes");
   check(prefs.values.get("cache.key").endsWith("sharedprofile"),"Repair does not rewrite unrelated cache identity");
   loads=KavaReflector.loads; finder.resolveDatabaseWrapperApi();
   check(KavaReflector.loads==loads && finder.putCalls==0 && prefs.applies==0,
         "Ready wrapper does not reload class or resave preferences");
   finder.sqliteDbWrapperClass=String.class; finder.resolveDatabaseWrapperApi();
   check(finder.sqliteDbWrapperClass==owner && prefs.applies==0 && finder.dexKit.queries==0,
         "Wrong cached class repairs to exact host wrapper without a shared scan");
   DexFinder noPrefs=new DexFinder(profile,loader,null); noPrefs.resolveDatabaseWrapperApi();
   check(noPrefs.sqliteDbWrapperClass==owner && noPrefs.putCalls==0,"No preferences still binds in-memory wrapper");
   listener(finder,owner,profile==WeChatHostProfile.WX_8080);
   System.out.println("PASS "+profile.versionName+": contract, extracted repair, actual listener and nested callbacks");
  }
 }
 private static void dynamic(String path) throws Throwable {
  try(URLClassLoader loader=loader(path)) {
   Class<?> owner=loader.loadClass("synthetic.wrapper.One");
   check(DatabaseWrapperContract.acceptsShape(owner),"Dynamic owner passes verified mutation shape");
   check(!DatabaseWrapperContract.accepts(owner,WeChatHostProfile.WX_8078)
         && !DatabaseWrapperContract.accepts(owner,WeChatHostProfile.WX_8080)
         && !DatabaseWrapperContract.accepts(owner,null),"Shape admission does not weaken exact owner/profile contract");
   MemoryPreferences prefs=new MemoryPreferences();prefs.values.put("sibling","unchanged");
   prefs.values.put("cache.key","synthetic-current-runtime");
   DexFinder finder=new DexFinder(null,loader,prefs);finder.resolvedAll=true;
   // Execute the extracted production per-capability guards with the real policy.
   for(int i=0;i<3;i++) {
    android.os.SystemClock.now+=100L;
    finder.runCapability("failedSibling",()->{throw new IllegalStateException("synthetic sibling");});
   }
   finder.dexKit.candidates("synthetic.wrapper.One");
   finder.runCapability("resolveDatabaseWrapperApi",finder::resolveDatabaseWrapperApi);
   check(finder.sqliteDbWrapperClass==owner && finder.dexKit.queries==1,
         "Failed sibling and global scan-complete bit cannot block missing wrapper capability");
   check(finder.cacheLoads==1,"Capability helpers restore a snapshot once, without assuming completeness");
   check(finder.resolutionPolicy.snapshot().get("failedSibling")==dev.yoo.compat.CapabilityResolutionPolicy.State.FAILED
         && finder.resolutionPolicy.snapshot().get("resolveDatabaseWrapperApi")==dev.yoo.compat.CapabilityResolutionPolicy.State.READY,
         "Independent capability outcomes preserve sibling failure and actual wrapper readiness");
   check(finder.putCalls==1 && prefs.edits==1 && prefs.puts==1 && prefs.applies==1,
         "Successful unique dynamic repair saves exactly one class descriptor");
   check(owner.getName().equals(prefs.values.get("sqliteDbWrapperClass")),"Only successful dynamic class descriptor cached");
   check("unchanged".equals(prefs.values.get("sibling")) && "synthetic-current-runtime".equals(prefs.values.get("cache.key")),
         "Dynamic repair preserves sibling cache entries and runtime identity");
   int loads=KavaReflector.loads;finder.resolveDatabaseWrapperApi();
   finder.runCapability("resolveDatabaseWrapperApi",finder::resolveDatabaseWrapperApi);
   check(KavaReflector.loads==loads && finder.dexKit.queries==1 && prefs.applies==1,
         "Ready dynamic wrapper revalidates without repeated query, loading or cache write");
   MemoryPreferences ambiguousPrefs=new MemoryPreferences();DexFinder ambiguous=new DexFinder(null,loader,ambiguousPrefs);
   ambiguous.dexKit.candidates("synthetic.wrapper.One","synthetic.wrapper.Two");
   ambiguous.runCapability("resolveDatabaseWrapperApi",ambiguous::resolveDatabaseWrapperApi);
   check(ambiguous.sqliteDbWrapperClass==null && ambiguous.putCalls==0 && ambiguousPrefs.edits==0,
         "Two shape-valid anchored candidates never publish or cache a guessed wrapper");
   DexFinder missing=new DexFinder(null,loader,new MemoryPreferences());missing.resolvedAll=true;
   for(int i=0;i<4;i++) {
    android.os.SystemClock.now+=100L;
    missing.runCapability("resolveDatabaseWrapperApi",missing::resolveDatabaseWrapperApi);
   }
   check(missing.dexKit.queries==3 && missing.sqliteDbWrapperClass==null,
         "Missing wrapper receives only its own bounded retry budget");
   check(missing.resolutionPolicy.snapshot().get("resolveDatabaseWrapperApi")==dev.yoo.compat.CapabilityResolutionPolicy.State.NO_MATCH,
         "Exhausted wrapper is no-match, never falsely ready");
   final int[] later={0};missing.runCapability("laterSibling",()->later[0]++);
   check(later[0]==1,"Exhausted wrapper budget leaves later capability runnable");
   DexFinder onMain=new DexFinder(null,loader,new MemoryPreferences());onMain.dexKit.candidates("synthetic.wrapper.One");
   android.os.Looper.onMain=true;
   try {onMain.resolveDatabaseWrapperApi();} finally {android.os.Looper.onMain=false;}
   check(onMain.dexKit.queries==0 && onMain.sqliteDbWrapperClass==null,"UI callback does not start dynamic DexKit scan");
   DexFinder cancelled=new DexFinder(null,loader,new MemoryPreferences());
   java.util.concurrent.CancellationException original=new java.util.concurrent.CancellationException("wrapper cancelled");
   cancelled.dexKit.failure=new java.lang.reflect.InvocationTargetException(original);
   try {cancelled.runCapability("resolveDatabaseWrapperApi",cancelled::resolveDatabaseWrapperApi);
    throw new AssertionError("Wrapper cancellation swallowed");
   } catch(java.util.concurrent.CancellationException failure) {check(failure==original,"Wrapped wrapper cancellation preserves original exception");}
   check(cancelled.sqliteDbWrapperClass==null && cancelled.putCalls==0,"Cancelled query never publishes or caches wrapper");
   System.out.println("PASS dynamic wrapper: anchors, unique mutation shape, independent policy budgets, main-thread gate and cancellation");
  }
 }
 public static void main(String[] args) throws Throwable {
  check(args.length==10,"Both independent positive roots, seven negative shapes and dynamic roots supplied");
  check("kh5.b0".equals(DatabaseWrapperContract.className(WeChatHostProfile.WX_8078)),"78 exact owner map");
  check("ai5.d0".equals(DatabaseWrapperContract.className(WeChatHostProfile.WX_8080)),"80 exact owner map");
  check(DatabaseWrapperContract.className(null)==null,"Unknown host has no fallback owner");
  positive(args[0],WeChatHostProfile.WX_8078,WeChatHostProfile.WX_8080);
  positive(args[1],WeChatHostProfile.WX_8080,WeChatHostProfile.WX_8078);
  for(int i=2;i<args.length-1;i++) {
   try(URLClassLoader loader=loader(args[i])) {
    Class<?> candidate=loader.loadClass("ai5.d0");
    check(!DatabaseWrapperContract.accepts(candidate,WeChatHostProfile.WX_8080),"Invalid exact-owner shape rejected: "+args[i]);
    check(!DatabaseWrapperContract.acceptsShape(candidate),"Invalid name-independent shape rejected: "+args[i]);
    MemoryPreferences prefs=new MemoryPreferences();
    DexFinder finder=new DexFinder(WeChatHostProfile.WX_8080,loader,prefs); finder.resolvedAll=true;
    finder.dexKit.candidates("ai5.d0");
    finder.resolveDatabaseWrapperApi();
    check(finder.dexKit.queries==1,"Missing per-capability shape is scanned despite complete global snapshot");
    check(finder.sqliteDbWrapperClass==null && finder.putCalls==0 && prefs.edits==0 && prefs.applies==0,
          "Invalid descriptor never published or saved: "+args[i]);
   }
  }
  dynamic(args[args.length-1]);
  try(URLClassLoader empty=loader(Path.of(args[0]).resolve("missing-root").toString())) {
   MemoryPreferences prefs=new MemoryPreferences();
   DexFinder missing=new DexFinder(WeChatHostProfile.WX_8080,empty,prefs);
   missing.resolveDatabaseWrapperApi();
   check(missing.sqliteDbWrapperClass==null && missing.putCalls==0 && prefs.edits==0,
         "Unavailable exact class does not write cache");
   DexFinder unknown=new DexFinder(null,empty,prefs); int loads=KavaReflector.loads;
   unknown.resolveDatabaseWrapperApi();
   check(unknown.sqliteDbWrapperClass==null && KavaReflector.loads==loads && prefs.edits==0,
         "Unknown host with no anchored candidate performs no guessed owner load or save");
   check(unknown.dexKit.queries==1,"Unknown host can scan its own wrapper capability without a profile fallback");
  }
  System.out.println("Database wrapper contracts fully executed: "+checks+" checks; skipped=0");
  System.out.println("BOUNDARIES: JVM reflection/cache/Android/Xposed/model fixtures; no ART, APK, production Kotlin model or full lifecycle execution");
 }
}
'''


def backend(package, extra=False):
    # Synthetic lower-layer overload inventory: 10 + 10 + 11 = 31 real listener matches.
    methods = '''
 public long insert(String t,String n,ContentValues v){return 1;}
 public long insertWithOnConflict(String t,String n,ContentValues v,int c){return 1;}
 public long replace(String t,String n,ContentValues v){return 1;}
 public long replaceOrThrow(String t,String n,ContentValues v){return 1;}
 public int update(String t,ContentValues v,String w,String[] a){return 1;}
 public int updateWithOnConflict(String t,ContentValues v,String w,String[] a,int c){return 1;}
 public int delete(String t,String w,String[] a){return 1;}
 public Cursor rawQuery(String s,String[] a){return null;}
 public Cursor rawQuery(String s,String[] a,Object signal){return null;}
 public Cursor rawQueryWithFactory(Object factory,String s,String[] a,String e){return null;}
'''
    if extra:
        methods += 'public long insert(String t,ContentValues v){return 1;}\n'
    return ('package ' + package + ';\nimport android.content.ContentValues;\n'
            'import android.database.Cursor;\npublic class SQLiteDatabase {\n' + methods + '}\n')


def shape(package, name, newer, variant='valid'):
    insert = 'public long l(String t,String n,ContentValues v){return 1;}'
    update = 'public int ' + ('p' if newer else 'q') + '(String t,ContentValues v,String w,String[] a){return 1;}'
    heading = 'public class '
    if variant == 'wrong_insert_return':
        insert = insert.replace('long l', 'int l')
    elif variant == 'static_insert':
        insert = insert.replace('public long', 'public static long')
    elif variant == 'static_update':
        update = update.replace('public int', 'public static int')
    elif variant == 'wrong_update_return':
        update = update.replace('public int', 'public long')
    elif variant == 'wrong_parameter':
        insert = insert.replace('ContentValues v', 'Object v')
    elif variant == 'abstract_owner':
        heading = 'public abstract class '
        insert = 'public abstract long l(String t,String n,ContentValues v);'
    elif variant == 'interface_owner':
        heading = 'public interface '
        insert = 'long l(String t,String n,ContentValues v);'
        update = 'int p(String t,ContentValues v,String w,String[] a);'
    elif variant != 'valid':
        raise AssertionError('Unknown fixture variant ' + variant)
    # Invalid fixtures deliberately contain no alternate valid insert/update methods.
    others = ''
    if variant == 'valid':
        others = ('public long m(String t,String n,ContentValues v){return 1;}\n'
                  'public long ' + ('v' if newer else 'w') + '(String t,String n,ContentValues v){return 1;}\n'
                  'public int delete(String t,String w,String[] a){return 1;}\n')
    return ('package ' + package + ';\nimport android.content.ContentValues;\n' + heading
            + name + ' {\n' + insert + '\n' + update + '\n' + others + '}\n')


def write_source(directory, relative, content):
    target = directory / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content + '\n', encoding='utf-8')
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java', default=os.environ.get('JAVA', 'java'))
    parser.add_argument('--javac', default=os.environ.get('JAVAC', 'javac'))
    parser.add_argument('--timeout', type=int, default=120, help='Timeout per child JVM, seconds')
    args = parser.parse_args()
    require(args.timeout > 0, '--timeout must be positive')
    paths = {
        'profile': JAVA_ROOT / 'dev/yoo/compat/WeChatHostProfile.java',
        'contract': JAVA_ROOT / 'dev/yoo/compat/DatabaseWrapperContract.java',
        'policy': JAVA_ROOT / 'dev/yoo/compat/CapabilityResolutionPolicy.java',
        'finder': JAVA_ROOT / 'dev/yoo/dexkit/DexFinder.java',
        'listener': JAVA_ROOT / 'dev/yoo/hooks/api/runtime/WeChatDatabaseListenerApi.java',
        'model': JAVA_ROOT / 'dev/yoo/hooks/api/model/DatabaseChange.kt',
        'api': JAVA_ROOT / 'dev/yoo/hooks/api/core/WechatApiFeature.java',
        'input': JAVA_ROOT / 'dev/yoo/feature/input/InputHintFeature.kt',
    }
    sources = {key: path.read_text(encoding='utf-8') for key, path in paths.items()}
    repair = source_guards(sources)
    capability_helpers = '\n'.join(method(sources['finder'], declaration) for declaration in (
        'private boolean ensureSnapshotLoaded(String capability)',
        'private boolean beginCapability(String capability)',
        'private void resolveCapability(String capability, Runnable resolver)',
        'private static void throwIfCancelled(Throwable failure)',
    ))
    print('PASS source-order guards: per-capability cache repair, independent DB guards, shared WARMUP statistics; static checks only', flush=True)
    print(json.dumps({'production_sha256': {key: hashlib.sha256(value.encode()).hexdigest()
                                          for key, value in sources.items()},
                      'extracted_repair_sha256': hashlib.sha256(repair.encode()).hexdigest(),
                      'extracted_capability_helpers_sha256': hashlib.sha256(capability_helpers.encode()).hexdigest()}, sort_keys=True), flush=True)
    java, javac = shlex.split(args.java), shlex.split(args.javac)
    require(java and javac, 'JAVA/JAVAC command cannot be empty')
    with tempfile.TemporaryDirectory(prefix='wxenh-database-wrapper-') as temporary:
        temp = Path(temporary)
        source_dir, classes = temp / 'src', temp / 'classes'
        classes.mkdir()
        common = [write_source(source_dir, path, text) for path, text in STUBS.items()]
        for package, extra in [('com.tencent.wcdb.database', False), ('com.tencent.wcdb.compat', False),
                               ('android.database.sqlite', True)]:
            common.append(write_source(source_dir, package.replace('.', '/') + '/SQLiteDatabase.java', backend(package, extra)))
        finder = '''package dev.yoo.dexkit;
import android.content.SharedPreferences;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.compat.CapabilityResolutionPolicy;
import dev.yoo.utils.KavaReflector;
import org.luckypray.dexkit.result.ClassData;
public final class DexFinder {
 private static final String TAG="FixtureFinder";
 public final WeChatHostProfile hostProfile;
 private final ClassLoader classLoader;
 private final SharedPreferences cachePrefs;
 public Class<?> sqliteDbWrapperClass;
 public boolean resolvedAll,cacheLoadAttempted;
 public int putCalls,cacheLoads;
 private final ThreadLocal<String> activeCapability=new ThreadLocal<>();
 public final CapabilityResolutionPolicy resolutionPolicy=new CapabilityResolutionPolicy(3,100L);
 public final fixtures.DexKitBoundary dexKit=new fixtures.DexKitBoundary();
 public DexFinder(WeChatHostProfile profile,ClassLoader loader,SharedPreferences prefs) {
  hostProfile=profile; classLoader=loader; cachePrefs=prefs;
 }
 public ClassLoader loader(){return classLoader;}
 // Snapshot I/O and the unrelated readiness cases remain explicitly synthetic boundaries.
 private boolean loadCache(){cacheLoads++;cacheLoadAttempted=true;return resolvedAll;}
 private boolean isCapabilityReady(String capability){return "resolveDatabaseWrapperApi".equals(capability)
  && dev.yoo.compat.DatabaseWrapperContract.acceptsShape(sqliteDbWrapperClass);}
 private java.util.List<String> mkClassUsingStrings(String... anchors){return java.util.Arrays.asList(anchors);}
 public void runCapability(String name,Runnable action){resolveCapability(name,action);}
 public final java.util.List<String> deferredRepairs=new java.util.ArrayList<>();
 // Scheduling is a boundary here; do not duplicate the production queue/locking implementation.
 private void scheduleCapabilityRepair(String capability){deferredRepairs.add(capability);}
 private void putClass(SharedPreferences.Editor editor,String key,Class<?> value) {
  putCalls++; editor.putString(key,value==null?"":value.getName());
 }
''' + capability_helpers + '\n' + repair + '\n}\n'
        common.append(write_source(source_dir, 'dev/yoo/dexkit/DexFinder.java', finder))
        common.append(write_source(source_dir, 'fixtures/WrapperSuite.java', SUITE))
        # These four production Java sources are compiled in place, unmodified.
        common.extend(paths[key] for key in ('profile', 'contract', 'policy', 'listener'))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-proc:none',
                                '-classpath', str(classes), '-sourcepath', str(source_dir), '-d', str(classes)]
                       + list(map(str, common)), check=True, timeout=args.timeout)
        cases = [('valid78', 'kh5', 'b0', False, 'valid'), ('valid80', 'ai5', 'd0', True, 'valid')]
        cases += [(variant, 'ai5', 'd0', True, variant) for variant in (
            'wrong_insert_return', 'wrong_update_return', 'static_insert', 'static_update',
            'wrong_parameter', 'abstract_owner', 'interface_owner')]
        cases.append(('dynamic', 'synthetic.wrapper', 'One', True, 'valid'))
        case_roots = []
        for label, package, name, newer, variant in cases:
            output = temp / label / 'classes'
            output.mkdir(parents=True)
            source = write_source(temp / label / 'src', package.replace('.', '/') + '/' + name + '.java',
                                  shape(package, name, newer, variant))
            case_sources = [source]
            if label == 'dynamic':
                case_sources.append(write_source(temp / label / 'src', package.replace('.', '/') + '/Two.java',
                                                 shape(package, 'Two', newer, variant)))
            subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-proc:none',
                                   '-classpath', str(classes), '-sourcepath', str(temp / label / 'src'),
                                   '-d', str(output)] + list(map(str, case_sources)), check=True, timeout=args.timeout)
            case_roots.append(str(output))
        subprocess.run(java + ['-ea', '-cp', str(classes), 'fixtures.WrapperSuite'] + case_roots,
                       check=True, timeout=args.timeout)
    print('PASS complete: production sources untouched; temporary fixtures removed', flush=True)


if __name__ == '__main__':
    main()
