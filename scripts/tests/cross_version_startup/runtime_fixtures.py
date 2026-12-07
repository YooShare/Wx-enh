"""Runtime entry fixtures for executing real API102/lifecycle coordination on JVM."""
JAVA = {
 "android/content/pm/ApplicationInfo.java": '''package android.content.pm;
public class ApplicationInfo {public String packageName="com.tencent.mm",processName="com.tencent.mm",className,sourceDir="/fixture/base.apk";}''',
 "android/content/pm/PackageInfo.java": '''package android.content.pm;
public class PackageInfo {public String packageName="com.tencent.mm",versionName="8.1.0";public int versionCode=4000;public long getLongVersionCode(){return versionCode;}}''',
 "android/content/pm/PackageManager.java": '''package android.content.pm;
public class PackageManager {public PackageInfo info=new PackageInfo();public PackageInfo getPackageInfo(String pkg,int flags){return info;}}''',
 "android/content/Context.java": '''package android.content;
public class Context {
 public String packageName="com.tencent.mm"; public final android.content.pm.PackageManager packages=new android.content.pm.PackageManager();
 public String getPackageName(){return packageName;} public android.content.pm.PackageManager getPackageManager(){return packages;}
 public ClassLoader getClassLoader(){return getClass().getClassLoader();}
}''',
 "android/app/Application.java": '''package android.app; public class Application extends android.content.Context {public void attach(android.content.Context context){} public void onCreate(){}}''',
 "android/os/Process.java": '''package android.os; public final class Process {public static boolean bits64=true;public static boolean is64Bit(){return bits64;}}''',
 "android/os/Build.java": '''package android.os; public final class Build {public static final class VERSION {public static final int SDK_INT=37;}}''',
 "io/github/libxposed/api/XposedModule.java": '''package io.github.libxposed.api;
public class XposedModule {
 public static final int PRIORITY_HIGHEST=10000;
 public interface ModuleLoadedParam {String getProcessName();boolean isSystemServer();}
 public interface PackageReadyParam {boolean isFirstPackage();String getPackageName();android.content.pm.ApplicationInfo getApplicationInfo();ClassLoader getClassLoader();}
 public void onModuleLoaded(ModuleLoadedParam param){} public void onPackageReady(PackageReadyParam param){}
 public android.content.pm.ApplicationInfo getModuleApplicationInfo(){return new android.content.pm.ApplicationInfo();}
}''',
 "dev/yoo/compat/xposed/HostPackage.java": '''package dev.yoo.compat.xposed;
public class HostPackage {
 public final String packageName,processName,versionName;public final long versionCode;public final ClassLoader classLoader;public final android.content.pm.ApplicationInfo appInfo;
 public HostPackage(String pkg,String process,ClassLoader loader,android.content.pm.ApplicationInfo app,String version,long code){packageName=pkg;processName=process;classLoader=loader;appInfo=app;versionName=version;versionCode=code;}
}''',
 "dev/yoo/compat/xposed/XC_MethodHook.java": '''package dev.yoo.compat.xposed;
public class XC_MethodHook {
 public static final int PRIORITY_HIGHEST=10000;public XC_MethodHook(){}public XC_MethodHook(int priority){}
 protected void beforeHookedMethod(MethodHookParam p)throws Throwable{}protected void afterHookedMethod(MethodHookParam p)throws Throwable{}
 public void before(Object receiver,Object... args)throws Throwable{MethodHookParam p=new MethodHookParam();p.thisObject=receiver;p.args=args;beforeHookedMethod(p);}
 public static class MethodHookParam {public Object thisObject;public Object[] args;public boolean hasThrowable(){return false;}}
 public static class Unhook {private final Runnable action;public Unhook(Runnable r){action=r;}public void unhook(){action.run();}}
}''',
 "dev/yoo/compat/xposed/XposedBridge.java": '''package dev.yoo.compat.xposed;
import java.lang.reflect.*;import java.util.*;
public final class XposedBridge {
 public record Registration(Method method,XC_MethodHook callback){}
 public static final List<Registration> hooks=new ArrayList<>();
 public static int initialized;
 public static void initialize(io.github.libxposed.api.XposedModule module){initialized++;}
 public static XC_MethodHook.Unhook hookMethod(Method method,XC_MethodHook callback){Registration r=new Registration(method,callback);hooks.add(r);return new XC_MethodHook.Unhook(()->hooks.remove(r));}
}''',
 "dev/yoo/utils/HLog.java": '''package dev.yoo.utils;import java.util.*;
public final class HLog {public static final List<String> errors=new ArrayList<>();public static void e(String text){errors.add(text);}public static void e(String text,Throwable failure){errors.add(text+":"+failure);}}''',
 "dev/yoo/utils/KavaReflector.java": '''package dev.yoo.utils;import java.lang.reflect.*;
public final class KavaReflector {
 public static Class<?> loadClass(String name,ClassLoader loader){try{return Class.forName(name,false,loader);}catch(Throwable ignored){return null;}}
 public static Method findDeclaredMethod(Class<?> type,String name,Class<?>... params){try{return type.getDeclaredMethod(name,params);}catch(Throwable ignored){return null;}}
 public static Method findMethodRecursive(Class<?> type,String name,Class<?>... params){for(Class<?> c=type;c!=null;c=c.getSuperclass()){Method m=findDeclaredMethod(c,name,params);if(m!=null)return m;}return null;}
}''',
 "dev/yoo/hooks/core/HookRegistry.java": '''package dev.yoo.hooks.core;
public class HookRegistry {private static final HookRegistry INSTANCE=new HookRegistry();public static HookRegistry get(){return INSTANCE;}public void add(dev.yoo.compat.xposed.XC_MethodHook.Unhook handle){}}''',
 "dev/yoo/hooks/core/DexInstallScheduler.java": '''package dev.yoo.hooks.core;
public final class DexInstallScheduler {public static boolean inGate;public static void runDexKitTask(Runnable task){inGate=true;try{task.run();}finally{inGate=false;}}}''',
 "dev/yoo/hooks/core/FeatureContext.java": '''package dev.yoo.hooks.core;public class FeatureContext {public FeatureContext(Object... args){}}''',
 "dev/yoo/hooks/core/FeatureManager.java": '''package dev.yoo.hooks.core;public class FeatureManager {public static int installs;public void installAll(FeatureContext context){if(!DexInstallScheduler.inGate)throw new AssertionError("outside serial gate");installs++;}}''',
 "dev/yoo/hooks/core/FeatureRegistry.java": '''package dev.yoo.hooks.core;public final class FeatureRegistry {public static FeatureManager createDefaultManager(){return new FeatureManager();}}''',
 "dev/yoo/event/EventBus.java": '''package dev.yoo.event;public class EventBus {public static EventBus get(){return new EventBus();}}''',
 "dev/yoo/ui/UIRegistry.java": '''package dev.yoo.ui;public class UIRegistry {public static UIRegistry get(){return new UIRegistry();}}''',
 "dev/yoo/preferences/ConfigStore.java": '''package dev.yoo.preferences;public class ConfigStore {public ConfigStore(android.content.Context context){}}''',
 "dev/yoo/loader/utils/NativeLibraryLoader.java": '''package dev.yoo.loader.utils;
public class NativeLibraryLoader {
 public static Throwable silkError;public static boolean failDex;public static int dexLoads,silkLoads;
 public static void registerModuleApkPath(String path){}
 public void loadDexKit(android.content.Context c,ClassLoader loader){dexLoads++;if(failDex)throw new IllegalStateException("required dex missing");}
 public boolean loadSilkCodec(android.content.Context c,ClassLoader loader){silkLoads++;if(silkError instanceof RuntimeException r)throw r;if(silkError instanceof Error e)throw e;return true;}
}''',
 "org/luckypray/dexkit/DexKitBridge.java": '''package org.luckypray.dexkit;public class DexKitBridge {public static DexKitBridge createManaged(String path,long idle){return new DexKitBridge();}}''',
 "dev/yoo/dexkit/DexFinder.java": '''package dev.yoo.dexkit;public class DexFinder {public Class<?> marsCdnManagerClass;public DexFinder(org.luckypray.dexkit.DexKitBridge bridge,ClassLoader loader,android.content.Context context){}}''',
 "dev/yoo/dexkit/DexBridgeHolder.java": '''package dev.yoo.dexkit;public class DexBridgeHolder {public DexBridgeHolder(Object... args){}}''',
 "dev/yoo/hooks/api/media/WeChatImageApi.java": '''package dev.yoo.hooks.api.media;
public final class WeChatImageApi {public interface Logger {void log(String text);}public static int installs;
 public static void installMarsCdnManagerHook(ClassLoader loader,Logger logger){installs++;}
 public static void installMarsCdnManagerHook(Class<?> type,Logger logger){installs++;}
}''',
 "dev/yoo/crash/CrashReportRuntime.java": '''package dev.yoo.crash;public final class CrashReportRuntime {public static void prepare(android.app.Application app){}public static void install(android.app.Application app,ClassLoader loader){}}''',
 "dev/yoo/hooks/items/script/ScriptPluginRuntime.java": '''package dev.yoo.hooks.items.script;public final class ScriptPluginRuntime {public static void installAppBrandProcess(android.app.Application app,ClassLoader loader,String process){}}''',
 "dev/yoo/hooks/items/script/agent/ModuleResourceContext.java": '''package dev.yoo.hooks.items.script.agent;public final class ModuleResourceContext {public static android.content.Context createModuleContext(android.content.Context context){return context;}}''',
}
