package dev.yoo.compat;

import dev.yoo.utils.KavaReflector;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Immutable, wire-proven comment fields. Never probes or serializes a user node. */
public final class SnsCommentLayout {
    public static final String SCHEMA = "sns-comment-wire-v2";
    public static final String PROTOBUF_BASE = "com.tencent.mm.protobuf.f";
    private static final int[] TAGS = {1, 4, 5, 6, 7, 12};
    private static final Class<?>[] TYPES = {String.class, int.class, String.class, int.class, int.class, long.class};
    private static final int MAX_FIELDS = 48;
    private static final int MAX_CANDIDATES = 32;
    private static final int MAX_BYTES = 16384;
    private static final long MAX_PROBE_NANOS = 250_000_000L;

    private final Class<?> nodeClass;
    private final List<Field> fields;

    private SnsCommentLayout(Class<?> nodeClass, List<Field> fields) {
        this.nodeClass = nodeClass;
        this.fields = java.util.Collections.unmodifiableList(new ArrayList<>(fields));
    }

    public Class<?> nodeClass() { return nodeClass; }
    public boolean accepts(Object node) { return node != null && node.getClass() == nodeClass; }
    public String username(Object node) { return string(node, 0); }
    public String content(Object node) { return string(node, 2); }
    public int createTime(Object node) { return integer(node, 3); }
    public int localId(Object node) { return integer(node, 4); }
    public long serverId(Object node) {
        Object value = read(node, 5);
        return value instanceof Long ? (Long) value : 0L;
    }
    public boolean markContent(Object node, String text) {
        return accepts(node) && text != null && KavaReflector.writeField(fields.get(2), node, text);
    }
    /** Same type=2 and fake int-ID namespace as MomentsFakeInteractionNodeIdentity, without serialization. */
    public boolean isFakeComment(Object node) {
        return integer(node, 1) == 2 && (localId(node) & 0xC0000000) == 0x80000000;
    }
    private Object read(Object node, int index) {
        return accepts(node) ? KavaReflector.readField(fields.get(index), node) : null;
    }
    private String string(Object node, int index) {
        Object value = read(node, index);
        return value instanceof String ? (String) value : null;
    }
    private int integer(Object node, int index) {
        Object value = read(node, index);
        return value instanceof Integer ? (Integer) value : 0;
    }

