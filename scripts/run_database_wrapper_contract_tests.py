#!/usr/bin/env python3
"""Offline wrapper contracts: real Java contract/listener and extracted production repair.

No Gradle, network, APK execution, Android process, real preferences or device access.
Only a TemporaryDirectory is written. JAVA/JAVAC accept executable-plus-arguments.
Production WeChatHostProfile and DatabaseWrapperContract compile unchanged; repair
and readiness methods are extracted unchanged from DexFinder. Its surrounding finder,
locator-provenance flag, preferences and KavaReflector are counted boundaries. Actual
DEX discovery and cache-marker loading are NOT executed by this fixture. The real
WeChatDatabaseListenerApi also compiles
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
    require(prefix.index('ensureSnapshotLoaded()') < prefix.index('resolveDatabaseWrapperApi()')
            < prefix.index('resolveDiscoveredDatabaseWrapperApi()') < prefix.index('if (snapshotLoaded) return;'),
            'Reflection repair and unknown-host discovery must precede snapshot early return')
    require(not re.search(r'if\s*\(\s*ensureSnapshotLoaded\(\)\s*\)\s*return', prefix),
            'Old global snapshot short circuit must not return before repair')
    all_method = method(finder, 'public synchronized void resolveAll()')
    cache_branch = braced(all_method, all_method.index('{', all_method.index('if (loadCache())')))
    require(cache_branch.index('resolveDatabaseWrapperApi();') < cache_branch.index('return;')
            and 'if (hostProfile == null) resolveDatabaseApi();' in cache_branch,
            'resolveAll cache-hit branch must repair exact wrapper and run unknown discovery before returning')
    api_install = method(sources['api'], 'public void install(FeatureContext context)')
    require(api_install.index('context.dexFinder().resolveDatabaseWrapperApi();')
            < api_install.index('installApiHook("databaseChanges", databaseListenerApi::install)'),
            'Initial database listener install must follow reflection repair')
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
    ready = method(finder, 'private boolean isDiscoveredDatabaseWrapperReady()')
    require('dexKit.' not in repair + ready and 'findFirstClassByStrings' not in repair + ready,
            'Callback-side reflection repair/readiness must not perform shared DexKit queries')
    require('databaseWrapperLocatorResolved' in ready and 'DatabaseWrapperContract.acceptsDiscovered' in ready,
            'Unknown wrapper readiness requires both discovery provenance and complete shape')
    discovered = method(finder, 'private void resolveDiscoveredDatabaseWrapperApi()')
    require('dexKit.findClass(' in discovered and '"MicroMsg.SqliteDB", "sql is null "' in discovered
            and 'DatabaseWrapperContract.uniqueDiscovered(candidates)' in discovered,
            'Unknown wrapper locator must retain current class-level strings and unique full-contract selection')
    # Discovery/cache-marker control flow is guarded statically here, not executed by
    # the repair fixture. Its flag is supplied explicitly by a test boundary below.
    return repair, ready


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
    'fixtures/DiscoveredWrappers.java': r'''package fixtures;
// Shape-only candidates. No class here is claimed to have passed real DEX anchors,
// opened a database, or established the semantics of an arbitrary SQL query.
import android.content.ContentValues;
import android.database.Cursor;
public final class DiscoveredWrappers {
 public static class Mutations {
  public long insert(String table,String nullHack,ContentValues values){return 1;}
  public int update(String table,ContentValues values,String where,String[] args){return 1;}
 }
 public static class Valid extends Mutations {
  public Cursor read(String sql,String[] args){return null;}
 }
 public static class Another extends Mutations {
  public Cursor execute(String sql,String[] args){return null;}
 }
 public static class Inherited extends Valid {}
 public static class Override extends Valid {
  @java.lang.Override public Cursor read(String sql,String[] args){return null;}
 }
 public static class NoQuery extends Mutations {}
 public static class MultipleQueries extends Valid {
  public Cursor other(String sql,String[] args){return null;}
 }
 public static class InheritedMultiple extends MultipleQueries {}
 public static class StaticQuery extends Mutations {
  public static Cursor read(String sql,String[] args){return null;}
 }
 public abstract static class AbstractQuery extends Mutations {
  public abstract Cursor read(String sql,String[] args);
 }
 public abstract static class AbstractOwner extends Valid {}
 public interface InterfaceOwner {
  Cursor read(String sql,String[] args);
  long insert(String table,String nullHack,ContentValues values);
  int update(String table,ContentValues values,String where,String[] args);
 }
 public static class WrongQueryReturn extends Mutations {
  public Object read(String sql,String[] args){return null;}
 }
 public static class WrongQueryArguments extends Mutations {
  public Cursor read(String sql,Object[] args){return null;}
 }
 public static class MissingInsert {
  public Cursor read(String sql,String[] args){return null;}
  public int update(String table,ContentValues values,String where,String[] args){return 1;}
 }
 public static class MissingUpdate {
  public Cursor read(String sql,String[] args){return null;}
  public long insert(String table,String nullHack,ContentValues values){return 1;}
 }
 public static class StaticInsert {
  public Cursor read(String sql,String[] args){return null;}
  public static long insert(String table,String nullHack,ContentValues values){return 1;}
  public int update(String table,ContentValues values,String where,String[] args){return 1;}
 }
 public static class BoxedInsert {
  public Cursor read(String sql,String[] args){return null;}
  public Long insert(String table,String nullHack,ContentValues values){return 1L;}
  public int update(String table,ContentValues values,String where,String[] args){return 1;}
 }
 public static class WrongContentValues {
  public Cursor read(String sql,String[] args){return null;}
  public long insert(String table,String nullHack,Object values){return 1;}
  public int update(String table,Object values,String where,String[] args){return 1;}
 }
}
''',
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
 private static Class<?> unique(Class<?>... candidates) {
  return DatabaseWrapperContract.uniqueDiscovered(java.util.Arrays.asList(candidates));
 }
 private static void discoveredContracts() {
  Class<?> valid=DiscoveredWrappers.Valid.class, another=DiscoveredWrappers.Another.class;
  check(DatabaseWrapperContract.acceptsDiscovered(valid),"Full discovered wrapper shape accepted without a version profile");
  check(DatabaseWrapperContract.acceptsDiscovered(another),"Different query method name is not a fixed-name allowlist");
  check(DatabaseWrapperContract.acceptsDiscovered(DiscoveredWrappers.Inherited.class),"Concrete inherited complete query and mutations accepted");
  check(DatabaseWrapperContract.acceptsDiscovered(DiscoveredWrappers.Override.class),"Same query override is one effective query name, not an ambiguous second API");
  check(unique(valid)==valid,"Exactly one fully valid discovered owner selected");
  check(unique(valid,valid)==valid,"Repeated identical Class is deduplicated, not ambiguous");
  check(unique(null,String.class,valid,DiscoveredWrappers.NoQuery.class)==valid,"Invalid candidates cannot displace the unique complete owner");
  check(unique(valid,another)==null,"Two valid owner Classes rejected instead of first-match selection");
  check(unique(another,valid)==null,"Ambiguous-owner rejection is independent of ordering");
  check(unique(valid,DiscoveredWrappers.Inherited.class)==null,"Separate inherited owner remains an ambiguous second Class");
  check(unique()==null && DatabaseWrapperContract.uniqueDiscovered(null)==null,"Empty and null candidate collections rejected");
  Class<?>[] invalid={null,String.class,int.class,DiscoveredWrappers.Valid[].class,
   DiscoveredWrappers.NoQuery.class,DiscoveredWrappers.MultipleQueries.class,
   DiscoveredWrappers.InheritedMultiple.class,DiscoveredWrappers.StaticQuery.class,
   DiscoveredWrappers.AbstractQuery.class,DiscoveredWrappers.AbstractOwner.class,
   DiscoveredWrappers.InterfaceOwner.class,DiscoveredWrappers.WrongQueryReturn.class,
   DiscoveredWrappers.WrongQueryArguments.class,DiscoveredWrappers.MissingInsert.class,
   DiscoveredWrappers.MissingUpdate.class,DiscoveredWrappers.StaticInsert.class,
   DiscoveredWrappers.BoxedInsert.class,DiscoveredWrappers.WrongContentValues.class};
  for(Class<?> candidate:invalid) {
   check(!DatabaseWrapperContract.acceptsDiscovered(candidate),"Incomplete/non-concrete/ambiguous discovered shape rejected: "+candidate);
   check(unique(candidate)==null,"Invalid-only candidate collection is unavailable: "+candidate);
  }
  MemoryPreferences prefs=new MemoryPreferences();
  DexFinder unknown=new DexFinder(null,WrapperSuite.class.getClassLoader(),prefs);
  unknown.sqliteDbWrapperClass=valid;
  int loads=KavaReflector.loads;
  unknown.resolveDatabaseWrapperApi();
  check(unknown.sqliteDbWrapperClass==null,"Plausible stale class without locator provenance is rejected");
  unknown.boundaryDiscoveryReady(true); unknown.sqliteDbWrapperClass=valid;
  unknown.resolveDatabaseWrapperApi();
  check(unknown.sqliteDbWrapperClass==valid,"Verified discovery flag plus complete shape survives callback-side reflection repair");
  unknown.sqliteDbWrapperClass=DiscoveredWrappers.MultipleQueries.class;
  unknown.resolveDatabaseWrapperApi();
  check(unknown.sqliteDbWrapperClass==null,"Discovery flag cannot bless an invalid/ambiguous cached owner");
  unknown.boundaryDiscoveryReady(false); unknown.sqliteDbWrapperClass=valid;
  unknown.resolveDatabaseWrapperApi();
  check(unknown.sqliteDbWrapperClass==null,"A lost provenance flag invalidates even a still-complete class");
  check(KavaReflector.loads==loads && prefs.edits==0 && unknown.putCalls==0,
   "Unknown reflection repair never performs class lookup, scans DEX or writes a success cache");
  System.out.println("PASS dynamic wrapper shape, unique owner and extracted readiness contracts; DEX discovery/provenance are boundaries");
 }
 private static void positive(String path,WeChatHostProfile profile,WeChatHostProfile other) throws Throwable {
  try(URLClassLoader loader=loader(path)) {
   String name=DatabaseWrapperContract.className(profile);
   Class<?> owner=loader.loadClass(name);
   check(owner.getClassLoader()==loader,"Fixture shape is isolated, not inherited from parent classpath");
   check(DatabaseWrapperContract.accepts(owner,profile),"Exact profile accepts its verified wrapper shape");
   check(!DatabaseWrapperContract.acceptsDiscovered(owner),"Known mutation-only fixture cannot bypass the independent dynamic query contract");
   check(!DatabaseWrapperContract.accepts(owner,other),"Other host profile rejects wrapper owner");
   check(!DatabaseWrapperContract.accepts(String.class,profile),"Wrong owner rejected");
   check(!DatabaseWrapperContract.accepts(owner,null),"Unknown host rejected");
   check(!DatabaseWrapperContract.accepts(null,profile),"Null wrapper rejected");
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
   check(finder.putCalls==1 && prefs.edits==1 && prefs.puts==1 && prefs.applies==1,
         "Successful repair saves exactly one class descriptor");
   check(name.equals(prefs.values.get("sqliteDbWrapperClass")),"Only successful resolved class cached");
   check(prefs.values.get("cache.key").endsWith("sharedprofile"),"Repair does not rewrite unrelated cache identity");
   loads=KavaReflector.loads; finder.resolveDatabaseWrapperApi();
   check(KavaReflector.loads==loads && finder.putCalls==1 && prefs.applies==1,
         "Ready wrapper does not reload class or resave preferences");
   finder.sqliteDbWrapperClass=String.class; finder.resolveDatabaseWrapperApi();
   check(finder.sqliteDbWrapperClass==owner && prefs.applies==2,"Wrong cached class repairs to exact host wrapper");
   DexFinder noPrefs=new DexFinder(profile,loader,null); noPrefs.resolveDatabaseWrapperApi();
   check(noPrefs.sqliteDbWrapperClass==owner && noPrefs.putCalls==0,"No preferences still binds in-memory wrapper");
   listener(finder,owner,profile==WeChatHostProfile.WX_8080);
   System.out.println("PASS "+profile.versionName+": contract, extracted repair, actual listener and nested callbacks");
  }
 }
 public static void main(String[] args) throws Throwable {
  check(args.length>=3,"Both independent positive roots and negative shapes supplied");
  discoveredContracts();
  check("kh5.b0".equals(DatabaseWrapperContract.className(WeChatHostProfile.WX_8078)),"78 exact owner map");
  check("ai5.d0".equals(DatabaseWrapperContract.className(WeChatHostProfile.WX_8080)),"80 exact owner map");
  check(DatabaseWrapperContract.className(null)==null,"Unknown host has no fallback owner");
  positive(args[0],WeChatHostProfile.WX_8078,WeChatHostProfile.WX_8080);
  positive(args[1],WeChatHostProfile.WX_8080,WeChatHostProfile.WX_8078);
  for(int i=2;i<args.length;i++) {
   try(URLClassLoader loader=loader(args[i])) {
    Class<?> candidate=loader.loadClass("ai5.d0");
    check(!DatabaseWrapperContract.accepts(candidate,WeChatHostProfile.WX_8080),"Invalid exact-owner shape rejected: "+args[i]);
    MemoryPreferences prefs=new MemoryPreferences();
    DexFinder finder=new DexFinder(WeChatHostProfile.WX_8080,loader,prefs); finder.resolvedAll=true;
    finder.resolveDatabaseWrapperApi();
    check(finder.sqliteDbWrapperClass==null && finder.putCalls==0 && prefs.edits==0 && prefs.applies==0,
          "Invalid descriptor never published or saved: "+args[i]);
   }
  }
  try(URLClassLoader empty=loader(Path.of(args[0]).resolve("missing-root").toString())) {
   MemoryPreferences prefs=new MemoryPreferences();
   DexFinder missing=new DexFinder(WeChatHostProfile.WX_8080,empty,prefs);
   missing.resolveDatabaseWrapperApi();
   check(missing.sqliteDbWrapperClass==null && missing.putCalls==0 && prefs.edits==0,
         "Unavailable exact class does not write cache");
   DexFinder unknown=new DexFinder(null,empty,prefs); int loads=KavaReflector.loads;
   unknown.resolveDatabaseWrapperApi();
   check(unknown.sqliteDbWrapperClass==null && KavaReflector.loads==loads && prefs.edits==0,
         "Unknown host performs no fallback class load or save");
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
        'finder': JAVA_ROOT / 'dev/yoo/dexkit/DexFinder.java',
        'listener': JAVA_ROOT / 'dev/yoo/hooks/api/runtime/WeChatDatabaseListenerApi.java',
        'model': JAVA_ROOT / 'dev/yoo/hooks/api/model/DatabaseChange.kt',
        'api': JAVA_ROOT / 'dev/yoo/hooks/api/core/WechatApiFeature.java',
        'input': JAVA_ROOT / 'dev/yoo/feature/input/InputHintFeature.kt',
    }
    sources = {key: path.read_text(encoding='utf-8') for key, path in paths.items()}
    repair, ready = source_guards(sources)
    print('PASS source-order guards: snapshot repair/discovery, initial DB install, shared WARMUP statistics; static checks only', flush=True)
    print(json.dumps({'production_sha256': {key: hashlib.sha256(value.encode()).hexdigest()
                                          for key, value in sources.items()},
                      'extracted_repair_sha256': hashlib.sha256(repair.encode()).hexdigest(),
                      'extracted_ready_sha256': hashlib.sha256(ready.encode()).hexdigest()}, sort_keys=True), flush=True)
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
import dev.yoo.utils.KavaReflector;
public final class DexFinder {
 private static final String TAG="FixtureFinder";
 public final WeChatHostProfile hostProfile;
 private final ClassLoader classLoader;
 private final SharedPreferences cachePrefs;
 public Class<?> sqliteDbWrapperClass;
 // Test boundary: no DEX discovery/cache-marker parser is executed in this fixture.
 private boolean databaseWrapperLocatorResolved;
 public void boundaryDiscoveryReady(boolean ready){databaseWrapperLocatorResolved=ready;}
 public boolean resolvedAll;
 public int putCalls;
 public DexFinder(WeChatHostProfile profile,ClassLoader loader,SharedPreferences prefs) {
  hostProfile=profile; classLoader=loader; cachePrefs=prefs;
 }
 public ClassLoader loader(){return classLoader;}
 private void putClass(SharedPreferences.Editor editor,String key,Class<?> value) {
  putCalls++; editor.putString(key,value==null?"":value.getName());
 }
''' + repair + '\n' + ready + '\n}\n'
        common.append(write_source(source_dir, 'dev/yoo/dexkit/DexFinder.java', finder))
        common.append(write_source(source_dir, 'fixtures/WrapperSuite.java', SUITE))
        # These three production Java sources are compiled in place, unmodified.
        common.extend(paths[key] for key in ('profile', 'contract', 'listener'))
        subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-proc:none',
                                '-classpath', str(classes), '-sourcepath', str(source_dir), '-d', str(classes)]
                       + list(map(str, common)), check=True, timeout=args.timeout)
        cases = [('valid78', 'kh5', 'b0', False, 'valid'), ('valid80', 'ai5', 'd0', True, 'valid')]
        cases += [(variant, 'ai5', 'd0', True, variant) for variant in (
            'wrong_insert_return', 'wrong_update_return', 'static_insert', 'static_update',
            'wrong_parameter', 'abstract_owner', 'interface_owner')]
        case_roots = []
        for label, package, name, newer, variant in cases:
            output = temp / label / 'classes'
            output.mkdir(parents=True)
            source = write_source(temp / label / 'src', package + '/' + name + '.java',
                                  shape(package, name, newer, variant))
            subprocess.run(javac + ['-encoding', 'UTF-8', '--release', '17', '-proc:none',
                                   '-classpath', str(classes), '-sourcepath', str(temp / label / 'src'),
                                   '-d', str(output), str(source)], check=True, timeout=args.timeout)
            case_roots.append(str(output))
        subprocess.run(java + ['-ea', '-cp', str(classes), 'fixtures.WrapperSuite'] + case_roots,
                       check=True, timeout=args.timeout)
    print('PASS complete: production sources untouched; temporary fixtures removed', flush=True)


if __name__ == '__main__':
    main()
