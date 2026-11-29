package dev.yoo.migration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Missing-only import of an old plugin tree. Call during directory initialization, before
 * loading/interpreting scripts, never from scriptDir(), an interpreter callback or evaluation.
 * This utility has zero Android/config/runtime dependencies and never rewrites script text.
 */
public final class LegacyPluginDirectory {
    public static final String LOCK_FILE_NAME = ".legacy-plugin-migration.lock";
    private static final Object PROCESS_LOCK = new Object();
    private static final LinkOption[] NO_LINKS = {LinkOption.NOFOLLOW_LINKS};

    private LegacyPluginDirectory() {}

    /** Path calculation only, including when no legacy tree exists. */
    public static File currentDirectory(File mediaRoot) {
        return new File(Objects.requireNonNull(mediaRoot), LegacyNames.CURRENT_SCRIPT_PLUGIN_PATH);
    }

    public static File legacyDirectory(File mediaRoot) {
        return new File(Objects.requireNonNull(mediaRoot), LegacyNames.LEGACY_SCRIPT_PLUGIN_PATH);
    }

    /**
     * mediaRoot must already be an existing, non-symlink directory. Returns all failures as
     * report entries so initialization can log them. Existing files always win, even if bytes
     * differ. A persistent sibling lock inode is retained intentionally for interprocess locking.
     */
    public static Result migrate(File mediaRoot) {
        return migrate(mediaRoot, (source, staged, target) -> {});
    }

    // Package-local failure/race injection seam; production uses the overload above.
    interface StageObserver {
        void staged(Path source, Path staged, Path target) throws IOException;
        default void published(Path source, Path staged, Path target) throws IOException {}
    }

