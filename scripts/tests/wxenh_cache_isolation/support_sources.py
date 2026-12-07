"""Small JVM/Android boundaries; production cache, identity, guards and scheduler are compiled unchanged."""

SOURCES = {
"android/content/SharedPreferences.java": '''package android.content;
public interface SharedPreferences { String getString(String k,String d); Editor edit(); interface Editor { Editor putString(String k,String v); Editor remove(String k); Editor clear(); void apply(); boolean commit(); } }''',
"android/content/Context.java": '''package android.content;
import java.io.File; import android.content.pm.*;
public class Context { public String pkg="com.tencent.mm"; public final PackageInfo info=new PackageInfo(); public final ApplicationInfo app=new ApplicationInfo(); public File files;
 public String getPackageName(){return pkg;} public PackageManager getPackageManager(){return new PackageManager(info);} public ApplicationInfo getApplicationInfo(){return app;} public File getFilesDir(){return files;} }''',
"android/content/pm/PackageInfo.java": '''package android.content.pm; public class PackageInfo { public String versionName="8.synthetic"; public int versionCode=3000; public long getLongVersionCode(){return versionCode;} }''',
"android/content/pm/PackageManager.java": '''package android.content.pm; public class PackageManager { final PackageInfo info; public PackageManager(PackageInfo p){info=p;} public PackageInfo getPackageInfo(String p,int f){return info;} }''',
"android/content/pm/ApplicationInfo.java": '''package android.content.pm; public class ApplicationInfo { public String sourceDir; }''',
"android/os/Build.java": '''package android.os; public class Build { public static class VERSION { public static int SDK_INT=37; } }''',
"android/text/TextUtils.java": '''package android.text; public class TextUtils { public static boolean isEmpty(CharSequence s){return s==null||s.length()==0;} public static boolean equals(CharSequence a,CharSequence b){return a==null?b==null:a.toString().contentEquals(b==null?"":b);} }''',
"android/os/Looper.java": '''package android.os; public class Looper { public static Looper getMainLooper(){return new Looper();} }''',
"android/os/Handler.java": '''package android.os; import java.util.concurrent.*;
public class Handler { public static final ConcurrentLinkedQueue<Runnable> pending=new ConcurrentLinkedQueue<>(); public Handler(Looper l){} public boolean postDelayed(Runnable r,long d){pending.add(r);return true;} public void removeCallbacks(Runnable r){pending.remove(r);} public static void drain(){int n=pending.size();for(int i=0;i<n;i++){Runnable r=pending.poll();if(r!=null)r.run();}} }''',
"dev/yoo/preferences/YooStorage.java": '''package dev.yoo.preferences; import android.content.*; public class YooStorage { public static SharedPreferences preferences(Context c,String n){return new fixture.MemoryPreferences();} }''',
"dev/yoo/utils/KavaReflector.java": '''package dev.yoo.utils; import java.lang.reflect.*;
public class KavaReflector {
 public static Class<?> loadClass(String n,ClassLoader l){try{return Class.forName(n,false,l);}catch(ClassNotFoundException e){return null;}}
 public static Field findDeclaredField(Class<?> c,String n){if(c==null)return null;try{Field f=c.getDeclaredField(n);f.setAccessible(true);return f;}catch(ReflectiveOperationException|RuntimeException e){return null;}}
 public static Object readField(Field f,Object o){try{return f==null?null:f.get(o);}catch(ReflectiveOperationException e){return null;}}
 public static Object readField(Object o,String n){if(o==null)return null;for(Class<?> c=o.getClass();c!=null;c=c.getSuperclass()){Field f=findDeclaredField(c,n);if(f!=null)return readField(f,o);}return null;}
 public static Method findMethod(Class<?> c,String n,Class<?>... p){try{Method m=c.getMethod(n,p);m.setAccessible(true);return m;}catch(ReflectiveOperationException|RuntimeException e){return null;}}
 public static Object invokeOrThrow(Method m,Object o,Object... a)throws Exception{return m.invoke(o,a);}
}''',
"dev/yoo/utils/HLog.java": '''package dev.yoo.utils; import java.util.*;
public class HLog { public static final List<String> messages=Collections.synchronizedList(new ArrayList<>()); public static final List<Throwable> errors=Collections.synchronizedList(new ArrayList<>()); public static void e(String m){messages.add(m);} public static void e(String m,Throwable t){messages.add(m);errors.add(t);} public static void reset(){messages.clear();errors.clear();} }''',
"dev/yoo/compat/xposed/XC_MethodHook.java": '''package dev.yoo.compat.xposed; public class XC_MethodHook { public class Unhook { public void unhook(){} } }''',
"dev/yoo/compat/xposed/XposedBridge.java": '''package dev.yoo.compat.xposed; import java.lang.reflect.*; public class XposedBridge { public static XC_MethodHook.Unhook hookMethod(Member m,XC_MethodHook cb){return cb.new Unhook();} }''',
"com/tencent/mm/boot/BuildConfig.java": '''package com.tencent.mm.boot; public class BuildConfig { public static long CLIENT_VERSION=0x28005000L; }''',
"fixture/MemoryPreferences.java": '''package fixture; import android.content.*; import java.util.*;
public class MemoryPreferences implements SharedPreferences { public final Map<String,String> data=new HashMap<>(); public int clears; public RuntimeException failure;
 public String getString(String k,String d){if(failure!=null)throw failure;return data.getOrDefault(k,d);} public Editor edit(){return new Editor(){Map<String,String> writes=new HashMap<>();Set<String> removes=new HashSet<>();boolean clear;
 public Editor putString(String k,String v){writes.put(k,v);return this;} public Editor remove(String k){removes.add(k);return this;} public Editor clear(){clear=true;clears++;return this;}
 public void apply(){commit();} public boolean commit(){if(clear)data.clear();for(String k:removes)data.remove(k);data.putAll(writes);return true;}};} }''',
"fixture/ApiState.java": '''package fixture; import java.util.*; import java.util.concurrent.*; import java.util.concurrent.atomic.*;
public class ApiState { public static final Map<String,Throwable> errors=new ConcurrentHashMap<>(); public static final Map<String,Boolean> results=new ConcurrentHashMap<>(); public static final Map<String,AtomicInteger> calls=new ConcurrentHashMap<>(); public static final Set<String> installed=ConcurrentHashMap.newKeySet();
 public static boolean invoke(String k){calls.computeIfAbsent(k,x->new AtomicInteger()).incrementAndGet();Throwable t=errors.get(k);if(t!=null)ApiState.<RuntimeException>raise(t);boolean ok=results.getOrDefault(k,true);if(ok)installed.add(k);return ok;}
 @SuppressWarnings("unchecked") private static <T extends Throwable> void raise(Throwable t)throws T{throw (T)t;}
 public static int count(String k){return calls.getOrDefault(k,new AtomicInteger()).get();} public static boolean has(String k){return installed.contains(k);} public static void reset(){errors.clear();results.clear();calls.clear();installed.clear();} }''',
"fixture/SyntheticApi.java": '''package fixture; public class SyntheticApi { protected final String key; public SyntheticApi(String k){key=k;} public void install(){ApiState.invoke(key);} public boolean isAvailable(){return ApiState.has(key);} public boolean isInstalled(){return ApiState.has(key);} public boolean isOperational(){return ApiState.has(key);} }''',
"dev/yoo/dexkit/DexFinder.java": '''package dev.yoo.dexkit; import fixture.*; public class DexFinder { public Class<?> sqliteDbWrapperClass; private boolean complete;
 public void resolveDatabaseWrapperApi(){if(ApiState.invoke("databaseWrapper"))sqliteDbWrapperClass=String.class;}
 public void resolveAll(){complete=ApiState.invoke("scan");} public boolean isWarmupComplete(){return complete;} public void resolveDatabaseApi(){ApiState.invoke("databaseResolve");}
 public void resolveConversationMuteApi(){ApiState.invoke("privateConversationMute");} public boolean isPrivateConversationMuteApiReady(){return ApiState.has("privateConversationMute");} }''',
"dev/yoo/hooks/core/Feature.java": '''package dev.yoo.hooks.core; public interface Feature { String featureId();String name();boolean isEnabled(FeatureContext c);void install(FeatureContext c)throws Throwable;void onDestroy(FeatureContext c); }''',
"dev/yoo/hooks/core/FeatureContext.java": '''package dev.yoo.hooks.core; import android.content.*; import dev.yoo.dexkit.*; import dev.yoo.event.*;
public class FeatureContext { final Context context; final DexFinder finder=new DexFinder(); final EventBus events=new EventBus(); public FeatureContext(Context c){context=c;} public Context hostContext(){return context;} public ClassLoader hostClassLoader(){return getClass().getClassLoader();} public DexFinder dexFinder(){return finder;} public Object dexKitBridge(){return null;} public EventBus eventBus(){return events;} }''',
"dev/yoo/event/Events.java": '''package dev.yoo.event; public class Events { public static class DexReady {} }''',
"dev/yoo/event/EventBus.java": '''package dev.yoo.event; import fixture.*; public class EventBus { public int posted; public void post(Object e){if(ApiState.invoke("dexReadyPost"))posted++;} }''',
"dev/yoo/hooks/api/core/WeChatApis.java": '''package dev.yoo.hooks.api.core; import dev.yoo.hooks.api.runtime.*; public class WeChatApis { public static boolean published; public static void init(Object... a){published=true;} public static WeChatTaskApi tasks(){return null;} public static void clear(){published=false;} }''',
"isolation/Payload.java": '''package isolation; public class Payload {}''',
"isolation/Owner.java": '''package isolation; public class Owner { public Owner(Payload p){} public Payload echo(Payload p){return p;} public Payload output(){return null;} public void input(Payload p){} }''',
}

