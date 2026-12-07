package fixture;

import android.content.Context;
import android.os.Handler;
import dev.yoo.dexkit.DexCacheIdentity;
import dev.yoo.dexkit.DexMethodCache;
import dev.yoo.hooks.api.core.WeChatApis;
import dev.yoo.hooks.api.core.WechatApiFeature;
import dev.yoo.hooks.api.model.WeChatVersionInfo;
import dev.yoo.hooks.api.runtime.WeChatVersionApi;
import dev.yoo.hooks.core.DexInstallScheduler;
import dev.yoo.hooks.core.FeatureContext;
import dev.yoo.hooks.core.HookRegistry;
import dev.yoo.utils.HLog;

import java.io.File;
import java.lang.reflect.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Runs the unchanged production cache/scheduler/guard code against synthetic boundaries. */
public final class CacheIsolationSuite {
    private static final DexMethodCache CACHE = DexMethodCache.INSTANCE;
    private static int assertions;
    private static final List<String> cases = new ArrayList<>();
    private static Path work;
    private static Path classes;
    private interface Checked { void run() throws Throwable; }
    private static void test(String name, Checked body) throws Throwable {
        body.run(); cases.add(name); System.out.println("PASS " + name);
    }
    private static void check(boolean ok, String why) {
        assertions++; if (!ok) throw new AssertionError(why);
    }
    private static Object privateField(Object owner, String name) throws Exception {
        Class<?> type = owner instanceof Class<?> ? (Class<?>)owner : owner.getClass();
        Field field = type.getDeclaredField(name); field.setAccessible(true);
        return field.get(owner instanceof Class<?> ? null : owner);
    }
    private static Context context() throws Exception {
        Context c = new Context(); Path apk = work.resolve("synthetic.apk");
        if (!Files.exists(apk)) Files.write(apk, new byte[]{1,2,3});
        c.app.sourceDir = apk.toString(); c.files = work.resolve("app/files").toFile(); c.files.mkdirs();
        return c;
    }
    public static class Element { public File path; public Element(String path){this.path=new File(path);} }
    public static class PathList { public Object[] dexElements; public PathList(String path){dexElements=new Object[]{new Element(path)};} }
    public static class StableLoader extends ClassLoader {
        public PathList pathList; final String address; public String metadata="";
        StableLoader(String path,String address){super(CacheIsolationSuite.class.getClassLoader());this.pathList=new PathList(path);this.address=address;}
        public String toString(){return getClass().getName()+"@"+address+"["+((Element)pathList.dexElements[0]).path+"]"+metadata;}
    }
    public static class OtherLoader extends StableLoader { OtherLoader(String p){super(p,"ffff");} }
    public static String method(String input){return input;}
    public static int another(int input){return input;}
    public static class Parent { public String inherited(){return "";} }
    public static class Child extends Parent {}

