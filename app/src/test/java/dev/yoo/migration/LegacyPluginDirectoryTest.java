package dev.yoo.migration;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Every path is beneath a JUnit-created temporary directory; no Android/user paths are read. */
public class LegacyPluginDirectoryTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private Path root() throws IOException { return temporary.newFolder("media").toPath(); }
    private Path old(Path root) { return root.resolve(LegacyNames.LEGACY_SCRIPT_PLUGIN_PATH); }
    private Path current(Path root) { return root.resolve(LegacyNames.CURRENT_SCRIPT_PLUGIN_PATH); }
    private void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }
    private String text(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
    private void clean(LegacyPluginDirectory.Result result) {
        assertEquals(result.problems.toString(), 0, result.failures);
        assertEquals(result.problems.toString(), 0, result.conflicts);
        assertEquals(result.problems.toString(), 0, result.skippedUnsafe);
        assertFalse(result.problems.toString(), result.hasProblems());
    }
    private void noTemporaryFiles(Path root) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            assertFalse(paths.anyMatch(path -> path.getFileName().toString().startsWith(".yoo-migrate-")));
        }
    }
    private Map<String, byte[]> snapshot(Path directory) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.filter(Files::isRegularFile).collect(Collectors.toList())) {
                files.put(directory.relativize(path).toString(), Files.readAllBytes(path));
            }
        }
        return files;
    }
    private void sameSnapshot(Map<String, byte[]> expected, Map<String, byte[]> actual) {
        assertEquals(expected.keySet(), actual.keySet());
        expected.forEach((name, bytes) -> assertArrayEquals(name, bytes, actual.get(name)));
    }

    @Test public void pathCalculationHasZeroSideEffects() throws Exception {
        Path root = root();
        assertEquals(current(root).toFile(), LegacyPluginDirectory.currentDirectory(root.toFile()));
        assertEquals(old(root).toFile(), LegacyPluginDirectory.legacyDirectory(root.toFile()));
        try (Stream<Path> entries = Files.list(root)) { assertEquals(0, entries.count()); }
    }

    @Test public void copiesFirstImportAndLeavesSourceBytesAndTimestampUntouched() throws Exception {
        Path root = root();
        Path main = old(root).resolve("demo/main.java");
        String source = "// Hchat and h.Hchat are script content\r\nString s = \"中文😀\";\r\n";
        write(main, source);
        FileTime modified = Files.getLastModifiedTime(main);
        Map<String, byte[]> before = snapshot(old(root));
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        clean(result);
        assertEquals(1, result.copiedFiles);
        assertEquals(source.getBytes(StandardCharsets.UTF_8).length, result.copiedBytes);
        assertEquals(source, text(current(root).resolve("demo/main.java")));
        sameSnapshot(before, snapshot(old(root)));
        assertEquals(modified, Files.getLastModifiedTime(main));
        noTemporaryFiles(root);
    }

    @Test public void repeatedImportIsIdempotentAndDoesNotCreateDuplicatePlugins() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "original");
        clean(LegacyPluginDirectory.migrate(root.toFile()));
        Map<String, byte[]> imported = snapshot(current(root));
        LegacyPluginDirectory.Result repeated = LegacyPluginDirectory.migrate(root.toFile());
        clean(repeated);
        assertEquals(0, repeated.copiedFiles);
        assertEquals(0, repeated.copiedBytes);
        assertEquals(1, repeated.existingFiles);
        assertEquals(0, repeated.createdDirectories);
        sameSnapshot(imported, snapshot(current(root)));
        noTemporaryFiles(root);
    }

    @Test public void preservesNewSameNameContentAndImportsOnlyMissingResources() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "old main");
        write(old(root).resolve("demo/assets/missing.txt"), "old resource");
        write(current(root).resolve("demo/main.java"), "user edited new main");
        write(current(root).resolve("demo/new.txt"), "new only");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        clean(result);
        assertEquals(1, result.copiedFiles);
        assertEquals(1, result.existingFiles);
        assertEquals("user edited new main", text(current(root).resolve("demo/main.java")));
        assertEquals("new only", text(current(root).resolve("demo/new.txt")));
        assertEquals("old main", text(old(root).resolve("demo/main.java")));
        assertEquals("old resource", text(current(root).resolve("demo/assets/missing.txt")));
    }

    @Test public void handlesNestedResourcesUtf8NamesEmptyFilesAndLargeBinaryExactly() throws Exception {
        Path root = root();
        write(old(root).resolve("插件😀/资源/目录/欢迎.txt"), "你好\u0000\r\n世界🌍");
        write(old(root).resolve("插件😀/资源/空.txt"), "");
        byte[] binary = new byte[200_123];
        for (int i = 0; i < binary.length; i++) binary[i] = (byte) (i * 31);
        Files.write(old(root).resolve("插件😀/资源/data.bin"), binary);
        Map<String, byte[]> before = snapshot(old(root));
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        clean(result);
        assertEquals(3, result.copiedFiles);
        sameSnapshot(before, snapshot(current(root)));
        sameSnapshot(before, snapshot(old(root)));
        noTemporaryFiles(root);
    }

    @Test public void missingLegacyDirectoryStillCreatesOnlyNewScriptDirectory() throws Exception {
        Path root = root();
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        clean(result);
        assertEquals(0, result.copiedFiles);
        assertTrue(Files.isDirectory(current(root)));
        assertFalse(Files.exists(old(root)));
        assertTrue(Files.isRegularFile(current(root).getParent()
                .resolve(LegacyPluginDirectory.LOCK_FILE_NAME)));
    }

    @Test public void preservesEmptyLegacyAndNestedDirectories() throws Exception {
        Path root = root();
        Files.createDirectories(old(root).resolve("空插件/空资源"));
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        clean(result);
        assertEquals(0, result.copiedFiles);
        assertTrue(Files.isDirectory(old(root).resolve("空插件/空资源")));
        assertTrue(Files.isDirectory(current(root).resolve("空插件/空资源")));
        clean(LegacyPluginDirectory.migrate(root.toFile()));
    }

    @Test public void rejectsSourceFileSymlinkAndContinuesSafeSiblings() throws Exception {
        Path root = root();
        Path outside = temporary.newFolder("outside").toPath().resolve("secret.txt");
        write(outside, "outside source");
        write(old(root).resolve("demo/safe.txt"), "safe");
        Files.createSymbolicLink(old(root).resolve("demo/escape.txt"), outside);
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(1, result.copiedFiles);
        assertEquals("UNSAFE_PATH", result.problems.get(0).kind);
        assertFalse(Files.exists(current(root).resolve("demo/escape.txt"), LinkOption.NOFOLLOW_LINKS));
        assertEquals("outside source", text(outside));
        assertTrue(Files.isSymbolicLink(old(root).resolve("demo/escape.txt")));
    }

    @Test public void rejectsSourceDirectorySymlinkEvenIfItPointsInsideTree() throws Exception {
        Path root = root();
        write(old(root).resolve("safe/main.java"), "safe");
        Files.createSymbolicLink(old(root).resolve("alias"), old(root).resolve("safe"));
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(1, result.copiedFiles);
        assertFalse(Files.exists(current(root).resolve("alias"), LinkOption.NOFOLLOW_LINKS));
        assertEquals("safe", text(current(root).resolve("safe/main.java")));
    }

    @Test public void rejectsLegacyRootSymlinkEscape() throws Exception {
        Path root = root();
        Path outside = temporary.newFolder("outside").toPath();
        write(outside.resolve("demo/main.java"), "outside");
        Files.createDirectories(old(root).getParent());
        Files.createSymbolicLink(old(root), outside);
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(0, result.copiedFiles);
        assertEquals("outside", text(outside.resolve("demo/main.java")));
        assertFalse(Files.exists(current(root).resolve("demo")));
    }

    @Test public void rejectsDestinationFileSymlinkWithoutTouchingReferent() throws Exception {
        Path root = root();
        Path outside = temporary.newFolder("outside").toPath().resolve("new.txt");
        write(outside, "new user file");
        write(old(root).resolve("demo/main.java"), "legacy");
        Files.createDirectories(current(root).resolve("demo"));
        Files.createSymbolicLink(current(root).resolve("demo/main.java"), outside);
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(0, result.copiedFiles);
        assertEquals("new user file", text(outside));
        assertTrue(Files.isSymbolicLink(current(root).resolve("demo/main.java")));
    }

    @Test public void rejectsDanglingDestinationSymlink() throws Exception {
        Path root = root();
        Path outside = temporary.newFolder("outside").toPath().resolve("missing.txt");
        write(old(root).resolve("demo/main.java"), "legacy");
        Files.createDirectories(current(root).resolve("demo"));
        Files.createSymbolicLink(current(root).resolve("demo/main.java"), outside);
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(0, result.copiedFiles);
        assertFalse(Files.exists(outside));
        assertTrue(Files.isSymbolicLink(current(root).resolve("demo/main.java")));
    }

    @Test public void rejectsDestinationDirectorySymlinkAndImportsSafeSiblings() throws Exception {
        Path root = root();
        Path outside = temporary.newFolder("outside").toPath();
        write(old(root).resolve("bad/main.java"), "escape");
        write(old(root).resolve("safe/main.java"), "safe");
        Files.createDirectories(current(root));
        Files.createSymbolicLink(current(root).resolve("bad"), outside);
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(1, result.copiedFiles);
        assertFalse(Files.exists(outside.resolve("main.java")));
        assertTrue(Files.isSymbolicLink(current(root).resolve("bad")));
    }

    @Test public void rejectsDestinationBrandDirectorySymlink() throws Exception {
        Path root = root();
        Path outside = temporary.newFolder("outside").toPath();
        write(old(root).resolve("demo/main.java"), "legacy");
        Files.createSymbolicLink(current(root).getParent(), outside);
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(0, result.copiedFiles);
        try (Stream<Path> entries = Files.list(outside)) { assertEquals(0, entries.count()); }
    }

    @Test public void rejectsSymlinkMediaRootAndAnySymlinkAncestor() throws Exception {
        Path actual = root();
        write(old(actual).resolve("demo/main.java"), "legacy");
        Path alias = temporary.getRoot().toPath().resolve("alias");
        Files.createSymbolicLink(alias, actual);
        assertEquals(1, LegacyPluginDirectory.migrate(alias.toFile()).skippedUnsafe);
        Path child = Files.createDirectory(actual.resolve("child"));
        assertEquals(1, LegacyPluginDirectory.migrate(alias.resolve(child.getFileName()).toFile()).skippedUnsafe);
        assertFalse(Files.exists(current(actual)));
    }

    @Test public void rejectsDotDotMediaRootTraversalBeforeWriting() throws Exception {
        Path root = root();
        Path child = Files.createDirectory(root.resolve("child"));
        write(old(root).resolve("demo/main.java"), "legacy");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(child.resolve("..").toFile());
        assertEquals(1, result.skippedUnsafe);
        assertEquals(0, result.copiedFiles);
        assertFalse(Files.exists(current(root)));
    }

    @Test public void reportsBothFileDirectoryTypeConflictsAndContinues() throws Exception {
        Path root = root();
        write(old(root).resolve("file-clash"), "old file");
        write(old(root).resolve("dir-clash/main.java"), "old nested");
        write(old(root).resolve("safe/main.java"), "safe");
        Files.createDirectories(current(root).resolve("file-clash"));
        write(current(root).resolve("dir-clash"), "new user file");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile());
        assertEquals(2, result.conflicts);
        assertEquals(1, result.copiedFiles);
        assertEquals(0, result.failures);
        assertTrue(Files.isDirectory(current(root).resolve("file-clash")));
        assertEquals("new user file", text(current(root).resolve("dir-clash")));
        assertEquals("old nested", text(old(root).resolve("dir-clash/main.java")));
        noTemporaryFiles(root);
    }

    @Test public void reportsMissingOrNonDirectoryMediaRootWithoutCreatingIt() throws Exception {
        Path root = root();
        Path missing = root.resolve("missing");
        LegacyPluginDirectory.Result absent = LegacyPluginDirectory.migrate(missing.toFile());
        assertEquals(1, absent.failures);
        assertEquals("IO_FAILURE", absent.problems.get(0).kind);
        assertFalse(Files.exists(missing));
        Path file = root.resolve("file");
        write(file, "user file");
        assertEquals(1, LegacyPluginDirectory.migrate(file.toFile()).failures);
        assertEquals("user file", text(file));
    }

    @Test public void rejectsLockSymlinkAndPreservesLockConflict() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "legacy");
        Path lock = current(root).getParent().resolve(LegacyPluginDirectory.LOCK_FILE_NAME);
        Files.createDirectories(lock.getParent());
        Path outside = temporary.newFile("outside.txt").toPath();
        write(outside, "outside");
        Files.createSymbolicLink(lock, outside);
        assertEquals(1, LegacyPluginDirectory.migrate(root.toFile()).skippedUnsafe);
        assertEquals("outside", text(outside));
        Files.delete(lock);
        Files.createDirectory(lock);
        assertEquals(1, LegacyPluginDirectory.migrate(root.toFile()).conflicts);
        assertTrue(Files.isDirectory(lock));
    }

    @Test public void injectedFailureCleansStagingAndNextRunRetriesSuccessfully() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "unchanged source");
        LegacyPluginDirectory.Result failed = LegacyPluginDirectory.migrate(root.toFile(),
                (source, staged, target) -> { throw new IOException("injected disk failure"); });
        assertEquals(1, failed.failures);
        assertEquals(0, failed.copiedFiles);
        assertEquals("unchanged source", text(old(root).resolve("demo/main.java")));
        assertFalse(Files.exists(current(root).resolve("demo/main.java")));
        noTemporaryFiles(root);
        LegacyPluginDirectory.Result retried = LegacyPluginDirectory.migrate(root.toFile());
        clean(retried);
        assertEquals(1, retried.copiedFiles);
        noTemporaryFiles(root);
    }

    @Test public void stagedByteCorruptionIsDetectedAndCleaned() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "source bytes");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile(),
                (source, staged, target) -> Files.write(staged, new byte[]{1, 2, 3}));
        assertEquals(1, result.failures);
        assertEquals(0, result.copiedFiles);
        assertEquals("source bytes", text(old(root).resolve("demo/main.java")));
        assertFalse(Files.exists(current(root).resolve("demo/main.java")));
        noTemporaryFiles(root);
    }

    @Test public void finalByteVerificationFailureCleansOwnPendingFile() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "source bytes");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile(),
                new LegacyPluginDirectory.StageObserver() {
                    @Override public void staged(Path source, Path staged, Path target) {}
                    @Override public void published(Path source, Path staged, Path target) throws IOException {
                        Files.write(target, new byte[]{9, 8, 7});
                    }
                });
        assertEquals(1, result.failures);
        assertEquals(0, result.copiedFiles);
        assertEquals("source bytes", text(old(root).resolve("demo/main.java")));
        assertFalse(Files.exists(current(root).resolve("demo/main.java")));
        noTemporaryFiles(root);
    }

    @Test public void cleanupPreservesUserReplacementWithDifferentFileIdentity() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "source bytes");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile(),
                new LegacyPluginDirectory.StageObserver() {
                    @Override public void staged(Path source, Path staged, Path target) {}
                    @Override public void published(Path source, Path staged, Path target) throws IOException {
                        // Rename the tool-owned inode away before installing an independent user inode.
                        Files.move(target, target.resolveSibling("tool-owned-inode"));
                        Files.write(target, "new user file".getBytes(StandardCharsets.UTF_8),
                                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                    }
                });
        assertEquals(0, result.copiedFiles);
        assertTrue(result.hasProblems());
        assertEquals("new user file", text(current(root).resolve("demo/main.java")));
        assertEquals("source bytes", text(old(root).resolve("demo/main.java")));
        noTemporaryFiles(root);
    }

    @Test public void sourceChangedDuringCopyIsDeferredWithoutPublishingStaleBytes() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "old content");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile(),
                (source, staged, target) -> Files.write(source, "new content".getBytes(StandardCharsets.UTF_8)));
        assertEquals(1, result.failures);
        assertEquals(0, result.copiedFiles);
        assertEquals("new content", text(old(root).resolve("demo/main.java")));
        assertFalse(Files.exists(current(root).resolve("demo/main.java")));
        noTemporaryFiles(root);
        clean(LegacyPluginDirectory.migrate(root.toFile()));
        assertEquals("new content", text(current(root).resolve("demo/main.java")));
    }

    @Test public void userFileCreatedAfterStagingWinsCreateNewRace() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "legacy");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile(),
                (source, staged, target) -> Files.write(target, "racing user".getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
        clean(result);
        assertEquals(0, result.copiedFiles);
        assertEquals(1, result.existingFiles);
        assertEquals("racing user", text(current(root).resolve("demo/main.java")));
        assertEquals("legacy", text(old(root).resolve("demo/main.java")));
        noTemporaryFiles(root);
    }

    @Test public void destinationSymlinkCreatedAfterStagingIsRejected() throws Exception {
        Path root = root();
        Path outside = temporary.newFile("outside.txt").toPath();
        write(outside, "user file");
        write(old(root).resolve("demo/main.java"), "legacy");
        LegacyPluginDirectory.Result result = LegacyPluginDirectory.migrate(root.toFile(),
                (source, staged, target) -> Files.createSymbolicLink(target, outside));
        assertEquals(1, result.skippedUnsafe);
        assertEquals(0, result.copiedFiles);
        assertEquals("user file", text(outside));
        assertTrue(Files.isSymbolicLink(current(root).resolve("demo/main.java")));
        noTemporaryFiles(root);
    }

    @Test public void processWideMonitorSerializesConcurrentImports() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "legacy");
        CountDownLatch staged = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<LegacyPluginDirectory.Result> first = threads.submit(() ->
                    LegacyPluginDirectory.migrate(root.toFile(), (source, stage, target) -> {
                        staged.countDown();
                        try {
                            if (!release.await(10, TimeUnit.SECONDS)) throw new IOException("release timeout");
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IOException(interrupted);
                        }
                    }));
            assertTrue(staged.await(10, TimeUnit.SECONDS));
            Future<LegacyPluginDirectory.Result> second = threads.submit(() -> {
                secondStarted.countDown();
                return LegacyPluginDirectory.migrate(root.toFile());
            });
            assertTrue(secondStarted.await(10, TimeUnit.SECONDS));
            try {
                second.get(150, TimeUnit.MILLISECONDS);
                fail("Second migration bypassed process serialization");
            } catch (TimeoutException expected) {
                assertFalse(second.isDone());
            }
            release.countDown();
            LegacyPluginDirectory.Result a = first.get(10, TimeUnit.SECONDS);
            LegacyPluginDirectory.Result b = second.get(10, TimeUnit.SECONDS);
            clean(a);
            clean(b);
            assertEquals(1, a.copiedFiles);
            assertEquals(0, b.copiedFiles);
            assertEquals(1, b.existingFiles);
        } finally {
            release.countDown();
            threads.shutdownNow();
            assertTrue(threads.awaitTermination(10, TimeUnit.SECONDS));
        }
        noTemporaryFiles(root);
    }

    @Test public void fileLockSerializesWithAnotherJvmProcess() throws Exception {
        Path root = root();
        write(old(root).resolve("demo/main.java"), "legacy");
        Path lock = current(root).getParent().resolve(LegacyPluginDirectory.LOCK_FILE_NAME);
        Files.createDirectories(lock.getParent());
        Process holder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx64m", "-cp", System.getProperty("java.class.path"), LockHolder.class.getName(), lock.toString())
                .redirectErrorStream(true).start();
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try (BufferedReader output = new BufferedReader(new InputStreamReader(holder.getInputStream(),
                StandardCharsets.UTF_8))) {
            assertEquals("LOCKED", threads.submit(output::readLine).get(10, TimeUnit.SECONDS));
            CountDownLatch started = new CountDownLatch(1);
            Future<LegacyPluginDirectory.Result> migration = threads.submit(() -> {
                started.countDown();
                return LegacyPluginDirectory.migrate(root.toFile());
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            try {
                migration.get(150, TimeUnit.MILLISECONDS);
                fail("Migration bypassed another process's FileLock");
            } catch (TimeoutException expected) {
                assertFalse(migration.isDone());
            }
            assertFalse(Files.exists(current(root).resolve("demo/main.java")));
            holder.getOutputStream().write('\n');
            holder.getOutputStream().flush();
            LegacyPluginDirectory.Result result = migration.get(10, TimeUnit.SECONDS);
            clean(result);
            assertEquals(1, result.copiedFiles);
            assertTrue(holder.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, holder.exitValue());
        } finally {
            holder.getOutputStream().close();
            if (holder.isAlive()) holder.destroyForcibly();
            threads.shutdownNow();
            assertTrue(threads.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    /** Child JVM fixture holds the actual filesystem lock until a release byte arrives. */
    public static final class LockHolder {
        public static void main(String[] args) throws Exception {
            try (FileChannel channel = FileChannel.open(Path.of(args[0]), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE); FileLock ignored = channel.lock()) {
                System.out.println("LOCKED");
                System.out.flush();
                System.in.read();
            }
        }
    }
}
