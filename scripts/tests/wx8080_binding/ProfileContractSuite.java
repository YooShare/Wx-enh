package wx8080binding;

import dev.yoo.YooHostScope;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.compat.HostLoadPolicy;
import dev.yoo.dexkit.DexFinderBindingHarness;
import dev.yoo.runtime.YooModuleGateHarness;
import dev.yoo.utils.HLog;
import dev.yoo.utils.KavaReflector;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.nio.file.Files;

/** JVM-only profile/host-gate contract checks; all WeChat classes are isolated fixtures. */
public final class ProfileContractSuite {
    private static int assertions;

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        check(expected == null ? actual == null : expected.equals(actual),
                message + " expected=" + expected + " actual=" + actual);
    }

    private static void profile(WeChatHostProfile p, String version, long code,
                                String message, String storage, String service,
                                String registry, String clock, String insert,
                                String storageGetter, String clockMethod,
                                String lookup, String flag, String locatorVersion, String bind,
                                String payload, String holder, String item,
                                String quote, String quoteExtra, String sns,
                                String qbar, String callback, String result) {
        equal(version, p.versionName, "version name");
        check(code == p.versionCode, "version code " + version);
        equal(message, p.messageClassName, "message class " + version);
        equal(storage, p.storageClassName, "storage class " + version);
        equal(service, p.messageServiceClassName, "service class " + version);
        equal(registry, p.messageRegistryClassName, "registry class " + version);
        equal(clock, p.messageClockClassName, "clock class " + version);
        equal(insert, p.messageInsertMethodName, "insert name " + version);
        equal(storageGetter, p.messageStorageGetterName, "storage getter " + version);
        equal(clockMethod, p.messageClockMethodName, "clock method " + version);
        equal(lookup, p.messageLookupMethodName, "lookup name " + version);
        equal(flag, p.messageFlagGetterName, "flag getter " + version);
        equal(locatorVersion, p.localMessageLocatorVersion, "locator version " + version);
        equal(bind, p.adapterBindMethodName, "adapter bind " + version);
        equal(payload, p.adapterPayloadBindMethodName, "adapter payload " + version);
        equal(holder, p.adapterHolderClassName, "adapter holder " + version);
        equal(item, p.adapterItemMethodName, "adapter item " + version);
        equal(quote, p.quoteMethodName, "quote method " + version);
        equal(quoteExtra, p.quoteExtraClassName, "quote extra " + version);
        equal(sns, p.snsRouterClassName, "SNS router " + version);
        equal(qbar, p.qbarHandlerClassName, "QBar handler " + version);
        equal(callback, p.qbarCallbackClassName, "QBar callback " + version);
        equal(result, p.qbarResultClassName, "QBar result " + version);
        check(p.localMessageLocatorVersion != null && !p.localMessageLocatorVersion.isEmpty(),
                "locator version present " + version);
    }

    private static URLClassLoader fixtureLoader(String directory) throws Exception {
        URL url = Path.of(directory).toAbsolutePath().toUri().toURL();
        return new URLClassLoader(new URL[]{url}, ProfileContractSuite.class.getClassLoader());
    }

    private static void verifyFixtureContract(WeChatHostProfile p, ClassLoader loader) throws Exception {
        Class<?> message = Class.forName(p.messageClassName, true, loader);
        Class<?> storage = Class.forName(p.storageClassName, true, loader);
        Class<?> service = Class.forName(p.messageServiceClassName, true, loader);
        Class<?> registry = Class.forName(p.messageRegistryClassName, true, loader);
        Class<?> clock = Class.forName(p.messageClockClassName, true, loader);
        Class<?> owner = Class.forName("com.tencent.mm.plugin.messenger.foundation.h2", true, loader);

        Constructor<?> empty = message.getDeclaredConstructor();
        check(empty.getParameterCount() == 0, "empty message ctor " + p.versionName);
        Method insert = storage.getDeclaredMethod(p.messageInsertMethodName, message);
        check(insert.getReturnType() == long.class, "insert returns long " + p.versionName);
        check(!Modifier.isStatic(insert.getModifiers()), "insert is instance " + p.versionName);
        check(!Modifier.isAbstract(insert.getModifiers()), "insert is concrete " + p.versionName);
        Method serviceGetter = registry.getDeclaredMethod("v", Class.class);
        check(Modifier.isStatic(serviceGetter.getModifiers()), "registry getter is static " + p.versionName);
        Method storageGetter = owner.getDeclaredMethod(p.messageStorageGetterName);
        equal(storage, storageGetter.getReturnType(), "storage getter type " + p.versionName);
        check(service.isAssignableFrom(owner), "service owner implements profile service " + p.versionName);
        Method clockMethod = clock.getDeclaredMethod(p.messageClockMethodName, String.class, long.class);
        check(Modifier.isStatic(clockMethod.getModifiers()), "clock is static " + p.versionName);
        check(clockMethod.getReturnType() == long.class, "clock returns long " + p.versionName);
    }

    private static void verifyProductionBinding(WeChatHostProfile profile, String fixtureDir) throws Exception {
        try (URLClassLoader loader = fixtureLoader(fixtureDir)) {
            KavaReflector.resetCounters();
            HLog.reset();
            DexFinderBindingHarness finder = new DexFinderBindingHarness(profile, loader);
            finder.snapshotLoadResult = true; // Simulate a globally complete cache snapshot.
            finder.resolveLocalMessageApi();
            check(finder.snapshotLoads == 1, "snapshot is consulted " + profile.versionName);
            check(finder.localMessageLocatorResolvedForTest(), "local locator resolved " + profile.versionName);
            check(finder.hasLocalMessageApi(), "production hasLocalMessageApi accepts binding " + profile.versionName);
            equal(profile.messageClassName, finder.localMessageClass.getName(), "bound message class " + profile.versionName);
            equal(profile.storageClassName, finder.localMessageInsertMethod.getDeclaringClass().getName(), "bound insert owner " + profile.versionName);
            equal(profile.messageInsertMethodName, finder.localMessageInsertMethod.getName(), "bound insert name " + profile.versionName);
            equal(profile.messageClassName, finder.localMessageInsertMethod.getParameterTypes()[0].getName(), "bound insert param " + profile.versionName);
            check(finder.localMessageCtor != null && finder.localMessageCtor.getParameterCount() == 0,
                    "empty message constructor bound " + profile.versionName);
            equal(profile.messageServiceClassName, finder.localMessageServiceClass.getName(), "bound service " + profile.versionName);
            equal(profile.messageRegistryClassName, finder.localMessageServiceGetterMethod.getDeclaringClass().getName(), "bound registry " + profile.versionName);
            check(Modifier.isStatic(finder.localMessageServiceGetterMethod.getModifiers()), "service getter static " + profile.versionName);
            equal("com.tencent.mm.plugin.messenger.foundation.h2", finder.localMessageStorageGetterMethod.getDeclaringClass().getName(), "bound service owner " + profile.versionName);
            equal(profile.messageStorageGetterName, finder.localMessageStorageGetterMethod.getName(), "bound storage getter " + profile.versionName);
            equal(profile.storageClassName, finder.localMessageStorageGetterMethod.getReturnType().getName(), "bound storage return " + profile.versionName);
            check(finder.localMessageCreateTimeMethod != null, "clock method bound " + profile.versionName);
            equal(profile.messageClockClassName, finder.localMessageCreateTimeMethod.getDeclaringClass().getName(), "clock owner " + profile.versionName);
            equal(profile.messageClockMethodName, finder.localMessageCreateTimeMethod.getName(), "clock name " + profile.versionName);
            check(Modifier.isStatic(finder.localMessageCreateTimeMethod.getModifiers()), "clock method static " + profile.versionName);
            check(finder.localSystemMessageMethod == null, "unused system-message wrapper remains null " + profile.versionName);
            equal(1, finder.localSaves, "capability saved once " + profile.versionName);
            equal("dynamic-local-v1", finder.savedLocatorVersion, "contract schema capability save " + profile.versionName);
            check(KavaReflector.loadClassCalls == 6, "six profile classes loaded once " + profile.versionName);
            check(finder.acceptsInsertForTest(finder.localMessageInsertMethod), "production insert validator accepts exact signature " + profile.versionName);
            check(!finder.acceptsInsertForTest(null), "production insert validator rejects null " + profile.versionName);
            check(finder.acceptsClockForTest(finder.localMessageCreateTimeMethod), "production clock validator accepts exact signature " + profile.versionName);
            check(!finder.acceptsClockForTest(null), "production clock validator rejects null " + profile.versionName);

            int loadsBeforeRepeat = KavaReflector.loadClassCalls;
            finder.resolveLocalMessageApi();
            check(finder.snapshotLoads == 2, "snapshot hook called on repeat " + profile.versionName);
            check(KavaReflector.loadClassCalls == loadsBeforeRepeat, "resolved repeat avoids Class loads " + profile.versionName);
            equal(1, finder.localSaves, "resolved repeat avoids duplicate save " + profile.versionName);
            check(HLog.errors == 0, "successful binding has no logged error " + profile.versionName);
        }
    }

    private static void verifyResolvedCacheShortCircuit(WeChatHostProfile profile, String fixtureDir) throws Exception {
        try (URLClassLoader loader = fixtureLoader(fixtureDir)) {
            DexFinderBindingHarness finder = new DexFinderBindingHarness(profile, loader);
            Class<?> message = Class.forName(profile.messageClassName, true, loader);
            Class<?> storage = Class.forName(profile.storageClassName, true, loader);
            Class<?> service = Class.forName(profile.messageServiceClassName, true, loader);
            Class<?> registry = Class.forName(profile.messageRegistryClassName, true, loader);
            Class<?> owner = Class.forName("com.tencent.mm.plugin.messenger.foundation.h2", true, loader);
            finder.localMessageClass = message;
            finder.localMessageCtor = message.getDeclaredConstructor();
            finder.localMessageInsertMethod = storage.getDeclaredMethod(profile.messageInsertMethodName, message);
            finder.localMessageServiceClass = service;
            finder.localMessageServiceGetterMethod = registry.getDeclaredMethod("v", Class.class);
            finder.localMessageStorageGetterMethod = owner.getDeclaredMethod(profile.messageStorageGetterName);
            finder.localMessageCreateTimeMethod = Class.forName(profile.messageClockClassName, true, loader)
                    .getDeclaredMethod(profile.messageClockMethodName, String.class, long.class);
            finder.setLocalMessageLocatorResolvedForTest(true);
            check(!finder.hasLocalMessageApi(), "legacy seven cached fields alone do not publish readiness " + profile.versionName);
            KavaReflector.resetCounters();
            finder.resolveLocalMessageApi();
            check(finder.snapshotLoads == 1, "capability preflight checks old resolved snapshot " + profile.versionName);
            check(KavaReflector.loadClassCalls == 6, "old seven-field snapshot needs a full locator result " + profile.versionName);
            equal(1, finder.localSaves, "complete published contract saves capability " + profile.versionName);
            check(finder.hasLocalMessageApi(), "complete contract restores readiness " + profile.versionName);
            KavaReflector.resetCounters();
            finder.resolveLocalMessageApi();
            check(KavaReflector.loadClassCalls == 0 && finder.localSaves == 1,
                    "published valid binding avoids duplicate lookup/save " + profile.versionName);
        }
    }

    private static void verifyCrossVersionRejected(WeChatHostProfile profile, String ownDir,
                                                   String otherDir, WeChatHostProfile otherProfile) throws Exception {
        try (URLClassLoader ownLoader = fixtureLoader(ownDir);
             URLClassLoader otherLoader = fixtureLoader(otherDir)) {
            DexFinderBindingHarness finder = new DexFinderBindingHarness(profile, otherLoader);
            finder.resolveLocalMessageApi();
            check(!finder.localMessageLocatorResolvedForTest(), "wrong-version binder remains unresolved " + profile.versionName);
            check(!finder.hasLocalMessageApi(), "wrong-version host shapes fail closed " + profile.versionName);
            equal(0, finder.localSaves, "wrong-version capability not saved " + profile.versionName);
            Class<?> otherStorage = Class.forName(otherProfile.storageClassName, true, otherLoader);
            Class<?> otherMessage = Class.forName(otherProfile.messageClassName, true, otherLoader);
            Method otherInsert = otherStorage.getDeclaredMethod(otherProfile.messageInsertMethodName, otherMessage);
            check(!finder.acceptsInsertForTest(otherInsert), "other-version insertion signature rejected " + profile.versionName);
            Method otherClock = Class.forName(otherProfile.messageClockClassName, true, otherLoader)
                    .getDeclaredMethod(otherProfile.messageClockMethodName, String.class, long.class);
            check(!finder.acceptsClockForTest(otherClock), "other-version clock signature rejected " + profile.versionName);
            check(ownLoader != otherLoader, "fixture loaders are distinct " + profile.versionName);
        }
    }

    private static void verifyHasRejectsIncompleteBinding(WeChatHostProfile profile, String fixtureDir) throws Exception {
        try (URLClassLoader loader = fixtureLoader(fixtureDir)) {
            DexFinderBindingHarness finder = new DexFinderBindingHarness(profile, loader);
            finder.resolveLocalMessageApi();
            check(finder.hasLocalMessageApi(), "complete binding available before null matrix " + profile.versionName);
            for (String name : new String[]{"messageClass", "messageCtor", "insertMethod",
                    "serviceClass", "serviceGetterMethod", "storageGetterMethod"}) {
                java.lang.reflect.Field field = finder.localMessageBinding.getClass().getField(name);
                Object original = field.get(finder.localMessageBinding);
                field.set(finder.localMessageBinding, null);
                check(!finder.hasLocalMessageApi(), "has rejects null contract member " + name + " " + profile.versionName);
                field.set(finder.localMessageBinding, original);
                check(finder.hasLocalMessageApi(), "has restored after null " + name + " " + profile.versionName);
            }
            Constructor<?> original = finder.localMessageBinding.messageCtor;
            finder.localMessageBinding.messageCtor = String.class.getDeclaredConstructor();
            check(!finder.hasLocalMessageApi(), "has rejects constructor from wrong message class " + profile.versionName);
            finder.localMessageBinding.messageCtor = original;
            check(finder.hasLocalMessageApi(), "has accepts restored empty constructor " + profile.versionName);
            finder.localMessageCtor = null;
            check(finder.hasLocalMessageApi(), "published immutable contract rather than legacy mirror controls readiness " + profile.versionName);
            finder.localMessageBinding = null;
            check(!finder.hasLocalMessageApi(), "missing complete contract cannot be reconstructed from leftover mirrors " + profile.versionName);
        }
    }

    private static void verifyInvalidShapes(WeChatHostProfile profile, String invalidRoot) throws Exception {
        String[] shapes = {"wrong-return", "static", "abstract"};
        for (String shape : shapes) {
            try (URLClassLoader loader = fixtureLoader(Path.of(invalidRoot, profile.versionName, shape).toString())) {
                DexFinderBindingHarness finder = new DexFinderBindingHarness(profile, loader);
                Class<?> storage = Class.forName(profile.storageClassName, true, loader);
                Class<?> message = Class.forName(profile.messageClassName, true, loader);
                Method insert = storage.getDeclaredMethod(profile.messageInsertMethodName, message);
                check(!finder.acceptsInsertForTest(insert), "production validator rejects " + shape + " insert " + profile.versionName);
                Class<?> clock = Class.forName(profile.messageClockClassName, true, loader);
                Method clockMethod = clock.getDeclaredMethod(profile.messageClockMethodName, String.class, long.class);
                check(!finder.acceptsClockForTest(clockMethod), "production validator rejects " + shape + " clock " + profile.versionName);
            }
        }
    }

    private static void verifyNullProfile(String fixtureDir) throws Exception {
        try (URLClassLoader loader = fixtureLoader(fixtureDir)) {
            KavaReflector.resetCounters();
            DexFinderBindingHarness finder = new DexFinderBindingHarness(null, loader);
            finder.resolveLocalMessageApi();
            check(finder.snapshotLoads == 1, "unknown host checks independent capability preflight");
            check(KavaReflector.loadClassCalls == 0, "null profile causes no host class load");
            equal(0, finder.localSaves, "null profile causes no capability save");
            check(!finder.hasLocalMessageApi(), "unknown host without any proven locator result has no local API");
            check(HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", true, "8.0.99", 9999L),
                    "unknown valid host loads module independently of feature readiness");
        }
    }

    private static void verifyHostScope() {
        check(YooHostScope.isSupportedProcess("com.tencent.mm"), "main process accepted");
        for (int i = 0; i <= 4; i++) {
            String process = "com.tencent.mm:appbrand" + i;
            check(YooHostScope.isAppBrandProcess(process), "appbrand process accepted " + i);
            check(YooHostScope.isSupportedProcess(process), "supported appbrand process " + i);
        }
        check(!YooHostScope.isSupportedProcess(null), "null process rejected");
        check(!YooHostScope.isSupportedProcess("com.tencent.mm:appbrand5"), "unknown appbrand rejected");
        check(!YooHostScope.isSupportedProcess("com.tencent.mm:push"), "push process rejected");
        check(!YooHostScope.isSupportedProcess("com.tencent.mm.extra"), "prefix lookalike rejected");
    }

    private static void verifyModuleGateSource(String moduleSourcePath) throws Exception {
        String source = Files.readString(Path.of(moduleSourcePath));
        check(source.contains("public static final String TARGET_PACKAGE = \"com.tencent.mm\";"),
                "module retains package target");
        check(source.contains("public static boolean isSupportedHostVersion(String versionName, long versionCode)"),
                "module exposes host version gate");
        check(source.contains("WeChatHostProfile.supports(versionName, versionCode)"),
                "retained public known-contract query delegates exact match to profile");
        check(source.contains("HostLoadPolicy.isEligible("), "bootstrap uses host identity/load policy");
        check(HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", true, "8.0.79", 3200L),
                "unknown version with valid metadata is eligible to load");
        check(HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", true, "8.0.80", 3180L),
                "profile name/code mismatch still loads and requires dynamic feature contracts");
        check(!HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", true, null, 3220L), "missing version metadata rejected");
        check(!HostLoadPolicy.isEligible("other", "com.tencent.mm", true, "8.0.99", 9999L), "foreign package rejected");
        check(!HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm:push", true, "8.0.99", 9999L), "unsupported process rejected");
        check(!HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", false, "8.0.99", 9999L), "32-bit process rejected");
        check(!source.contains("TARGET_VERSION = \"8.0.80\""), "no 80-only version constant");
        check(!source.contains("TARGET_VERSION_CODE = 3220L"), "no 3220-only version constant");
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("expected wx8078-dir wx8080-dir invalid-fixtures-root YooModule.java");
        WeChatHostProfile p78 = WeChatHostProfile.forVersion("8.0.78", 3180L);
        WeChatHostProfile p80 = WeChatHostProfile.forVersion("8.0.80", 3220L);
        check(p78 == WeChatHostProfile.WX_8078, "exact 8.0.78 profile selected");
        check(p80 == WeChatHostProfile.WX_8080, "exact 8.0.80 profile selected");
        profile(p78, "8.0.78", 3180L, "com.tencent.mm.storage.e9", "com.tencent.mm.storage.f9",
                "tn3.c4", "gp0.j1", "b41.aa", "yb", "lj", "n", "O3", "r0",
                "wx8078-native-notice-2", "E0", "F0", "vv5.s0", "X0", "V1", "p95.i", "hi4.b", "v74.v",
                "f74.d", "pc5.kc0");
        profile(p80, "8.0.80", 3220L, "com.tencent.mm.storage.f9", "com.tencent.mm.storage.g9",
                "gp3.c4", "zp0.j1", "w41.ba", "Zb", "Oj", "o", "U3", "s0",
                "wx8080-native-notice-2", "C0", "D0", "qw5.s0", "W0", "I1", "ga5.i", "aj4.b", "r84.v",
                "b84.d", "gd5.tc0");
        check(!WeChatHostProfile.supports("8.0.78", 3220L), "78/code mismatch rejected");
        check(!WeChatHostProfile.supports("8.0.80", 3180L), "80/code mismatch rejected");
        check(WeChatHostProfile.forVersion("8.0.79", 3200L) == null, "unknown version rejected");
        check(WeChatHostProfile.forVersion(null, 3220L) == null, "null version rejected");
        check(WeChatHostProfile.forVersion("8.0.80", -1L) == null, "unknown version code rejected");
        check(YooModuleGateHarness.isSupportedHostVersion("8.0.78", 3180L), "retained known-contract query accepts 78");
        check(YooModuleGateHarness.isSupportedHostVersion("8.0.80", 3220L), "retained known-contract query accepts 80");
        check(!YooModuleGateHarness.isSupportedHostVersion("8.0.78", 3220L), "retained known-contract query rejects 78/code mismatch");
        check(!YooModuleGateHarness.isSupportedHostVersion("8.0.80", 3180L), "retained known-contract query rejects 80/code mismatch");
        check(!YooModuleGateHarness.isSupportedHostVersion("8.0.79", 3200L), "retained known-contract query rejects unknown");
        check(!YooModuleGateHarness.isSupportedHostVersion(null, 3220L), "retained known-contract query rejects null");

        try (URLClassLoader loader78 = fixtureLoader(args[0]);
             URLClassLoader loader80 = fixtureLoader(args[1])) {
            verifyFixtureContract(p78, loader78);
            verifyFixtureContract(p80, loader80);
            Class<?> storage78 = Class.forName(p78.storageClassName, true, loader78);
            Class<?> message80 = Class.forName(p80.messageClassName, true, loader80);
            equal(storage78.getName(), message80.getName(), "f9 is shared binary name across versions");
            check(!storage78.equals(message80), "same f9 name resolves independently per version loader");
            check(storage78.getClassLoader() != message80.getClassLoader(), "isolated fixture classloaders");
        }
        verifyProductionBinding(p78, args[0]);
        verifyProductionBinding(p80, args[1]);
        verifyResolvedCacheShortCircuit(p78, args[0]);
        verifyResolvedCacheShortCircuit(p80, args[1]);
        verifyHasRejectsIncompleteBinding(p78, args[0]);
        verifyHasRejectsIncompleteBinding(p80, args[1]);
        verifyCrossVersionRejected(p78, args[0], args[1], p80);
        verifyCrossVersionRejected(p80, args[1], args[0], p78);
        verifyInvalidShapes(p78, args[2]);
        verifyInvalidShapes(p80, args[2]);
        verifyNullProfile(args[1]);
        verifyHostScope();
        verifyModuleGateSource(args[3]);
        System.out.println("wx8080_binding profile contract assertions=" + assertions);
    }
}
