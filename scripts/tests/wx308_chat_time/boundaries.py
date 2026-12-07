"""Inert Android/host boundaries; no WeChat or user plugin is loaded/executed."""
SUPPORT = {
'android/content/Context.java': 'package android.content; public class Context {}',
'android/content/SharedPreferences.java': '''package android.content;
import java.util.*;
public interface SharedPreferences {
 Map<String,?> getAll();String getString(String k,String d);Set<String> getStringSet(String k,Set<String>d);
 int getInt(String k,int d);long getLong(String k,long d);float getFloat(String k,float d);boolean getBoolean(String k,boolean d);boolean contains(String k);Editor edit();
 void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l);void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l);
 interface OnSharedPreferenceChangeListener{void onSharedPreferenceChanged(SharedPreferences p,String k);}
 interface Editor{Editor putString(String k,String v);Editor putStringSet(String k,Set<String>v);Editor putInt(String k,int v);Editor putLong(String k,long v);Editor putFloat(String k,float v);Editor putBoolean(String k,boolean v);Editor remove(String k);Editor clear();boolean commit();void apply();}
}''',
'android/os/Bundle.java': '''package android.os;public class Bundle {private final java.util.Map<String,java.io.Serializable> data=new java.util.HashMap<>();public void putSerializable(String k,java.io.Serializable v){data.put(k,v);}public java.io.Serializable getSerializable(String k){return data.get(k);}}''',
'android/os/Looper.java': '''package android.os; public final class Looper {
 private static final Looper MAIN=new Looper();private static final ThreadLocal<Boolean> OFF=ThreadLocal.withInitial(()->false);
 public static Looper getMainLooper(){return MAIN;}public static Looper myLooper(){return OFF.get()?null:MAIN;}
 public static void offMain(Runnable r){OFF.set(true);try{r.run();}finally{OFF.remove();}}
}''',
'android/os/Handler.java': '''package android.os;import java.util.*;
public class Handler {
 private static final Object LOCK=new Object();private static final List<Runnable> NOW=new ArrayList<>(),LATER=new ArrayList<>();
 public Handler(Looper l){}public boolean post(Runnable r){synchronized(LOCK){NOW.add(r);LOCK.notifyAll();return true;}}
 public boolean postDelayed(Runnable r,long ms){synchronized(LOCK){LATER.add(r);LOCK.notifyAll();return true;}}
 public void removeCallbacks(Runnable r){synchronized(LOCK){NOW.removeIf(x->x==r);LATER.removeIf(x->x==r);}}
 public static void flush(){for(;;){Runnable r;synchronized(LOCK){if(NOW.isEmpty())return;r=NOW.remove(0);}r.run();}}
 public static boolean nextDelayed(){Runnable r;synchronized(LOCK){if(LATER.isEmpty())return false;r=LATER.remove(0);}r.run();return true;}
 public static void awaitDelayed()throws Exception{long end=System.currentTimeMillis()+5000;synchronized(LOCK){while(LATER.isEmpty()){long left=end-System.currentTimeMillis();if(left<=0)throw new AssertionError("missing retry");LOCK.wait(left);}}}
 public static int delayedCount(){synchronized(LOCK){return LATER.size();}}
 public static void reset(){synchronized(LOCK){NOW.clear();LATER.clear();}}
}''',
'android/view/ViewParent.java': 'package android.view;public interface ViewParent {}',
'android/view/View.java': '''package android.view;public class View {
 public static final int VISIBLE=0,INVISIBLE=4,GONE=8;private ViewParent parent;private Object tag;private int visibility=VISIBLE;
 public ViewParent getParent(){return parent;}public void setParent(ViewParent p){parent=p;}public Object getTag(){return tag;}public void setTag(Object t){tag=t;}
 public int getVisibility(){return visibility;}public void setVisibility(int v){visibility=v;}
}''',
'android/view/ViewGroup.java': '''package android.view;public class ViewGroup extends View implements ViewParent {public void add(View v){v.setParent(this);} }''',
'android/widget/TextView.java': '''package android.widget;public class TextView extends android.view.View {private CharSequence text="";public CharSequence getText(){return text;}public void setText(CharSequence t){text=t;}}''',
'android/text/TextUtils.java': '''package android.text;public final class TextUtils {public static CharSequence stringOrSpannedString(CharSequence s){return s.toString();}}''',
'dev/yoo/test/MemoryPrefs.java': '''package dev.yoo.test;
import android.content.SharedPreferences;import java.util.*;
public class MemoryPrefs implements SharedPreferences {
 private final Map<String,Object> values=new LinkedHashMap<>();private final Set<OnSharedPreferenceChangeListener> listeners=new LinkedHashSet<>();
 public Map<String,?> getAll(){return new LinkedHashMap<>(values);}public String getString(String k,String d){return (String)values.getOrDefault(k,d);}
 @SuppressWarnings("unchecked") public Set<String>getStringSet(String k,Set<String>d){return (Set<String>)values.getOrDefault(k,d);}
 public int getInt(String k,int d){return (Integer)values.getOrDefault(k,d);}public long getLong(String k,long d){return (Long)values.getOrDefault(k,d);}public float getFloat(String k,float d){return (Float)values.getOrDefault(k,d);}public boolean getBoolean(String k,boolean d){return (Boolean)values.getOrDefault(k,d);}public boolean contains(String k){return values.containsKey(k);}
 public Editor edit(){return new E();}public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listeners.add(l);}public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listeners.remove(l);}public int listenerCount(){return listeners.size();}
 public class E implements Editor{Map<String,Object> changes=new LinkedHashMap<>();boolean clear;
 public Editor putString(String k,String v){changes.put(k,v);return this;}public Editor putStringSet(String k,Set<String>v){changes.put(k,v);return this;}public Editor putInt(String k,int v){changes.put(k,v);return this;}public Editor putLong(String k,long v){changes.put(k,v);return this;}public Editor putFloat(String k,float v){changes.put(k,v);return this;}public Editor putBoolean(String k,boolean v){changes.put(k,v);return this;}public Editor remove(String k){changes.put(k,null);return this;}public Editor clear(){clear=true;return this;}public boolean commit(){apply();return true;}
 public void apply(){if(clear)values.clear();changes.forEach((k,v)->{if(v==null)values.remove(k);else values.put(k,v);});for(String k:changes.keySet())for(OnSharedPreferenceChangeListener l:new ArrayList<>(listeners))l.onSharedPreferenceChanged(MemoryPrefs.this,k);}}
}''',
'dev/yoo/preferences/YooStorage.java': '''package dev.yoo.preferences;import android.content.*;import java.util.*;import dev.yoo.test.MemoryPrefs;
public final class YooStorage {private static final Map<String,MemoryPrefs> prefs=new HashMap<>();public static MemoryPrefs preferences(Context c,String n){return prefs.computeIfAbsent(n,k->new MemoryPrefs());}public static void reset(){prefs.clear();}}
''',
'dev/yoo/hooks/api/runtime/WeChatVersionApi.java': '''package dev.yoo.hooks.api.runtime;public final class WeChatVersionApi {
 public static String runtime="unknown-host|patch-a";public static String buildCacheKey(android.content.Context c,ClassLoader l){return runtime+"|loader="+System.identityHashCode(l);}public static String buildCacheKey(android.content.Context c,ClassLoader l,String s){return buildCacheKey(c,l)+"|schema="+s;}
}''',
'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils;import java.lang.reflect.*;import java.util.*;
public final class KavaReflector {
 public static Class<?> loadClass(String n,ClassLoader l){try{return Class.forName(n,false,l);}catch(Exception e){return null;}}
 public static List<Field> declaredFields(Class<?> c){return Arrays.asList(c.getDeclaredFields());}
 public static boolean isStatic(Field f){return Modifier.isStatic(f.getModifiers());}public static boolean isStatic(Method m){return Modifier.isStatic(m.getModifiers());}public static boolean isAbstract(Method m){return Modifier.isAbstract(m.getModifiers());}
 public static Method findMethodRecursive(Class<?> c,String n,Class<?>...p){while(c!=null){try{Method m=c.getDeclaredMethod(n,p);m.trySetAccessible();return m;}catch(NoSuchMethodException e){c=c.getSuperclass();}}return null;}
 public static Object readField(Field f,Object o){if(f==null)return null;try{f.trySetAccessible();return f.get(o);}catch(Exception e){return null;}}
 public static Object invoke(Method m,Object o,Object...a){if(m==null)return null;try{m.trySetAccessible();return m.invoke(o,a);}catch(Exception e){return null;}}
}''',
'dev/yoo/utils/HLog.java': '''package dev.yoo.utils;public final class HLog {private static final Object LOCK=new Object();private static final java.util.List<String> messages=new java.util.ArrayList<>();public static void e(String m,Throwable e){e(m);}public static void e(String m){synchronized(LOCK){messages.add(m);LOCK.notifyAll();}}public static void awaitMessage(String text)throws Exception{long end=System.currentTimeMillis()+5000;synchronized(LOCK){while(messages.stream().noneMatch(m->m.contains(text))){long left=end-System.currentTimeMillis();if(left<=0)throw new AssertionError("missing log "+text);LOCK.wait(left);}}}public static void reset(){synchronized(LOCK){messages.clear();}}}''',
'dev/yoo/event/Events.java': 'package dev.yoo.event;public final class Events {public static class DexReady {}}',
'dev/yoo/hooks/core/BaseFeature.java': '''package dev.yoo.hooks.core;import java.util.function.Consumer;
public abstract class BaseFeature {public abstract String featureId();public abstract String name();protected void onFeatureInit(FeatureContext c){}protected abstract void onFeatureInstall(FeatureContext c);protected void onFeatureDestroy(FeatureContext c){}public void onInit(FeatureContext c){onFeatureInit(c);}public void install(FeatureContext c){onFeatureInstall(c);}public void onDestroy(FeatureContext c){onFeatureDestroy(c);}protected void registerSettingsProvider(Object p){}protected <T> void subscribe(Class<T>t,Consumer<T>f){} }
''',
'dev/yoo/hooks/core/FeatureContext.java': '''package dev.yoo.hooks.core;
public final class FeatureContext {private final android.content.Context context;private final ClassLoader loader;private final org.luckypray.dexkit.DexKitBridge bridge;
 public FeatureContext(android.content.Context c,ClassLoader l,org.luckypray.dexkit.DexKitBridge b){context=c;loader=l;bridge=b;}
 public android.content.Context hostContext(){return context;}public ClassLoader hostClassLoader(){return loader;}public org.luckypray.dexkit.DexKitBridge dexKitBridge(){return bridge;}}
''',
'dev/yoo/compat/xposed/XposedBridge.java': '''package dev.yoo.compat.xposed;
import java.lang.reflect.*;import java.util.*;import java.util.concurrent.Callable;
public final class XposedBridge {
 private static final Object LOCK=new Object();public static final Map<Member,List<XC_MethodHook>> hooks=new LinkedHashMap<>();public static final Set<Member> fail=new HashSet<>();public static Runnable beforeHook;
 public static XC_MethodHook.Unhook hookMethod(Member m,XC_MethodHook h){synchronized(LOCK){if(beforeHook!=null)beforeHook.run();if(fail.contains(m))return null;hooks.computeIfAbsent(m,k->new ArrayList<>()).add(h);LOCK.notifyAll();return h.new Unhook(m);}}
 public static void unhookMethod(Member m,XC_MethodHook h){synchronized(LOCK){List<XC_MethodHook> list=hooks.get(m);if(list!=null){list.remove(h);if(list.isEmpty())hooks.remove(m);}}}
 public static Object call(Method m,Object o,Object[]a,Callable<Object> original)throws Throwable {
 List<XC_MethodHook> list;synchronized(LOCK){list=new ArrayList<>(hooks.getOrDefault(m,Collections.emptyList()));}
 XC_MethodHook.MethodHookParam p=new XC_MethodHook.MethodHookParam();p.method=m;p.thisObject=o;p.args=a;
 for(XC_MethodHook h:list)h.beforeHookedMethod(p);try{p.outcome(original.call(),null,false);}catch(Throwable e){p.outcome(null,e,false);}Collections.reverse(list);for(XC_MethodHook h:list)h.afterHookedMethod(p);return p.getResultOrThrowable();}
 public static void awaitHooks(int n)throws Exception{long end=System.currentTimeMillis()+5000;synchronized(LOCK){while(hooks.size()<n){long left=end-System.currentTimeMillis();if(left<=0)throw new AssertionError("missing hooks "+n);LOCK.wait(left);}}}
 public static void reset(){synchronized(LOCK){hooks.clear();fail.clear();beforeHook=null;}}
}''',
'com/tencent/mm/storage/Message.java': '''package com.tencent.mm.storage;public class Message {private final long time,id;public Message(long t,long i){time=t;id=i;}public long getCreateTime(){return time;}public long getMsgId(){return id;}}''',
'com/tencent/mm/view/recyclerview/WxRecyclerAdapter.java': '''package com.tencent.mm.view.recyclerview;public class WxRecyclerAdapter {public java.util.List<?> getData(){return null;}}''',
'com/tencent/mm/ui/chatting/viewitems/Holder.java': '''package com.tencent.mm.ui.chatting.viewitems;public class Holder {public android.widget.TextView timeTV;}''',
}

DEXKIT = {
'org/luckypray/dexkit/query/matchers/MethodMatcher.java': '''package org.luckypray.dexkit.query.matchers;public class MethodMatcher {public java.util.List<String> strings;public MethodMatcher usingEqStrings(String...s){strings=java.util.Arrays.asList(s);return this;}}''',
'org/luckypray/dexkit/query/FindMethod.java': '''package org.luckypray.dexkit.query;public class FindMethod {public org.luckypray.dexkit.query.matchers.MethodMatcher matcher;public FindMethod matcher(org.luckypray.dexkit.query.matchers.MethodMatcher m){matcher=m;return this;}}''',
'org/luckypray/dexkit/result/FieldData.java': '''package org.luckypray.dexkit.result;public class FieldData {public final java.lang.reflect.Field value;public FieldData(java.lang.reflect.Field f){value=f;}public String getName(){return value.getName();}public String getTypeName(){return value.getType().getName();}public String getDeclaredClassName(){return value.getDeclaringClass().getName();}}''',
'org/luckypray/dexkit/result/UsingFieldData.java': '''package org.luckypray.dexkit.result;public class UsingFieldData {private final FieldData f;public UsingFieldData(java.lang.reflect.Field f){this.f=new FieldData(f);}public FieldData getField(){return f;}}''',
'org/luckypray/dexkit/result/MethodData.java': '''package org.luckypray.dexkit.result;import java.lang.reflect.*;import java.util.*;public class MethodData {public final Method method;public final List<String> strings;public final List<UsingFieldData> fields=new ArrayList<>();public MethodData(Method m,String...s){method=m;strings=Arrays.asList(s);}public boolean isConstructor(){return false;}public List<String>getUsingStrings(){return strings;}public List<UsingFieldData>getUsingFields(){return fields;}public Method getMethodInstance(ClassLoader l){return method;}}''',
'org/luckypray/dexkit/DexKitBridge.java': '''package org.luckypray.dexkit;import java.util.*;import org.luckypray.dexkit.query.FindMethod;import org.luckypray.dexkit.result.MethodData;
public class DexKitBridge {public final List<MethodData> entries=new ArrayList<>();public int queries;public RuntimeException failure;public Runnable onQuery;
 public List<MethodData>findMethod(FindMethod q){try{if(!(Boolean)Class.forName("dev.yoo.hooks.core.DexInstallScheduler").getMethod("isInDexKitTask").invoke(null))throw new AssertionError("escaped DexKit serial lane");}catch(ReflectiveOperationException e){throw new AssertionError(e);}
 queries++;if(onQuery!=null)onQuery.run();if(failure!=null)throw failure;List<MethodData>result=new ArrayList<>();for(MethodData d:entries)if(d.strings.containsAll(q.matcher.strings))result.add(d);return result;}
}''',
}
