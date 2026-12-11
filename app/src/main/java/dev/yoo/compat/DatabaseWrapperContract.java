package dev.yoo.compat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Native wrapper owners and mutation signatures verified independently in each target APK. */
public final class DatabaseWrapperContract {
    private DatabaseWrapperContract() {}

    public static String className(WeChatHostProfile profile) {
        if (profile == WeChatHostProfile.WX_8078) return "kh5.b0";
        if (profile == WeChatHostProfile.WX_8080) return "ai5.d0";
        if (profile == WeChatHostProfile.WX_8081) return "ym5.d0";
        return null;
    }

    public static boolean accepts(Class<?> owner, WeChatHostProfile profile) {
        String expected = className(profile);
        return owner != null && expected != null && expected.equals(owner.getName())
                && acceptsShape(owner);
    }

    /** Name-independent shape only; the caller must also prove native SqliteDB anchors and uniqueness. */
    public static boolean acceptsShape(Class<?> owner) {
        if (owner == null || owner.isInterface() || Modifier.isAbstract(owner.getModifiers())) return false;
        boolean insert = false, update = false;
        for (Method method : dev.yoo.utils.KavaReflector.declaredMethods(owner)) {
            if (Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers())) continue;
            Class<?>[] p = method.getParameterTypes();
            if (method.getReturnType() == long.class && p.length == 3
                    && p[0] == String.class && p[1] == String.class
                    && "android.content.ContentValues".equals(p[2].getName())) insert = true;
            if (method.getReturnType() == int.class && p.length == 4
                    && p[0] == String.class && "android.content.ContentValues".equals(p[1].getName())
                    && p[2] == String.class && p[3] == String[].class) update = true;
        }
        return insert && update;
    }
}
