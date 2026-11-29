package dev.yoo.hooks.items.script.engine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/** Private, content-addressed cache. Original plugin bytes are only ever read. */
public final class LegacyPluginDexCache {
    private LegacyPluginDexCache() {}

    public static synchronized File prepare(File source, File directory, String targetApi) throws IOException {
        Path root = directory.toPath().toAbsolutePath().normalize();
        Files.createDirectories(root);
        if (Files.isSymbolicLink(root)) {
            throw new IOException("插件 DEX 缓存目录不能是符号链接");
        }
        // Android may expose the same private data directory through /data/data and
        // /data/user/0. Canonicalize trusted Context-derived parents, not plugin paths.
        root = root.toRealPath();
        byte[] original;
        try (InputStream input = Files.newInputStream(source.toPath())) {
            original = RustScriptSnapshot.readBounded(input, LegacyPluginDexCompat.MAX_INPUT_BYTES);
        }
        byte[] compatible = LegacyPluginDexCompat.prepare(original);
        String contentHash = sha256(compatible);
        String key = sha256((sha256(original) + "|" + LegacyPluginDexCompat.SCHEMA + "|" + targetApi)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String suffix = original.length >= 4 && original[0] == 'P' && original[1] == 'K' ? ".jar" : ".dex";
        Path target = root.resolve(key + "_" + contentHash + suffix);
        if (!target.getParent().equals(root)) throw new IOException("插件 DEX 缓存路径越界");
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            verify(target, compatible);
            if (!target.toFile().setReadOnly()) throw new IOException("插件 DEX 缓存无法设为只读");
            return target.toFile();
        }
        Path temporary = Files.createTempFile(root, ".yoo-dex-", ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary.toFile())) {
                output.write(compatible);
                output.getFD().sync();
            }
            verify(temporary, compatible);
            if (!temporary.toFile().setReadOnly()) throw new IOException("插件 DEX 加载副本无法设为只读");
            // Same process is serialized and the root is process-scoped. Never overwrite an
            // unrelated/modified target or publish a partially written executable file.
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            verify(target, compatible);
            return target.toFile();
        } finally {
            if (Files.exists(temporary, LinkOption.NOFOLLOW_LINKS)) {
                if (!temporary.toAbsolutePath().normalize().getParent().equals(root)
                        || Files.isSymbolicLink(temporary)) {
                    throw new IOException("插件 DEX 临时文件路径不可信");
                }
                Files.delete(temporary);
            }
        }
    }

    private static void verify(Path path, byte[] expected) throws IOException {
        if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                || Files.size(path) != expected.length || !Arrays.equals(Files.readAllBytes(path), expected)) {
            throw new IOException("插件 DEX 加载副本校验失败，保留源文件且拒绝加载");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder text = new StringBuilder(64);
            for (byte value : digest) {
                text.append(Character.forDigit((value >>> 4) & 15, 16));
                text.append(Character.forDigit(value & 15, 16));
            }
            return text.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