    private static String descriptor(Method m) {
        StringBuilder d = new StringBuilder(type(m.getDeclaringClass())).append("->").append(m.getName()).append('(');
        for(Class<?> p:m.getParameterTypes())d.append(type(p));
        return d.append(')').append(type(m.getReturnType())).toString();
    }
    private static String type(Class<?> t) {
        if(t.isArray())return t.getName().replace('.','/');
        if(!t.isPrimitive())return "L"+t.getName().replace('.','/')+";";
        if(t==void.class)return "V"; if(t==int.class)return "I"; if(t==long.class)return "J";
        if(t==boolean.class)return "Z"; if(t==byte.class)return "B"; if(t==short.class)return "S";
        if(t==char.class)return "C"; if(t==float.class)return "F"; return "D";
    }
    private static String entry(String runtime,String name){return DexCacheIdentity.entryKey(runtime,name);}
    @SuppressWarnings("unchecked") private static Map<String,Object> states()throws Exception {
        return (Map<String,Object>)privateField(DexInstallScheduler.class,"states");
    }
    private static ThreadPoolExecutor executor()throws Exception {
        return (ThreadPoolExecutor)privateField(DexInstallScheduler.class,"executor");
    }
    private static void idle() throws Exception {
        ThreadPoolExecutor e=executor(); long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        do {
            e.submit(()->{}).get(8,TimeUnit.SECONDS);
            if(e.getQueue().isEmpty()&&e.getActiveCount()==0)return;
            Thread.yield();
        } while(System.nanoTime()<deadline);
        throw new AssertionError("scheduler did not settle");
    }
    private static void reset()throws Exception {
        HookRegistry.get().unhookAll(); DexInstallScheduler.INSTANCE.cancelAll(); idle();
        Handler.pending.clear(); ((AtomicInteger)privateField(DexInstallScheduler.class,"readyLevel")).set(0);
        HLog.reset(); ApiState.reset(); WeChatApis.clear();
    }
    private static void schedule(String key, Callable<Boolean> action){
        DexInstallScheduler.scheduleTask(key,key,DexInstallScheduler.Stage.EARLY,0,action);
    }
    private static void retries()throws Exception {for(int i=0;i<9;i++){Handler.drain();idle();}}

