package plugincompat;

import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import dev.yoo.hooks.items.script.engine.RustScriptSnapshot;
import dev.yoo.hooks.items.script.engine.ScriptPluginEnvironment;
import me.yun.bsh.rust.BshEngine;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.crypto.spec.SecretKeySpec;

public final class RuntimeCompatibilityTest {
    private static final SecretKeySpec KEY = new SecretKeySpec(new byte[16], "AES");
    private static final String OLD = "h.Hchat.hooks.api.model.CompatibilityFixture";
    private static final String CURRENT = "dev.yoo.hooks.api.model.CompatibilityFixture";

    private static final class Environment implements AutoCloseable {
        final Path root = Files.createTempDirectory("plugin-compat-data-");
        final File scripts = Files.createDirectories(root.resolve("scripts")).toFile();
        final File plugin = Files.createDirectories(root.resolve("scripts/Fixture")).toFile();
        final File cache = Files.createDirectories(root.resolve("Cache")).toFile();
        final RustScriptInterpreter interpreter = new RustScriptInterpreter();
        Environment() throws Exception {
            ScriptPluginEnvironment.bindDirectories(interpreter, scripts, plugin, cache);
            interpreter.set("bsh.cwd", plugin.getAbsolutePath());
        }
        public void close() throws Exception {
            interpreter.close();
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    if (!p.toAbsolutePath().normalize().startsWith(root)) throw new AssertionError("Fixture escape");
                    Files.delete(p);
                }
            }
        }
    }

    @Test public void directoryVariablesRemainStringsAndTrueFilesAreAvailable() throws Exception {
        try (Environment e = new Environment()) {
            for (String name : new String[]{"pluginDir", "cacheDir", "scriptDir"}) {
                assertTrue(e.interpreter.get(name) instanceof String);
                assertTrue(e.interpreter.get(name + "File") instanceof File);
                assertEquals(e.interpreter.get(name), e.interpreter.get(name + "Path"));
            }
        }
    }
    @Test public void exactReportedGetAbsolutePathLineWorks() throws Exception {
        try (Environment e = new Environment()) {
            e.interpreter.eval("private final String JAVA_PATH = pluginDir.getAbsolutePath();");
            assertEquals(e.plugin.getAbsolutePath(), e.interpreter.get("JAVA_PATH"));
        }
    }
    @Test public void allDirectoryNamesOfferAbsoluteAndCanonicalFileMethods() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals(e.plugin.getCanonicalPath(), e.interpreter.eval("pluginDir.getCanonicalPath();"));
            assertEquals(e.cache.getAbsolutePath(), e.interpreter.eval("cacheDir.getAbsolutePath();"));
            assertEquals(e.scripts.getAbsolutePath(), e.interpreter.eval("scriptDir.getAbsolutePath();"));
        }
    }
    @Test public void stringsKeepTheirOwnMethodsAndIdentity() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals(Boolean.TRUE, e.interpreter.eval("pluginDir instanceof String;"));
            assertEquals(e.plugin.getAbsolutePath().length(), e.interpreter.eval("pluginDir.length();"));
            assertEquals(Boolean.TRUE, e.interpreter.eval("pluginDir.endsWith(\"Fixture\");"));
            assertEquals(e.plugin.getAbsolutePath(), e.interpreter.eval("pluginDir.toString();"));
        }
    }
    @Test public void actualFileAliasesKeepTypedFileUsage() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals(Boolean.TRUE, e.interpreter.eval("pluginDirFile instanceof java.io.File;"));
            assertEquals(e.plugin.getAbsolutePath(), e.interpreter.eval("File f = pluginDirFile; f.getAbsolutePath();"));
        }
    }
    @Test public void filePropertiesAndReturnObjectsCanChain() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals(e.plugin.getAbsolutePath(), e.interpreter.eval("pluginDir.absolutePath;"));
            assertEquals(e.scripts.getAbsolutePath(), e.interpreter.eval("pluginDir.getParentFile().getAbsolutePath();"));
        }
    }
    @Test public void pathFileQueriesListAndCreationRemainUsable() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals(Boolean.TRUE, e.interpreter.eval("pluginDir.exists() && pluginDir.isDirectory();"));
            assertEquals(0, e.interpreter.eval("pluginDir.listFiles().length;"));
            e.interpreter.set("newDirectory", e.plugin.toPath().resolve("child").toString());
            assertEquals(Boolean.TRUE, e.interpreter.eval("newDirectory.mkdirs();"));
            assertTrue(Files.isDirectory(e.plugin.toPath().resolve("child")));
        }
    }
    @Test public void filenameAndCanonicalArgumentsDoNotRequireSourceRewrite() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals("Fixture", e.interpreter.eval("pluginDir.getName();"));
            assertEquals(e.plugin.toURI(), e.interpreter.eval("pluginDir.toURI();"));
        }
    }
    @Test public void relativeNonPathStringDoesNotGainFileMethods() throws Exception {
        try (Environment e = new Environment()) {
            try { e.interpreter.eval("\"not-a-directory\".getAbsolutePath();"); fail("Expected strict relative String failure"); }
            catch (RuntimeException expected) { assertTrue(expected.getMessage().contains("getAbsolutePath")); }
        }
    }
    @Test public void rawEngineRemainsStrictWithoutOptIn() throws Exception {
        try (BshEngine raw = new BshEngine()) {
            raw.setVariable("pluginDir", "/tmp/fixture");
            try { raw.evalValue("pluginDir.getAbsolutePath();"); fail("No global String monkeypatch"); }
            catch (RuntimeException expected) { assertTrue(expected.getMessage().contains("getAbsolutePath")); }
        }
    }
    @Test public void sourcedJavaUsesSameCompatibilityWithoutEditingFile() throws Exception {
        try (Environment e = new Environment()) {
            Path source = e.plugin.toPath().resolve("legacy.java");
            String text = "final String pathFromSource = pluginDir.getAbsolutePath(); pathFromSource;";
            Files.writeString(source, text);
            assertEquals(e.plugin.getAbsolutePath(), e.interpreter.source("legacy.java"));
            assertEquals(text, Files.readString(source));
        }
    }
    @Test public void compileAndEvaluateSnapshotRetainsEnvironment() throws Exception {
        try (Environment e = new Environment()) {
            Path input = e.plugin.toPath().resolve("sample.java"), output = input.resolveSibling("sample.bshs");
            Files.writeString(input, "pluginDir.getAbsolutePath();");
            e.interpreter.compileSnapshot(input.toString(), output.toString(), KEY);
            assertEquals(e.plugin.getAbsolutePath(), e.interpreter.evalSnapshot(output.toString(), KEY));
        }
    }
    @Test public void oldRawAstDirectoryCallUsesTheSameBridge() throws Exception {
        try (Environment e = new Environment()) {
            byte[] snapshot = RustScriptSnapshot.encode(BshEngine.compileAst("pluginDir.getAbsolutePath();"), KEY);
            assertEquals(e.plugin.getAbsolutePath(), e.interpreter.evalSnapshot(snapshot, KEY));
        }
    }
    @Test public void snapshotStreamAndFileEntriesPreserveOldReservedBindings() throws Exception {
        try (Environment e = new Environment()) {
            e.interpreter.set("__yoo_runtime", "bound-host");
            byte[] snapshot = RustScriptSnapshot.encode(BshEngine.compileAst("__hchat_runtime;"), KEY);
            assertEquals("bound-host", e.interpreter.evalSnapshot(new ByteArrayInputStream(snapshot), KEY));
            Path file = e.plugin.toPath().resolve("old.bshs");Files.write(file, snapshot);
            assertEquals("bound-host", e.interpreter.evalSnapshot(file.toString(), KEY));
        }
    }
    @Test public void sourceUsesOldNamesAndLiteralsStayIntact() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals("mapped-class", e.interpreter.eval("import " + OLD + "; CompatibilityFixture.VALUE;"));
            assertEquals(OLD, e.interpreter.eval("\"" + OLD + "\";"));
        }
    }
    @Test public void stringClassForNameResolvesMappedClassAtReflectionBoundary() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals(CURRENT, e.interpreter.eval("Class.forName(\"" + OLD + "\").getName();"));
        }
    }
    @Test public void loaderStringLookupResolvesMappedClassAtReflectionBoundary() throws Exception {
        try (Environment e = new Environment()) {
            e.interpreter.set("classLoader", getClass().getClassLoader());
            assertEquals(CURRENT, e.interpreter.eval("classLoader.loadClass(\"" + OLD + "\").getName();"));
        }
    }
    @Test public void oldAstImportAndNestedResolutionAreAccepted() throws Exception {
        try (Environment e = new Environment()) {
            byte[] ast = BshEngine.compileAst("import " + OLD + "; CompatibilityFixture.VALUE;");
            assertEquals("mapped-class", e.interpreter.evalSnapshot(RustScriptSnapshot.encode(ast, KEY), KEY));
            assertEquals(42, e.interpreter.eval("Class.forName(\"" + OLD + "$Nested\").getField(\"VALUE\").getInt(null);"));
        }
    }
    @Test public void internalSetAndUnsetMaintainBothHostAliases() throws Exception {
        try (Environment e = new Environment()) {
            Object value = new Object();e.interpreter.set("__yoo_msg_info", value);
            assertSame(value, e.interpreter.get("__hchat_msg_info"));
            e.interpreter.unset("__hchat_msg_info");
            assertNull(e.interpreter.get("__yoo_msg_info"));assertNull(e.interpreter.get("__hchat_msg_info"));
        }
    }
    @Test public void twoPluginInterpretersKeepIndependentBindingsAndMethods() throws Exception {
        try (Environment first = new Environment(); Environment second = new Environment()) {
            first.interpreter.eval("String onLoad() { return pluginDir.getAbsolutePath(); }");
            second.interpreter.eval("String onLoad() { return pluginDir.getAbsolutePath(); }");
            assertEquals(first.plugin.getAbsolutePath(), first.interpreter.eval("onLoad();"));
            assertEquals(second.plugin.getAbsolutePath(), second.interpreter.eval("onLoad();"));
            first.interpreter.set("__yoo_runtime", "first");assertNull(second.interpreter.get("__hchat_runtime"));
        }
    }
    @Test public void callbackAndOverloadUseNativeInterpreterNotAMockEvaluator() throws Exception {
        try (Environment e = new Environment()) {
            e.interpreter.eval("int total = 0; java.util.function.Consumer callback = (value) -> { total = total + value; }; callback.accept(42);");
            assertEquals(42, e.interpreter.get("total"));
            e.interpreter.eval("String select(String x) { return \"string\"; } String select(File x) { return \"file\"; }");
            assertEquals("string", e.interpreter.eval("select(pluginDir);"));
            assertEquals("file", e.interpreter.eval("select(pluginDirFile);"));
        }
    }
    @Test public void encryptedSnapshotStillRequiresAuthenticity() throws Exception {
        try (Environment e = new Environment()) {
            byte[] snapshot = RustScriptSnapshot.encode(BshEngine.compileAst("pluginDir.getAbsolutePath();"), KEY);
            snapshot[snapshot.length-1] ^= 1;
            try { e.interpreter.evalSnapshot(snapshot, KEY);fail("Must reject invalid authentication"); }
            catch (java.io.IOException expected) { assertTrue(expected.getMessage().contains("认证")); }
        }
    }
    @Test public void missingClassAndUnknownClassicOwnerDoNotBecomeFakeClasses() throws Exception {
        try (Environment e = new Environment()) {
            for (String name : new String[]{"h.Hchat.does.not.Exist", "de.robv.android.xposed.DoesNotExist"}) {
                try { e.interpreter.eval("Class.forName(\""+name+"\");");fail("Missing class must fail"); }
                catch (RuntimeException expected) { assertNotNull(expected.getMessage()); }
            }
        }
    }
    @Test public void closedInterpreterCannotExecuteCallbacksOrSetVariables() throws Exception {
        RustScriptInterpreter interpreter = new RustScriptInterpreter();interpreter.close();
        try { interpreter.eval("1+1;");fail("Closed interpreter"); } catch (IllegalStateException expected) { }
        try { interpreter.set("__yoo_msg_info", new Object());fail("Closed binding"); } catch (IllegalStateException expected) { }
    }
}
