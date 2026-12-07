package dev.yoo.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Exact 78/80 ABIs and the URI/native-call CGI semantics shared by the supplied 80/81 APKs. */
public final class FinderDetailContract {
    private static final FinderDetailContract OLD = new FinderDetailContract(false);
    private static final FinderDetailContract CURRENT = new FinderDetailContract(true);
    public final boolean usesCgi;
    public final String requestClassName;
    public final String cacheVersion;
    public final String callbackName;
    public final String dispatchName;
    private final String[] constructorTypes;
    private final String[] callbackTypes;
    private final String dispatchReturnName;
    // All optional arguments except the explicitly supplied context (slot 13) use native defaults.
    public static final int CGI_DEFAULT_MASK = ~((1 << 6) - 1 | 1 << 13);

    private FinderDetailContract(boolean cgi) {
        usesCgi = cgi;
        requestClassName = cgi ? "th2.g4" : "js3.m";
        cacheVersion = cgi ? "wx8080-cgi-v3" : "wx8078-netscene-v3";
        callbackName = cgi ? "A" : "onGYNetEnd";
        dispatchName = cgi ? "k" : "";
        dispatchReturnName = cgi ? "f06.g" : "";
        constructorTypes = cgi ? new String[]{
                "long", "java.lang.String", "int", "int", "java.lang.String", "boolean",
                "com.tencent.mm.protobuf.g", "com.tencent.mm.plugin.finder.storage.yn0", "long",
                "java.lang.String", "boolean", "boolean", "java.lang.String", "gd5.z03", "int",
                "gd5.r92", "boolean", "gd5.ho6", "com.tencent.mm.protobuf.g", "java.lang.String",
                "gd5.bb4", "java.lang.String", "int", "int", "java.lang.String", "java.lang.Integer",
                "com.tencent.mm.protobuf.g", "gd5.c33", "boolean", "java.lang.String", "gd5.jq2",
                "gd5.rq2", "int", "kotlin.jvm.internal.j"
        } : new String[]{"long", "java.lang.String", "int", "int"};
        callbackTypes = cgi ? new String[]{"int", "int", "java.lang.String",
                "com.tencent.mm.protobuf.f", "com.tencent.mm.modelbase.n1"}
                : new String[]{"int", "int", "int", "java.lang.String",
                "com.tencent.mm.network.y0", "[B"};
    }

    private FinderDetailContract(Constructor<?> constructor, Method callback, Method dispatch) {
        usesCgi = dispatch != null;
        requestClassName = constructor.getDeclaringClass().getName();
        cacheVersion = usesCgi ? "dynamic-cgi-native-v2" : "dynamic-legacy-v2";
        callbackName = callback.getName();
        dispatchName = usesCgi ? dispatch.getName() : "";
        dispatchReturnName = usesCgi ? dispatch.getReturnType().getName() : "";
        constructorTypes = typeNames(constructor.getParameterTypes());
        callbackTypes = typeNames(callback.getParameterTypes());
    }

    private static String[] typeNames(Class<?>[] parameters) {
        String[] names = new String[parameters.length];
        for (int i = 0; i < parameters.length; i++) names[i] = parameters[i].getName();
        return names;
    }

    /** URI evidence is supplied by the locator; never infer the 80 CGI default-mask invocation. */
    public static FinderDetailContract forDynamicLegacy(Constructor<?> constructor, Method callback,
                                                        Class<?> netSceneBase) {
        if (constructor == null || callback == null || netSceneBase == null) return null;
        Class<?> owner = constructor.getDeclaringClass();
        if (owner == netSceneBase || !netSceneBase.isAssignableFrom(owner)
                || Modifier.isAbstract(owner.getModifiers()) || owner.isInterface()
                || !matchesTypes(constructor.getParameterTypes(),
                    new String[]{"long", "java.lang.String", "int", "int"})
                || callback.getDeclaringClass() != owner || !DynamicFeatureContracts.instance(callback)
                || callback.getReturnType() != void.class) return null;
        Class<?>[] parameters = callback.getParameterTypes();
        if (parameters.length != 6 || parameters[0] != int.class || parameters[1] != int.class
                || parameters[2] != int.class || parameters[3] != String.class || parameters[5] != byte[].class
                || !parameters[4].getName().startsWith("com.tencent.mm.network.")
                || !DynamicFeatureContracts.hostReference(parameters[4])) return null;
        return new FinderDetailContract(constructor, callback, null);
    }

    /**
     * Shape validation only. The locator additionally proves URI/business strings, override/call edges,
     * and the complete native caller register vector, including its mask and dispatch receiver.
     * No class name or host profile selects this contract.
     */
    public static FinderDetailContract forDynamicCgi(Constructor<?> constructor, Method callback,
            Method dispatch, Method nativeCaller, Method callbackRoute, Class<?> netSceneBase) {
        if (!dynamicCgiConstructor(constructor) || callback == null || dispatch == null
                || nativeCaller == null || callbackRoute == null || netSceneBase == null) return null;
        Class<?> owner = constructor.getDeclaringClass();
        Class<?>[] response = callback.getParameterTypes();
        if (callback.getDeclaringClass() != owner || !DynamicFeatureContracts.instance(callback)
                || callback.getReturnType() != void.class || response.length != 5
                || response[0] != int.class || response[1] != int.class || response[2] != String.class
                || !"com.tencent.mm.protobuf.f".equals(response[3].getName())
                || response[4] != netSceneBase) return null;
        if (dispatch.getDeclaringClass() != owner || !DynamicFeatureContracts.instance(dispatch)
                || dispatch.getParameterCount() != 0
                || !DynamicFeatureContracts.hostReference(dispatch.getReturnType())) return null;
        if (!DynamicFeatureContracts.instance(nativeCaller)
                || !matchesTypes(nativeCaller.getParameterTypes(), new String[]{"long", "java.lang.String", "int"})
                || !DynamicFeatureContracts.hostReference(nativeCaller.getReturnType())) return null;
        if (!DynamicFeatureContracts.instance(callbackRoute) || callbackRoute.getReturnType() != void.class
                || callbackRoute.getDeclaringClass() == owner
                || !callbackRoute.getDeclaringClass().isAssignableFrom(owner)
                || callbackRoute.getName().equals(callback.getName())
                || !java.util.Arrays.equals(callbackRoute.getParameterTypes(), response)) return null;
        return new FinderDetailContract(constructor, callback, dispatch);
    }

