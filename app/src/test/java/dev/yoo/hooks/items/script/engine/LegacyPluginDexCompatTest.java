package dev.yoo.hooks.items.script.engine;

import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.Annotation;
import com.android.tools.smali.dexlib2.iface.AnnotationElement;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.TypeEncodedValue;
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotation;
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotationElement;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile;
import com.android.tools.smali.dexlib2.immutable.ImmutableField;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter;
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x;
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c;
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableStringEncodedValue;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableTypeEncodedValue;
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** Structural synthetic DEX tests only: no user script, ART or Android application executes. */
public final class LegacyPluginDexCompatTest {
    private static final String OWNER = "Luser/plugin/Fixture;";
    private static final String OLD_MSG = "Lh/Hchat/hooks/api/model/WeChatMessage;";
    private static final String NEW_MSG = "Ldev/yoo/hooks/api/model/WeChatMessage;";
    private static final String OLD_API = "Lh/Hchat/hooks/api/core/WeChatApis;";
    private static final String NEW_API = "Ldev/yoo/hooks/api/core/WeChatApis;";
    private static final String LITERAL = "h.Hchat.hooks.api.model.WeChatMessage";

    @Test public void rewritesParentsInterfacesFieldsParametersReturnsAndArrays() throws Exception {
        Field field = new ImmutableField(OWNER, "messages", "[[" + OLD_MSG, 1,
                null, Set.of(), Set.of());
        Method method = new ImmutableMethod(OWNER, "accept", List.of(
                // A native method has no code/debug_info item to store parameter names.
                // dexlib's writer otherwise emits an invalid zero-instruction code item;
                // confirmed independently before the production rewriter is involved.
                new ImmutableMethodParameter("Lh/Hchat/preferences/HchatStorage;", Set.of(), null),
                new ImmutableMethodParameter("[" + OLD_MSG, Set.of(), null),
                new ImmutableMethodParameter("Lh/Hchat/hooks/items/hchatextra/HchatExtraSettings;", Set.of(), null)),
                OLD_MSG, 0x109, Set.of(), Set.of(), null); // valid public static native method; DEX has no debug/code item
        ImmutableClassDef definition = new ImmutableClassDef(OWNER, 1,
                "Lde/robv/android/xposed/XC_MethodHook;",
                List.of("Lh/Hchat/hooks/api/message/WeChatMessageChangeApi$Listener;"),
                "Fixture.java", Set.of(), List.of(field), List.of(method));
        byte[] input = dex(definition);
        byte[] copy = input.clone();
        ClassDef rewritten = onlyClass(LegacyPluginDexCompat.rewriteDex(input));
        assertArrayEquals(copy, input);
        assertEquals(OWNER, rewritten.getType());
        assertEquals("Ldev/yoo/compat/xposed/XC_MethodHook;", rewritten.getSuperclass());
        assertEquals(List.of("Ldev/yoo/hooks/api/message/WeChatMessageChangeApi$Listener;"),
                rewritten.getInterfaces());
        assertEquals("[[" + NEW_MSG, rewritten.getFields().iterator().next().getType());
        Method changed = rewritten.getMethods().iterator().next();
        assertEquals(NEW_MSG, changed.getReturnType());
        assertEquals("Ldev/yoo/preferences/YooStorage;", changed.getParameters().get(0).getType());
        assertEquals("[" + NEW_MSG, changed.getParameters().get(1).getType());
        assertEquals("Ldev/yoo/hooks/items/yooextra/YooExtraSettings;", changed.getParameters().get(2).getType());
    }

