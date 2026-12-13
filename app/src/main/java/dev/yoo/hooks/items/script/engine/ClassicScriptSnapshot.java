package dev.yoo.hooks.items.script.engine;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Authenticated classic-only source snapshots. No Java object deserialization is used. */
public final class ClassicScriptSnapshot {
    public static final int MAX_SOURCE_BYTES = 16 * 1024 * 1024;
    private static final byte[] MAGIC = {'B', 'S', 'H', 'C'};
    private static final int VERSION = 2;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BYTES = 16;
    private static final byte[] ENGINE = "classic".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ENGINE_VERSION = ClassicScriptInterpreter.VERSION.getBytes(StandardCharsets.US_ASCII);
    private static final int HEADER_BYTES = 14 + ENGINE.length + ENGINE_VERSION.length + NONCE_BYTES;
    public static final int MAX_SNAPSHOT_BYTES = HEADER_BYTES + MAX_SOURCE_BYTES + TAG_BYTES;
    private static final SecureRandom RANDOM = new SecureRandom();

    private ClassicScriptSnapshot() {}

    public static byte[] encode(String source, SecretKey key) throws IOException {
        byte[] plain = Objects.requireNonNull(source, "source").getBytes(StandardCharsets.UTF_8);
        if (plain.length == 0 || plain.length > MAX_SOURCE_BYTES)
            throw new IOException("Classic 快照脚本为空或超过大小限制");
        checkKey(key);
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        byte[] header = ByteBuffer.allocate(HEADER_BYTES)
                .put(MAGIC).put((byte) VERSION).put((byte) 1)
                .put((byte) NONCE_BYTES).put((byte) 0)
                .put((byte) ENGINE.length).put((byte) ENGINE_VERSION.length)
                .putInt(plain.length + TAG_BYTES).put(ENGINE).put(ENGINE_VERSION).put(nonce).array();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, nonce));
            cipher.updateAAD(header);
            byte[] encrypted = cipher.doFinal(plain);
            return ByteBuffer.allocate(header.length + encrypted.length).put(header).put(encrypted).array();
        } catch (GeneralSecurityException error) {
            throw new IOException("Classic 快照加密失败", error);
        }
    }

    public static String decode(byte[] snapshot, SecretKey key) throws IOException {
        Objects.requireNonNull(snapshot, "snapshot");
        checkFormat(snapshot);
        if (snapshot.length < HEADER_BYTES + TAG_BYTES + 1 || snapshot.length > MAX_SNAPSHOT_BYTES)
            throw new IOException("Classic 快照不完整或超过大小限制");
        byte[] data = snapshot.clone();
        ByteBuffer header = ByteBuffer.wrap(data);
        header.position(5);
        if (header.get() != 1 || header.get() != NONCE_BYTES || header.get() != 0
                || header.get() != ENGINE.length || header.get() != ENGINE_VERSION.length)
            throw new IOException("Classic 快照引擎或加密参数不受支持");
        int length = header.getInt();
        if (length <= TAG_BYTES || length > MAX_SOURCE_BYTES + TAG_BYTES || length != data.length - HEADER_BYTES)
            throw new IOException("Classic 快照长度无效");
        byte[] engine = new byte[ENGINE.length];
        byte[] version = new byte[ENGINE_VERSION.length];
        header.get(engine).get(version);
        if (!Arrays.equals(engine, ENGINE) || !Arrays.equals(version, ENGINE_VERSION))
            throw new IOException("Classic 快照引擎版本不匹配，请从原脚本重新 compileSnapshot");
        byte[] nonce = new byte[NONCE_BYTES];
        header.get(nonce);
        checkKey(key);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BYTES * 8, nonce));
            cipher.updateAAD(data, 0, HEADER_BYTES);
            // Authenticate the entire body before giving any plaintext to the parser.
            return decodeUtf8(cipher.doFinal(data, HEADER_BYTES, length));
        } catch (AEADBadTagException error) {
            throw new IOException("Classic 快照认证失败：密钥错误或文件已被篡改", error);
        } catch (GeneralSecurityException error) {
            throw new IOException("Classic 快照解密失败", error);
        }
    }

    public static String read(InputStream input, SecretKey key) throws IOException {
        return decode(readBounded(Objects.requireNonNull(input, "input"), MAX_SNAPSHOT_BYTES), key);
    }

    public static void writeAtomic(Path output, String source, SecretKey key) throws IOException {
        byte[] encrypted = encode(source, key);
        Path target = Objects.requireNonNull(output, "output").toAbsolutePath().normalize();
        Path temporary = Files.createTempFile(target.getParent(), ".yoo-classic-", ".snapshot");
        try {
            try (FileOutputStream stream = new FileOutputStream(temporary.toFile())) {
                stream.write(encrypted);
                stream.getFD().sync();
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static byte[] readBounded(InputStream input, int maximum) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        for (;;) {
            int count = input.read(buffer, 0, Math.min(buffer.length, maximum - total + 1));
            if (count < 0) return output.toByteArray();
            if (count == 0) {
                int value = input.read();
                if (value < 0) return output.toByteArray();
                buffer[0] = (byte) value;
                count = 1;
            }
            if (count > maximum - total) throw new IOException("Classic 脚本或快照超过大小限制");
            output.write(buffer, 0, count);
            total += count;
        }
    }

    static String decodeUtf8(byte[] data) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException error) {
            throw new IOException("Classic 脚本不是有效的 UTF-8", error);
        }
    }

    private static void checkFormat(byte[] data) throws IOException {
        if (data.length >= 5 && data[0] == 'B' && data[1] == 'S' && data[2] == 'H' && data[3] == 'S') {
            if (data[4] == 1)
                throw new IOException("不支持旧 BSHS v1 Java AST 快照，请使用原脚本重新 compileSnapshot");
            throw new IOException("Classic 引擎不能读取 Rust BSHS 快照，请从原脚本重新编译");
        }
        if (data.length < 5 || !Arrays.equals(Arrays.copyOf(data, MAGIC.length), MAGIC))
            throw new IOException("Classic 快照头无效");
        if ((data[4] & 0xff) != VERSION)
            throw new IOException("不支持的 Classic 快照版本：" + (data[4] & 0xff));
    }

    private static void checkKey(SecretKey key) throws IOException {
        if (key == null || !"AES".equalsIgnoreCase(key.getAlgorithm()))
            throw new IOException("Classic 快照需要 AES SecretKey");
    }
}
