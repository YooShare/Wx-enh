package dev.yoo.compat;

import dev.yoo.utils.KavaReflector;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Game-only protocol and typed metadata contract; no version/obfuscation-name allowlist. */
public final class GameEmojiContract {
    public static final String SCHEMA = "wx308-game-emoji-v2";
    public static final String EMOJI = "com.tencent.mm.storage.emotion.EmojiInfo";
    public static final String EMOJI_API = "com.tencent.mm.api.IEmojiInfo";
    public static final int RPS = 1, DICE = 2;
    private static final String[] FIELDS = {"field_md5", "field_size", "field_content", "field_name",
            "field_svrid", "field_catalog", "field_reserved3", "field_reserved4", "field_groupId",
            "field_source", "field_designerID", "field_thumbUrl"};
    private static final Pattern GAME = Pattern.compile("\\s*<gameext\\s+type=\"([12])\"\\s+content=\"([1-9])\"\\s*>\\s*</gameext>\\s*");
    private static final Result[] RPS_RESULTS = {
            new Result(1, "剪刀", "514914788fc461e7205bf0b6ba496c49", "jsb_j.png"),
            new Result(2, "石头", "f790e342a02e0f99d34b316547f9aeab", "jsb_s.png"),
            new Result(3, "布", "091577322c40c05aa3dd701da29d6423", "jsb_b.png")};
    private static final Result[] DICE_RESULTS = {
            new Result(1, "1 点", "da1c289d4e363f3ce1ff36538903b92f", "dice_1.png"),
            new Result(2, "2 点", "9e3f303561566dc9342a3ea41e6552a6", "dice_2.png"),
            new Result(3, "3 点", "dbcc51db2765c1d0106290bae6326fc4", "dice_3.png"),
            new Result(4, "4 点", "9a21c57defc4974ab5b7c842e3232671", "dice_4.png"),
            new Result(5, "5 点", "3a8e16d650f7e66ba5516b2780512830", "dice_5.png"),
            new Result(6, "6 点", "5ba8e9694b853df10b9f2a77b312cc09", "dice_6.png")};

    private GameEmojiContract() {}

