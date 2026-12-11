package dev.yoo.dexkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import dev.yoo.compat.LocalMessageBinding;
import dev.yoo.compat.WeChatHostProfile;
import dev.yoo.hooks.core.DexInstallScheduler;
import dev.yoo.utils.HLog;
import dev.yoo.utils.KavaReflector;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.FieldData;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.UsingFieldData;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Native local-message locator. The only unknown-host root is the actual system-message business
 * method already present in the b9863a7 reference. No obfuscated descriptor is used for unknowns.
 * Queries run off-main under the shared DexKit lane; this class never invokes a host method.
 */
public final class WxEnhLocalMessageLocator {
    private static final String TAG = "[Yoo:LocalMessageLocator]";
    private static final String SCHEMA = "local-message-native-shape-1";
    private static final String PREFS = "Yoo_local_message_binding";
    private static final String METHODS = SCHEMA + ".methods";
    private static final String[] SYSTEM_ANCHORS = {
            "will insert sysmsg from:", "content null, cannot to insert sysmsg!",
            "failed to insert sysmsg", "sysmsg inserted"
    };

    private WxEnhLocalMessageLocator() {}

    public static LocalMessageBinding resolve(DexKitBridge bridge, ClassLoader loader,
            WeChatHostProfile profile) {
        return resolve(bridge, loader, profile, null, null);
    }

    /** runtimeKey must be DexFinder's full current APK/patch/ClassLoader identity. */
    public static LocalMessageBinding resolve(DexKitBridge bridge, ClassLoader loader,
            WeChatHostProfile profile, Context context, String runtimeKey) {
        if (loader == null || onMainThread()) return null;
        final LocalMessageBinding[] result = new LocalMessageBinding[1];
        DexInstallScheduler.runDexKitTask(() -> {
            try {
                SharedPreferences prefs = context == null || runtimeKey == null || runtimeKey.trim().isEmpty()
                        ? null : DexMethodCache.INSTANCE.prefs(context, PREFS);
                String key = runtimeKey == null ? "" : runtimeKey + "|" + SCHEMA;
                if (prefs != null) {
                    List<Method> cached = DexMethodCache.INSTANCE.loadList(prefs, key, loader, METHODS);
                    result[0] = restore(cached, loader, profile);
                    if (result[0] != null) return;
                    DexMethodCache.INSTANCE.clear(prefs, key, METHODS);
                }
                // Known 78/80 contracts are independent, fully validated reflection fast paths.
                result[0] = known(loader, profile);
                if (result[0] == null && bridge != null) result[0] = discover(bridge, loader);
                if (prefs != null && result[0] != null) {
                    DexMethodCache.INSTANCE.saveList(prefs, key, METHODS, methods(result[0]));
                }
            } catch (Throwable failure) {
                DexInstallScheduler.rethrowIfCancelled(failure);
                result[0] = null;
                HLog.e(TAG + " 本地消息合同定位失败", failure);
            }
        });
        return result[0];
    }

    private static boolean onMainThread() {
        Looper main = Looper.getMainLooper();
        return main != null && Looper.myLooper() == main;
    }

