package fixtures;

import android.content.Context;
import android.content.ContentValues;
import android.os.Looper;
import dev.yoo.compat.DatabaseWrapperContract;
import dev.yoo.compat.LocalMessageBinding;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.dexkit.DexFinder;
import dev.yoo.dexkit.DexMethodCache;
import dev.yoo.dexkit.WxEnhLocalMessageLocator;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.UsingFieldData;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;

public final class LocalBindingSuite {
    private static int checks;
    private static final ClassLoader LOADER = LocalBindingSuite.class.getClassLoader();
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    private static Method method(Class<?> owner, String name, Class<?>... parameters) throws Exception {
        return owner.getDeclaredMethod(name, parameters);
    }
    private static MethodData data(Class<?> owner, String name, Class<?>... parameters) throws Exception {
        return new MethodData(method(owner, name, parameters));
    }
    private static MethodData setter(String name, String field, Class<?> parameter, boolean override) throws Exception {
        MethodData base = data(Host.Fields.class, name, parameter);
        base.fields.add(new UsingFieldData(Host.Fields.class.getDeclaredField(field), true));
        base.fields.add(new UsingFieldData(Host.Fields.class.getDeclaredField("dirty"), true));
        if (!override) return base;
        MethodData child = data(Host.Message.class, name, parameter);
        child.invokes.add(base);
        return child;
    }
    private static DexKitBridge graph() throws Exception {
        DexKitBridge bridge = new DexKitBridge();
        MethodData root = data(Host.class, "systemBusiness", String.class, String.class, String.class);
        root.invokes.add(data(Host.Registry.class, "renamedRegistry", Class.class));
        root.invokes.add(data(Host.Owner.class, "renamedStorage"));
        root.invokes.add(new MethodData(Host.Message.class.getDeclaredConstructor()));
        root.invokes.add(setter("received", "field_isSend", int.class, false));
        root.invokes.add(setter("recipient", "field_talker", String.class, false));
        root.invokes.add(setter("state", "field_status", int.class, true));
        root.invokes.add(setter("body", "field_content", String.class, true));
        root.invokes.add(setter("timestamp", "field_createTime", long.class, false));
        root.invokes.add(setter("category", "field_type", int.class, false));
        MethodData flags = data(Host.Fields.class, "flags");
        flags.fields.add(new UsingFieldData(Host.Fields.class.getDeclaredField("field_flag"), false));
        root.invokes.add(flags);
        root.invokes.add(setter("flagBits", "field_flag", int.class, false));
        root.invokes.add(data(Host.Registry.class, "clockRenamed", String.class, long.class));
        root.invokes.add(data(Host.Storage.class, "appendRenamed", Host.Message.class));
        // Same shape static helper has real extra contact/network side effects: never execute it.
        root.invokes.add(data(Host.Registry.class, "contactSideEffectHelper", Host.Message.class));
        root.invokes.add(data(Host.Registry.class, "broadRegistry", Class.class));
        root.invokes.add(data(Host.Storage.class, "incomplete", Host.Incomplete.class));
        root.invokes.add(data(Host.Storage.class, "wrongParameters", Host.Message.class, boolean.class));
        bridge.roots.add(root);
        bridge.lookups.add(data(Host.Storage.class, "serverLookup", String.class, long.class));
        return bridge;
    }
    private static LocalMessageBinding resolve(DexKitBridge graph) {
        return WxEnhLocalMessageLocator.resolve(graph, LOADER, null);
    }
    private static void remove(DexKitBridge graph, String name) {
        graph.roots.get(0).invokes.removeIf(d -> d.method != null && name.equals(d.method.getName()));
    }
    private static MethodData invoked(DexKitBridge graph, String name) {
        return graph.roots.get(0).invokes.stream().filter(d -> d.method != null && name.equals(d.method.getName())).findFirst().orElseThrow();
    }
    private static void noExecution(String message) {
        check(Host.constructed == 0 && Host.services == 0 && Host.storageGets == 0
                && Host.inserts == 0 && Host.networkSends == 0 && Host.clocks == 0 && Host.overrides == 0, message);
    }
    private static LocalMessageBinding copy(LocalMessageBinding b, Method insert, Method registry,
            Method storage, Method send, Method clock, Method lookup) {
        return new LocalMessageBinding(b.messageClass, b.messageCtor, insert, clock, b.serviceClass,
                registry, storage, send, b.talkerSetterMethod, b.statusSetterMethod, b.contentSetterMethod,
                b.timeSetterMethod, b.typeSetterMethod, b.flagGetterMethod, b.flagSetterMethod, lookup);
    }
    private static void contracts() throws Exception {
        Host.reset();
        LocalMessageBinding binding = resolve(graph());
        check(binding != null && binding.isValid(), "Fully renamed host binds without a profile");
        check(binding.messageClass == Host.Message.class && binding.serviceClass == Host.Token.class, "Real connected types selected");
        check(binding.contentSetterMethod.getDeclaringClass() == Host.Message.class, "Native override retained after super field-write verification");
        check(binding.insertMethod.getName().equals("appendRenamed"), "Instance native storage insertion wins over static helper");
        check(binding.messageLookupMethod.getName().equals("serverLookup"), "Server-ID anchor selects lookup");
        check(binding.createTimeMethod.getName().equals("clockRenamed"), "Clock comes from the same root invocation edge");
        check(!LocalMessageBinding.isMessageShape(Host.Incomplete.class), "Missing stable message fields rejected");
        check(!LocalMessageBinding.isMessageShape(Host.NoZeroCtor.class), "Missing zero-argument constructor rejected");
        check(!LocalMessageBinding.isMessageShape(Host.AbstractMessage.class), "Abstract message rejected");
        check(!LocalMessageBinding.isMessageShape(Host.StaticFieldMessage.class), "Static identity field rejected");
        check(LocalMessageBinding.unique(List.of(binding, binding)) == binding, "Duplicate observations deduplicate");
        check(LocalMessageBinding.unique(List.of()) == null, "Zero complete candidates fail closed");
        check(!copy(binding, method(Host.Storage.class, "staticAppend", Host.Message.class), binding.serviceGetterMethod,
                binding.storageGetterMethod, binding.sendSetterMethod, binding.createTimeMethod, binding.messageLookupMethod).isValid(), "Static insert rejected");
        check(!copy(binding, binding.insertMethod, method(Host.Registry.class, "broadRegistry", Class.class),
                binding.storageGetterMethod, binding.sendSetterMethod, binding.createTimeMethod, binding.messageLookupMethod).isValid(), "Object registry is not a proved service base");
        check(!copy(binding, binding.insertMethod, binding.serviceGetterMethod, method(Host.Owner.class, "staticStorage"),
                binding.sendSetterMethod, null, null).isValid(), "Static storage getter rejected");
        check(!copy(binding, binding.insertMethod, binding.serviceGetterMethod, binding.storageGetterMethod,
                binding.typeSetterMethod, null, null).isValid(), "One setter cannot satisfy two semantics");
        check(copy(binding, binding.insertMethod, binding.serviceGetterMethod, binding.storageGetterMethod,
                binding.sendSetterMethod, null, null).isValid(), "Independent optional clock and lookup can be absent");
        noExecution("Contract validation and discovery invoke no constructors/service/storage/clock/send");
    }
    private static void discovery() throws Exception {
        Host.reset();
        DexKitBridge g = graph();
        g.roots.clear();
        check(resolve(g) == null, "No business roots fail closed");
        g = graph();
        MethodData wrong = data(Host.class, "wrongRoot", String.class, String.class, String.class);
        wrong.invokes.addAll(g.roots.get(0).invokes);
        g.roots.clear(); g.roots.add(wrong);
        check(resolve(g) == null, "Wrong static root shape rejected");
        g = graph(); g.roots.get(0).invokes.removeIf(MethodData::isConstructor);
        check(resolve(g) == null, "Constructor must be on the actual root edge");
        for (String name : List.of("received", "recipient", "state", "body", "timestamp", "category", "flags", "flagBits", "renamedRegistry", "renamedStorage", "appendRenamed")) {
            g = graph(); remove(g, name);
            check(resolve(g) == null, "Incomplete root fails: " + name);
        }
        g = graph();
        invoked(g, "received").fields.removeIf(a -> a.getField().field.getType() == boolean.class);
        check(resolve(g) == null, "Bare field write without dirty state is not a native setter contract");
        g = graph();
        invoked(g, "flags").fields.clear();
        invoked(g, "flags").fields.add(new UsingFieldData(Host.Fields.class.getDeclaredField("field_flag"), true));
        check(resolve(g) == null, "Flag write does not prove a getter");
        g = graph(); remove(g, "renamedStorage");
        g.roots.get(0).invokes.add(data(Host.AmbiguousOwner.class, "renamedStorage"));
        check(resolve(g) == null, "Multiple compatible service interfaces fail closed");
        g = graph();
        g.roots.get(0).invokes.add(data(Host.Storage.class, "secondAppend", Host.Message.class));
        check(resolve(g) == null, "Two complete insertion contracts fail closed instead of choosing first");
        g = graph();
        MethodData second = data(Host.class, "otherBusiness", String.class, String.class, String.class);
        second.invokes.addAll(g.roots.get(0).invokes); g.roots.add(second);
        check(resolve(g) != null, "Two roots observing the exact same complete contract deduplicate");
        g = graph();
        g.roots.get(0).invokes.add(setter("wrongString", "field_talker", String.class, false));
        check(resolve(g) == null, "Two semantically marked talker setters are ambiguous");
        g = graph(); remove(g, "clockRenamed"); g.lookups.clear();
        LocalMessageBinding optional = resolve(g);
        check(optional != null && optional.createTimeMethod == null && optional.messageLookupMethod == null,
                "Missing optional capabilities do not disable proven exact local insertion");
        g = graph(); g.roots.get(0).invokes.add(data(Host.Registry.class, "secondClock", String.class, long.class));
        g.lookups.add(data(Host.Storage.class, "sequenceLookup", String.class, long.class));
        optional = resolve(g);
        check(optional != null && optional.createTimeMethod == null && optional.messageLookupMethod == null,
                "Ambiguous optional methods are disabled, never selected by order");
        g = graph(); Looper.setMain(true);
        try { check(resolve(g) == null && g.queries == 0, "Main thread never scans DexKit"); }
        finally { Looper.setMain(false); }
        g = graph(); g.failure = new CancellationException("stop");
        boolean cancelled = false;
        try { resolve(g); } catch (CancellationException expected) { cancelled = true; }
        check(cancelled, "Cancellation escapes locator instead of becoming a negative capability");
        noExecution("All negative/noise/ambiguity/cancellation probes have zero host execution");
    }
    private static void cache() throws Exception {
        Host.reset();
        Context context = new Context();
        DexKitBridge g = graph();
        LocalMessageBinding first = WxEnhLocalMessageLocator.resolve(g, LOADER, null, context, "host|build|patch|loader");
        check(first != null && g.queries > 0, "Cold resolution queries anchored graph");
        int queries = g.queries;
        g.failure = new IllegalStateException("cache hit must not query");
        LocalMessageBinding restored = WxEnhLocalMessageLocator.resolve(g, LOADER, null, context, "host|build|patch|loader");
        check(restored != null && first.sameContract(restored) && g.queries == queries, "Descriptor cache restores full contract without queries");
        DexKitBridge changed = graph();
        check(WxEnhLocalMessageLocator.resolve(changed, LOADER, null, context, "host|build|patch2|loader") != null && changed.queries > 0,
                "Runtime/patch change cannot reuse descriptor partition");
        DexMethodCache.Prefs prefs = (DexMethodCache.Prefs)context.prefs.values().iterator().next();
        check(prefs.values.size() == 2, "Saving one runtime preserves independent runtime entries");
        String key = prefs.values.keySet().stream().filter(k -> k.contains("host|build|patch|loader")).findFirst().orElseThrow();
        List<String> corrupt = new ArrayList<>(prefs.values.get(key)); corrupt.remove(3); prefs.values.put(key, corrupt);
        changed = graph();
        check(WxEnhLocalMessageLocator.resolve(changed, LOADER, null, context, "host|build|patch|loader") != null && changed.queries > 0,
                "Incomplete cached contract is rejected and repaired through the graph");
        changed = graph();
        check(WxEnhLocalMessageLocator.resolve(changed, LOADER, null, context, "host|build2|patch|loader") != null && changed.queries > 0,
                "Version/build change misses descriptor partition");
        changed = graph();
        check(WxEnhLocalMessageLocator.resolve(changed, LOADER, null, context, "host|build|patch|loader2") != null && changed.queries > 0,
                "Loader identity change misses descriptor partition");
        key = prefs.values.keySet().stream().filter(k -> k.startsWith("host|build|patch|loader|")).findFirst().orElseThrow();
        prefs.values.put(key.replace("local-message-native-shape-1", "local-message-native-shape-0"), prefs.values.remove(key));
        changed = graph();
        check(WxEnhLocalMessageLocator.resolve(changed, LOADER, null, context, "host|build|patch|loader") != null && changed.queries > 0,
                "Old locator schema cannot restore a current contract");
        noExecution("Cache restore/repair has no host execution");
    }
    private static void profileFallbackCache(String validPath, String incompletePath) throws Exception {
        Host.reset();
        for (String path : new String[]{"renamed", incompletePath}) {
            try (URLClassLoader loader = new URLClassLoader(path.equals("renamed") ? new URL[0]
                    : new URL[]{Path.of(path).toUri().toURL()}, LOADER)) {
                Context context = new Context();
                String runtime = "known-profile|build|patch|" + path;
                DexKitBridge graph = graph();
                LocalMessageBinding first = WxEnhLocalMessageLocator.resolve(graph, loader, WeChatHostProfile.WX_8080, context, runtime);
                check(first != null && first.messageClass == Host.Message.class && graph.queries > 0,
                        "Known profile with renamed/incomplete real contract uses anchored dynamic fallback: " + path);
                graph = graph(); graph.failure = new IllegalStateException("dynamic fallback cache must avoid DexKit");
                LocalMessageBinding second = WxEnhLocalMessageLocator.resolve(graph, loader, WeChatHostProfile.WX_8080, context, runtime);
                check(second != null && first.sameContract(second) && graph.queries == 0,
                        "Known-contract miss restores complete dynamic cache without rescan: " + path);
            }
        }
        Context context = new Context();
        String runtime = "same-runtime-test|build|patch|loader";
        check(WxEnhLocalMessageLocator.resolve(graph(), LOADER, WeChatHostProfile.WX_8080, context, runtime) != null,
                "Seed an otherwise valid dynamic cache for known-contract precedence test");
        try (URLClassLoader knownLoader = new URLClassLoader(new URL[]{Path.of(validPath).toUri().toURL()}, LOADER)) {
            DexKitBridge graph = graph(); graph.failure = new IllegalStateException("known fast path must avoid DexKit");
            LocalMessageBinding binding = WxEnhLocalMessageLocator.resolve(graph, knownLoader, WeChatHostProfile.WX_8080, context, runtime);
            check(binding != null && binding.messageClass.getName().equals(WeChatHostProfile.WX_8080.messageClassName)
                    && graph.queries == 0, "Cached dynamic contract cannot bypass an actually available complete known contract");
        }
        noExecution("Known fallback cache and known-contract precedence execute no host method");
    }
    public static class RenamedWrapper {
        public long append(String table, String nullColumn, ContentValues values) { throw new AssertionError("invoked DB"); }
        public int modify(String table, ContentValues values, String where, String[] args) { throw new AssertionError("invoked DB"); }
    }
    public static class IncompleteWrapper { public long append(String a, String b, ContentValues c) { return 1; } }
    public static class StaticWrapper {
        public static long append(String a, String b, ContentValues c) { return 1; }
        public int modify(String a, ContentValues b, String c, String[] d) { return 1; }
    }
    public static abstract class AbstractWrapper extends RenamedWrapper {}
    private static void database() {
        check(DatabaseWrapperContract.acceptsShape(RenamedWrapper.class), "Renamed wrapper passes name-independent shape");
        check(!DatabaseWrapperContract.acceptsShape(IncompleteWrapper.class), "Incomplete wrapper rejected");
        check(!DatabaseWrapperContract.acceptsShape(StaticWrapper.class), "Static mutation method rejected");
        check(!DatabaseWrapperContract.acceptsShape(AbstractWrapper.class), "Abstract wrapper rejected");
        check(!DatabaseWrapperContract.acceptsShape(null), "Null wrapper rejected");
        check(!DatabaseWrapperContract.accepts(RenamedWrapper.class, WeChatHostProfile.WX_8080), "Existing known profile contract remains name-strict");
        check(!DatabaseWrapperContract.accepts(RenamedWrapper.class, null), "Unknown profile cannot weaken existing strict accepts");
    }
    private static void known(String path, WeChatHostProfile profile, WeChatHostProfile wrong) throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[]{Path.of(path).toUri().toURL()}, LOADER)) {
            DexKitBridge empty = new DexKitBridge();
            LocalMessageBinding known = WxEnhLocalMessageLocator.resolve(empty, loader, profile);
            check(known != null && known.isValid(), profile.versionName + " full reflection fast path binds");
            check(empty.queries == 0, profile.versionName + " fast path performs no DexKit queries");
            check(known.messageClass.getName().equals(profile.messageClassName), "Exact known message identity retained");
            check(known.createTimeMethod == null, "Known host remains available without optional clock");
            check(WxEnhLocalMessageLocator.resolve(null, loader, null) == null, "Unknown does not borrow present 78/80 names");
            check(WxEnhLocalMessageLocator.resolve(null, loader, wrong) == null, "Known host cannot borrow another profile");
        }
    }
    private static Object api(DexFinder finder) throws Exception {
        Class<?> api = Class.forName("dev.yoo.hooks.api.message.WeChatLocalMessageApi");
        return api.getConstructors()[0].newInstance(finder, null);
    }
    private static Object call(Object api, String name, Class<?>[] types, Object... args) throws Exception {
        return api.getClass().getMethod(name, types).invoke(api, args);
    }
    private static long insert(Object api, String name, String talker, String content, long time) throws Exception {
        return ((Number)call(api, name, new Class<?>[]{String.class, String.class, long.class}, talker, content, time)).longValue();
    }
    private static void api() throws Exception {
        Host.reset();
        DexFinder finder = new DexFinder(); finder.localMessageBinding = resolve(graph());
        Object api = api(finder);
        check(Boolean.TRUE.equals(call(api, "isAvailable", new Class<?>[]{})), "Actual Kotlin API is available for a null profile with a valid dynamic contract");
        call(api, "ensureReady", new Class<?>[]{});
        check(finder.resolveCalls == 0 && Host.constructed == 0, "Compatibility ensureReady never scans or constructs");
        long time = 1_700_000_000_125L;
        check(insert(api, "insertSystemMessageAt", "room", "notice", time) == 117, "Actual Kotlin API returns native local row ID");
        Host.Message message = Host.current.storage.last;
        check(message.field_isSend == 0 && message.field_status == 6 && message.field_type == 10000
                && message.field_flag == 40 && message.field_talker.equals("room") && message.field_content.equals("notice")
                && message.field_createTime == time && message.dirty, "Existing notice semantics and dirty flags retained");
        check(Host.inserts == 1 && Host.services == 1 && Host.storageGets == 1 && Host.clocks == 0 && Host.overrides == 2,
                "One insertion, current service/storage, preserved overrides, exact time bypasses clock");
        check(insert(api, "insertSystemMessage", "room", "notice2", time) == 117 && Host.clocks == 1
                && Host.current.storage.last.field_createTime == time / 1000L * 1000L + 3, "Ordinary insertion retains optional native clock");
        Host.Owner previous = Host.current; Host.current = new Host.Owner(); Host.current.storage.result = 221;
        check(insert(api, "insertSystemMessageAt", "room", "new account", time) == 221
                && Host.current.storage.last != null && previous.storage.last != Host.current.storage.last,
                "Account-bound service/storage is resolved again on every insert");
        Host.Message stored = new Host.Message(); stored.field_talker = "room"; stored.field_msgSvrId = 999;
        stored.field_msgId = 222; stored.field_createTime = time; Host.current.storage.stored = stored;
        check(((Number)call(api, "getStoredMessageCreateTime", new Class<?>[]{String.class, long.class}, "room", 999L)).longValue() == time,
                "Native server-ID lookup returns verified original storage timestamp");
        check(Host.current.storage.seqLookups == 0, "Same-signature sequence query never runs");
        stored.field_msgSvrId = 998;
        check(((Number)call(api, "getStoredMessageCreateTime", new Class<?>[]{String.class, long.class}, "room", 999L)).longValue() == 0,
                "Returned row identity is verified");
        int inserts = Host.inserts;
        check(insert(api, "insertSystemMessageAt", "", "invalid", time) == 0 && Host.inserts == inserts, "Empty inputs do not insert");
        check(insert(api, "insertSystemMessageAt", "room", "invalid", 0) == 0 && Host.inserts == inserts, "Invalid timestamp does not insert");
        Host.current.storage.result = -1;
        check(insert(api, "insertSystemMessageAt", "room", "failure", time) == 0 && Host.inserts == inserts + 1,
                "Native insertion failure returns zero without retry/duplicate insertion");
        finder.localMessageBinding = null; inserts = Host.inserts;
        check(insert(api, "insertSystemMessageAt", "room", "unavailable", time) == 0 && Host.inserts == inserts
                && finder.resolveCalls == 0, "Missing contract fails closed without callback discovery");
        check(Host.networkSends == 0, "Discovery and actual API never execute send/static helper/noise paths");
    }
    public static void main(String[] args) throws Exception {
        contracts(); discovery(); cache(); database();
        known(args[0], WeChatHostProfile.WX_8078, WeChatHostProfile.WX_8080);
        known(args[1], WeChatHostProfile.WX_8080, WeChatHostProfile.WX_8078);
        profileFallbackCache(args[1], args[2]);
        if (args[3].equals("with-kotlin")) api();
        System.out.println("PASS local-message binding: " + checks + " executed checks; unknown renamed host, incomplete shapes, noise, ambiguity, cache, known 78/80, no sends");
        System.out.println("BOUNDARIES: synthetic DexKit/Android/lane/cache/reflection host; production contracts/locator/API compiled in place; no APK/ART/device execution");
    }
}
