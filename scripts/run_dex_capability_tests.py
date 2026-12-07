#!/usr/bin/env python3
"""Compile the production capability policy and exact DexFinder guard/cache methods.

Only Android clock/looper, preferences, logging and member-readiness boundaries are
stubbed. No native DexKit scan, real WeChat code, database or APK is executed.
"""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
DEX = ROOT / 'app/src/main/java/dev/yoo/dexkit/DexFinder.java'
POLICY = ROOT / 'app/src/main/java/dev/yoo/compat/CapabilityResolutionPolicy.java'


def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start + len(signature))
    state = 'code'
    depth = 0
    i = opening
    while i < len(source):
        char = source[i]
        nxt = source[i + 1:i + 2]
        if state == 'code':
            if char == '/' and nxt == '/': state = 'line'; i += 2; continue
            if char == '/' and nxt == '*': state = 'comment'; i += 2; continue
            if char == '"': state = 'string'
            elif char == "'": state = 'char'
            elif char == '{': depth += 1
            elif char == '}':
                depth -= 1
                if depth == 0: return source[start:i + 1]
        elif state == 'line':
            if char == '\n': state = 'code'
        elif state == 'comment':
            if char == '*' and nxt == '/': state = 'code'; i += 2; continue
        else:
            if char == '\\': i += 2; continue
            if (state == 'string' and char == '"') or (state == 'char' and char == "'"): state = 'code'
        i += 1
    raise RuntimeError('Unbalanced production method')


HARNESS = r'''package dev.yoo.dexkit;
import java.lang.reflect.*;
import java.util.*;
import dev.yoo.compat.CapabilityResolutionPolicy;
import dev.yoo.utils.KavaReflector;
public final class DexCapabilityHarness {
    private static final String TAG="[test]";
    private final ClassLoader classLoader;
    private final String runtimeCacheKey="synthetic-current-runtime";
    public boolean isWarmupComplete(){return resolvedAll;}
    private final CapabilityResolutionPolicy resolutionPolicy=new CapabilityResolutionPolicy(3,250L);
    private final ThreadLocal<String> activeCapability=new ThreadLocal<>();
    private final Set<String> invalidCacheItems=new LinkedHashSet<>();
    private Map<String,?> cacheReadSnapshot;
    private final FakePreferences cachePrefs=new FakePreferences();
    public final Map<String,Boolean> ready=new HashMap<>();
    public int cacheLoads;
    public int deferredCalls;
    public int saves;
    private void saveCache(){saves++;}
    public void resolveDeferredForTest(){if(!dev.yoo.hooks.core.DexInstallScheduler.isInDexKitTask())throw new AssertionError("not owner lane");deferredCalls++;ready.put("resolveDeferredForTest",true);}
    public boolean resolvedAll;
    public Object hostProfile;
    public Class<?> receiveLuckyMoneyClass, receiveLuckyMoneyUnionClass, openLuckyMoneyClass, openLuckyMoneyUnionClass;
    public Class<?> sendTextMsgClass, sendPatSceneClass, transferOperationClass, transferQueryClass, protobufNetSceneBaseClass;
    public boolean supportsQueue(Class<?> type){return hasQueueSendMethodForRequests(type);}
    public DexCapabilityHarness(ClassLoader loader){classLoader=loader;}
    private boolean cacheLoadAttempted;
    private boolean loadCache(){cacheLoadAttempted=true;cacheLoads++;return false;}
    private boolean isCapabilityReady(String key){return Boolean.TRUE.equals(ready.get(key));}
    public void run(String key,Runnable action){resolveCapability(key,action);}
    public boolean skip(String key){return ensureSnapshotLoaded(key);}
    public Map<String,CapabilityResolutionPolicy.State> states(){return resolutionPolicy.snapshot();}
    public void put(String key,String value){cachePrefs.data.put(key,value);}
    public String get(String key){return readCachedString(key,"");}
    public void snapshot(Map<String,?> data){cacheReadSnapshot=data;}
    public Method decode(String value){return loadMethodSpec(value);}
    public String encode(Method value){return methodSpec(value);}
    public List<Method> methods(String key){return loadMethodList(key);}
    public List<Class<?>> classes(String key){return loadClassList(key);}
    public boolean invalid(String key){return invalidCacheItems.contains(key);}
    private static final class FakePreferences {
        final Map<String,Object> data=new HashMap<>();
        String getString(String key,String fallback){Object value=data.get(key);return value instanceof String?(String)value:fallback;}
        boolean getBoolean(String key,boolean fallback){Object value=data.get(key);return value instanceof Boolean?(Boolean)value:fallback;}
    }
    __METHODS__
}
'''

