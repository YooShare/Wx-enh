package fixture;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.Set;

/** Counters cover only the synthetic receivers used by the menu script. */
public final class MenuProbe {
    public static int fields, reads, constructors, sparseReads, duplicateObjectFields, graphReads, graphDuplicateReads;
    private static final IdentityHashMap<Object, Set<Field>> seen = new IdentityHashMap<>();
    public static void reset() {
        fields = reads = constructors = sparseReads = duplicateObjectFields = graphReads = graphDuplicateReads = 0;
        seen.clear();
    }
    public static Field[] fields(Class<?> type) {
        fields++;
        return type.getDeclaredFields();
    }
    public static Constructor<?>[] constructors(Class<?> type) {
        constructors++;
        return type.getDeclaredConstructors();
    }
    public static Object read(Field field, Object receiver) throws IllegalAccessException {
        reads++;
        Set<Field> set = seen.computeIfAbsent(receiver, ignored -> new HashSet<>());
        boolean duplicate = !set.add(field);
        if (duplicate) duplicateObjectFields++;
        if (receiver instanceof ScanMenuFixture.Graph) {
            graphReads++;
            if (duplicate) graphDuplicateReads++;
        }
        field.setAccessible(true);
        return field.get(receiver);
    }
    public static String counts() {
        return "field_enumerations=" + fields + " field_reads=" + reads
                + " constructor_enumerations=" + constructors + " sparse_reads=" + sparseReads;
    }
}
