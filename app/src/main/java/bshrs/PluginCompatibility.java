package bshrs;

import java.io.File;

/** Compatibility at the script/Java boundary, never an on-disk source/DEX rewrite. */
public final class PluginCompatibility {
    private PluginCompatibility() {}

    /** Only module-owned names and the classic callback types implemented by this module. */
    public static String className(String name) {
        if (name == null) return null;
        if (name.startsWith("[")) {
            int component = name.lastIndexOf('[') + 1;
            if (component < name.length() && name.charAt(component) == 'L' && name.endsWith(";")) {
                return name.substring(0, component + 1)
                        + className(name.substring(component + 1, name.length() - 1)) + ";";
            }
            return name;
        }
        if (name.endsWith("[]")) return className(name.substring(0, name.length() - 2)) + "[]";
        String current;
        if (name.startsWith("h.Hchat.")) current = "dev.yoo." + name.substring(8);
        else if (name.startsWith("dev.wxenh.")) current = "dev.yoo." + name.substring(10);
        else {
            String prefix = "de.robv.android.xposed.";
            if (!name.startsWith(prefix)) return name;
            String suffix = name.substring(prefix.length());
            String[] owned = {"XC_MethodHook", "XC_MethodReplacement", "XposedBridge",
                    "XposedHelpers", "callbacks.XCallback"};
            for (String type : owned) {
                if (suffix.equals(type) || suffix.startsWith(type + "$") || suffix.startsWith(type + ".")) {
                    return "dev.yoo.compat.xposed." + suffix;
                }
            }
            return name;
        }
        if (current.startsWith("dev.yoo.hooks.items.hchatextra.")) {
            current = "dev.yoo.hooks.items.yooextra."
                    + current.substring("dev.yoo.hooks.items.hchatextra.".length());
        }
        // Exact type-name tokens only: never brand arbitrary classes containing a substring.
        String[] old = {"HchatStorage", "HchatMediaDownloader", "HchatExtraSettings", "HchatExtraFeature",
                "HchatExtraCacheKey", "HchatAgentIconDrawable", "WxEnhModule", "WxEnhHostScope"};
        String[] replacement = {"YooStorage", "YooMediaDownloader", "YooExtraSettings", "YooExtraFeature",
                "YooExtraCacheKey", "YooAgentIconDrawable", "YooModule", "YooHostScope"};
        for (int i = 0; i < old.length; i++) {
            int end = current.length();
            String marker = "." + old[i];
            int index = current.indexOf(marker);
            if (index >= 0) {
                int next = index + marker.length();
                if (next == end || current.charAt(next) == '$' || current.charAt(next) == '.') {
                    current = current.substring(0, index + 1) + replacement[i] + current.substring(next);
                }
            }
        }
        return current;
    }

    /** Keep real Strings as Strings; only missing instance methods/properties get File semantics. */
    static File fileReceiver(Object target) {
        if (!(target instanceof String)) return null;
        String path = (String) target;
        if (path.indexOf('\0') >= 0 || path.isEmpty()) return null;
        File file = new File(path);
        return file.isAbsolute() ? file : null;
    }

    /** Rewrite only a class-name argument passed to known reflection entrypoints. */
    static Object[] reflectionArguments(Class<?> type, Object target, String name, Object[] args) {
        if (args.length == 0 || !(args[0] instanceof String)) return args;
        boolean lookup = (type == Class.class && "forName".equals(name))
                || (target instanceof ClassLoader && "loadClass".equals(name))
                || ("dev.yoo.utils.KavaReflector".equals(type.getName()) && "loadClass".equals(name))
                || ("dev.yoo.compat.xposed.XposedHelpers".equals(type.getName())
                    && ("findClass".equals(name) || "findClassIfExists".equals(name)
                        || "findAndHookMethod".equals(name) || "findAndHookConstructor".equals(name)));
        if (!lookup) return args;
        String original = (String) args[0];
        String mapped = className(original);
        if (original.equals(mapped)) return args;
        Object[] copy = args.clone();
        copy[0] = mapped;
        return copy;
    }
}