    static Result migrate(File mediaRoot, StageObserver observer) {
        synchronized (PROCESS_LOCK) {
            Report report = new Report();
            try {
                Path root = Objects.requireNonNull(mediaRoot, "mediaRoot").toPath().toAbsolutePath();
                checkPath(root, root);
                BasicFileAttributes rootAttributes = attributes(root);
                if (rootAttributes == null || !rootAttributes.isDirectory()) {
                    throw new IOException("mediaRoot is not an existing directory");
                }
                Path current = root.resolve(LegacyNames.CURRENT_SCRIPT_PLUGIN_PATH);
                ensureDirectory(root, current.getParent(), report);
                Path lockPath = current.getParent().resolve(LOCK_FILE_NAME);
                checkPath(root, lockPath);
                BasicFileAttributes lockBefore = attributes(lockPath);
                if (lockBefore != null && !lockBefore.isRegularFile()) {
                    throw new Conflict("Migration lock is not a regular file");
                }
                try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                    checkPath(root, lockPath);
                    BasicFileAttributes openedLock = attributes(lockPath);
                    if (lockBefore != null && !sameIdentity(lockBefore, openedLock)) {
                        throw new UnsafePath("Migration lock changed while opening it");
                    }
                    try (FileLock ignored = channel.lock()) {
                        checkPath(root, lockPath);
                        if (!sameIdentity(openedLock, attributes(lockPath))) {
                            throw new UnsafePath("Migration lock changed while acquiring it");
                        }
                        ensureDirectory(root, current, report);
                        Path source = root.resolve(LegacyNames.LEGACY_SCRIPT_PLUGIN_PATH);
                        checkPath(root, source);
                        if (attributes(source) != null) {
                            visit(root, source, current, report, observer);
                        }
                    }
                }
            } catch (IOException | RuntimeException exception) {
                report.problem(mediaRoot == null ? "mediaRoot" : mediaRoot.toString(), exception);
            }
            return new Result(report);
        }
    }

    private static void visit(Path root, Path source, Path target, Report report,
                              StageObserver observer) {
        try {
            checkPath(root, source);
            checkPath(root, target);
            BasicFileAttributes before = attributes(source);
            if (before == null) throw new IOException("Source disappeared");
            if (before.isDirectory()) {
                ensureDirectory(root, target, report);
                List<Path> children = new ArrayList<>();
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(source)) {
                    for (Path child : stream) children.add(child);
                }
                children.sort(Comparator.comparing(path -> path.getFileName().toString()));
                for (Path child : children) {
                    visit(root, child, target.resolve(child.getFileName()), report, observer);
                }
            } else if (before.isRegularFile()) {
                copyMissing(root, source, target, before, report, observer);
            } else {
                throw new UnsafePath("Source is neither a directory nor a regular file");
            }
        } catch (IOException | RuntimeException exception) {
            report.problem(source.toString(), exception);
        }
    }

    private static void copyMissing(Path root, Path source, Path target,
                                    BasicFileAttributes before, Report report,
                                    StageObserver observer) throws IOException {
        if (existingTarget(root, target, report)) return;
        Path staged = target.getParent().resolve(".yoo-migrate-" + UUID.randomUUID() + ".tmp");
        BasicFileAttributes stagedIdentity = null;
        BasicFileAttributes targetIdentity = null;
        boolean published = false;
        try {
            checkPath(root, staged);
            try (FileChannel output = FileChannel.open(staged, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                stagedIdentity = attributes(staged);
                copyBytes(root, source, output);
            }
            observer.staged(source, staged, target);
            checkPath(root, source);
            if (!sameSource(before, attributes(source)) || !sameBytes(root, source, staged)) {
                throw new IOException("Source changed while staging; import deferred");
            }
            // CREATE_NEW, rather than rename/REPLACE_EXISTING, protects files created by users
            // even after the preceding existence check. Staged and final bytes are both verified.
            checkPath(root, target);
            try (FileChannel output = FileChannel.open(target, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                targetIdentity = attributes(target);
                copyBytes(root, staged, output);
            } catch (FileAlreadyExistsException exception) {
                if (existingTarget(root, target, report)) return;
                throw exception;
            }
            observer.published(source, staged, target);
            checkPath(root, target);
            if (!sameIdentity(targetIdentity, attributes(target))
                    || !sameBytes(root, staged, target) || !sameBytes(root, source, target)
                    || !sameSource(before, attributes(source))) {
                throw new IOException("Published bytes or source identity changed");
            }
            published = true;
            report.copiedFiles++;
            report.copiedBytes += before.size();
        } finally {
            if (!published && targetIdentity != null) {
                removeOwned(root, target, targetIdentity, report);
            }
            if (stagedIdentity != null) removeOwned(root, staged, stagedIdentity, report);
        }
    }

    private static boolean existingTarget(Path root, Path target, Report report) throws IOException {
        checkPath(root, target);
        BasicFileAttributes existing = attributes(target);
        if (existing == null) return false;
        if (!existing.isRegularFile()) throw new Conflict("File target has an incompatible type");
        report.existingFiles++;
        return true;
    }

    private static void copyBytes(Path root, Path source, FileChannel output) throws IOException {
        checkPath(root, source);
        try (InputStream input = Files.newInputStream(source, StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = new byte[64 * 1024];
            int count;
            while ((count = input.read(bytes)) != -1) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes, 0, count);
                while (buffer.hasRemaining()) output.write(buffer);
            }
        }
        output.force(true);
    }

    private static boolean sameBytes(Path root, Path first, Path second) throws IOException {
        checkPath(root, first);
        checkPath(root, second);
        try (InputStream left = Files.newInputStream(first, StandardOpenOption.READ,
                     LinkOption.NOFOLLOW_LINKS);
             InputStream right = Files.newInputStream(second, StandardOpenOption.READ,
                     LinkOption.NOFOLLOW_LINKS)) {
            byte[] a = new byte[64 * 1024];
            byte[] b = new byte[a.length];
            int count;
            do {
                count = readBlock(left, a);
                if (count != readBlock(right, b)) return false;
                if (count > 0 && !Arrays.equals(a, b)) return false;
            } while (count == a.length);
            return true;
        }
    }

    private static int readBlock(InputStream input, byte[] bytes) throws IOException {
        Arrays.fill(bytes, (byte) 0);
        int count = 0;
        while (count < bytes.length) {
            int read = input.read(bytes, count, bytes.length - count);
            if (read == -1) break;
            count += read;
        }
        return count;
    }

    private static boolean sameSource(BasicFileAttributes first, BasicFileAttributes second) {
        return sameIdentity(first, second) && second.isRegularFile()
                && first.size() == second.size()
                && first.lastModifiedTime().equals(second.lastModifiedTime());
    }

    private static boolean sameIdentity(BasicFileAttributes first, BasicFileAttributes second) {
        if (first == null || second == null) return false;
        Object key = first.fileKey();
        return key != null ? key.equals(second.fileKey())
                : second.fileKey() == null && first.creationTime().equals(second.creationTime());
    }

    private static void removeOwned(Path root, Path path, BasicFileAttributes identity, Report report) {
        try {
            checkPath(root, path);
            BasicFileAttributes current = attributes(path);
            if (current == null) return;
            if (!current.isRegularFile() || !sameIdentity(identity, current)) {
                throw new UnsafePath("Temporary/pending file identity changed; cleanup skipped");
            }
            Files.delete(path);
        } catch (IOException | RuntimeException exception) {
            report.failures++;
            report.problems.add(new Problem("CLEANUP_FAILED", path.toString(), exception.toString()));
        }
    }

    private static void ensureDirectory(Path root, Path path, Report report) throws IOException {
        checkPath(root, path);
        BasicFileAttributes existing = attributes(path);
        if (existing != null) {
            if (!existing.isDirectory()) throw new Conflict("Directory target has an incompatible type");
            return;
        }
        if (!path.equals(root)) ensureDirectory(root, path.getParent(), report);
        checkPath(root, path);
        try {
            Files.createDirectory(path);
            report.createdDirectories++;
        } catch (FileAlreadyExistsException exception) {
            checkPath(root, path);
            if (!Files.isDirectory(path, NO_LINKS)) throw new Conflict("Directory creation conflict");
        }
    }

    /** Reject traversal before normalization, plus every existing symlink in the full chain. */
    private static void checkPath(Path root, Path path) throws IOException {
        if (!path.isAbsolute() || !path.startsWith(root)) throw new UnsafePath("Path escapes mediaRoot");
        Path cursor = path.getRoot();
        for (Path component : path) {
            String name = component.toString();
            if (name.equals("..") || name.equals(".")) throw new UnsafePath("Path traversal component");
            cursor = cursor.resolve(component);
            BasicFileAttributes attributes = attributes(cursor);
            if (attributes != null && attributes.isSymbolicLink()) {
                throw new UnsafePath("Symbolic link: " + cursor);
            }
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, NO_LINKS);
        } catch (NoSuchFileException exception) {
            return null;
        }
    }

    private static final class UnsafePath extends IOException {
        UnsafePath(String message) { super(message); }
    }

    private static final class Conflict extends IOException {
        Conflict(String message) { super(message); }
    }

    public static final class Problem {
        public final String kind;
        public final String path;
        public final String message;
        private Problem(String kind, String path, String message) {
            this.kind = kind;
            this.path = path;
            this.message = message;
        }
        @Override public String toString() { return kind + ": " + path + ": " + message; }
    }

    public static final class Result {
        public final int copiedFiles;
        public final long copiedBytes;
        public final int existingFiles;
        public final int createdDirectories;
        public final int skippedUnsafe;
        public final int conflicts;
        public final int failures;
        public final List<Problem> problems;
        private Result(Report report) {
            copiedFiles = report.copiedFiles;
            copiedBytes = report.copiedBytes;
            existingFiles = report.existingFiles;
            createdDirectories = report.createdDirectories;
            skippedUnsafe = report.skippedUnsafe;
            conflicts = report.conflicts;
            failures = report.failures;
            problems = Collections.unmodifiableList(new ArrayList<>(report.problems));
        }
        public boolean hasProblems() { return !problems.isEmpty(); }
        @Override public String toString() {
            return "copied=" + copiedFiles + " bytes=" + copiedBytes + " existing=" + existingFiles
                    + " dirs=" + createdDirectories + " unsafe=" + skippedUnsafe
                    + " conflicts=" + conflicts + " failures=" + failures;
        }
    }

    private static final class Report {
        int copiedFiles, existingFiles, createdDirectories, skippedUnsafe, conflicts, failures;
        long copiedBytes;
        final List<Problem> problems = new ArrayList<>();
        void problem(String path, Exception exception) {
            String kind;
            if (exception instanceof UnsafePath) { skippedUnsafe++; kind = "UNSAFE_PATH"; }
            else if (exception instanceof Conflict) { conflicts++; kind = "CONFLICT"; }
            else { failures++; kind = "IO_FAILURE"; }
            problems.add(new Problem(kind, path, exception.toString()));
        }
    }
}
