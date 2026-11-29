package dev.yoo.hooks.items.script.engine;

import bshrs.PluginCompatibility;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.rewriter.DexRewriter;
import com.android.tools.smali.dexlib2.rewriter.Rewriter;
import com.android.tools.smali.dexlib2.rewriter.RewriterModule;
import com.android.tools.smali.dexlib2.rewriter.Rewriters;
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.Adler32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Relocates external legacy module type references in a private loading copy.
 *
 * No file IO, user-source edits, class-loader aliases, string-literal rewriting or
 * synthesis of missing API classes takes place here. Callers own atomic cache
 * publication and must include SCHEMA and their target API version in cache keys.
 */
public final class LegacyPluginDexCompat {
    public static final String SCHEMA = "plugin-dex-owned-types-v1";
    public static final int MAX_INPUT_BYTES = 32 * 1024 * 1024;
    public static final int MAX_EXPANDED_BYTES = 64 * 1024 * 1024;
    public static final int MAX_ENTRY_BYTES = 32 * 1024 * 1024;
    public static final int MAX_ZIP_ENTRIES = 1024;
    public static final int MAX_DEX_FILES = 32;
    private static final int MAX_CLASSES = 20_000;
    private static final int MAX_ENTRY_NAME = 1024;

    private LegacyPluginDexCompat() {}

    /** Accepts one raw DEX or a bounded, single-disk ZIP/JAR/APK. Never mutates input. */
    public static byte[] prepare(byte[] input) throws IOException {
        requireInput(input);
        if (isDex(input)) return rewriteDex(input);
        if (!isZip(input)) throw new IOException("插件加载文件不是 DEX 或 ZIP/JAR/APK");
        try {
            return rewriteArchive(input);
        } catch (IOException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new IOException("插件 ZIP 结构或重定位输出无效，未发布加载副本", error);
        }
    }

    /** Validates and rewrites one raw DEX, retaining all ordinary const-string values. */
    public static byte[] rewriteDex(byte[] input) throws IOException {
        requireInput(input);
        return rewriteDex(input, new HashSet<>());
    }

    static String descriptor(String type) {
        int component = 0;
        while (component < type.length() && type.charAt(component) == '[') component++;
        if (component >= type.length() || type.charAt(component) != 'L' || !type.endsWith(";")) {
            return type;
        }
        String name = type.substring(component + 1, type.length() - 1).replace('/', '.');
        String mapped = PluginCompatibility.className(name);
        if (name.equals(mapped)) return type;
        return type.substring(0, component) + "L" + mapped.replace('.', '/') + ";";
    }

    private static byte[] rewriteDex(byte[] input, Set<String> archiveClasses) throws IOException {
        validateDexEnvelope(input);
        try {
            DexBackedDexFile dex = DexBackedDexFile.fromInputStream(null, new ByteArrayInputStream(input));
            if (dex.getClasses().size() > MAX_CLASSES) throw new IOException("插件 DEX 类数量超过限制");
            for (ClassDef definition : dex.getClasses()) {
                String type = definition.getType();
                if (!type.equals(descriptor(type))) {
                    // A plugin must not define/shadow the module's old API or change
                    // the identity of a JNI carrier by silently renaming class_def.
                    throw new IOException("插件声明了旧模块命名空间类型，不能安全重定位: " + type);
                }
                if (!archiveClasses.add(type)) throw new IOException("插件 DEX 包含重复类: " + type);
                if (archiveClasses.size() > MAX_CLASSES) throw new IOException("插件归档类数量超过限制");
            }
            AtomicBoolean changed = new AtomicBoolean();
            DexRewriter rewriter = new DexRewriter(new RewriterModule() {
                @Override public Rewriter<String> getTypeRewriter(Rewriters rewriters) {
                    return type -> {
                        String mapped = descriptor(type);
                        if (!type.equals(mapped)) changed.set(true);
                        return mapped;
                    };
                }
            });
            DexFile rewritten = rewriter.getDexFileRewriter().rewrite(dex);
            MemoryDataStore store = new BoundedDataStore();
            try {
                DexPool.writeTo(store, rewritten);
                int size = store.getSize();
                if (size <= 0 || size > MAX_ENTRY_BYTES) throw new IOException("重定位后 DEX 超过大小限制");
                byte[] output = Arrays.copyOf(store.getBuffer(), size);
                validateDexEnvelope(output);
                // Parsing/writing every member is deliberate: lazy malformed references
                // must not be passed to ART simply because the header was acceptable.
                DexBackedDexFile.fromInputStream(null, new ByteArrayInputStream(output));
                return changed.get() ? output : input.clone();
            } finally {
                store.close();
            }
        } catch (IOException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new IOException("插件 DEX 结构或引用无效，未发布加载副本", error);
        }
    }