    @Test public void rewritesAnnotationAndEncodedTypesButKeepsOrdinaryStrings() throws Exception {
        Annotation annotation = new ImmutableAnnotation(1, "Lh/Hchat/hooks/api/LegacyAnnotation;", Set.of(
                new ImmutableAnnotationElement("type", new ImmutableTypeEncodedValue("[" + OLD_MSG)),
                new ImmutableAnnotationElement("text", new ImmutableStringEncodedValue(LITERAL))));
        Field text = new ImmutableField(OWNER, "reflectionName", "Ljava/lang/String;", 0x19,
                new ImmutableStringEncodedValue(LITERAL), Set.of(), Set.of());
        ClassDef changed = onlyClass(LegacyPluginDexCompat.prepare(dex(new ImmutableClassDef(
                OWNER, 1, "Ljava/lang/Object;", List.of(), "h.Hchat-user-text.java",
                Set.of(annotation), List.of(text), List.of()))));
        Annotation output = changed.getAnnotations().iterator().next();
        assertEquals("Ldev/yoo/hooks/api/LegacyAnnotation;", output.getType());
        Map<String, Object> values = new LinkedHashMap<>();
        for (AnnotationElement element : output.getElements()) values.put(element.getName(), element.getValue());
        assertEquals("[" + NEW_MSG, ((TypeEncodedValue) values.get("type")).getValue());
        assertEquals(LITERAL, ((StringEncodedValue) values.get("text")).getValue());
        assertEquals(LITERAL, ((StringEncodedValue) changed.getFields().iterator().next().getInitialValue()).getValue());
        assertEquals("h.Hchat-user-text.java", changed.getSourceFile());
    }