SUPPORT = {
'android/os/Looper.java': '''package android.os; public final class Looper {private static final Looper MAIN=new Looper(); public static boolean main; public static Looper getMainLooper(){return MAIN;} public static Looper myLooper(){return main?MAIN:null;}}''',
'android/os/SystemClock.java': '''package android.os; public final class SystemClock {public static long now=1000L; public static long elapsedRealtime(){return now;}}''',
'dev/yoo/utils/HLog.java': '''package dev.yoo.utils; public final class HLog {public static int errors; public static void e(String text,Throwable failure){errors++;}}''',
'dev/yoo/utils/KavaReflector.java': '''package dev.yoo.utils; import java.lang.reflect.*; public final class KavaReflector {public static Class<?> loadClass(String name,ClassLoader loader){try{return Class.forName(name,false,loader);}catch(ClassNotFoundException failure){return null;}} public static Method[] declaredMethods(Class<?> owner){return owner.getDeclaredMethods();} public static Method findDeclaredMethod(Class<?> owner,String name,Class<?>... args){try{return accessible(owner.getDeclaredMethod(name,args));}catch(NoSuchMethodException missing){return null;}} public static Object invokeOrThrow(Method method,Object target,Object... args)throws Throwable{return method.invoke(target,args);} public static <T extends AccessibleObject>T accessible(T member){member.setAccessible(true);return member;}}''',
'dev/yoo/hooks/core/DexInstallScheduler.java': '''package dev.yoo.hooks.core; import java.util.*; import java.util.concurrent.*; public final class DexInstallScheduler {public enum Stage{BRIDGE} public static boolean owner=true; public static final List<Callable<Boolean>> pending=new ArrayList<>(); public static boolean isInDexKitTask(){return owner;} public static void scheduleTask(String key,String label,Stage stage,int priority,Callable<Boolean> task){pending.add(task);} public static boolean drain()throws Exception{boolean old=owner;owner=true;try{return pending.remove(0).call();}finally{owner=old;}}}''',
'fixtures/Renamed.java': '''package fixtures; public class Renamed {public String echo(int value,String[] names){return "ok";} public long number(){return 7L;} public static class Parent {public Number value(){return 1;}} public static class Child extends Parent {public Integer value(){return 1;}}}''',
}