    private static LocalMessageBinding known(ClassLoader loader, WeChatHostProfile profile) {
        if (profile != WeChatHostProfile.WX_8078 && profile != WeChatHostProfile.WX_8080
                && profile != WeChatHostProfile.WX_8081) return null;
        Class<?> message = KavaReflector.loadClass(profile.messageClassName, loader);
        Class<?> storage = KavaReflector.loadClass(profile.storageClassName, loader);
        Class<?> service = KavaReflector.loadClass(profile.messageServiceClassName, loader);
        Class<?> owner = KavaReflector.loadClass("com.tencent.mm.plugin.messenger.foundation.h2", loader);
        Class<?> registry = KavaReflector.loadClass(profile.messageRegistryClassName, loader);
        Class<?> clock = KavaReflector.loadClass(profile.messageClockClassName, loader);
        Method createTime = KavaReflector.findDeclaredMethod(clock, profile.messageClockMethodName, String.class, long.class);
        if (!LocalMessageBinding.isCreateTimeMethod(createTime)) createTime = null;
        LocalMessageBinding binding = new LocalMessageBinding(message, KavaReflector.findConstructor(message),
                KavaReflector.findDeclaredMethod(storage, profile.messageInsertMethodName, message),
                createTime, service, KavaReflector.findDeclaredMethod(registry, "v", Class.class),
                KavaReflector.findDeclaredMethod(owner, profile.messageStorageGetterName),
                KavaReflector.findMethodRecursive(message, profile.messageSendSetterName, int.class),
                KavaReflector.findMethodRecursive(message, profile.messageTalkerSetterName, String.class),
                KavaReflector.findMethodRecursive(message, profile.messageStatusSetterName, int.class),
                KavaReflector.findMethodRecursive(message, profile.messageContentSetterName, String.class),
                KavaReflector.findMethodRecursive(message, profile.messageTimeSetterName, long.class),
                KavaReflector.findMethodRecursive(message, "setType", int.class),
                KavaReflector.findMethodRecursive(message, profile.messageFlagGetterName),
                KavaReflector.findMethodRecursive(message, profile.messageFlagSetterName, int.class),
                KavaReflector.findMethodRecursive(storage, profile.messageLookupMethodName, String.class, long.class));
        return validForLoader(binding, loader) ? binding : null;
    }

    private static LocalMessageBinding discover(DexKitBridge bridge, ClassLoader loader) throws Exception {
        List<LocalMessageBinding> candidates = new ArrayList<>();
        for (MethodData root : bridge.findMethod(query(SYSTEM_ANCHORS))) {
            Method entry = method(root, loader);
            if (!systemMethod(entry)) continue;
            List<MethodData> invoked = root.getInvokes();
            for (MethodData insertData : invoked) {
                Method insert = method(insertData, loader);
                if (insert == null || insert.getParameterTypes().length != 1) continue;
                Class<?> message = insert.getParameterTypes()[0];
                if (!LocalMessageBinding.isMessageShape(message)
                        || !LocalMessageBinding.isInsertMethod(insert, message)) continue;
                Constructor<?> ctor = KavaReflector.findConstructor(message);
                if (!invokesConstructor(invoked, ctor, loader)) continue;
                Method send = setter(invoked, message, "field_isSend", int.class, loader);
                Method talker = setter(invoked, message, "field_talker", String.class, loader);
                Method status = setter(invoked, message, "field_status", int.class, loader);
                Method content = setter(invoked, message, "field_content", String.class, loader);
                Method time = setter(invoked, message, "field_createTime", long.class, loader);
                Method type = setter(invoked, message, "field_type", int.class, loader);
                Method flagSet = setter(invoked, message, "field_flag", int.class, loader);
                Method flagGet = flagGetter(invoked, message, loader);
                Method clock = uniqueClock(invoked, loader);
                Method lookup = lookup(bridge, insert.getDeclaringClass(), message, loader);
                for (MethodData storageData : invoked) {
                    Method storageGetter = method(storageData, loader);
                    if (!LocalMessageBinding.isStorageGetter(storageGetter, insert.getDeclaringClass())) continue;
                    for (MethodData registryData : invoked) {
                        Method serviceGetter = method(registryData, loader);
                        Class<?> service = LocalMessageBinding.uniqueServiceInterface(
                                storageGetter.getDeclaringClass(), serviceGetter);
                        if (service == null) continue;
                        LocalMessageBinding binding = new LocalMessageBinding(message, ctor, insert, clock,
                                service, serviceGetter, storageGetter, send, talker, status, content,
                                time, type, flagGet, flagSet, lookup);
                        if (validForLoader(binding, loader)) candidates.add(binding);
                    }
                }
            }
        }
        LocalMessageBinding binding = LocalMessageBinding.unique(candidates);
        if (binding == null) HLog.e(TAG + " 本地消息合同未唯一匹配: completeCandidates=" + candidates.size(), null);
        return binding;
    }

    private static FindMethod query(String... anchors) {
        return new FindMethod().matcher(new MethodMatcher().usingStrings(Arrays.asList(anchors)));
    }