    @Test public void rewritesActualInstructionReferencesWithoutChangingConstString() throws Exception {
        List<Instruction> instructions = List.of(
                new ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0,
                        new ImmutableMethodReference(OLD_API, "lookup", List.of("[" + OLD_MSG), OLD_MSG)),
                new ImmutableInstruction21c(Opcode.CONST_CLASS, 0, new ImmutableTypeReference(OLD_MSG)),
                new ImmutableInstruction21c(Opcode.SGET_OBJECT, 0,
                        new ImmutableFieldReference(OLD_API, "INSTANCE", OLD_API)),
                new ImmutableInstruction21c(Opcode.CONST_STRING, 0, new ImmutableStringReference(LITERAL)),
                new ImmutableInstruction10x(Opcode.RETURN_VOID));
        Method method = new ImmutableMethod(OWNER, "run", List.of(
                new ImmutableMethodParameter("[" + OLD_MSG, Set.of(), "messages")), "V", 9,
                Set.of(), Set.of(), new ImmutableMethodImplementation(1, instructions, List.of(), List.of()));
        ClassDef changed = onlyClass(LegacyPluginDexCompat.prepare(dex(new ImmutableClassDef(
                OWNER, 1, "Ljava/lang/Object;", List.of(), null, Set.of(), List.of(), List.of(method)))));
        List<Instruction> actual = new ArrayList<>();
        changed.getMethods().iterator().next().getImplementation().getInstructions().forEach(actual::add);
        assertEquals(NEW_MSG, ((TypeReference) ((ReferenceInstruction) actual.get(1)).getReference()).getType());
        FieldReference field = (FieldReference) ((ReferenceInstruction) actual.get(2)).getReference();
        assertEquals(NEW_API, field.getDefiningClass());
        assertEquals(NEW_API, field.getType());
        MethodReference reference = (MethodReference) ((ReferenceInstruction) actual.get(0)).getReference();
        assertEquals(NEW_API, reference.getDefiningClass());
        assertEquals("[" + NEW_MSG, reference.getParameterTypes().get(0).toString());
        assertEquals(NEW_MSG, reference.getReturnType());
        assertEquals(LITERAL, ((StringReference) ((ReferenceInstruction) actual.get(3)).getReference()).getString());
    }

    @Test public void preservesUnknownTypesAndUnchangedDexBytes() throws Exception {
        byte[] input = dex(simple("Luser/plugin/UnknownFixture;", "Lthird/party/External;"));
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(input);
        byte[] output = LegacyPluginDexCompat.prepare(input);
        assertArrayEquals(input, output);
        assertArrayEquals(digest, MessageDigest.getInstance("SHA-256").digest(input));
        assertEquals("Lthird/party/External;", onlyClass(output).getFields().iterator().next().getType());
        assertEquals("Lde/robv/android/xposed/UnknownType;",
                LegacyPluginDexCompat.descriptor("Lde/robv/android/xposed/UnknownType;"));
        assertEquals("I", LegacyPluginDexCompat.descriptor("I"));
        assertEquals("[[I", LegacyPluginDexCompat.descriptor("[[I"));
    }

    @Test public void rewritesAllDexEntriesAndPreservesResourceAndJniBytes() throws Exception {
        byte[] resource = {0, 1, 2, (byte) 255, 3};
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("classes.dex", dex(simple("Luser/plugin/One;", OLD_MSG)));
        entries.put("assets/readme.txt", ("user data " + LITERAL).getBytes(StandardCharsets.UTF_8));
        entries.put("lib/arm64-v8a/libplugin.so", resource);
        entries.put("classes2.dex", dex(simple("Luser/plugin/Two;", "[" + OLD_MSG)));
        byte[] input = zip(entries);
        byte[] original = input.clone();
        byte[] output = LegacyPluginDexCompat.prepare(input);
        Map<String, byte[]> actual = unzip(output);
        assertArrayEquals(original, input);
        assertEquals(entries.keySet(), actual.keySet());
        assertEquals(NEW_MSG, onlyClass(actual.get("classes.dex")).getFields().iterator().next().getType());
        assertEquals("[" + NEW_MSG, onlyClass(actual.get("classes2.dex")).getFields().iterator().next().getType());
        assertArrayEquals(resource, actual.get("lib/arm64-v8a/libplugin.so"));
        assertArrayEquals(entries.get("assets/readme.txt"), actual.get("assets/readme.txt"));
        assertArrayEquals(output, LegacyPluginDexCompat.prepare(output));
    }

    @Test public void leavesNoDexAndAlreadyCurrentArchivesExactlyUnchanged() throws Exception {
        byte[] classOnly = zip(Map.of("user/plugin/Foo.class", new byte[] {1, 2, 3},
                "hchat-plugin-manifest.json", "opaque resource".getBytes(StandardCharsets.UTF_8)));
        assertArrayEquals(classOnly, LegacyPluginDexCompat.prepare(classOnly));
        byte[] current = zip(Map.of("classes.dex", dex(simple(OWNER, NEW_MSG))));
        assertArrayEquals(current, LegacyPluginDexCompat.prepare(current));
        byte[] empty = zip(Map.of());
        assertArrayEquals(empty, LegacyPluginDexCompat.prepare(empty));
    }

    @Test public void rejectsUnsafeDuplicateAndInconsistentZipPaths() throws Exception {
        for (String name : List.of("../classes.dex", "/classes.dex", "C:/classes.dex", "a\\b",
                "./classes.dex", "dir//classes.dex")) {
            rejects(() -> LegacyPluginDexCompat.prepare(zip(Map.of(name, new byte[] {1}))));
        }
        Map<String, byte[]> originals = new LinkedHashMap<>();
        originals.put("a.txt", new byte[] {1});
        originals.put("b.txt", new byte[] {2});
        byte[] duplicate = zip(originals);
        replaceAscii(duplicate, "b.txt", "a.txt");
        rejects(() -> LegacyPluginDexCompat.prepare(duplicate));
        byte[] mismatched = zip(Map.of("a.txt", new byte[] {1}));
        int central = find(mismatched, new byte[] {'P', 'K', 1, 2});
        mismatched[central + 46] = 'b';
        rejects(() -> LegacyPluginDexCompat.prepare(mismatched));
    }

    @Test public void rejectsDuplicateDexClassesAndModuleOwnedClassDefinitions() throws Exception {
        byte[] one = dex(simple(OWNER, OLD_MSG));
        rejects(() -> LegacyPluginDexCompat.prepare(zip(Map.of("classes.dex", one, "classes2.dex", one))));
        rejects(() -> LegacyPluginDexCompat.prepare(dex(simple(
                "Lh/Hchat/hooks/api/model/WeChatMessage;", "Ljava/lang/Object;"))));
        rejects(() -> LegacyPluginDexCompat.prepare(dex(simple(
                "Lde/robv/android/xposed/XC_MethodHook;", "Ljava/lang/Object;"))));
    }

    @Test public void rejectsGarbageTruncatedDexBadChecksumAndTruncatedArchive() throws Exception {
        rejects(() -> LegacyPluginDexCompat.prepare(new byte[] {1, 2, 3}));
        byte[] valid = dex(simple(OWNER, OLD_MSG));
        rejects(() -> LegacyPluginDexCompat.prepare(Arrays.copyOf(valid, valid.length - 1)));
        byte[] checksum = valid.clone();
        checksum[checksum.length - 1] ^= 1;
        rejects(() -> LegacyPluginDexCompat.prepare(checksum));
        byte[] archive = zip(Map.of("classes.dex", valid));
        rejects(() -> LegacyPluginDexCompat.prepare(Arrays.copyOf(archive, archive.length - 22)));
    }

    @Test public void rejectsResourceBoundsBeforePublishingAnyResult() throws Exception {
        rejects(() -> LegacyPluginDexCompat.prepare(null));
        rejects(() -> LegacyPluginDexCompat.prepare(new byte[0]));
        rejects(() -> LegacyPluginDexCompat.prepare(new byte[LegacyPluginDexCompat.MAX_INPUT_BYTES + 1]));
        Map<String, byte[]> many = new LinkedHashMap<>();
        for (int n = 0; n <= LegacyPluginDexCompat.MAX_ZIP_ENTRIES; n++) many.put("f" + n, new byte[0]);
        rejects(() -> LegacyPluginDexCompat.prepare(zip(many)));
        byte[] inflated = zip(Map.of("a.txt", new byte[] {1}));
        int central = find(inflated, new byte[] {'P', 'K', 1, 2});
        littleInt(inflated, central + 24, LegacyPluginDexCompat.MAX_ENTRY_BYTES + 1);
        rejects(() -> LegacyPluginDexCompat.prepare(inflated));
        Map<String, byte[]> dexFiles = new LinkedHashMap<>();
        for (int n = 0; n <= LegacyPluginDexCompat.MAX_DEX_FILES; n++) {
            String entry = n == 0 ? "classes.dex" : "classes" + (n + 1) + ".dex";
            dexFiles.put(entry, dex(simple("Luser/plugin/Fixture" + n + ";", OLD_MSG)));
        }
        rejects(() -> LegacyPluginDexCompat.prepare(zip(dexFiles)));
    }

    private static ImmutableClassDef simple(String owner, String fieldType) {
        return new ImmutableClassDef(owner, 1, "Ljava/lang/Object;", List.of(), null, Set.of(),
                List.of(new ImmutableField(owner, "value", fieldType, 1, null, Set.of(), Set.of())), List.of());
    }

    private static byte[] dex(ClassDef definition) throws IOException {
        MemoryDataStore data = new MemoryDataStore();
        try {
            DexPool.writeTo(data, new ImmutableDexFile(Opcodes.forApi(26), List.of(definition)));
            return Arrays.copyOf(data.getBuffer(), data.getSize());
        } finally { data.close(); }
    }

    private static ClassDef onlyClass(byte[] bytes) throws IOException {
        DexBackedDexFile dex = DexBackedDexFile.fromInputStream(null, new ByteArrayInputStream(bytes));
        assertEquals(1, dex.getClasses().size());
        return dex.getClasses().iterator().next();
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(data)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return data.toByteArray();
    }

    private static Map<String, byte[]> unzip(byte[] bytes) throws IOException {
        Map<String, byte[]> result = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                result.put(entry.getName(), zip.readAllBytes());
                zip.closeEntry();
            }
        }
        return result;
    }

    private interface Operation { void run() throws Exception; }

    private static void rejects(Operation operation) throws Exception {
        try {
            operation.run();
            fail("Invalid plugin should have been rejected before publication");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private static int find(byte[] bytes, byte[] needle) {
        outer: for (int i = 0; i <= bytes.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) if (bytes[i + j] != needle[j]) continue outer;
            return i;
        }
        throw new AssertionError("Synthetic archive marker missing");
    }

    private static void replaceAscii(byte[] bytes, String before, String after) {
        assertEquals(before.length(), after.length());
        byte[] from = before.getBytes(StandardCharsets.US_ASCII);
        byte[] to = after.getBytes(StandardCharsets.US_ASCII);
        outer: for (int i = 0; i <= bytes.length - from.length; i++) {
            for (int j = 0; j < from.length; j++) if (bytes[i + j] != from[j]) continue outer;
            System.arraycopy(to, 0, bytes, i, to.length);
            i += from.length - 1;
        }
    }

    private static void littleInt(byte[] bytes, int offset, int value) {
        for (int n = 0; n < 4; n++) bytes[offset + n] = (byte) (value >>> (8 * n));
    }
}