SUITE = r'''import dev.yoo.compat.CapabilityResolutionPolicy;
import dev.yoo.dexkit.DexCapabilityHarness;
import java.lang.reflect.*;
import java.net.*;
import java.io.*;
import java.util.*;
public final class CapabilitySuite {
    public static class Scene {}
    public static class TextScene extends Scene {}
    public static class Queue { public boolean enqueue(Scene scene,int flags){return true;} }
    public static class NarrowQueue { public boolean enqueue(TextScene scene,int flags){return true;} }
    static int assertions;
    static void check(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
    public static void main(String[] arguments)throws Exception {
        CapabilityResolutionPolicy policy=new CapabilityResolutionPolicy(3,250L);
        check(policy.tryAcquire("a",0),"first attempt");
        policy.fail("a");
        check(!policy.tryAcquire("a",100),"cooldown");
        check(policy.tryAcquire("b",100),"sibling is independent");
        policy.complete("b",true);
        check(policy.tryAcquire("a",250),"bounded retry two");
        policy.complete("a",false);
        check(policy.tryAcquire("a",500),"bounded retry three");
        policy.complete("a",false);
        check(!policy.tryAcquire("a",1000),"attempt limit");
        check(policy.snapshot().get("b")==CapabilityResolutionPolicy.State.READY,"successful sibling retained");
        CapabilityResolutionPolicy fresh=new CapabilityResolutionPolicy(3,250L);
        check(fresh.tryAcquire("a",0),"new runtime can retry");
        DexCapabilityHarness harness=new DexCapabilityHarness(CapabilitySuite.class.getClassLoader());
        harness.resolvedAll=true;
        harness.sendTextMsgClass=TextScene.class;
        check(harness.supportsQueue(Queue.class),"network does not require lottery binding");
        harness.sendTextMsgClass=null;
        harness.protobufNetSceneBaseClass=Scene.class;
        check(harness.supportsQueue(Queue.class),"actual scene base can validate queue");
        check(!harness.supportsQueue(NarrowQueue.class),"unknown queue must accept the request, not only its subclass");
        harness.hostProfile=new Object();
        check(harness.supportsQueue(NarrowQueue.class),"existing exact-profile compatibility retained");
        harness.hostProfile=null;
        final int[] calls={0};
        harness.run("missing",()->{calls[0]++;throw new IllegalStateException("injected");});
        check(calls[0]==1,"completed global barrier does not suppress missing item");
        check(harness.states().get("missing")==CapabilityResolutionPolicy.State.FAILED,"failed item is not READY");
        harness.run("working",()->{calls[0]++;harness.ready.put("working",true);});
        check(calls[0]==2,"failed item did not block sibling");
        check(harness.states().get("working")==CapabilityResolutionPolicy.State.READY,"actual member readiness");
        harness.run("working",()->{throw new AssertionError("positive cache must not rescan");});
        check(harness.cacheLoads==1,"snapshot read once");
        check(harness.skip("missing"),"missing item cooldown blocks hot-loop");
        android.os.SystemClock.now+=300;
        check(!harness.skip("missing"),"missing item can be repaired later");
        DexCapabilityHarness ui=new DexCapabilityHarness(CapabilitySuite.class.getClassLoader());
        android.os.Looper.main=true;
        ui.run("ui",()->{throw new AssertionError("must not query DexKit on UI thread");});
        check(ui.states().isEmpty(),"UI callback does not spend background retry budget");
        android.os.Looper.main=false;
        DexCapabilityHarness deferred=new DexCapabilityHarness(CapabilitySuite.class.getClassLoader());
        dev.yoo.hooks.core.DexInstallScheduler.owner=false;
        check(deferred.skip("resolveDeferredForTest"),"off-lane caller returns unavailable without waiting for global lock");
        check(deferred.cacheLoads==0&&deferred.deferredCalls==0,"off-lane caller does not restore/scan synchronously");
        check(dev.yoo.hooks.core.DexInstallScheduler.pending.size()==1,"repair queued in existing scheduler");
        check(dev.yoo.hooks.core.DexInstallScheduler.drain(),"deferred repair reports actual readiness");
        check(deferred.deferredCalls==1,"kept owned method invoked once under owner lane");
        check(deferred.saves==1,"successful late repair persisted without clearing siblings");
        check(deferred.states().get("resolveDeferredForTest")==CapabilityResolutionPolicy.State.READY,"late repair records actual status");
        dev.yoo.hooks.core.DexInstallScheduler.owner=true;
        boolean cancelled=false;
        try{harness.run("cancel",()->{throw new RuntimeException(new java.util.concurrent.CancellationException("cancel"));});}catch(java.util.concurrent.CancellationException expected){cancelled=true;}
        check(cancelled,"wrapped cancellation propagates");
        check(harness.states().get("cancel")!=CapabilityResolutionPolicy.State.READY,"cancelled task not installed");
        Class<?> owner=Class.forName("fixtures.Renamed");
        Method echo=owner.getDeclaredMethod("echo",int.class,String[].class);
        String spec=harness.encode(echo);
        check(spec.endsWith(":java.lang.String"),"return type stored");
        check(echo.equals(harness.decode(spec)),"complete descriptor roundtrip");
        check(harness.decode(spec.replace(":java.lang.String",":java.lang.Object"))==null,"wrong return rejected");
        check(harness.decode(spec.substring(0,spec.lastIndexOf(':')))==null,"old unversioned descriptor rejected");
        check(harness.decode(spec.replace("(int,","(long,"))==null,"wrong parameter rejected");
        check(harness.decode("bad-descriptor")==null,"malformed descriptor rejected");
        Class<?> child=Class.forName("fixtures.Renamed$Child");
        Method bridge=null,concrete=null;
        for(Method method:child.getDeclaredMethods()){if(method.getReturnType()==Number.class)bridge=method;else if(method.getReturnType()==Integer.class)concrete=method;}
        check(bridge!=null&&concrete!=null,"covariant fixture contains return-type bridge");
        check(harness.decode(harness.encode(bridge)).equals(bridge),"bridge return preserved");
        check(harness.decode(harness.encode(concrete)).equals(concrete),"concrete return preserved");
        harness.put("good",spec);
        harness.put("mixed",spec+"\nbad-descriptor");
        check(harness.methods("mixed").isEmpty(),"method lists are all-or-miss");
        check(harness.invalid("mixed"),"only invalid item marked");
        check(harness.get("good").equals(spec),"bad sibling does not clear valid entry");
        harness.put("classes","fixtures.Renamed,missing.Type");
        check(harness.classes("classes").isEmpty(),"class lists are all-or-miss, no null member");
        check(harness.invalid("classes"),"bad class list isolated");
        harness.snapshot(Map.of("atomic","old"));
        harness.put("atomic","new");
        check(harness.get("atomic").equals("old"),"one metadata/member snapshot");
        harness.snapshot(null);
        check(harness.get("atomic").equals("new"),"snapshot does not replace live preferences globally");
        URL url=new File(arguments[0]).toURI().toURL();
        try(URLClassLoader first=new URLClassLoader(new URL[]{url},null);URLClassLoader second=new URLClassLoader(new URL[]{url},null)){
            DexCapabilityHarness one=new DexCapabilityHarness(first),two=new DexCapabilityHarness(second);
            Method a=one.decode(spec),b=two.decode(spec);
            check(a!=null&&b!=null,"descriptor resolves in both independent loaders");
            check(a.getDeclaringClass()!=b.getDeclaringClass(),"actual loader class identity isolated");
            check(a.getDeclaringClass().getClassLoader()==first,"first method uses current loader");
            check(b.getDeclaringClass().getClassLoader()==second,"second method uses current loader");
        }
        System.out.println("Dex capability policy/production guard/descriptor tests PASS: "+assertions+" assertions");
    }
}
'''