    private static boolean systemMethod(Method method) {
        return method != null && !Modifier.isStatic(method.getModifiers())
                && !Modifier.isAbstract(method.getModifiers()) && !Modifier.isNative(method.getModifiers())
                && method.getReturnType() == void.class
                && Arrays.equals(method.getParameterTypes(), new Class<?>[]{String.class, String.class, String.class});
    }

    private static boolean invokesConstructor(List<MethodData> invoked, Constructor<?> ctor, ClassLoader loader)
            throws Exception {
        if (ctor == null) return false;
        for (MethodData data : invoked) {
            if (data.isConstructor() && ctor.equals(data.getConstructorInstance(loader))) return true;
        }
        return false;
    }

    private static Method setter(List<MethodData> invoked, Class<?> message, String fieldName,
            Class<?> parameter, ClassLoader loader) throws Exception {
        Set<Method> candidates = new HashSet<>();
        Field field = KavaReflector.findFieldRecursive(message, fieldName);
        for (MethodData data : invoked) {
            Method method = method(data, loader);
            if (LocalMessageBinding.isSetter(method, message, parameter)
                    && fieldAccess(data, method, field, true, message, loader, 0, new HashSet<>())) candidates.add(method);
        }
        return candidates.size() == 1 ? candidates.iterator().next() : null;
    }

    private static Method flagGetter(List<MethodData> invoked, Class<?> message, ClassLoader loader) throws Exception {
        Set<Method> candidates = new HashSet<>();
        Field field = KavaReflector.findFieldRecursive(message, "field_flag");
        for (MethodData data : invoked) {
            Method method = method(data, loader);
            if (LocalMessageBinding.isFlagGetter(method, message)
                    && fieldAccess(data, method, field, false, message, loader, 0, new HashSet<>())) candidates.add(method);
        }
        return candidates.size() == 1 ? candidates.iterator().next() : null;
    }

    /** Follow only actual same-signature superclass forwarding, preserving the original override. */
    private static boolean fieldAccess(MethodData data, Method method, Field target, boolean write,
            Class<?> message, ClassLoader loader, int depth, Set<String> seen) throws Exception {
        if (target == null || depth > 6 || !seen.add(data.getDescriptor())) return false;
        boolean targetAccess = false, dirtyWrite = false;
        for (UsingFieldData access : data.getUsingFields()) {
            FieldData fieldData = access.getField();
            if (fieldData == null) continue;
            Field field = fieldData.getFieldInstance(loader);
            boolean isWrite = access.getUsingType().isWrite();
            if (target.equals(field) && isWrite == write) targetAccess = true;
            if (isWrite && field.getType() == boolean.class && !Modifier.isStatic(field.getModifiers())
                    && field.getDeclaringClass().isAssignableFrom(message)) dirtyWrite = true;
        }
        if (targetAccess && (!write || dirtyWrite)) return true;
        for (MethodData childData : data.getInvokes()) {
            Method child = method(childData, loader);
            if (child == null || child.getDeclaringClass() == method.getDeclaringClass()
                    || !child.getDeclaringClass().isAssignableFrom(method.getDeclaringClass())
                    || !child.getName().equals(method.getName())
                    || child.getReturnType() != method.getReturnType()
                    || !Arrays.equals(child.getParameterTypes(), method.getParameterTypes())) continue;
            if (fieldAccess(childData, child, target, write, message, loader, depth + 1, seen)) return true;
        }
        return false;
    }

    private static Method uniqueClock(List<MethodData> invoked, ClassLoader loader) throws Exception {
        Set<Method> clocks = new HashSet<>();
        for (MethodData data : invoked) {
            Method method = method(data, loader);
            if (LocalMessageBinding.isCreateTimeMethod(method)) clocks.add(method);
        }
        return clocks.size() == 1 ? clocks.iterator().next() : null;
    }

    private static Method lookup(DexKitBridge bridge, Class<?> storage, Class<?> message, ClassLoader loader)
            throws Exception {
        Set<Method> candidates = new HashSet<>();
        for (MethodData data : bridge.findMethod(query("getBySvrId", "msgSvrId=?"))) {
            Method method = method(data, loader);
            if (LocalMessageBinding.isLookupMethod(method, storage, message)) candidates.add(method);
        }
        return candidates.size() == 1 ? candidates.iterator().next() : null;
    }

