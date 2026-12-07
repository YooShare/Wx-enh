package dev.yoo.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Scope certificate for the custom personal-status title watcher, never a global input filter. */
public final class StatusTextContract {
    public static final String SCHEMA = "wx308-status-text-v1";
    public static final String ACTIVITY = "com.tencent.mm.plugin.textstatus.ui.TextStatusDoWhatActivityV2";
    public static final int EXPANDED_LIMIT = Integer.MAX_VALUE;
    private StatusTextContract() {}

    public static boolean watcher(Method method) {
        return method != null && !Modifier.isStatic(method.getModifiers()) && !Modifier.isAbstract(method.getModifiers()) &&
                method.getName().equals("afterTextChanged") && method.getReturnType() == void.class &&
                method.getParameterTypes().length == 1 && method.getParameterTypes()[0].getName().equals("android.text.Editable") &&
                implementsType(method.getDeclaringClass(), "android.text.TextWatcher");
    }

    public static boolean layout(Method method, Field owner, Field limit, Field editor, Field customEditor) {
        if (!watcher(method) || !instance(owner) || !instance(limit) || !instance(editor) || !instance(customEditor)) return false;
        Class<?> activity = owner.getType();
        return owner.getDeclaringClass() == method.getDeclaringClass() && activity.getName().equals(ACTIVITY) &&
                limit.getDeclaringClass() == activity && limit.getType() == int.class && Modifier.isFinal(limit.getModifiers()) &&
                editor.getDeclaringClass() == activity && editor.getType().getName().equals("com.tencent.mm.ui.widget.MMEditText") &&
                customEditor.getDeclaringClass() == activity && customEditor.getType().getName().equals("android.widget.EditText");
    }

    private static boolean instance(Field field) { return field != null && !Modifier.isStatic(field.getModifiers()); }
    private static boolean implementsType(Class<?> type, String name) {
        if (type == null) return false;
        if (type.getName().equals(name)) return true;
        for (Class<?> api : type.getInterfaces()) if (implementsType(api, name)) return true;
        return implementsType(type.getSuperclass(), name);
    }
}
