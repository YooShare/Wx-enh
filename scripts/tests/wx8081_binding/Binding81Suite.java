package fixtures;

import android.content.Context;
import android.os.Looper;
import dev.yoo.compat.DatabaseWrapperContract;
import dev.yoo.compat.LocalMessageBinding;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.dexkit.DexFinder;
import dev.yoo.dexkit.DexMethodCache;
import dev.yoo.dexkit.WxEnhLocalMessageLocator;
import org.luckypray.dexkit.DexKitBridge;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Synthetic counted host. These tests exercise module behavior, not APK semantics. */
public final class Binding81Suite {
    private static final ClassLoader PARENT = Binding81Suite.class.getClassLoader();
    private static final WeChatHostProfile PROFILE = WeChatHostProfile.WX_8081;
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static URLClassLoader loader(String path) throws Exception {
        return new URLClassLoader(new URL[]{Path.of(path).toUri().toURL()}, PARENT);
    }
    private static Class<?> type(ClassLoader loader, String name) throws Exception {
        return Class.forName(name, false, loader);
    }
    private static int counter(ClassLoader loader, String field) throws Exception {
        return type(loader, "fixtures.Host81").getField(field).getInt(null);
    }
    private static Object field(Object value, String name) throws Exception {
        return value.getClass().getField(name).get(value);
    }
    private static void set(Object value, String name, Object item) throws Exception {
        value.getClass().getField(name).set(value, item);
    }
    private static void noExecution(ClassLoader loader, String stage) throws Exception {
        for (String name : List.of("initializations", "constructed", "services", "storageGets", "inserts",
                "lookups", "seqLookups", "clocks", "overrides", "flags", "decoys")) {
            check(counter(loader, name) == 0, stage + " executed host " + name);
        }
    }
    private static void profiles() {
        check(WeChatHostProfile.forVersion("8.0.81", 3240) == PROFILE, "exact 3240 profile");
        check(WeChatHostProfile.forVersion("8.0.81", 3220) == null, "earlier 8.0.81/3220 sample is rejected");
        check(WeChatHostProfile.forVersion("8.0.80", 3240) == null, "version-name mismatch is rejected");
        check(WeChatHostProfile.forVersion("8.0.81", 3180) == null, "version-code mismatch is rejected");
        check(WeChatHostProfile.forVersion(null, 3240) == null, "null name is rejected");
        check(WeChatHostProfile.forVersion("8.0.78", 3180) == WeChatHostProfile.WX_8078, "78 exact identity retained");
        check(WeChatHostProfile.forVersion("8.0.80", 3220) == WeChatHostProfile.WX_8080, "80 exact identity retained");
        check(PROFILE.messageClassName.equals("com.tencent.mm.storage.i9"), "3240 message");
        check(PROFILE.storageClassName.equals("com.tencent.mm.storage.j9"), "3240 storage");
        check(PROFILE.messageServiceClassName.equals("gt3.c4"), "3240 service token");
        check(PROFILE.messageRegistryClassName.equals("jr0.i1"), "3240 registry");
        check(PROFILE.messageClockClassName.equals("o61.ba"), "3240 clock owner");
        check(PROFILE.messageInsertMethodName.equals("Dc"), "3240 insert");
        check(PROFILE.messageStorageGetterName.equals("hk"), "3240 storage getter");
        check(PROFILE.messageClockMethodName.equals("p"), "3240 clock");
        check(PROFILE.messageLookupMethodName.equals("S3"), "3240 server lookup");
        check(PROFILE.messageFlagGetterName.equals("w0"), "3240 flag getter");
        check(PROFILE.messageFlagSetterName.equals("d1"), "3240 flag setter");
        check(PROFILE.messageSendSetterName.equals("i1"), "3240 isSend setter");
        check(PROFILE.messageTalkerSetterName.equals("r1"), "3240 talker setter");
        check(PROFILE.messageStatusSetterName.equals("q1"), "3240 status setter");
        check(PROFILE.messageContentSetterName.equals("Y0"), "3240 content setter");
        check(PROFILE.messageTimeSetterName.equals("a1"), "3240 time setter");
        check(PROFILE.localMessageLocatorVersion.equals("wx8081-native-notice-1"), "3240 local locator identity");
        check(WeChatHostProfile.WX_8078.messageFlagSetterName.equals("f1")
                && WeChatHostProfile.WX_8080.messageFlagSetterName.equals("f1"), "old flag setters unchanged");
        check(WeChatHostProfile.WX_8078.messageInsertMethodName.equals("yb")
                && WeChatHostProfile.WX_8080.messageInsertMethodName.equals("Zb"), "old inserts unchanged");
        check(DatabaseWrapperContract.className(PROFILE).equals("ym5.d0"), "3240 DB owner");
        check(DatabaseWrapperContract.className(WeChatHostProfile.WX_8078).equals("kh5.b0")
                && DatabaseWrapperContract.className(WeChatHostProfile.WX_8080).equals("ai5.d0"), "old DB owners unchanged");
    }
    private static LocalMessageBinding known(ClassLoader loader, Context context, String runtime) {
        DexKitBridge bridge = new DexKitBridge();
        bridge.failure = new IllegalStateException("known 3240 contract must not query DexKit");
        LocalMessageBinding binding = WxEnhLocalMessageLocator.resolve(bridge, loader, PROFILE, context, runtime);
        check(binding != null && binding.isValid(), "complete 3240 known contract binds");
        check(bridge.queries == 0, "known 3240 never queries DexKit");
        check(binding.messageClass.getName().equals("com.tencent.mm.storage.i9"), "known message identity");
        check(binding.serviceClass.getName().equals("gt3.c4"), "known service identity");
        check(binding.insertMethod.getName().equals("Dc") && binding.insertMethod.getReturnType() == long.class,
                "known native insert returns long");
        check(binding.flagSetterMethod.getName().equals("d1")
                && binding.flagSetterMethod.getDeclaringClass().getName().equals("tm.d8"), "81 flag setter retains inherited d1");
        check(binding.statusSetterMethod.getDeclaringClass() == binding.messageClass
                && binding.contentSetterMethod.getDeclaringClass() == binding.messageClass, "status/content overrides retained");
        check(binding.messageLookupMethod.getName().equals("S3"), "server lookup selected over R3 sequence decoy");
        return binding;
    }
    private static void bindingAndCache(String path) throws Exception {
        Context context = new Context();
        String runtime = "8.0.81|3240|apk60d653|patchA|loaderA";
        try (URLClassLoader firstLoader = loader(path); URLClassLoader secondLoader = loader(path)) {
            int saves = DexMethodCache.saves;
            LocalMessageBinding first = known(firstLoader, context, runtime);
            check(first.createTimeMethod != null && first.createTimeMethod.getName().equals("p"), "known clock bound");
            check(DexMethodCache.saves == saves + 1, "cold known contract saved");
            LocalMessageBinding restored = known(firstLoader, context, runtime);
            check(first.sameContract(restored), "cache restores same contract");
            check(DexMethodCache.saves == saves + 1, "cache hit does not resave");
            DexMethodCache.Prefs prefs = (DexMethodCache.Prefs)context.prefs.values().iterator().next();
            String key = prefs.values.keySet().iterator().next();
            List<String> descriptors = prefs.values.get(key);
            check(descriptors.size() == 13 && descriptors.get(10).contains("|d1|"), "cache includes d1 + optional clock and lookup");
            check(descriptors.stream().noneMatch(d -> d.contains("|f1|")), "cache contains no old flag setter");
            LocalMessageBinding isolated = known(secondLoader, context, runtime.replace("loaderA", "loaderB"));
            check(isolated.messageClass != first.messageClass && isolated.messageClass.getClassLoader() == secondLoader,
                    "independent ClassLoader has independent message identity");
            check(!first.sameContract(isolated), "bindings from different loaders cannot compare equal");
            check(prefs.values.size() == 2, "runtime loader partitions coexist");
            LocalMessageBinding reloaded = known(secondLoader, context, runtime);
            check(reloaded.messageClass.getClassLoader() == secondLoader
                    && reloaded.flagSetterMethod.getDeclaringClass().getClassLoader() == secondLoader,
                    "descriptor restore always resolves against current loader even with same supplied key");
            known(firstLoader, context, runtime.replace("patchA", "patchB"));
            check(prefs.values.size() == 3, "patch identity partitions coexist");
            List<String> corrupt = new ArrayList<>(descriptors);
            corrupt.set(10, corrupt.get(10).replace("|d1|", "|f1|"));
            prefs.values.put(key, corrupt);
            int clears = DexMethodCache.clears;
            LocalMessageBinding repaired = known(firstLoader, context, runtime);
            check(repaired.flagSetterMethod.getName().equals("d1") && DexMethodCache.clears == clears + 1,
                    "stale cached f1 cannot override exact known contract");
            check(prefs.values.get(key).get(10).contains("|d1|"), "cache repaired to d1");
            Class<?> wrapper = type(firstLoader, "ym5.d0");
            check(DatabaseWrapperContract.accepts(wrapper, PROFILE), "new wrapper exact name and shape accepted");
            check(!DatabaseWrapperContract.accepts(wrapper, WeChatHostProfile.WX_8080), "81 wrapper rejected for old profile");
            check(!DatabaseWrapperContract.accepts(wrapper, null), "unknown profile does not borrow 81 wrapper");
            check(WxEnhLocalMessageLocator.resolve(null, firstLoader, null) == null, "unknown profile does not borrow known names");
            check(WxEnhLocalMessageLocator.resolve(null, firstLoader, WeChatHostProfile.WX_8080) == null,
                    "80 profile does not borrow 81 names");
            Looper.setMain(true);
            try {
                check(WxEnhLocalMessageLocator.resolve(null, firstLoader, PROFILE) == null, "main thread refuses even known resolution");
            } finally { Looper.setMain(false); }
            noExecution(firstLoader, "known/cache/DB validation");
            noExecution(secondLoader, "loader-isolated validation");
        }
    }
    private static void negative(String missingFlag, String incomplete, String noClock) throws Exception {
        for (String path : List.of(missingFlag, incomplete)) {
            try (URLClassLoader loader = loader(path)) {
                check(WxEnhLocalMessageLocator.resolve(null, loader, PROFILE) == null, "incomplete known contract fails closed: " + path);
                DexKitBridge empty = new DexKitBridge();
                check(WxEnhLocalMessageLocator.resolve(empty, loader, PROFILE) == null && empty.queries == 1,
                        "known miss may attempt only anchored dynamic fallback");
                noExecution(loader, "incomplete known validation");
            }
        }
        try (URLClassLoader loader = loader(noClock)) {
            LocalMessageBinding optional = known(loader, new Context(), "81|no-clock|loader");
            check(optional.createTimeMethod == null, "absent optional clock keeps proven exact insertion");
            noExecution(loader, "optional clock validation");
        }
    }
    private static Object call(Object api, String name, Class<?>[] types, Object... arguments) throws Exception {
        return api.getClass().getMethod(name, types).invoke(api, arguments);
    }
    private static long insert(Object api, String name, long time) throws Exception {
        return ((Number)call(api, name, new Class<?>[]{String.class, String.class, long.class}, "room", "notice", time)).longValue();
    }
    private static void api(String path) throws Exception {
        try (URLClassLoader loader = loader(path)) {
            LocalMessageBinding binding = known(loader, null, null);
            noExecution(loader, "before API consumer");
            Object owner = type(loader, "com.tencent.mm.plugin.messenger.foundation.h2").getConstructor().newInstance();
            type(loader, "fixtures.Host81").getField("current").set(null, owner);
            Object storage = field(owner, "storage");
            DexFinder finder = new DexFinder(); finder.hostProfile = PROFILE; finder.localMessageBinding = binding;
            Object api = Class.forName("dev.yoo.hooks.api.message.WeChatLocalMessageApi").getConstructors()[0].newInstance(finder, null);
            call(api, "ensureReady", new Class<?>[0]);
            check(finder.resolveCalls == 0 && counter(loader, "constructed") == 0, "API readiness never starts discovery or constructs message");
            long time = 1_700_000_000_125L;
            check(insert(api, "insertSystemMessageAt", time) == 3240L, "actual Kotlin API returns native local ID");
            Object message = field(storage, "last");
            check(field(message, "field_isSend").equals(0) && field(message, "field_status").equals(6)
                    && field(message, "field_type").equals(10000) && field(message, "field_flag").equals(40),
                    "actual notice values are receive/status6/type10000/32|8");
            check(field(message, "field_createTime").equals(time) && field(message, "field_talker").equals("room")
                    && field(message, "field_content").equals("notice"), "actual exact timestamp/talker/content retained");
            for (String dirty : List.of("h", "n", "g", "o", "m", "f", "z")) check(Boolean.TRUE.equals(field(message, dirty)), "native dirty state " + dirty);
            check(counter(loader, "flags") == 1 && counter(loader, "decoys") == 0, "actual API invokes d1 once and never same-shape f1 decoy");
            check(counter(loader, "overrides") == 2 && counter(loader, "clocks") == 0, "API retains native overrides and exact-time clock bypass");
            check(counter(loader, "services") == 1 && counter(loader, "storageGets") == 1 && counter(loader, "inserts") == 1,
                    "one native insertion through account service/storage");
            check(insert(api, "insertSystemMessage", time) == 3240L
                    && field(field(storage, "last"), "field_createTime").equals(time / 1000L * 1000L + 17),
                    "ordinary API converts ms to native clock seconds and consumes returned ms");
            check(counter(loader, "clocks") == 1 && counter(loader, "decoys") == 0, "only intended native clock and flag methods run");
            Object nextOwner = owner.getClass().getConstructor().newInstance();
            type(loader, "fixtures.Host81").getField("current").set(null, nextOwner);
            Object nextStorage = field(nextOwner, "storage"); set(nextStorage, "result", 3241L);
            check(insert(api, "insertSystemMessageAt", time) == 3241L && field(nextStorage, "last") != null,
                    "account service/storage is resolved again for each insert");
            Object stored = binding.messageCtor.newInstance();
            set(stored, "field_talker", "room"); set(stored, "field_msgSvrId", 123L);
            set(stored, "field_msgId", 987L); set(stored, "field_createTime", time); set(nextStorage, "stored", stored);
            check(call(api, "getStoredMessageCreateTime", new Class<?>[]{String.class, long.class}, "room", 123L).equals(time),
                    "actual API consumes native S3 server lookup");
            set(stored, "field_msgSvrId", 124L);
            check(call(api, "getStoredMessageCreateTime", new Class<?>[]{String.class, long.class}, "room", 123L).equals(0L),
                    "stored server ID mismatch fails closed");
            check(counter(loader, "seqLookups") == 0, "R3 msgSeq lookalike is never invoked");
            set(nextStorage, "result", -1L); int inserts = counter(loader, "inserts");
            check(insert(api, "insertSystemMessageAt", time) == 0L && counter(loader, "inserts") == inserts + 1,
                    "native insertion failure returns zero with no retry");
            check(finder.resolveCalls == 0 && counter(loader, "decoys") == 0, "API never scans or invokes f1 decoy");
        }
    }
    public static void main(String[] args) throws Exception {
        profiles(); bindingAndCache(args[0]); negative(args[1], args[2], args[3]); api(args[0]);
        System.out.println("PASS 8.0.81/3240 binding/cache/loader/actual Kotlin API: " + checks + " checks");
    }
}