    private static Method method(MethodData data, ClassLoader loader) throws Exception {
        return data == null || !data.isMethod() ? null : data.getMethodInstance(loader);
    }

    private static List<Method> methods(LocalMessageBinding binding) {
        List<Method> out = new ArrayList<>(Arrays.asList(binding.insertMethod, binding.serviceGetterMethod,
                binding.storageGetterMethod, binding.sendSetterMethod, binding.talkerSetterMethod,
                binding.statusSetterMethod, binding.contentSetterMethod, binding.timeSetterMethod,
                binding.typeSetterMethod, binding.flagGetterMethod, binding.flagSetterMethod));
        if (binding.createTimeMethod != null) out.add(binding.createTimeMethod);
        if (binding.messageLookupMethod != null) out.add(binding.messageLookupMethod);
        return out;
    }

    private static LocalMessageBinding restore(List<Method> cached, ClassLoader loader, WeChatHostProfile profile) {
        if (cached.size() < 11 || cached.size() > 13) return null;
        LocalMessageBinding exact = profile == null ? null : known(loader, profile);
        // A version label alone cannot invalidate a complete dynamic result after a host/patch
        // changed the known contract. An actually available known contract remains authoritative.
        if (exact == null) profile = null;
        Method insert = cached.get(0), serviceGetter = cached.get(1), storageGetter = cached.get(2);
        if (insert.getParameterTypes().length != 1) return null;
        Class<?> message = insert.getParameterTypes()[0];
        Class<?> service = LocalMessageBinding.uniqueServiceInterface(storageGetter.getDeclaringClass(), serviceGetter);
        if (profile != null) {
            // Known profile identities remain exact even when descriptors come from the local cache.
            service = KavaReflector.loadClass(profile.messageServiceClassName, loader);
            if (service == null || !profile.messageClassName.equals(message.getName())
                    || !profile.storageClassName.equals(insert.getDeclaringClass().getName())
                    || !profile.messageInsertMethodName.equals(insert.getName())
                    || !profile.messageRegistryClassName.equals(serviceGetter.getDeclaringClass().getName())
                    || !"v".equals(serviceGetter.getName())
                    || !"com.tencent.mm.plugin.messenger.foundation.h2".equals(storageGetter.getDeclaringClass().getName())
                    || !profile.messageStorageGetterName.equals(storageGetter.getName())) return null;
        }
        Method clock = null, lookup = null;
        for (int i = 11; i < cached.size(); i++) {
            Method extra = cached.get(i);
            if (LocalMessageBinding.isCreateTimeMethod(extra) && clock == null) clock = extra;
            else if (LocalMessageBinding.isLookupMethod(extra, insert.getDeclaringClass(), message) && lookup == null) lookup = extra;
            else return null;
        }
        LocalMessageBinding binding = new LocalMessageBinding(message, KavaReflector.findConstructor(message),
                insert, clock, service, serviceGetter, storageGetter, cached.get(3), cached.get(4), cached.get(5),
                cached.get(6), cached.get(7), cached.get(8), cached.get(9), cached.get(10), lookup);
        if (!validForLoader(binding, loader)) return null;
        if (profile != null) return exact.sameContract(binding) ? binding : null;
        return binding;
    }

    private static boolean validForLoader(LocalMessageBinding binding, ClassLoader loader) {
        if (binding == null || !binding.isValid() || !current(binding.messageClass, loader)
                || !current(binding.serviceClass, loader)) return false;
        for (Method method : methods(binding)) {
            if (!current(method.getDeclaringClass(), loader) || !current(method.getReturnType(), loader)) return false;
            for (Class<?> type : method.getParameterTypes()) if (!current(type, loader)) return false;
        }
        return true;
    }

    private static boolean current(Class<?> type, ClassLoader loader) {
        return type != null && (type.isPrimitive() || KavaReflector.loadClass(type.getName(), loader) == type);
    }
}