    /** At most one fresh DTO, 32 sentinel fields and one real toByteArray call, on a background lane. */
    public static SnsCommentLayout probe(Class<?> type) throws Exception {
        checkCancelled();
        if (!restrictedDto(type)) return null;
        long deadline = System.nanoTime() + MAX_PROBE_NANOS;
        List<Field> declared = KavaReflector.declaredFields(type);
        if (declared.size() > MAX_FIELDS) return null;
        List<Field> candidates = new ArrayList<>();
        for (Field field : declared) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            if (field.getDeclaringClass() != type || Modifier.isFinal(field.getModifiers()) || !Modifier.isPublic(field.getModifiers())) return null;
            Class<?> kind = field.getType();
            if (kind == String.class || kind == int.class || kind == long.class) candidates.add(field);
            else if (kind != LinkedList.class && kind.isPrimitive()) return null;
        }
        if (candidates.size() < TAGS.length || candidates.size() > MAX_CANDIDATES) return null;
        Constructor<?> ctor = KavaReflector.findConstructor(type);
        Method serializer = KavaReflector.findMethodRecursive(type, "toByteArray");
        if (ctor == null || serializer == null || Modifier.isStatic(serializer.getModifiers()) ||
                serializer.getReturnType() != byte[].class || serializer.getParameterTypes().length != 0 ||
                !PROTOBUF_BASE.equals(serializer.getDeclaringClass().getName())) return null;
        checkBudget(deadline);
        Object blank = KavaReflector.newInstanceOrThrow(ctor);
        if (blank.getClass() != type) return null;
        Map<Object, Field> sentinels = new HashMap<>();
        for (int i = 0; i < candidates.size(); i++) {
            checkBudget(deadline);
            Field field = candidates.get(i);
            Object marker;
            if (field.getType() == String.class) marker = "YooSnsWireV2_" + i + "_empty_probe";
            else if (field.getType() == int.class) marker = Integer.valueOf(0x13570000 + i);
            else marker = Long.valueOf(0x1234567800000000L + i);
            if (sentinels.put(marker, field) != null || !KavaReflector.writeField(field, blank, marker)) return null;
        }
        checkBudget(deadline);
        Object raw = KavaReflector.invokeOrThrow(serializer, blank);
        checkBudget(deadline);
        if (!(raw instanceof byte[]) || ((byte[]) raw).length > MAX_BYTES) return null;
        Map<Integer, Object> values = wireValues((byte[]) raw);
        if (values == null) return null;
        List<Field> mapped = new ArrayList<>();
        Set<Field> unique = new HashSet<>();
        for (int i = 0; i < TAGS.length; i++) {
            Field field = sentinels.get(values.get(TAGS[i]));
            if (field == null || field.getType() != TYPES[i] || !unique.add(field)) return null;
            mapped.add(field);
        }
        checkBudget(deadline);
        return new SnsCommentLayout(type, mapped);
    }

    public String descriptor() {
        StringBuilder out = new StringBuilder(SCHEMA).append('\n').append(nodeClass.getName());
        for (int i = 0; i < TAGS.length; i++) {
            Field field = fields.get(i);
            out.append('\n').append(TAGS[i]).append('|').append(field.getDeclaringClass().getName())
                    .append('|').append(field.getName()).append('|').append(field.getType().getName());
        }
        return out.toString();
    }

    /** Cache hits restore only exact declaring types/descriptors, with no constructor or serialization. */
    public static SnsCommentLayout restore(String descriptor, ClassLoader loader) {
        if (descriptor == null || descriptor.length() > 4096) return null;
        String[] lines = descriptor.split("\n", -1);
        if (lines.length != TAGS.length + 2 || !SCHEMA.equals(lines[0])) return null;
        Class<?> type = KavaReflector.loadClass(lines[1], loader);
        if (!restrictedDto(type) || KavaReflector.loadClass(type.getName(), loader) != type) return null;
        List<Field> mapped = new ArrayList<>();
        Set<Field> unique = new HashSet<>();
        for (int i = 0; i < TAGS.length; i++) {
            String[] parts = lines[i + 2].split("\\|", -1);
            if (parts.length != 4 || !Integer.toString(TAGS[i]).equals(parts[0]) || !type.getName().equals(parts[1]) ||
                    !TYPES[i].getName().equals(parts[3])) return null;
            Field field = KavaReflector.findDeclaredField(type, parts[2]);
            if (field == null || field.getDeclaringClass() != type || field.getType() != TYPES[i] ||
                    !Modifier.isPublic(field.getModifiers()) || Modifier.isStatic(field.getModifiers()) ||
                    Modifier.isFinal(field.getModifiers()) || !unique.add(field)) return null;
            mapped.add(field);
        }
        return new SnsCommentLayout(type, mapped);
    }

    public static boolean restrictedDto(Class<?> type) {
        if (type == null || type.isInterface() || type.isArray() || Modifier.isAbstract(type.getModifiers()) ||
                !Modifier.isPublic(type.getModifiers()) || type.getSuperclass() == null ||
                !PROTOBUF_BASE.equals(type.getSuperclass().getName())) return false;
        Method op = KavaReflector.findDeclaredMethod(type, "op", int.class, Object[].class);
        if (op == null || Modifier.isStatic(op.getModifiers()) || op.getReturnType() != int.class ||
                !Modifier.isFinal(op.getModifiers())) return false;
        // Generated protocol DTOs only; reject helpers with unrelated instance behaviour.
        List<Method> methods = KavaReflector.declaredMethods(type);
        if (methods.size() > 3) return false;
        for (Method method : methods) {
            if (method.equals(op)) continue;
            if (!method.getName().equals("compareContent") || method.getReturnType() != boolean.class ||
                    method.getParameterTypes().length != 1 ||
                    !PROTOBUF_BASE.equals(method.getParameterTypes()[0].getName()) ||
                    Modifier.isStatic(method.getModifiers())) return false;
        }
        return KavaReflector.declaredConstructors(type).size() == 1 && KavaReflector.findConstructor(type) != null;
    }

    private static Map<Integer, Object> wireValues(byte[] bytes) {
        Map<Integer, Object> result = new HashMap<>();
        Set<Integer> seen = new HashSet<>();
        int[] position = {0};
        while (position[0] < bytes.length) {
            Long tag = varint(bytes, position);
            if (tag == null || tag <= 0 || tag > 0xffffffffL) return null;
            int number = (int) (tag >>> 3), wire = (int) (tag & 7L);
            if (number == 0) return null;
            Object value = null;
            if (wire == 0) {
                Long numeric = varint(bytes, position);
                if (numeric == null) return null;
                // Each semantic tag has an exact declared Java type; no numeric coercion.
                if (number == 12) value = numeric;
                else if (numeric >= 0 && numeric <= Integer.MAX_VALUE) value = Integer.valueOf(numeric.intValue());
            } else if (wire == 2) {
                Long length = varint(bytes, position);
                if (length == null || length < 0 || length > bytes.length - position[0]) return null;
                int size = length.intValue();
                value = new String(bytes, position[0], size, StandardCharsets.UTF_8);
                position[0] += size;
            } else if (wire == 1 || wire == 5) {
                int size = wire == 1 ? 8 : 4;
                if (size > bytes.length - position[0]) return null;
                position[0] += size;
            } else return null;
            for (int wanted : TAGS) if (wanted == number) {
                if (!seen.add(number) || value == null) return null;
                result.put(number, value);
            }
        }
        return result;
    }
    private static Long varint(byte[] bytes, int[] position) {
        long result = 0;
        for (int shift = 0; shift < 64 && position[0] < bytes.length; shift += 7) {
            int value = bytes[position[0]++] & 255;
            if (shift == 63 && (value & 0xfe) != 0) return null;
            result |= (long) (value & 127) << shift;
            if ((value & 128) == 0) return result;
        }
        return null;
    }
    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException("SNS comment probe interrupted");
    }
    private static void checkBudget(long deadline) {
        checkCancelled();
        if (System.nanoTime() > deadline) throw new IllegalStateException("SNS comment probe budget exceeded");
    }
}