# Parameter arity before the logger; all non-logger arguments can be opaque JVM fixtures.
APIS = [
("net", "WeChatNetworkDispatcher", 0, "dispatcher"),
("runtime", "WeChatConfigApi", 1, "config"),
("net", "WeChatNetworkApi", 1, "network"),
("runtime", "WeChatDatabaseApi", 1, "database"),
("contact", "WeChatAccountApi", 3, "account"),
("contact", "WeChatContactApi", 3, "contacts"),
("ui", "WeChatNotifyApi", 1, "notify"),
("ui", "WeChatUiApi", 2, "ui"),
("message", "WeChatMessageStoreApi", 3, "messageStore"),
("message", "WeChatMessageApi", 6, "messages"),
("message", "WeChatLocalMessageApi", 1, "localMessages"),
("conversation", "WeChatConversationApi", 4, "conversation"),
("contact", "WeChatUserApi", 2, "users"),
("contact", "WeChatChatroomApi", 4, "chatrooms"),
("runtime", "WeChatStorageApi", 1, "storage"),
("message", "WeChatMessageParseApi", -1, "parser"),
("message", "WeChatMessageEventApi", 4, "messageEvent"),
("runtime", "WeChatPermissionApi", -1, "permissions"),
("runtime", "WeChatDatabaseListenerApi", 2, "databaseChanges"),
("ui", "WeChatCurrentActivityApi", 0, "currentActivity"),
("media", "WeChatMediaApi", 5, "media"),
("ui", "WeChatActivityStartApi", 0, "activityStart"),
("message", "WeChatMessageChangeApi", 3, "messageChanges"),
("conversation", "WeChatConversationChangeApi", 2, "conversationChanges"),
("contact", "WeChatContactChangeApi", 2, "contactChanges"),
("contact", "WeChatChatroomChangeApi", 2, "chatroomChanges"),
("ui", "WeChatLifecycleApi", 0, "lifecycle"),
("runtime", "WeChatDiagnosticsApi", 1, "diagnostics"),
("runtime", "WeChatTaskApi", 1, "tasks"),
("message", "WeChatMessageObserveApi", 4, "messageObserve"),
("ui", "WeChatChatPageApi", 5, "chatPage"),
("payment", "WeChatTransferApi", 2, "transfers"),
("contact", "WeChatVerifyUserApi", 2, "verifyUsers"),
("sns", "WeChatSnsApi", 8, "sns"),
]
EXTRAS = {
"WeChatDatabaseApi": 'public boolean isAvailable(){return fixture.ApiState.has("databaseResolve");}',
"WeChatNetworkDispatcher": 'public boolean hasNetworkHook(){return fixture.ApiState.has("network");}',
"WeChatNetworkApi": 'public boolean installNetworkHook(Object finder){return fixture.ApiState.invoke(key);}',
"WeChatMessageEventApi": 'public void installAddMsgHook(){fixture.ApiState.invoke(key);}',
"WeChatLocalMessageApi": 'public void ensureReady(){fixture.ApiState.invoke(key);}',
"WeChatSnsApi": 'public boolean warmupInteraction(){return fixture.ApiState.invoke("snsInteraction");} public boolean warmupCachedPosts(){return fixture.ApiState.invoke("snsCachedPosts");} public boolean installPostObserver(){return fixture.ApiState.invoke("snsPostObserver");}',
"WeChatTaskApi": 'public void shutdown(){}',
}

def all_sources():
    result = dict(SOURCES)
    for package, name, arity, key in APIS:
        parameters = ','.join([f'Object p{i}' for i in range(max(arity, 0))] + ([] if arity < 0 else ['Logger logger']))
        result[f'dev/yoo/hooks/api/{package}/{name}.java'] = f'''package dev.yoo.hooks.api.{package};
public class {name} extends fixture.SyntheticApi {{ public interface Logger {{ void log(String s); }}
public {name}({parameters}){{super("{key}");}} {EXTRAS.get(name, '')} }}'''
    return result