    private static byte[] rewriteArchive(byte[] input) throws IOException {
        Map<String, CentralEntry> central = validateZipEnvelope(input);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Set<String> names = new HashSet<>();
        Set<String> normalizedNames = new HashSet<>();
        Set<String> classes = new HashSet<>();
        int total = 0;
        int dexCount = 0;
        boolean changed = false;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(input))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                String name = entry.getName();
                validateEntryName(name);
                if (!names.add(name) || names.size() > MAX_ZIP_ENTRIES) {
                    throw new IOException("插件 ZIP 包含重复条目或条目过多");
                }
                String normalized = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
                if (!normalizedNames.add(normalized)) throw new IOException("插件 ZIP 文件/目录路径冲突");
                CentralEntry expected = central.get(name);
                if (expected == null) throw new IOException("插件 ZIP 本地条目与中央目录不一致");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int count; (count = zip.read(buffer)) != -1;) {
                    if (count == 0) continue;
                    if (count > MAX_ENTRY_BYTES - bytes.size() || count > MAX_EXPANDED_BYTES - total) {
                        throw new IOException("插件 ZIP 解压大小超过限制");
                    }
                    bytes.write(buffer, 0, count);
                    total += count;
                }
                zip.closeEntry();
                byte[] original = bytes.toByteArray();
                if (original.length != expected.size || entry.getCrc() != expected.crc
                        || entry.getCompressedSize() != expected.compressedSize) {
                    throw new IOException("插件 ZIP 条目长度或校验信息不一致");
                }
                byte[] output = original;
                if (isDexEntry(name)) {
                    if (entry.isDirectory()) throw new IOException("插件 DEX 条目不是普通文件");
                    if (++dexCount > MAX_DEX_FILES) throw new IOException("插件 ZIP 的 DEX 数量超过限制");
                    output = rewriteDex(original, classes);
                    changed |= !Arrays.equals(original, output);
                }
                entries.put(name, output);
            }
        } catch (IllegalArgumentException error) {
            throw new IOException("插件 ZIP 名称编码或结构无效", error);
        }
        if (!names.equals(central.keySet())) throw new IOException("插件 ZIP 中央目录含缺失条目");
        // A resource/Java-class-only JAR remains byte-for-byte original. DexClassLoader
        // owns its eventual 'no dex' diagnosis; no fake executable is manufactured.
        if (dexCount == 0 || !changed) return input.clone();
        BoundedOutput output = new BoundedOutput(MAX_INPUT_BYTES);
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                ZipEntry target = new ZipEntry(entry.getKey());
                target.setTime(0L);
                zip.putNextEntry(target);
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return output.toByteArray();
    }

    private static boolean isDexEntry(String name) {
        return name.matches("classes(?:[0-9]+)?\\.dex");
    }

    private static void requireInput(byte[] input) throws IOException {
        if (input == null || input.length == 0 || input.length > MAX_INPUT_BYTES) {
            throw new IOException("插件加载文件为空或超过大小限制");
        }
    }

    private static boolean isDex(byte[] input) {
        return input.length >= 8 && input[0] == 'd' && input[1] == 'e'
                && input[2] == 'x' && input[3] == '\n';
    }

    private static boolean isZip(byte[] input) {
        if (input.length < 4 || input[0] != 'P' || input[1] != 'K') return false;
        return input[2] == 3 && input[3] == 4 || input[2] == 5 && input[3] == 6;
    }

    private static void validateDexEnvelope(byte[] data) throws IOException {
        if (!isDex(data) || data.length < 112 || data[7] != 0
                || data[4] < '0' || data[4] > '9' || data[5] < '0' || data[5] > '9'
                || data[6] < '0' || data[6] > '9' || unsignedInt(data, 32) != data.length
                || unsignedInt(data, 36) != 112 || unsignedInt(data, 40) != 0x12345678L) {
            throw new IOException("插件 DEX 头或长度无效（不支持 DEX 容器/反向字节序）");
        }
        Adler32 checksum = new Adler32();
        checksum.update(data, 12, data.length - 12);
        if (checksum.getValue() != unsignedInt(data, 8)) throw new IOException("插件 DEX checksum 无效");
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            sha1.update(data, 32, data.length - 32);
            if (!MessageDigest.isEqual(sha1.digest(), Arrays.copyOfRange(data, 12, 32))) {
                throw new IOException("插件 DEX SHA-1 无效");
            }
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("平台缺少 DEX 校验算法", impossible);
        }
    }

    private static Map<String, CentralEntry> validateZipEnvelope(byte[] data) throws IOException {
        int end = -1;
        for (int position = data.length - 22; position >= Math.max(0, data.length - 22 - 65535); position--) {
            if (unsignedInt(data, position) == 0x06054b50L
                    && position + 22 + unsignedShort(data, position + 20) == data.length) {
                end = position;
                break;
            }
        }
        if (end < 0 || unsignedShort(data, end + 4) != 0 || unsignedShort(data, end + 6) != 0
                || unsignedShort(data, end + 8) != unsignedShort(data, end + 10)) {
            throw new IOException("插件 ZIP 结束记录缺失或不支持分卷归档");
        }
        int count = unsignedShort(data, end + 10);
        long length = unsignedInt(data, end + 12);
        long offset = unsignedInt(data, end + 16);
        if (count > MAX_ZIP_ENTRIES || offset + length != end || offset > data.length) {
            throw new IOException("插件 ZIP 中央目录越界、过大或需要 ZIP64");
        }
        Map<String, CentralEntry> entries = new HashMap<>();
        Set<Long> localOffsets = new HashSet<>();
        long expanded = 0;
        int cursor = (int) offset;
        for (int index = 0; index < count; index++) {
            if (cursor > end - 46 || unsignedInt(data, cursor) != 0x02014b50L) {
                throw new IOException("插件 ZIP 中央目录损坏");
            }
            int flags = unsignedShort(data, cursor + 8);
            int method = unsignedShort(data, cursor + 10);
            int nameLength = unsignedShort(data, cursor + 28);
            int extraLength = unsignedShort(data, cursor + 30);
            int commentLength = unsignedShort(data, cursor + 32);
            long compressed = unsignedInt(data, cursor + 20);
            long size = unsignedInt(data, cursor + 24);
            long local = unsignedInt(data, cursor + 42);
            long next = (long) cursor + 46 + nameLength + extraLength + commentLength;
            if ((flags & 1) != 0 || (method != 0 && method != 8)
                    || unsignedShort(data, cursor + 34) != 0 || next > end
                    || size > MAX_ENTRY_BYTES || compressed > MAX_INPUT_BYTES
                    || local > offset - 30 || !localOffsets.add(local)) {
                throw new IOException("插件 ZIP 条目编码、大小或本地偏移不受支持");
            }
            expanded += size;
            if (expanded > MAX_EXPANDED_BYTES) throw new IOException("插件 ZIP 解压总大小超过限制");
            String name = new String(data, cursor + 46, nameLength, StandardCharsets.UTF_8);
            validateEntryName(name);
            if (entries.put(name, new CentralEntry(size, compressed, unsignedInt(data, cursor + 16))) != null) {
                throw new IOException("插件 ZIP 中央目录包含重复条目");
            }
            int localHeader = (int) local;
            if (unsignedInt(data, localHeader) != 0x04034b50L
                    || unsignedShort(data, localHeader + 6) != flags
                    || unsignedShort(data, localHeader + 8) != method
                    || unsignedShort(data, localHeader + 26) != nameLength
                    || (long) localHeader + 30 + nameLength
                        + unsignedShort(data, localHeader + 28) + compressed > offset) {
                throw new IOException("插件 ZIP 本地条目头与中央目录不一致");
            }
            for (int n = 0; n < nameLength; n++) {
                if (data[localHeader + 30 + n] != data[cursor + 46 + n]) {
                    throw new IOException("插件 ZIP 本地条目名称与中央目录不一致");
                }
            }
            cursor = (int) next;
        }
        if (cursor != end) throw new IOException("插件 ZIP 中央目录长度不一致");
        return entries;
    }

    private static void validateEntryName(String name) throws IOException {
        if (name.isEmpty() || name.length() > MAX_ENTRY_NAME || name.startsWith("/")
                || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0
                || name.length() > 1 && name.charAt(1) == ':') {
            throw new IOException("插件 ZIP 条目路径无效");
        }
        String[] parts = name.split("/", -1);
        for (int index = 0; index < parts.length; index++) {
            String part = parts[index];
            if (part.equals(".") || part.equals("..") || part.isEmpty() && index != parts.length - 1) {
                throw new IOException("插件 ZIP 条目含路径穿越或空段");
            }
        }
    }

    private static int unsignedShort(byte[] bytes, int offset) throws IOException {
        if (offset < 0 || offset > bytes.length - 2) throw new IOException("插件二进制头被截断");
        return (bytes[offset] & 255) | (bytes[offset + 1] & 255) << 8;
    }

    private static long unsignedInt(byte[] bytes, int offset) throws IOException {
        if (offset < 0 || offset > bytes.length - 4) throw new IOException("插件二进制头被截断");
        return (bytes[offset] & 255L) | (bytes[offset + 1] & 255L) << 8
                | (bytes[offset + 2] & 255L) << 16 | (bytes[offset + 3] & 255L) << 24;
    }

    private static final class CentralEntry {
        final long size;
        final long compressedSize;
        final long crc;
        CentralEntry(long size, long compressedSize, long crc) {
            this.size = size;
            this.compressedSize = compressedSize;
            this.crc = crc;
        }
    }

    private static final class BoundedDataStore extends MemoryDataStore {
        @Override protected int getNewBufferSize(int currentSize, int requiredSize) {
            int size = super.getNewBufferSize(currentSize, requiredSize);
            if (size > MAX_ENTRY_BYTES) throw new OutputLimit();
            return size;
        }
    }

    private static final class BoundedOutput extends ByteArrayOutputStream {
        private final int maximum;
        BoundedOutput(int maximum) { this.maximum = maximum; }
        @Override public synchronized void write(int value) {
            if (count >= maximum) throw new OutputLimit();
            super.write(value);
        }
        @Override public synchronized void write(byte[] bytes, int offset, int length) {
            if (length > maximum - count) throw new OutputLimit();
            super.write(bytes, offset, length);
        }
    }

    private static final class OutputLimit extends IllegalStateException {
        OutputLimit() { super("重定位后插件 ZIP 超过大小限制"); }
    }
}
