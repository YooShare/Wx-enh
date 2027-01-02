"""Installer-only JVM fixtures. Android API signatures come from android.jar."""
JAVA = {
 "dev/yoo/utils/HLog.java": '''package dev.yoo.utils; public final class HLog {
 public static int errors; public static void e(String text) { errors++; }
 public static void e(String text,Throwable error) { errors++; }
}''',
 "dev/yoo/compat/xposed/XC_MethodHook.java": '''package dev.yoo.compat.xposed;
public class XC_MethodHook {
 protected void beforeHookedMethod(MethodHookParam p) throws Throwable {}
 protected void afterHookedMethod(MethodHookParam p) throws Throwable {}
 public static class MethodHookParam {
  public Object thisObject; public Object[] args; public Object getResult(){return null;}
  public void setResult(Object result){} public boolean hasThrowable(){return false;}
 }
 public static class Unhook {
  public final java.lang.reflect.Member member; private final Runnable action;
  public Unhook(java.lang.reflect.Member m,Runnable r){member=m;action=r;}
  public void unhook(){action.run();}
 }
}''',
 "dev/yoo/hooks/core/HookRegistry.java": '''package dev.yoo.hooks.core;
import java.util.*; import java.lang.reflect.*; import java.util.concurrent.CancellationException;
import dev.yoo.compat.xposed.XC_MethodHook;
public final class HookRegistry {
 private static final HookRegistry INSTANCE=new HookRegistry();
 public final List<XC_MethodHook.Unhook> handles=new ArrayList<>();
 public int attempts, failOn, cancelOn;
 public static HookRegistry get(){return INSTANCE;}
 public XC_MethodHook.Unhook hook(Member member,XC_MethodHook callback){
  attempts++; if(attempts==cancelOn)throw new CancellationException("unloaded generation");
  if(attempts==failOn)throw new IllegalStateException("injected hook failure");
  XC_MethodHook.Unhook[] box=new XC_MethodHook.Unhook[1];
  box[0]=new XC_MethodHook.Unhook(member,()->handles.remove(box[0]));handles.add(box[0]);return box[0];
 }
 public void add(XC_MethodHook.Unhook hook){handles.add(hook);}
 public void unhook(XC_MethodHook.Unhook hook){if(hook!=null)hook.unhook();}
 public void reset(){handles.clear();attempts=0;failOn=0;cancelOn=0;}
}''',
 "dev/yoo/compat/xposed/XposedBridge.java": '''package dev.yoo.compat.xposed;
public final class XposedBridge {
 public static java.util.Set<XC_MethodHook.Unhook> hookAllConstructors(Class<?> type,XC_MethodHook hook){return java.util.Set.of();}
}''',
 "dev/yoo/compat/xposed/XposedHelpers.java": '''package dev.yoo.compat.xposed;
public final class XposedHelpers { public static XC_MethodHook.Unhook findAndHookMethod(Class<?> type,String name,Object... args){return null;} }
''',
 "dev/yoo/utils/KavaReflector.java": '''package dev.yoo.utils;
import java.lang.reflect.*; import java.util.*;
public final class KavaReflector {
 public static Class<?> loadClass(String name,ClassLoader loader){try{return Class.forName(name,false,loader);}catch(Throwable ignored){return null;}}
 public static Method findDeclaredMethod(Class<?> type,String name,Class<?>... params){try{return type.getDeclaredMethod(name,params);}catch(Throwable ignored){return null;}}
 public static Method findMethodRecursive(Class<?> type,String name,Class<?>... params){
  for(Class<?> current=type;current!=null;current=current.getSuperclass()){Method m=findDeclaredMethod(current,name,params);if(m!=null)return m;}return null;
 }
 public static List<Method> declaredMethods(Class<?> type){return type==null?List.of():Arrays.asList(type.getDeclaredMethods());}
 public static List<Field> declaredFields(Class<?> type){return type==null?List.of():Arrays.asList(type.getDeclaredFields());}
 public static boolean isStatic(Method m){return Modifier.isStatic(m.getModifiers());}
 public static boolean isStatic(Field f){return Modifier.isStatic(f.getModifiers());}
 public static boolean isAbstract(Method m){return Modifier.isAbstract(m.getModifiers());}
 public static Object readField(Field f,Object target){return null;}
 public static Object invokeOrThrow(Method m,Object target,Object... args)throws Exception{return m.invoke(target,args);}
 public static Object invokeMethod(Object target,String name,Object... args){return null;}
 public static Object newInstanceByArgs(Class<?> type,Object[] args){return null;}
}''',
 "dev/yoo/dexkit/SettingsDexFinder.java": '''package dev.yoo.dexkit;
public class SettingsDexFinder {
 public Class<?> mainSettingsUIClass,plusSubMenuHelperClass;
 public java.lang.reflect.Method plusSubMenuAdapterMethod,plusSubMenuOnItemClickMethod;
}''',
 "dev/yoo/hooks/items/settings/SettingsEntrySettings.java": '''package dev.yoo.hooks.items.settings; public class SettingsEntrySettings {public SettingsEntrySettings(android.content.Context c){}}''',
 "dev/yoo/hooks/items/quickread/QuickMarkReadRuntime.java": '''package dev.yoo.hooks.items.quickread;
public final class QuickMarkReadRuntime {public static void markAllRead(android.content.Context c,boolean b){}}''',
  "dev/yoo/feature/restart/QuickRestartRuntime.java": '''package dev.yoo.feature.restart;
 public final class QuickRestartRuntime {
  public static boolean isEnabled(android.content.Context c){return false;}
  public static void restart(android.content.Context c){}
 }''',
 "dev/yoo/ui/SettingsUI.java": '''package dev.yoo.ui;
public final class SettingsUI { public static void show(android.content.Context c){} public static void showScriptPluginAgent(android.content.Context c){} }''',
 "dev/yoo/hooks/api/ui/YooAgentIconDrawable.java": '''package dev.yoo.hooks.api.ui;
public class YooAgentIconDrawable extends android.graphics.drawable.Drawable {
 public enum Frame {ROUNDED_RECTANGLE}
 public YooAgentIconDrawable(int color,Frame frame){}
 public void draw(android.graphics.Canvas canvas){} public void setAlpha(int alpha){}
 public void setColorFilter(android.graphics.ColorFilter filter){} public int getOpacity(){return 0;}
}''',
}
