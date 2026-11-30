#!/usr/bin/env python3
"""Standalone Java regression suite for PluginDataPathCompat.

Compiles the production helper and synthetic temporary-directory fixtures only.
It does not inspect, run, or modify installed plugins or their data.
"""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
PRODUCTION = ROOT / 'app/src/main/java/bshrs/PluginDataPathCompat.java'

TEST_SOURCE = r'''package bshrs;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class PluginDataPathCompatTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        absentDataIsNoOp();
        uniqueLegacyChildMapsAllFileConstructorsWithoutWrites();
        frozenAliasAllowsLaterEmptyExactDirectoryThenRejectsConflict();
        exactNonEmptyWinsWhenLegacyIsEmpty();
        bothNonEmptyIsConflictAndNoOp();
        emptyExactMayUseNonEmptyLegacy();
        multipleCaseVariantsAreAmbiguous();
        symlinkRootsFailClosed();
        symlinkSubpathAndTraversalAreNotMapped();
        unrelatedAndUnsupportedConstructorsAreUnchanged();
        System.out.println("PluginDataPathCompat PASS: " + checks + " assertions");
    }

    private static void absentDataIsNoOp() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-none-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            eq("NONE", compat.status(), "absent data status");
            Object[] args = {plugin.resolve("data/FixtureBot/a.json").toString()};
            same(args, compat.fileConstructorArguments(args), "absent data keeps arguments");
            eq(0L, countChildren(plugin), "inspect created no data directory");
        } finally { removeTree(root); }
    }

    private static void uniqueLegacyChildMapsAllFileConstructorsWithoutWrites() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-alias-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Path alias = Files.createDirectories(plugin.resolve("data/fixturebot"));
            Files.writeString(alias.resolve("marker"), "fixture-only");
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            eq("ALIAS", compat.status(), "unique lowercase sibling");
            Path requested = plugin.resolve("data/FixtureBot");

            mapSingle(compat, requested.resolve("one.json").toString(),
                    alias.resolve("one.json"), root);
            mapWithStringParent(compat, requested.toString(), "child.json",
                    alias.resolve("child.json"), root);
            mapWithFileParent(compat, requested.toFile(), "file-parent.json",
                    alias.resolve("file-parent.json"), root);
            eq("fixturebot", alias.getFileName().toString(), "use real sibling spelling");
        } finally { removeTree(root); }
    }

    private static void frozenAliasAllowsLaterEmptyExactDirectoryThenRejectsConflict() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-frozen-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Path alias = Files.createDirectories(plugin.resolve("data/fixturebot"));
            Files.writeString(alias.resolve("legacy.json"), "legacy");
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            Path exact = Files.createDirectory(plugin.resolve("data/FixtureBot"));
            eq("ALIAS", compat.status(), "empty exact root preserves frozen alias");
            mapSingle(compat, exact.resolve("new.json").toString(), alias.resolve("new.json"), root);
            Files.writeString(exact.resolve("new.json"), "exact");
            eq("CONFLICT", compat.status(), "new exact data disables alias");
            Object[] args = {exact.resolve("later.json").toString()};
            same(args, compat.fileConstructorArguments(args), "conflict keeps exact path");
        } finally { removeTree(root); }
    }

    private static void exactNonEmptyWinsWhenLegacyIsEmpty() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-exact-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Path exact = Files.createDirectories(plugin.resolve("data/FixtureBot"));
            Path legacy = Files.createDirectories(plugin.resolve("data/fixturebot"));
            Files.writeString(exact.resolve("current.json"), "current");
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            eq("EXACT", compat.status(), "nonempty exact root wins");
            Object[] args = {exact.resolve("next.json").toString()};
            same(args, compat.fileConstructorArguments(args), "exact path remains untouched");
            eq(0L, countChildren(legacy), "legacy directory remains unchanged");
        } finally { removeTree(root); }
    }

    private static void bothNonEmptyIsConflictAndNoOp() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-conflict-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Path exact = Files.createDirectories(plugin.resolve("data/FixtureBot"));
            Path legacy = Files.createDirectories(plugin.resolve("data/fixturebot"));
            Files.writeString(exact.resolve("current.json"), "current");
            Files.writeString(legacy.resolve("legacy.json"), "legacy");
            String before = treeDigest(plugin);
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            eq("CONFLICT", compat.status(), "both roots populated");
            Object[] args = {exact.resolve("next.json").toString()};
            same(args, compat.fileConstructorArguments(args), "conflict does not redirect");
            eq(before, treeDigest(plugin), "conflict inspection made no disk changes");
        } finally { removeTree(root); }
    }

    private static void emptyExactMayUseNonEmptyLegacy() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-empty-exact-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Path exact = Files.createDirectories(plugin.resolve("data/FixtureBot"));
            Path legacy = Files.createDirectories(plugin.resolve("data/fixturebot"));
            Files.writeString(legacy.resolve("saved.json"), "legacy");
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            eq("ALIAS", compat.status(), "empty exact permits unique legacy alias");
            mapSingle(compat, exact.resolve("next.json").toString(), legacy.resolve("next.json"), root);
        } finally { removeTree(root); }
    }

    private static void multipleCaseVariantsAreAmbiguous() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-ambiguous-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Files.createDirectories(plugin.resolve("data/fixturebot"));
            Files.createDirectories(plugin.resolve("data/FIXTUREBOT"));
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            eq("AMBIGUOUS", compat.status(), "multiple case-insensitive children");
            Object[] args = {plugin.resolve("data/FixtureBot/a.json").toString()};
            same(args, compat.fileConstructorArguments(args), "ambiguous roots are not redirected");
        } finally { removeTree(root); }
    }

    private static void symlinkRootsFailClosed() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-links-");
        try {
            Path outside = Files.createDirectory(root.resolve("outside"));
            Path plugin1 = Files.createDirectory(root.resolve("DataLink"));
            Files.createSymbolicLink(plugin1.resolve("data"), outside);
            eq("UNSAFE",
                    PluginDataPathCompat.inspect(plugin1.toFile()).status(), "symlink data parent");

            Path plugin2 = Files.createDirectory(root.resolve("LegacyLink"));
            Path data2 = Files.createDirectory(plugin2.resolve("data"));
            Files.createSymbolicLink(data2.resolve("legacylink"), outside);
            eq("UNSAFE",
                    PluginDataPathCompat.inspect(plugin2.toFile()).status(), "symlink legacy child");

            Path plugin3 = Files.createDirectory(root.resolve("ExactLink"));
            Path data3 = Files.createDirectory(plugin3.resolve("data"));
            Files.createSymbolicLink(data3.resolve("ExactLink"), outside);
            eq("UNSAFE",
                    PluginDataPathCompat.inspect(plugin3.toFile()).status(), "symlink exact root");
        } finally { removeTree(root); }
    }

    private static void symlinkSubpathAndTraversalAreNotMapped() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-subpath-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Path alias = Files.createDirectories(plugin.resolve("data/fixturebot"));
            Path outside = Files.createDirectory(root.resolve("outside"));
            Files.createSymbolicLink(alias.resolve("link"), outside);
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            eq("ALIAS", compat.status(), "safe root with symlink descendant");
            Object[] symlink = {plugin.resolve("data/FixtureBot/link/escaped.json").toString()};
            same(symlink, compat.fileConstructorArguments(symlink), "subpath symlink is not mapped");
            Object[] traversal = {plugin.resolve("data/FixtureBot").toString(), "../fixturebot/escaped.json"};
            same(traversal, compat.fileConstructorArguments(traversal), "dot-dot is not mapped");
            Object[] normalizedEscape = {plugin.resolve("data/FixtureBot/../fixturebot/escaped.json").toString()};
            same(normalizedEscape, compat.fileConstructorArguments(normalizedEscape), "normalized traversal is not mapped");
        } finally { removeTree(root); }
    }

    private static void unrelatedAndUnsupportedConstructorsAreUnchanged() throws Exception {
        Path root = Files.createTempDirectory("plugin-data-unrelated-");
        try {
            Path plugin = Files.createDirectory(root.resolve("FixtureBot"));
            Files.createDirectories(plugin.resolve("data/fixturebot"));
            PluginDataPathCompat compat = PluginDataPathCompat.inspect(plugin.toFile());
            Object[] unrelated = {root.resolve("elsewhere/file.json").toString()};
            same(unrelated, compat.fileConstructorArguments(unrelated), "unrelated path");
            Object[] uri = {java.net.URI.create("file:/tmp/example")};
            same(uri, compat.fileConstructorArguments(uri), "URI constructor arguments");
            Object[] nullArgs = null;
            same(nullArgs, compat.fileConstructorArguments(nullArgs), "null argument list");
        } finally { removeTree(root); }
    }

    private static void mapSingle(PluginDataPathCompat compat, String path, Path expected,
                                  Path fixtureRoot) throws Exception {
        String before = treeDigest(fixtureRoot);
        Object[] args = {path};
        Object[] converted = compat.fileConstructorArguments(args);
        check(converted != args, "File(String) was redirected");
        eq(1, converted.length, "File(String) retains constructor arity");
        eq(expected.toAbsolutePath().normalize().toString(), converted[0], "mapped File(String) path");
        eq(before, treeDigest(fixtureRoot), "File(String) mapping performed no file writes");
    }

    private static void mapWithStringParent(PluginDataPathCompat compat, String parent,
                                            String child, Path expected, Path fixtureRoot) throws Exception {
        String before = treeDigest(fixtureRoot);
        Object[] args = {parent, child};
        Object[] converted = compat.fileConstructorArguments(args);
        check(converted != args, "File(String,String) was redirected");
        eq(1, converted.length, "File(String,String) normalizes to String path");
        eq(expected.toAbsolutePath().normalize().toString(), converted[0], "mapped File(String,String) path");
        eq(before, treeDigest(fixtureRoot), "File(String,String) mapping performed no file writes");
    }

    private static void mapWithFileParent(PluginDataPathCompat compat, File parent,
                                          String child, Path expected, Path fixtureRoot) throws Exception {
        String before = treeDigest(fixtureRoot);
        Object[] args = {parent, child};
        Object[] converted = compat.fileConstructorArguments(args);
        check(converted != args, "File(File,String) was redirected");
        eq(1, converted.length, "File(File,String) normalizes to String path");
        eq(expected.toAbsolutePath().normalize().toString(), converted[0], "mapped File(File,String) path");
        eq(before, treeDigest(fixtureRoot), "File(File,String) mapping performed no file writes");
    }

    private static long countChildren(Path path) throws Exception {
        if (!Files.isDirectory(path)) return 0;
        try (var entries = Files.list(path)) { return entries.count(); }
    }

    private static String treeDigest(Path root) throws Exception {
        List<String> rows = new ArrayList<>();
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.comparing(Path::toString)).toList()) {
                String relative = root.relativize(path).toString();
                if (Files.isSymbolicLink(path)) rows.add(relative + " -> " + Files.readSymbolicLink(path));
                else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    rows.add(relative + " = " + java.util.HexFormat.of().formatHex(Files.readAllBytes(path)));
                else rows.add(relative + "/");
            }
        }
        return String.join("\n", rows);
    }

    private static void removeTree(Path root) throws Exception {
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void same(Object expected, Object actual, String message) {
        check(expected == actual, message);
    }

    private static void eq(Object expected, Object actual, String message) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual))
            throw new AssertionError(message + ": expected=" + expected + ", actual=" + actual);
    }
}
'''


def main():
    if not PRODUCTION.is_file():
        raise SystemExit(f'Missing production helper: {PRODUCTION}')
    javac = os.environ.get('JAVAC', 'javac')
    java = os.environ.get('JAVA', 'java')
    with tempfile.TemporaryDirectory(prefix='plugin-data-path-tests-') as temporary:
        temp = Path(temporary)
        test = temp / 'PluginDataPathCompatTest.java'
        test.write_text(TEST_SOURCE, encoding='utf-8')
        classes = temp / 'classes'
        classes.mkdir()
        subprocess.run([javac, '--release', '17', '-encoding', 'UTF-8', '-d', str(classes),
                        str(PRODUCTION), str(test)], check=True)
        subprocess.run([java, '-cp', str(classes), 'bshrs.PluginDataPathCompatTest'], check=True)


if __name__ == '__main__':
    main()