    public static void main(String[] args)throws Throwable {
        work=Path.of(args[0]);classes=Path.of(args[1]);
        test("identity_full_tail_and_framing",()->{
            check(!DexCacheIdentity.sameRuntime("p|n|c|v|t|d|m|loader-A","p|n|c|v|t|d|m|loader-B"),"loader tail ignored");
            check(!DexCacheIdentity.sameRuntime("p|n|c|v|t|d|m|loader|schema-A","p|n|c|v|t|d|m|loader|schema-B"),"schema ignored");
            check(!DexCacheIdentity.sameRuntime("", ""),"blank identity reused");
            check(!entry("a:b", "c").equals(entry("a", "b:c")),"framing aliases entries");
        });
        test("identity_cold_loader_stability_and_schema",()->{
            Context c=context(); StableLoader a=new StableLoader("/data/app/base.apk","abcdef");StableLoader b=new StableLoader("/data/app/base.apk","123456");
            String first=WeChatVersionApi.buildCacheKey(c,a);
            check(first.equals(WeChatVersionApi.buildCacheKey(c,b)),"equivalent cold loaders differ");
            check(first.startsWith(DexCacheIdentity.FORMAT+"|"),"unversioned key");
            check(!first.equals(WeChatVersionApi.buildCacheKey(c,new OtherLoader("/data/app/base.apk"))),"loader class ignored");
            check(!WeChatVersionApi.buildCacheKey(c,a,"schema-A").equals(WeChatVersionApi.buildCacheKey(c,a,"schema-B")),"feature schema ignored");
            a.pathList.dexElements=new Object[]{new Element("/data/app/changed.apk")};
            check(!first.equals(WeChatVersionApi.buildCacheKey(c,a)),"same loader path mutation ignored");
        });
        test("identity_each_runtime_component",()->{
            Context c=context();StableLoader l=new StableLoader("/data/app/base.apk","aa");String k=WeChatVersionApi.buildCacheKey(c,l);
            c.pkg="com.tencent.mm.synthetic";check(!k.equals(WeChatVersionApi.buildCacheKey(c,l)),"package ignored");c.pkg="com.tencent.mm";
            c.info.versionName="other";check(!k.equals(WeChatVersionApi.buildCacheKey(c,l)),"versionName ignored");c.info.versionName="8.synthetic";
            c.info.versionCode++;check(!k.equals(WeChatVersionApi.buildCacheKey(c,l)),"versionCode ignored");c.info.versionCode--;
            com.tencent.mm.boot.BuildConfig.CLIENT_VERSION++;check(!k.equals(WeChatVersionApi.buildCacheKey(c,l)),"clientVersion ignored");com.tencent.mm.boot.BuildConfig.CLIENT_VERSION--;
            File apk=new File(c.app.sourceDir);long old=apk.lastModified();check(apk.setLastModified(old+4000),"fixture mtime setup");check(!k.equals(WeChatVersionApi.buildCacheKey(c,l)),"APK mtime ignored");apk.setLastModified(old);
            l.metadata=" TINKER_ID=loaded-id";check(!k.equals(WeChatVersionApi.buildCacheKey(c,l)),"loaded Tinker id ignored");
        });
        test("identity_loaded_patch_not_newest_directory",()->{
            Context c=context();Path active=work.resolve("app/tinker/patch-loaded/dex/classes.dex");Files.createDirectories(active.getParent());Files.write(active,new byte[]{1});
            Path pending=work.resolve("app/tinker/patch-pending");Files.createDirectories(pending);Files.writeString(pending.resolve("patch.meta"),"NEW_TINKER_ID=not-loaded\npatch.client.ver=999999\n");pending.toFile().setLastModified(System.currentTimeMillis()+100000);
            StableLoader l=new StableLoader(active.toString(),"abcd");WeChatVersionInfo info=WeChatVersionApi.build(c,l);
            check("patch-loaded".equals(info.patchId),"pending patch substituted for loaded patch: "+info.patchId);
            check(!info.tinkerId.contains("not-loaded"),"metadata from unloaded directory");
            check(WeChatVersionApi.build(c,new StableLoader("/data/app/base.apk","abcd")).patchId.isEmpty(),"staged directory counted as running patch");
        });
        test("identity_unknown_metadata_stable_and_throttled",()->{
            Context c=context();ClassLoader l=new StableLoader("/data/app/base.apk","ab"){
                protected Class<?> loadClass(String n,boolean r)throws ClassNotFoundException{if(n.equals("com.tencent.mm.boot.BuildConfig"))throw new ClassNotFoundException(n);return super.loadClass(n,r);}
            };
            AtomicInteger logs=new AtomicInteger();WeChatVersionApi api=new WeChatVersionApi(c,l,s->logs.incrementAndGet());String key=api.cacheKey();
            for(int i=0;i<10;i++)check(key.equals(api.cacheKey()),"unknown metadata changed identity");
            check(logs.get()==1,"unknown metadata log not throttled");check(api.clientVersion().isEmpty(),"unknown metadata guessed");
        });
        Method method=CacheIsolationSuite.class.getMethod("method",String.class);Method another=CacheIsolationSuite.class.getMethod("another",int.class);
        ClassLoader loader=CacheIsolationSuite.class.getClassLoader();
        test("cache_cold_loader_structure_reuses_without_scan",()->{
            Context c=context();StableLoader a=new StableLoader("/data/app/base.apk","abcdef"),b=new StableLoader("/data/app/base.apk","123456");MemoryPreferences p=new MemoryPreferences();
            CACHE.save(p,WeChatVersionApi.buildCacheKey(c,a),"m",method);AtomicInteger scans=new AtomicInteger();
            Method hit=CACHE.load(p,WeChatVersionApi.buildCacheKey(c,b),b,"m");if(hit==null)scans.incrementAndGet();
            check(method.equals(hit)&&scans.get()==0,"equivalent cold-start loader forced rescan");
            b.pathList.dexElements=new Object[]{new Element("/data/app/changed.apk")};check(CACHE.load(p,WeChatVersionApi.buildCacheKey(c,b),b,"m")==null,"changed runtime reused descriptor");
        });
        test("cache_runtime_feature_partition_no_clear",()->{
            MemoryPreferences p=new MemoryPreferences();CACHE.save(p,"runtime|A","feature-one",method);CACHE.save(p,"runtime|B","feature-one",another);CACHE.save(p,"runtime|A","feature-two",another);
            check(method.equals(CACHE.load(p,"runtime|A",loader,"feature-one")),"runtime A lost");
            check(another.equals(CACHE.loadCrossProcess(p,"runtime|B",loader,"feature-one")),"runtime B lost");
            CACHE.clear(p,"runtime|A","feature-one");check(CACHE.load(p,"runtime|A",loader,"feature-one")==null,"current entry not cleared");
            check(another.equals(CACHE.load(p,"runtime|A",loader,"feature-two")),"sibling feature erased");
            check(another.equals(CACHE.load(p,"runtime|B",loader,"feature-one")),"sibling runtime erased");check(p.clears==0,"global preferences clear called");
        });
        test("cache_descriptor_failure_local_and_lists_atomic",()->{
            MemoryPreferences p=new MemoryPreferences();CACHE.save(p,"r","good",method);CACHE.save(p,"other","good",another);
            p.data.put(entry("r","bad"),"bad descriptor");check(CACHE.load(p,"r",loader,"bad")==null,"bad descriptor hit");
            p.data.put(entry("r","list"),descriptor(method)+"\nbad descriptor");check(CACHE.loadList(p,"r",loader,"list").isEmpty(),"partial method list returned");
            p.data.put(entry("r","list"),descriptor(method)+"\n");check(CACHE.loadListCrossProcess(p,"r",loader,"list").isEmpty(),"blank member partially restored");
            CACHE.saveList(p,"r","list",Arrays.asList(method,another,method));check(CACHE.loadList(p,"r",loader,"list").size()==2,"valid list not restored");
            check(method.equals(CACHE.load(p,"r",loader,"good")),"bad entry damaged sibling");check(another.equals(CACHE.load(p,"other",loader,"good")),"bad entry damaged other runtime");check(p.clears==0,"bad descriptor cleared prefs");
        });
        test("cache_return_parameter_owner_descriptor_validation",()->{
            MemoryPreferences p=new MemoryPreferences();String d=descriptor(method);
            p.data.put(entry("r","return"),d.substring(0,d.lastIndexOf(')')+1)+"I");check(CACHE.load(p,"r",loader,"return")==null,"wrong return descriptor accepted");
            p.data.put(entry("r","parameter"),d.replace("(Ljava/lang/String;)","(I)"));check(CACHE.load(p,"r",loader,"parameter")==null,"wrong parameter accepted");
            p.data.put(entry("r","owner"),type(Child.class)+"->inherited()Ljava/lang/String;");check(CACHE.load(p,"r",loader,"owner")==null,"inherited owner accepted");
        });
        test("cache_actual_loader_method_constructor_isolation",()->{
            URL[] urls={classes.toUri().toURL()};try(URLClassLoader a=new URLClassLoader(urls,null);URLClassLoader b=new URLClassLoader(urls,null)){
                Class<?> ownerA=a.loadClass("isolation.Owner"),payloadA=a.loadClass("isolation.Payload"),ownerB=b.loadClass("isolation.Owner"),payloadB=b.loadClass("isolation.Payload");
                Method source=ownerA.getMethod("echo",payloadA);MemoryPreferences p=new MemoryPreferences();CACHE.save(p,"stable-structure","m",source);CACHE.saveConstructor(p,"stable-structure","ctor",ownerA.getConstructor(payloadA));
                for(int i=0;i<12;i++){Method restored=CACHE.load(p,"stable-structure",b,"m");check(restored!=null&&restored.getDeclaringClass()==ownerB&&restored.getReturnType()==payloadB&&restored.getParameterTypes()[0]==payloadB,"Method object crossed actual loaders");}
                Constructor<?> ctor=CACHE.loadConstructor(p,"stable-structure",b,"ctor");check(ctor!=null&&ctor.getDeclaringClass()==ownerB&&ctor.getParameterTypes()[0]==payloadB,"Constructor crossed actual loaders");
                ClassLoader misrouted=new ClassLoader(null){protected Class<?> loadClass(String n,boolean r)throws ClassNotFoundException{if(n.equals("isolation.Owner"))return ownerA;if(n.equals("isolation.Payload"))return payloadB;return a.loadClass(n);}};
                CACHE.save(p,"stable-structure","output",ownerA.getMethod("output"));CACHE.save(p,"stable-structure","input",ownerA.getMethod("input",payloadA));
                check(CACHE.load(p,"stable-structure",misrouted,"output")==null,"foreign return class accepted");check(CACHE.load(p,"stable-structure",misrouted,"input")==null,"foreign parameter class accepted");
                check(CACHE.loadConstructor(p,"stable-structure",misrouted,"ctor")==null,"foreign constructor parameter accepted");
            }
        });
        test("cache_cancellation_propagates",()->{
            MemoryPreferences p=new MemoryPreferences();CancellationException cancel=new CancellationException("cache cancelled");p.failure=cancel;
            try{CACHE.load(p,"r",loader,"m");throw new AssertionError("cache cancellation swallowed");}catch(CancellationException e){check(e==cancel,"cache cancellation identity changed");}
        });
        test("scheduler_false_is_not_success_and_retry_is_bounded",()->{
            reset();AtomicInteger attempts=new AtomicInteger();schedule("false",()->{attempts.incrementAndGet();return false;});idle();
            Object state=states().get("false");check(!((AtomicBoolean)privateField(state,"installed")).get(),"false marked installed");
            retries();check(attempts.get()==7,"retry bound changed: "+attempts);check(Handler.pending.isEmpty(),"retry callback retained");
            check(privateField(state,"installer")==null,"exhausted installer closure retained");
        });
        test("scheduler_success_installs_once",()->{
            reset();AtomicInteger attempts=new AtomicInteger();schedule("once",()->{attempts.incrementAndGet();return true;});idle();
            schedule("once",()->{attempts.incrementAndGet();return true;});idle();retries();check(attempts.get()==1,"successful hook installed twice");
        });
        test("scheduler_direct_wrapped_cancellation_not_retried",()->{
            reset();schedule("cancel",()->{throw new CancellationException("stop");});idle();check(!states().containsKey("cancel")&&Handler.pending.isEmpty(),"direct cancellation retried");
            schedule("wrapped",()->{throw new InvocationTargetException(new CancellationException("wrapped stop"));});idle();check(!states().containsKey("wrapped")&&Handler.pending.isEmpty(),"wrapped cancellation retried");
            CancellationException original=new CancellationException("identity");try{DexInstallScheduler.rethrowIfCancelled(new InvocationTargetException(original));throw new AssertionError("cancel swallowed");}catch(CancellationException e){check(e==original,"original cancellation replaced");}
        });
        test("scheduler_generation_and_stage_barriers",()->{
            reset();AtomicInteger attempts=new AtomicInteger();DexInstallScheduler.scheduleTask("stage","stage",DexInstallScheduler.Stage.WARMUP,0,()->{attempts.incrementAndGet();return true;});idle();check(attempts.get()==0,"stage ran early");
            DexInstallScheduler.markDexWarmupReady();idle();check(attempts.get()==1,"stage never released");
            schedule("stale",()->{HookRegistry.get().unhookAll();return true;});idle();check(!states().containsKey("stale"),"stale generation marked successful");
        });
        test("scheduler_shared_dexkit_gate_serializes",()->{
            reset();CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);AtomicInteger active=new AtomicInteger(),peak=new AtomicInteger();ExecutorService other=Executors.newSingleThreadExecutor();
            try{
                Future<?> held=other.submit(()->DexInstallScheduler.runDexKitTask(()->{peak.accumulateAndGet(active.incrementAndGet(),Math::max);entered.countDown();try{check(release.await(5,TimeUnit.SECONDS),"gate release timed out");}catch(InterruptedException e){throw new RuntimeException(e);}finally{active.decrementAndGet();}}));
                check(entered.await(5,TimeUnit.SECONDS),"direct gate never entered");schedule("serial",()->{peak.accumulateAndGet(active.incrementAndGet(),Math::max);active.decrementAndGet();return true;});release.countDown();held.get(5,TimeUnit.SECONDS);idle();check(peak.get()==1,"DexKit query overlap");
            }finally{release.countDown();other.shutdownNow();}
        });
        test("api_guards_publish_despite_siblings_and_keep_throwable",()->{
            reset();Throwable network=new AssertionError("network original"),message=new LinkageError("message original"),db=new IllegalStateException("db original");
            ApiState.errors.put("network",network);ApiState.errors.put("messageEvent",message);ApiState.errors.put("databaseWrapper",db);
            WechatApiFeature feature=new WechatApiFeature();FeatureContext c=new FeatureContext(context());feature.install(c);
            check(WeChatApis.published,"failed sibling prevented API publication");check(ApiState.count("lifecycle")==1&&ApiState.count("chatPage")==1,"failed sibling stopped later initial API");
            check(HLog.errors.contains(network)&&HLog.errors.contains(message)&&HLog.errors.contains(db),"guard lost original Throwable");
            ApiState.errors.clear();ApiState.results.put("network",false);ApiState.results.put("snsInteraction",false);Throwable sns=new AssertionError("sns original");ApiState.errors.put("snsCachedPosts",sns);
            DexInstallScheduler.markDexBridgeReady();idle();check(c.eventBus().posted==1,"completed scan did not publish DexReady");
            check(ApiState.count("snsPostObserver")==1,"SNS sibling failure stopped observer");check(HLog.errors.contains(sns),"warmup lost original Throwable");
            check(ApiState.count("databaseResolve")==1,"database capability lost independent bounded repair");
            retries();check(ApiState.count("currentActivity")==1&&ApiState.count("chatPage")==1,"successful initial hooks reinstalled on retry");check(ApiState.count("snsPostObserver")==1,"successful warmup hook reinstalled");
            Object networkState=states().get("wechat_api:network");check(!((AtomicBoolean)privateField(networkState,"installed")).get(),"false API installation marked success");
            long snsLogs=HLog.errors.stream().filter(t->t==sns).count();check(snsLogs==1,"repeated original error not throttled");
        });
        test("api_scan_barrier_does_not_claim_item_success",()->{
            reset();ApiState.results.put("scan",false);WechatApiFeature feature=new WechatApiFeature();FeatureContext c=new FeatureContext(context());feature.install(c);DexInstallScheduler.markDexBridgeReady();idle();retries();
            check(WeChatApis.published,"scan failure prevented public API registry");check(c.eventBus().posted==0,"incomplete scan published readiness");check(ApiState.count("snsPostObserver")==0,"WARMUP task ran before barrier");check(ApiState.count("scan")==7,"failed barrier not retried finitely");
        });
        test("api_cancellation_rethrows_and_never_publishes_false_readiness",()->{
            reset();CancellationException original=new CancellationException("initial");ApiState.errors.put("network",original);
            try{new WechatApiFeature().install(new FeatureContext(context()));throw new AssertionError("initial cancellation swallowed");}catch(CancellationException e){check(e==original,"guard replaced cancellation");}
            reset();ApiState.errors.put("network",new InvocationTargetException(original));
            try{new WechatApiFeature().install(new FeatureContext(context()));throw new AssertionError("wrapped guard cancellation swallowed");}catch(CancellationException e){check(e==original,"wrapped guard replaced cancellation");}
            reset();ApiState.errors.put("scan",new CancellationException("scan"));FeatureContext c=new FeatureContext(context());new WechatApiFeature().install(c);DexInstallScheduler.markDexBridgeReady();idle();
            check(c.eventBus().posted==0,"cancelled scan published DexReady");check(!states().containsKey("wechat_api:warmup"),"cancelled warmup retried");
        });
        reset();
        System.out.println("WXENH_CACHE_RESULT={\"status\":\"PASS\",\"cases\":"+cases.size()+",\"assertions\":"+assertions+"}");
    }
}