    /** Every primitive/reference role is checked; a constructor arity is never sufficient evidence. */
    public static boolean dynamicCgiConstructor(Constructor<?> constructor) {
        if (constructor == null) return false;
        Class<?> owner = constructor.getDeclaringClass();
        if (Modifier.isAbstract(owner.getModifiers()) || owner.isInterface()) return false;
        boolean modelBase = false;
        for (Class<?> parent = owner.getSuperclass(); parent != null; parent = parent.getSuperclass()) {
            if (parent.getName().startsWith("com.tencent.mm.modelbase.")) { modelBase = true; break; }
        }
        if (!modelBase) return false;
        Class<?>[] p = constructor.getParameterTypes();
        if (p.length != 34) return false;
        String[] roles = {"long", "java.lang.String", "int", "int", "java.lang.String", "boolean",
                "com.tencent.mm.protobuf.g", null, "long", "java.lang.String", "boolean", "boolean",
                "java.lang.String", null, "int", null, "boolean", null, "com.tencent.mm.protobuf.g",
                "java.lang.String", null, "java.lang.String", "int", "int", "java.lang.String",
                "java.lang.Integer", "com.tencent.mm.protobuf.g", null, "boolean", "java.lang.String",
                null, null, "int", null};
        for (int i = 0; i < roles.length; i++) {
            if (roles[i] != null && !roles[i].equals(p[i].getName())) return false;
        }
        if (!p[7].getName().startsWith("com.tencent.mm.plugin.finder.storage.")
                || !DynamicFeatureContracts.hostReference(p[7])) return false;
        for (int i : new int[]{13, 15, 17, 20, 27, 30, 31}) {
            if (!DynamicFeatureContracts.hostReference(p[i])
                    || !DynamicFeatureContracts.hasBase(p[i], "com.tencent.mm.protobuf.e")) return false;
        }
        return !p[33].isPrimitive() && !p[33].isArray()
                && p[33].getName().startsWith("kotlin.jvm.internal.");
    }

    public static FinderDetailContract forHost(WeChatHostProfile profile) {
        if (profile == WeChatHostProfile.WX_8078) return OLD;
        if (profile == WeChatHostProfile.WX_8080) return CURRENT;
        return null;
    }

    public boolean matchesConstructor(Constructor<?> constructor) {
        return constructor != null && requestClassName.equals(constructor.getDeclaringClass().getName())
                && !Modifier.isAbstract(constructor.getDeclaringClass().getModifiers())
                && matchesTypes(constructor.getParameterTypes(), constructorTypes);
    }

    public boolean matchesCallback(Method method) {
        return method != null && requestClassName.equals(method.getDeclaringClass().getName())
                && callbackName.equals(method.getName()) && method.getReturnType() == void.class
                && !Modifier.isStatic(method.getModifiers()) && !Modifier.isAbstract(method.getModifiers())
                && matchesTypes(method.getParameterTypes(), callbackTypes);
    }

    public boolean matchesDispatch(Method method) {
        return usesCgi && method != null && requestClassName.equals(method.getDeclaringClass().getName())
                && dispatchName.equals(method.getName()) && method.getParameterTypes().length == 0
                && dispatchReturnName.equals(method.getReturnType().getName())
                && !Modifier.isStatic(method.getModifiers()) && !Modifier.isAbstract(method.getModifiers());
    }

    public Object[] arguments(long feedId, String nonce, int commentScene, int legacyRequestKey) {
        if (!usesCgi) return new Object[]{feedId, nonce, commentScene, legacyRequestKey};
        Object[] args = new Object[constructorTypes.length];
        for (int i = 0; i < args.length; i++) {
            switch (constructorTypes[i]) {
                case "boolean": args[i] = false; break;
                case "int": args[i] = 0; break;
                case "long": args[i] = 0L; break;
                default: args[i] = null;
            }
        }
        args[0] = feedId;
        args[1] = nonce;
        args[2] = commentScene;
        args[3] = 2;
        args[4] = "";
        args[5] = true;
        // Same default-mask/null-context invocation as native xa1.r7.am(J,String,int).
        // Keep feedId/nonce/commentScene and native getIdScene=2; do not pass an identity hash here.
        args[13] = null;
        args[32] = CGI_DEFAULT_MASK;
        return args;
    }

    public int errorTypeIndex() { return usesCgi ? 0 : 1; }
    public int errorCodeIndex() { return usesCgi ? 1 : 2; }
    public int responseIndex() { return usesCgi ? 3 : 4; }
    public int rawResponseIndex() { return usesCgi ? -1 : 5; }

    private static boolean matchesTypes(Class<?>[] actual, String[] expected) {
        if (actual.length != expected.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if (!expected[i].equals(actual[i].getName())) return false;
        }
        return true;
    }
}
