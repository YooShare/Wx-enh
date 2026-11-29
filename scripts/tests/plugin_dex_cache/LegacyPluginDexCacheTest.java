package dev.yoo.hooks.items.script.engine;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Private-cache filesystem contracts, not Android/ART class loading. */
public final class LegacyPluginDexCacheTest {
    private static byte[] archive(String resource) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("fixture.txt"));zip.write(resource.getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();
        }
        return bytes.toByteArray();
    }
    private static final class Fixture implements AutoCloseable {
        final Path root = Files.createTempDirectory("yoo-dex-cache-fixture-");
        final Path source = root.resolve("original.jar");
        final File cache = root.resolve("private-cache").toFile();
        Fixture() throws Exception { Files.write(source, archive("original resource")); }
        public void close() throws Exception {
            try (java.util.stream.Stream<Path> tree = Files.walk(root)) {
                for (Path path : tree.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    if (!path.toAbsolutePath().normalize().startsWith(root)) throw new AssertionError("fixture escape");
                    Files.delete(path);
                }
            }
        }
    }
    @Test public void sourceBytesStayOriginalAndCopyIsPublishedInsidePrivateRoot() throws Exception {
        try (Fixture f = new Fixture()) {
            byte[] original = Files.readAllBytes(f.source);
            File copy = LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:test");
            assertEquals(f.cache.getCanonicalFile(), copy.getParentFile());
            assertNotEquals(f.source.toFile(), copy);
            assertArrayEquals(original, Files.readAllBytes(copy.toPath()));
            assertArrayEquals(original, Files.readAllBytes(f.source));
        }
    }
    @Test public void identicalInputReusesSameVerifiedContentAddressedCopy() throws Exception {
        try (Fixture f = new Fixture()) {
            File a = LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:test");
            File b = LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:test");
            assertEquals(a, b);
            try (java.util.stream.Stream<Path> paths = Files.list(f.cache.toPath())) { assertEquals(1, paths.count()); }
        }
    }
    @Test public void apiVersionAndNewSourceHaveDifferentCacheKeys() throws Exception {
        try (Fixture f = new Fixture()) {
            File first = LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:1");
            File otherApi = LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:2");
            assertNotEquals(first, otherApi);
            byte[] next = archive("next resource");Files.write(f.source, next);
            File otherSource = LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:1");
            assertNotEquals(first, otherSource);
            assertArrayEquals(next, Files.readAllBytes(f.source));
        }
    }
    @Test public void corruptExistingCacheIsRejectedNotRepairedSilently() throws Exception {
        try (Fixture f = new Fixture()) {
            byte[] original = Files.readAllBytes(f.source);
            File cached = LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:test");
            assertTrue(cached.setWritable(true));Files.write(cached.toPath(), new byte[]{1});
            try { LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:test");fail("Must reject tampered cache"); }
            catch (IOException expected) { assertTrue(expected.getMessage().contains("校验失败")); }
            assertArrayEquals(original, Files.readAllBytes(f.source));
            assertArrayEquals(new byte[]{1}, Files.readAllBytes(cached.toPath()));
        }
    }
    @Test public void cacheSymlinkIsRejectedWithoutTouchingSourceOrLinkTarget() throws Exception {
        try (Fixture f = new Fixture()) {
            byte[] original = Files.readAllBytes(f.source);Path actual = Files.createDirectory(f.root.resolve("actual"));
            Files.createSymbolicLink(f.cache.toPath(), actual);
            try { LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:test");fail("symlink root"); }
            catch (IOException expected) { assertTrue(expected.getMessage().contains("符号链接")); }
            assertArrayEquals(original, Files.readAllBytes(f.source));
            try (java.util.stream.Stream<Path> paths = Files.list(actual)) { assertEquals(0, paths.count()); }
        }
    }
    @Test public void malformedInputNeverPublishesExecutableOrTemporaryFile() throws Exception {
        try (Fixture f = new Fixture()) {
            Files.writeString(f.source, "not dex or zip");
            try { LegacyPluginDexCache.prepare(f.source.toFile(), f.cache, "api102:test");fail("malformed input"); }
            catch (IOException expected) { assertNotNull(expected.getMessage()); }
            try (java.util.stream.Stream<Path> paths = Files.list(f.cache.toPath())) { assertEquals(0, paths.count()); }
            assertEquals("not dex or zip", Files.readString(f.source));
        }
    }
}
