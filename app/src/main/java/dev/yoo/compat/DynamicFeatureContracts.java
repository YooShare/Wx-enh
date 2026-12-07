package dev.yoo.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.concurrent.CancellationException;

/** Pure structural contracts. Strings/call edges are established by the DexKit locator, never by order. */
public final class DynamicFeatureContracts {
    private DynamicFeatureContracts() {}

    public static <T> T unique(Collection<T> candidates) {
        LinkedHashSet<T> distinct = new LinkedHashSet<>(candidates);
        return distinct.size() == 1 ? distinct.iterator().next() : null;
    }

    public static boolean instance(Method method) {
        return method != null && !method.getDeclaringClass().isInterface()
                && !Modifier.isStatic(method.getModifiers()) && !Modifier.isAbstract(method.getModifiers())
                && !Modifier.isNative(method.getModifiers());
    }

    public static boolean hasBase(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (name.equals(current.getName())) return true;
        }
        return false;
    }

    public static boolean hostReference(Class<?> type) {
        if (type == null || type.isPrimitive() || type.isArray() || type == Object.class) return false;
        String name = type.getName();
        return !name.startsWith("java.") && !name.startsWith("javax.")
                && !name.startsWith("android.") && !name.startsWith("kotlin.");
    }

    public static boolean holder(Class<?> type, Collection<Field> fields) {
        return hasBase(type, "androidx.recyclerview.widget.RecyclerView$ViewHolder")
                || hasBase(type, "android.support.v7.widget.RecyclerView$ViewHolder")
                || fields.stream().anyMatch(field -> !Modifier.isStatic(field.getModifiers())
                    && "itemView".equals(field.getName()) && "android.view.View".equals(field.getType().getName()));
    }

    public static boolean fullBind(Method method, Collection<Field> holderFields) {
        if (!instance(method) || method.getReturnType() != void.class) return false;
        Class<?>[] types = method.getParameterTypes();
        return types.length == 2 && types[1] == int.class && holder(types[0], holderFields)
                && hasBase(method.getDeclaringClass(), "com.tencent.mm.view.recyclerview.WxRecyclerAdapter")
                && !method.getDeclaringClass().getName().equals("com.tencent.mm.view.recyclerview.WxRecyclerAdapter");
    }

    public static boolean payloadBind(Method method, Method full) {
        if (!instance(method) || full == null || method.getReturnType() != void.class) return false;
        Class<?>[] types = method.getParameterTypes();
        return types.length == 3 && types[0] == full.getParameterTypes()[0] && types[1] == int.class
                && types[2] == java.util.List.class
                && "com.tencent.mm.view.recyclerview.WxRecyclerAdapter".equals(method.getDeclaringClass().getName())
                && method.getDeclaringClass().isAssignableFrom(full.getDeclaringClass());
    }

    public static boolean message(Collection<Field> fields) {
        return field(fields, "field_msgId", long.class) && field(fields, "field_talker", String.class)
                && field(fields, "field_content", String.class) && field(fields, "field_type", int.class);
    }

    private static boolean field(Collection<Field> fields, String name, Class<?> type) {
        return fields.stream().anyMatch(field -> name.equals(field.getName()) && field.getType() == type
                && !Modifier.isStatic(field.getModifiers()));
    }

    public static boolean itemGetter(Method method, Method full, Collection<Field> messageFields) {
        return instance(method) && full != null && method.getDeclaringClass() == full.getDeclaringClass()
                && java.util.Arrays.equals(method.getParameterTypes(), new Class<?>[]{int.class})
                && hostReference(method.getReturnType()) && message(messageFields);
    }

    public static boolean itemBridge(Method method, Method item) {
        return instance(method) && item != null && method.getDeclaringClass() == item.getDeclaringClass()
                && "getItem".equals(method.getName()) && method.getReturnType() == Object.class
                && java.util.Arrays.equals(method.getParameterTypes(), new Class<?>[]{int.class});
    }

    public static boolean quote(Method method) {
        if (!instance(method) || method.getReturnType() != void.class
                || !"com.tencent.mm.pluginsdk.ui.chat.ChatFooter".equals(method.getDeclaringClass().getName())) return false;
        Class<?>[] types = method.getParameterTypes();
        return types.length == 3 && types[0] == String.class && types[1] == long.class && hostReference(types[2]);
    }

    /** 80/81 both expose this 16-slot body; no 15-slot body was observed in either supplied APK. */
    public static boolean qbar(Method method) {
        if (!instance(method) || method.getReturnType() != void.class) return false;
        Class<?>[] p = method.getParameterTypes();
        return p.length == 16 && "android.app.Activity".equals(p[0].getName()) && p[1] == String.class
                && p[2] == int.class && p[3] == int.class && p[4] == int.class && p[5] == String.class
                && p[6] == int.class && p[7] == int.class && hostReference(p[8])
                && p[9].getName().startsWith("com.tencent.mm.plugin.scanner.view.")
                && "android.os.Bundle".equals(p[10].getName()) && p[11] == boolean.class
                && p[12] == int.class && p[13] == boolean.class
                && "com.tencent.qbar.ScanIdentifyReportInfo".equals(p[14].getName()) && hostReference(p[15]);
    }

    /**
     * Both supplied APKs have a 12-argument wrapper, not the previously assumed 15 arguments.
     * It forwards source at wrapper[2], inserts scanUIScene=0 and a derived getA8KeyScene,
     * then supplies null for the body's two final report/result references.
     * The locator separately proves the direct wrapper -> body and wrapper -> (I)I call edges.
     */
    public static boolean qbarWrapper(Method wrapper, Method body) {
        if (!qbar(body) || !instance(wrapper) || wrapper.getReturnType() != void.class
                || wrapper.getDeclaringClass() != body.getDeclaringClass()) return false;
        Class<?>[] p = wrapper.getParameterTypes();
        Class<?>[] target = body.getParameterTypes();
        int[] forwarded = {0, 1, 3, 5, 6, 7, 8, 9, 10, 11, 12, 13};
        if (p.length != forwarded.length) return false;
        for (int i = 0; i < forwarded.length; i++) {
            if (p[i] != target[forwarded[i]]) return false;
        }
        return true;
    }

    public static boolean qbarSourceSceneMapper(Method mapper, Method body) {
        return qbar(body) && instance(mapper) && mapper.getDeclaringClass() == body.getDeclaringClass()
                && mapper.getReturnType() == int.class
                && java.util.Arrays.equals(mapper.getParameterTypes(), new Class<?>[]{int.class});
    }

    public static boolean snsGate(Method method, Collection<Field> ownerFields) {
        return instance(method) && Modifier.isPublic(method.getModifiers()) && Modifier.isFinal(method.getModifiers())
                && method.getParameterCount() == 0 && method.getReturnType() == boolean.class
                && ownerFields.stream().anyMatch(field -> field.getDeclaringClass() == method.getDeclaringClass()
                    && field.getType() == method.getDeclaringClass() && Modifier.isPublic(field.getModifiers())
                    && Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers()));
    }

    public static boolean emojiLimit(Method method) {
        return method != null && !method.getDeclaringClass().isInterface()
                && Modifier.isPublic(method.getModifiers()) && Modifier.isStatic(method.getModifiers())
                && !Modifier.isAbstract(method.getModifiers()) && !Modifier.isNative(method.getModifiers())
                && method.getParameterCount() == 0 && method.getReturnType() == int.class;
    }

    /** Do not turn scheduler cancellation (including reflection wrappers) into an unsupported capability. */
    public static void rethrowCancellation(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof CancellationException) throw (CancellationException) current;
            if (current instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                CancellationException cancelled = new CancellationException("feature location interrupted");
                cancelled.initCause(failure);
                throw cancelled;
            }
            if (current.getCause() == current) break;
        }
    }
}