    public static boolean sendMethod(Method method) {
        if (method == null || Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers()) ||
                method.getReturnType() != void.class || method.isBridge() || method.isSynthetic()) return false;
        Class<?>[] p = method.getParameterTypes();
        return p.length == 6 && p[0] == String.class && p[1].getName().equals(EMOJI) &&
                !p[2].isPrimitive() && p[2].getName().startsWith("com.tencent.mm.storage.") &&
                p[3].getName().equals("com.tencent.mm.plugin.msg.MsgIdTalker") &&
                !p[4].isPrimitive() && !p[4].isArray() && p[4] != Object.class && p[5] == int.class;
    }

    public static boolean managerMethod(Method method) {
        if (method == null || Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers()) ||
                method.getReturnType() != boolean.class) return false;
        Class<?>[] p = method.getParameterTypes();
        return p.length == 5 && p[0].getName().equals("android.content.Context") && p[1] == String.class &&
                p[2] == String.class && p[3].getName().equals("com.tencent.mm.plugin.msg.MsgIdTalker") && p[4] == int.class;
    }

    public static int identifierGame(String md5) {
        if ("9bd1281af3a31710a45b84d736363691".equals(md5)) return RPS;
        if ("08f223fa83f1ca34e143d1e580252c7c".equals(md5)) return DICE;
        for (int game : new int[]{RPS, DICE}) for (Result result : results(game)) if (result.md5.equals(md5)) return game;
        return 0;
    }

    public static Layout layout(Class<?> emojiClass, ClassLoader loader) {
        if (emojiClass == null || !emojiClass.getName().equals(EMOJI) ||
                KavaReflector.loadClass(EMOJI, loader) != emojiClass) return null;
        Class<?> api = KavaReflector.loadClass(EMOJI_API, loader);
        if (api == null || !api.isInterface() || !api.isAssignableFrom(emojiClass)) return null;
        Constructor<?> copy = KavaReflector.findConstructor(emojiClass, api);
        if (copy == null || copy.getDeclaringClass() != emojiClass) return null;
        Map<String, Field> fields = new LinkedHashMap<>();
        for (String name : FIELDS) {
            Field field = KavaReflector.findFieldRecursive(emojiClass, name);
            Class<?> expected = name.equals("field_size") || name.equals("field_catalog") ||
                    name.equals("field_reserved3") || name.equals("field_reserved4") || name.equals("field_source") ? int.class : String.class;
            if (field == null || field.getType() != expected || Modifier.isStatic(field.getModifiers()) ||
                    Modifier.isFinal(field.getModifiers()) || !field.getDeclaringClass().isAssignableFrom(emojiClass)) return null;
            fields.put(name, field);
        }
        return new Layout(emojiClass, copy, fields);
    }

    public static Result[] results(int game) {
        return game == DICE ? DICE_RESULTS.clone() : game == RPS ? RPS_RESULTS.clone() : new Result[0];
    }

    public static Result result(int game, int value) {
        for (Result result : results(game)) if (result.value == value) return result;
        return null;
    }

    public static final class Result {
        public final int value;
        public final String label, md5, name;
        private Result(int value, String label, String md5, String name) {
            this.value = value; this.label = label; this.md5 = md5; this.name = name;
        }
    }

    public static final class Layout {
        private final Class<?> type;
        private final Constructor<?> copy;
        private final Map<String, Field> fields;
        private Layout(Class<?> type, Constructor<?> copy, Map<String, Field> fields) {
            this.type = type; this.copy = copy; this.fields = fields;
        }
        public int detect(Object emoji) {
            if (emoji == null || emoji.getClass() != type) return 0;
            Object catalog = read(emoji, "field_catalog");
            if (!Integer.valueOf(49).equals(catalog) && !Integer.valueOf(50).equals(catalog)) return 0;
            String name = string(emoji, "field_name"), md5 = string(emoji, "field_md5");
            int identity = 0;
            for (int game : new int[]{RPS, DICE}) {
                boolean matches = name.equals(game == DICE ? "dice.png" : "jsb.png");
                for (Result result : results(game)) matches |= result.name.equals(name) || result.md5.equals(md5);
                if (matches) { if (identity != 0 && identity != game) return 0; identity = game; }
            }
            Matcher xml = GAME.matcher(string(emoji, "field_content"));
            if (xml.matches()) {
                int game = Integer.parseInt(xml.group(1)), content = Integer.parseInt(xml.group(2));
                if ((game == RPS && content > 3) || (game == DICE && content < 4)) return 0;
                if (identity != 0 && identity != game) return 0;
                return game;
            }
            return identity;
        }
        public Object copyNativeResult(Object original, int game, int value) throws Exception {
            Result result = result(game, value);
            if (result == null || detect(original) != game || !result.md5.equals(read(original, "field_md5")) ||
                    !result.name.equals(read(original, "field_name")) ||
                    !Integer.valueOf(game == DICE ? 50 : 49).equals(read(original, "field_catalog"))) return null;
            Matcher xml = GAME.matcher(string(original, "field_content"));
            if (!xml.matches() || Integer.parseInt(xml.group(1)) != game ||
                    Integer.parseInt(xml.group(2)) != (game == DICE ? value + 3 : value)) return null;
            Object size = read(original, "field_size");
            // Manifest-imported built-in results start at zero. Native send preparation
            // measures the packaged resource later; rejecting zero prevents that step.
            if (!(size instanceof Integer) || (Integer) size < 0) return null;
            Object[] values = new Object[FIELDS.length];
            for (int i = 0; i < FIELDS.length; i++) {
                values[i] = read(original, FIELDS[i]);
                if (fields.get(FIELDS[i]).getType() == int.class && !(values[i] instanceof Integer)) return null;
            }
            // Preserve the native record's exact size/groupId and all other metadata as one private
            // snapshot. No upstream PNG size or inferred group-id value is used for a modern APK.
            Object replacement = KavaReflector.newInstanceOrThrow(copy, original);
            if (replacement == original || replacement.getClass() != type) return null;
            for (int i = 0; i < FIELDS.length; i++) {
                if (!KavaReflector.writeField(fields.get(FIELDS[i]), replacement, values[i])) return null;
            }
            for (int i = 0; i < FIELDS.length; i++) {
                if (!Objects.equals(read(replacement, FIELDS[i]), values[i])) return null;
            }
            return replacement;
        }
        private Object read(Object emoji, String name) { return KavaReflector.readField(fields.get(name), emoji); }
        private String string(Object emoji, String name) { Object value = read(emoji, name); return value instanceof String ? (String) value : ""; }
    }
}
