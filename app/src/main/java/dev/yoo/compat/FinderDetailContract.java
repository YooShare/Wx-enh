package dev.yoo.compat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Exact active-request contracts verified in the supplied 8.0.78/3180 and 8.0.80/3220 APKs.
 * A matching URI or constructor arity is not evidence for a new request's argument meanings.
 */
public final class FinderDetailContract {
    public static final String CACHE_SCHEMA = "finder-detail-v4-verified-request-bundle";
    private static final FinderDetailContract OLD = new FinderDetailContract(false);
    private static final FinderDetailContract CURRENT = new FinderDetailContract(true);
    public final boolean usesCgi;
    public final String requestClassName;
    public final String cacheVersion;
    public final String callbackName;
    public final String dispatchName;
    private final String[] constructorTypes;
    private final String[] callbackTypes;

    private FinderDetailContract(boolean cgi) {
        usesCgi = cgi;
        requestClassName = cgi ? "th2.g4" : "js3.m";
        cacheVersion = cgi ? "wx8080-cgi-v3" : "wx8078-netscene-v3";
        callbackName = cgi ? "A" : "onGYNetEnd";
        dispatchName = cgi ? "k" : "";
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
                && "f06.g".equals(method.getReturnType().getName())
                && !Modifier.isStatic(method.getModifiers()) && !Modifier.isAbstract(method.getModifiers());
    }

    /** All active-request members must belong to the same current-loader owner. */
    public boolean matchesBundle(Constructor<?> constructor, Method callback, Method dispatch) {
        if (!matchesConstructor(constructor) || !matchesCallback(callback)
                || constructor.getDeclaringClass() != callback.getDeclaringClass()) return false;
        return usesCgi ? matchesDispatch(dispatch)
                && constructor.getDeclaringClass() == dispatch.getDeclaringClass() : dispatch == null;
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
        args[32] = -8256;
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
