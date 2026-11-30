package bshrs;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Per-interpreter compatibility for WA plugins that build data paths from
 * {@code pluginDir/data/pluginId}. The plugin owner ID and pluginDir are never
 * changed; only a File constructor targeting that exact data root is redirected.
 *
 * <p>The decision is made once by {@link #inspect(File)}. An alias is used only
 * for one safe case-insensitive sibling when the exact owner directory is absent
 * or empty. No directory is created, copied, merged, renamed, or deleted here.
 */
public final class PluginDataPathCompat {
    private enum Status {
        NONE,
        EXACT,
        ALIAS,
        CONFLICT,
        AMBIGUOUS,
        UNSAFE
    }

    private static final LinkOption[] NO_FOLLOW = {LinkOption.NOFOLLOW_LINKS};

    private final Path pluginRoot;
    private final Path dataRoot;
    private final Path requestedRoot;
    private final Path aliasRoot;
    private final Object dataFileKey;
    private final Object aliasFileKey;
    private final Status initialStatus;

    private PluginDataPathCompat(Path pluginRoot, Path dataRoot, Path requestedRoot,
                                 Path aliasRoot, Object dataFileKey, Object aliasFileKey,
                                 Status initialStatus) {
        this.pluginRoot = pluginRoot;
        this.dataRoot = dataRoot;
        this.requestedRoot = requestedRoot;
        this.aliasRoot = aliasRoot;
        this.dataFileKey = dataFileKey;
        this.aliasFileKey = aliasFileKey;
        this.initialStatus = initialStatus;
    }

    /** Inspect only direct directory metadata; never reads files beneath a data directory. */
    public static PluginDataPathCompat inspect(File pluginDir) {
        if (pluginDir == null) return empty(Status.UNSAFE);
        try {
            Path plugin = pluginDir.toPath().toAbsolutePath().normalize();
            String owner = plugin.getFileName() == null ? "" : plugin.getFileName().toString();
            if (owner.isEmpty() || owner.equals(".") || owner.equals("..")
                    || owner.indexOf('/') >= 0 || owner.indexOf('\\') >= 0
                    || !isRealDirectory(plugin)) {
                return empty(Status.UNSAFE);
            }

            Path data = plugin.resolve("data");
            Path exact = data.resolve(owner);
            if (!Files.exists(data, LinkOption.NOFOLLOW_LINKS)) {
                return new PluginDataPathCompat(plugin, data, exact, null, null, null, Status.NONE);
            }
            if (!isRealDirectory(data)) {
                return new PluginDataPathCompat(plugin, data, exact, null, null, null, Status.UNSAFE);
            }

            boolean exactExists = Files.exists(exact, LinkOption.NOFOLLOW_LINKS);
            if (exactExists && !isRealDirectory(exact)) {
                return new PluginDataPathCompat(plugin, data, exact, null, fileKey(data), null, Status.UNSAFE);
            }

            List<Path> candidates = new ArrayList<>();
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(data)) {
                for (Path entry : entries) {
                    String name = entry.getFileName().toString();
                    if (!name.equalsIgnoreCase(owner)) continue;
                    if (sameFile(entry, exact)) continue;
                    if (!isRealDirectory(entry) || !isDirectChild(data, entry)) {
                        return new PluginDataPathCompat(plugin, data, exact, null,
                                fileKey(data), null, Status.UNSAFE);
                    }
                    candidates.add(entry.toAbsolutePath().normalize());
                }
            }

            if (candidates.size() > 1) {
                return new PluginDataPathCompat(plugin, data, exact, null,
                        fileKey(data), null, Status.AMBIGUOUS);
            }
            if (candidates.isEmpty()) {
                Status status = exactExists ? Status.EXACT : Status.NONE;
                return new PluginDataPathCompat(plugin, data, exact, null,
                        fileKey(data), null, status);
            }

            Path candidate = candidates.get(0);
            boolean exactNonEmpty = exactExists && !isEmptyDirectory(exact);
            boolean candidateNonEmpty = !isEmptyDirectory(candidate);
            if (exactNonEmpty && candidateNonEmpty) {
                return new PluginDataPathCompat(plugin, data, exact, null,
                        fileKey(data), null, Status.CONFLICT);
            }
            if (exactNonEmpty) {
                return new PluginDataPathCompat(plugin, data, exact, null,
                        fileKey(data), null, Status.EXACT);
            }
            return new PluginDataPathCompat(plugin, data, exact, candidate,
                    fileKey(data), fileKey(candidate), Status.ALIAS);
        } catch (IOException | RuntimeException error) {
            return empty(Status.UNSAFE);
        }
    }

    /** Current decision; an alias is revalidated against symlinks and new exact data. */
    public String status() {
        if (initialStatus != Status.ALIAS) return initialStatus.name();
        return (aliasIsSafe(aliasRoot) ? Status.ALIAS : liveAliasFailure()).name();
    }

    /**
     * Adjust arguments immediately before selecting/invoking a java.io.File
     * constructor. Supports File(String), File(String,String), and
     * File(File,String). All other signatures and non-matching paths are unchanged.
     */
    public Object[] fileConstructorArguments(Object[] args) {
        if (args == null || initialStatus != Status.ALIAS || !Status.ALIAS.name().equals(status())) return args;
        try {
            File target = constructorTarget(args);
            if (target == null || hasDotDot(args)) return args;
            Path path = target.toPath().toAbsolutePath().normalize();
            if (!path.startsWith(requestedRoot)) return args;
            Path suffix = requestedRoot.relativize(path);
            Path mapped = aliasRoot.resolve(suffix).normalize();
            if (!mapped.startsWith(aliasRoot) || !aliasIsSafe(mapped)) return args;
            return new Object[]{mapped.toString()};
        } catch (RuntimeException error) {
            return args;
        }
    }

    private Status liveAliasFailure() {
        try {
            if (!isRealDirectory(dataRoot) || !sameFileKey(dataRoot, dataFileKey)
                    || !isRealDirectory(aliasRoot) || !isDirectChild(dataRoot, aliasRoot)
                    || !sameFileKey(aliasRoot, aliasFileKey)) return Status.UNSAFE;
            if (Files.exists(requestedRoot, LinkOption.NOFOLLOW_LINKS)) {
                if (!isRealDirectory(requestedRoot)) return Status.UNSAFE;
                if (!isEmptyDirectory(requestedRoot)) return Status.CONFLICT;
            }
        } catch (IOException | RuntimeException error) {
            return Status.UNSAFE;
        }
        return Status.UNSAFE;
    }

    private boolean aliasIsSafe(Path target) {
        try {
            if (initialStatus != Status.ALIAS
                    || !isRealDirectory(pluginRoot)
                    || !isRealDirectory(dataRoot)
                    || !sameFileKey(dataRoot, dataFileKey)
                    || !isRealDirectory(aliasRoot)
                    || !isDirectChild(dataRoot, aliasRoot)
                    || !sameFileKey(aliasRoot, aliasFileKey)) return false;

            if (Files.exists(requestedRoot, LinkOption.NOFOLLOW_LINKS)) {
                if (!isRealDirectory(requestedRoot) || !isEmptyDirectory(requestedRoot)) return false;
            }
            Path normalized = target.toAbsolutePath().normalize();
            if (!normalized.startsWith(aliasRoot)) return false;
            Path current = aliasRoot;
            Path suffix = aliasRoot.relativize(normalized);
            int index = 0;
            for (Path component : suffix) {
                current = current.resolve(component);
                index++;
                if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) continue;
                if (Files.isSymbolicLink(current)) return false;
                if (index < suffix.getNameCount() && !Files.isDirectory(current, NO_FOLLOW)) return false;
            }
            return true;
        } catch (IOException | RuntimeException error) {
            return false;
        }
    }

    private static File constructorTarget(Object[] args) {
        if (args.length == 1 && args[0] instanceof String) {
            return new File((String) args[0]);
        }
        if (args.length == 2 && args[1] instanceof String) {
            if (args[0] instanceof String) return new File((String) args[0], (String) args[1]);
            if (args[0] instanceof File) return new File((File) args[0], (String) args[1]);
        }
        return null;
    }

    private static boolean hasDotDot(Object[] args) {
        for (Object argument : args) {
            String path = argument instanceof File ? ((File) argument).getPath()
                    : argument instanceof String ? (String) argument : null;
            if (path == null) continue;
            for (String part : path.replace('\\', '/').split("/", -1)) {
                if (part.equals("..")) return true;
            }
        }
        return false;
    }

    private static boolean isRealDirectory(Path path) {
        return path != null && !Files.isSymbolicLink(path) && Files.isDirectory(path, NO_FOLLOW);
    }

    private static boolean isDirectChild(Path parent, Path child) throws IOException {
        if (parent == null || child == null || !isRealDirectory(parent) || Files.isSymbolicLink(child)) return false;
        File realParent = parent.toFile().getCanonicalFile();
        File realChild = child.toFile().getCanonicalFile();
        return Objects.equals(realParent, realChild.getParentFile());
    }

    private static boolean isEmptyDirectory(Path path) throws IOException {
        if (!isRealDirectory(path)) return false;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
            return !entries.iterator().hasNext();
        }
    }

    private static boolean sameFile(Path first, Path second) {
        if (first == null || second == null || !Files.exists(first, LinkOption.NOFOLLOW_LINKS)
                || !Files.exists(second, LinkOption.NOFOLLOW_LINKS)) return false;
        try {
            return Files.isSameFile(first, second);
        } catch (IOException | SecurityException error) {
            return false;
        }
    }

    private static Object fileKey(Path path) throws IOException {
        if (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return null;
        return Files.readAttributes(path, "basic:fileKey", LinkOption.NOFOLLOW_LINKS).get("fileKey");
    }

    private static boolean sameFileKey(Path path, Object expected) throws IOException {
        if (expected == null) return Files.exists(path, LinkOption.NOFOLLOW_LINKS);
        return Objects.equals(expected, fileKey(path));
    }

    private static PluginDataPathCompat empty(Status status) {
        return new PluginDataPathCompat(null, null, null, null, null, null, status);
    }
}