def main():
    source = DEX.read_text(encoding='utf-8')
    signatures = (
        'private boolean ensureSnapshotLoaded(', 'private boolean beginCapability(',
        'private void resolveCapability(', 'private static void throwIfCancelled(',
        'private String readCachedString(', 'private boolean readCachedBoolean(',
        'private List<Class<?>> loadClassList(', 'private List<Method> loadMethodList(',
        'private Method loadMethodSpec(', 'private Class<?>[] parseParamTypes(',
        'private Class<?> typeOf(', 'private String methodSpec(',
        'private boolean hasQueueSendMethodForRequests(', 'private boolean hasQueueSendMethodForRequest(',
        'private void scheduleCapabilityRepair(', 'private static String cachePartition(',
    )
    bodies = '\n\n'.join(method(source, signature) for signature in signatures)
    # Only the containing test class is renamed; the production deferred-repair body is verbatim.
    bodies = bodies.replace('DexFinder.class', 'DexCapabilityHarness.class')
    if 'return !cacheDescriptorInvalid' in source:
        raise SystemExit('Global bad-descriptor invalidation returned')
    if 'if (resolvedAll)' in method(source, 'private boolean ensureSnapshotLoaded('):
        raise SystemExit('Global snapshot still suppresses missing capability')
    if 'snapshotReady ? CACHE_SNAPSHOT_VERSION' in source:
        raise SystemExit('Partial positive snapshots must remain readable')
    java = os.environ.get('JAVA') or str(ROOT.parent / '.dev-tools/jdk-21.0.10/bin/java.exe')
    javac = os.environ.get('JAVAC') or str(ROOT.parent / '.dev-tools/jdk-21.0.10/bin/javac.exe')
    temp_root = ROOT.parent / '.dev-tools/temp'
    temp_root.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='wxenh-capability-tests-', dir=temp_root) as temporary:
        work = Path(temporary)
        sources = [POLICY]
        files = dict(SUPPORT)
        files['dev/yoo/dexkit/DexCapabilityHarness.java'] = HARNESS.replace('__METHODS__', bodies)
        files['CapabilitySuite.java'] = SUITE
        for relative, content in files.items():
            target = work / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding='utf-8')
            sources.append(target)
        output = work / 'classes'
        output.mkdir()
        subprocess.run([javac, '-encoding', 'UTF-8', '-d', str(output), *map(str, sources)], check=True)
        subprocess.run([java, '-cp', str(output), 'CapabilitySuite', str(output)], check=True)
    print('No Gradle, native DexKit, real host, APK or database was executed.')


if __name__ == '__main__':
    main()
