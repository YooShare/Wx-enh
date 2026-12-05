package plugincompat;

import dev.yoo.compat.xposed.XC_MethodHook;
import dev.yoo.hooks.items.script.engine.RustScriptInterpreter;
import dev.yoo.hooks.items.script.engine.RustScriptSnapshot;
import dev.yoo.hooks.items.script.engine.ScriptPluginEnvironment;
import me.hd.wauxv.data.bean.MsgInfoBean;
import me.yun.bsh.rust.BshEngine;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.spec.SecretKeySpec;

/** Extra real-Rust contracts. All script text/data is synthetic; no installed plugin is opened. */
public final class RuntimeCompatibilityExtendedTest {
    private static final SecretKeySpec KEY = new SecretKeySpec(new byte[16], "AES");
    private static final String OLD = "h.Hchat.hooks.api.model.CompatibilityFixture";
    private static final String CURRENT = "dev.yoo.hooks.api.model.CompatibilityFixture";

    private static final class Environment implements AutoCloseable {
        final Path root = Files.createTempDirectory("plugin-compat-extended-");
        final File scripts = Files.createDirectories(root.resolve("scripts")).toFile();
        final File plugin = Files.createDirectories(root.resolve("scripts/Synthetic")).toFile();
        final File cache = Files.createDirectories(root.resolve("Cache")).toFile();
        final RustScriptInterpreter interpreter = new RustScriptInterpreter();
        Environment() throws Exception {
            ScriptPluginEnvironment.bindDirectories(interpreter, scripts, plugin, cache);
            interpreter.set("bsh.cwd", plugin.getAbsolutePath());
            interpreter.addClassLoader(RuntimeCompatibilityExtendedTest.class.getClassLoader());
        }
        Object oldSnapshot(String text) throws Exception {
            return interpreter.evalSnapshot(RustScriptSnapshot.encode(BshEngine.compileAst(text), KEY), KEY);
        }
        public void close() throws Exception {
            interpreter.close();
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    if (!path.toAbsolutePath().normalize().startsWith(root)) throw new AssertionError("Fixture escape");
                    Files.delete(path);
                }
            }
        }
    }

    @Test public void oldRawAstSuperclassUsesCanonicalBinaryNameForInheritedMethod() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals("mapped-instance", e.oldSnapshot(
                    "class LegacyChild extends " + OLD + " {} new LegacyChild().answer();"));
        }
    }

    @Test public void oldRawAstSuperclassAllowsARealGeneratedOverride() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals("legacy-override", e.oldSnapshot("class LegacyOverride extends " + OLD
                    + " { public String answer() { return \"legacy-override\"; } } new LegacyOverride().answer();"));
        }
    }

    @Test public void oldAstRenamedImportKeepsBothShortAliasesWithoutClobberingVariables() throws Exception {
        try (Environment e = new Environment()) {
            String oldOwner = "h.Hchat.preferences.HchatStorage";
            assertEquals("renamed-storage-fixture", e.oldSnapshot("import " + oldOwner
                    + "; new HchatStorage().answer();"));
            assertEquals("renamed-storage-fixture", e.interpreter.eval("new YooStorage().answer();"));
            Object sentinel = new Object();
            e.interpreter.set("HchatStorage", sentinel);
            e.oldSnapshot("import " + oldOwner + ";");
            assertSame(sentinel, e.interpreter.get("HchatStorage"));
        }
    }

    @Test public void nestedBinaryAndArrayClassNamesResolveAtTheReflectionBoundary() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals(CURRENT + "$Nested", e.interpreter.eval("Class.forName(\"" + OLD + "$Nested\").getName();"));
            assertEquals("[[L" + CURRENT + "$Nested;", e.interpreter.eval("Class.forName(\"[[L" + OLD + "$Nested;\").getName();"));
            assertEquals("[I", e.interpreter.eval("Class.forName(\"[I\").getName();"));
            assertEquals(OLD + "$Nested", e.interpreter.eval("\"" + OLD + "$Nested\";"));
        }
    }

    @Test public void stringFilePropertiesStayOptInAndStringLengthIsUnchanged() throws Exception {
        try (Environment e = new Environment(); BshEngine strict = new BshEngine()) {
            assertEquals(e.scripts.getAbsolutePath(), e.interpreter.eval("pluginDir.parentFile.absolutePath;"));
            assertEquals(2, e.interpreter.eval("\"你好\".length;"));
            assertEquals(e.plugin.getAbsolutePath().length(), e.interpreter.eval("pluginDir.length;"));
            strict.setVariable("pluginDir", e.plugin.getAbsolutePath());
            try { strict.evalValue("pluginDir.absolutePath;"); fail("Raw engine must not gain File properties"); }
            catch (RuntimeException expected) { assertTrue(expected.getMessage().contains("absolutePath")); }
            assertEquals(3, strict.evalValue("\"abc\".length;"));
        }
    }

    @Test public void anonymousTypedConsumerUsesObjectErasureAndRealJniCallback() throws Exception {
        try (Environment e = new Environment()) {
            Object sentinel = new Object();
            e.interpreter.set("callbackSentinel", sentinel);
            e.interpreter.eval("Object callbackSeen = null; java.util.function.Consumer callback = new java.util.function.Consumer() {"
                    + " public void accept(Object value) { callbackSeen = value; } };"
                    + "plugincompat.TemplateHostBoundary.deliver(callback, callbackSentinel);");
            assertSame(sentinel, e.interpreter.get("callbackSeen"));
        }
    }

    @Test public void classicAnonymousHookUsesActualParamBeforeAfterAndUnhookClasses() throws Exception {
        SyntheticHookHost.initialize();
        assertEquals(0, SyntheticHookHost.activeCount());
        try (Environment e = new Environment()) {
            e.interpreter.set("hookTarget", SyntheticHookHost.target());
            try {
                e.interpreter.eval("import de.robv.android.xposed.XC_MethodHook; import de.robv.android.xposed.XposedBridge;"
                        + "int beforeHits = 0; int afterHits = 0;"
                        + "XC_MethodHook callback = new XC_MethodHook() {"
                        + " protected void beforeHookedMethod(XC_MethodHook.MethodHookParam param) { beforeHits = beforeHits + 1; param.args[0] = Integer.valueOf(7); }"
                        + " protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) { afterHits = afterHits + 1; param.setResult(Integer.valueOf(23)); } };"
                        + "Object fixtureUnhook = XposedBridge.hookMethod(hookTarget, callback);");
                assertEquals(23, e.interpreter.eval("plugincompat.SyntheticHookHost.call(3);"));
                assertEquals(1, e.interpreter.get("beforeHits"));
                assertEquals(1, e.interpreter.get("afterHits"));
                Object handle = e.interpreter.get("fixtureUnhook");
                assertTrue(handle instanceof XC_MethodHook.Unhook);
                assertEquals(SyntheticHookHost.target(), ((XC_MethodHook.Unhook) handle).getHookedMethod());
                ((XC_MethodHook.Unhook) handle).unhook();
                assertEquals(6, e.interpreter.eval("plugincompat.SyntheticHookHost.call(3);"));
            } finally {
                Object handle = e.interpreter.get("fixtureUnhook");
                if (handle instanceof XC_MethodHook.Unhook) ((XC_MethodHook.Unhook) handle).unhook();
            }
        }
        assertEquals(0, SyntheticHookHost.activeCount());
    }

    @Test public void oldAstMethodReplacementUsesActualProductionReplacementSuperclass() throws Exception {
        SyntheticHookHost.initialize();
        assertEquals(0, SyntheticHookHost.activeCount());
        try (Environment e = new Environment()) {
            e.interpreter.set("hookTarget", SyntheticHookHost.target());
            try {
                e.oldSnapshot("class LegacyReplacement extends de.robv.android.xposed.XC_MethodReplacement {"
                        + " protected Object replaceHookedMethod(de.robv.android.xposed.XC_MethodHook.MethodHookParam param) { return Integer.valueOf(42); } }"
                        + "Object fixtureUnhook = de.robv.android.xposed.XposedBridge.hookMethod(hookTarget, new LegacyReplacement());");
                assertEquals(42, e.interpreter.eval("plugincompat.SyntheticHookHost.call(3);"));
                assertTrue(e.interpreter.get("fixtureUnhook") instanceof XC_MethodHook.Unhook);
            } finally {
                Object handle = e.interpreter.get("fixtureUnhook");
                if (handle instanceof XC_MethodHook.Unhook) ((XC_MethodHook.Unhook) handle).unhook();
            }
        }
        assertEquals(0, SyntheticHookHost.activeCount());
    }

    @Test public void wholeProductionTemplateBootstrapsAll282DeclarationsAndQuoteOverloads() throws Exception {
        String template = Files.readString(Path.of(requiredProperty("plugincompat.runtimeTemplate")));
        List<String> entries = Files.readAllLines(Path.of(requiredProperty("plugincompat.templateSignatures")));
        assertEquals("Do not delete a template method to make bootstrap pass", 282, entries.size());
        Set<String> expected = new HashSet<>(entries);
        try (Environment e = new Environment()) {
            TemplateHostBoundary boundary = new TemplateHostBoundary();
            e.interpreter.set("wa", boundary);
            e.interpreter.eval(template);
            Field field = RustScriptInterpreter.class.getDeclaredField("engine");
            field.setAccessible(true);
            BshEngine engine = (BshEngine) field.get(e.interpreter);
            Set<String> actual = new HashSet<>(Arrays.asList(engine.scriptMethods().split("\\n")));
            assertTrue("Every extracted declaration name/arity must be present", actual.containsAll(expected));
            e.interpreter.eval("sendQuoteMsg(\"room\", 7L, \"first\"); sendQuoteMsg(\"room\", \"second\", 8L);");
            assertEquals(Arrays.asList("room|7|first", "room|8|second"), boundary.quotes);
        }
    }

    @Test public void twelveProductionCallbackWrappersPreserveArgsReturnAndMethodDiscovery() throws Exception {
        Path directory = Path.of(requiredProperty("plugincompat.callbackWrappers"));
        List<String> callbacks = Files.readAllLines(directory.resolve("callbacks.txt"));
        assertEquals(12, callbacks.size());
        Pattern signature = Pattern.compile("^(void|boolean)\\s+([A-Za-z_][A-Za-z0-9_]*)\\(([^)]*)\\)");
        for (String callback : callbacks) {
            String wrapper = Files.readString(directory.resolve(callback + ".bsh"));
            Matcher matcher = signature.matcher(wrapper);
            assertTrue(callback, matcher.find());
            String parameters = matcher.group(3);
            List<String> names = new ArrayList<>();
            if (!parameters.isBlank()) {
                for (String parameter : parameters.split(",")) {
                    names.add(parameter.trim().substring(parameter.trim().lastIndexOf(' ') + 1));
                }
            }
            Object[] values = callbackArguments(callback);
            assertEquals(callback, names.size(), values.length);
            String returnType = matcher.group(1);
            String handler = "int callbackHits = 0; Object[] callbackArgs; " + returnType
                    + " fixtureHandler(" + parameters + ") { callbackHits = callbackHits + 1; callbackArgs = new Object[]{"
                    + String.join(",", names) + "}; " + (returnType.equals("boolean") ? "return true;" : "") + " }";
            try (Environment e = new Environment()) {
                e.interpreter.eval(handler);
                e.interpreter.eval(wrapper);
                assertTrue(callback, e.interpreter.methods().contains(callback));
                List<String> argumentNames = new ArrayList<>();
                for (int index = 0; index < values.length; index++) {
                    String name = "fixtureArg" + index;
                    e.interpreter.set(name, values[index]);
                    argumentNames.add(name);
                }
                Object result = e.interpreter.eval(callback + "(" + String.join(",", argumentNames) + ");");
                assertEquals(callback, 1, e.interpreter.get("callbackHits"));
                assertArrayEquals(callback, values, (Object[]) e.interpreter.get("callbackArgs"));
                if (returnType.equals("boolean")) assertEquals(callback, Boolean.TRUE, result);
            }
        }
    }

    @Test public void stringGetBytesUsesTypedByteArrayAndSelectsByteOverload() throws Exception {
        try (Environment e = new Environment()) {
            assertEquals("[B", e.interpreter.eval(
                    "plugincompat.TemplateHostBoundary.byteArrayClassName(\"用户提问🙂\".getBytes(\"UTF-8\"));"));
            assertEquals("用户提问🙂", e.interpreter.eval(
                    "plugincompat.TemplateHostBoundary.acceptBytes(\"用户提问🙂\".getBytes(\"UTF-8\"));"));
            assertEquals("bytes", e.interpreter.eval(
                    "plugincompat.TemplateHostBoundary.selectBytes(\"payload\".getBytes(\"UTF-8\"))[0];"));
            assertEquals("plain text", e.interpreter.eval(
                    "plugincompat.TemplateHostBoundary.acceptBytes(\"plain text\".getBytes());"));
        }
    }

    @Test public void javaThreadLambdaRetainsCapturedTalkerAndPromptAfterCallbackReturns() throws Exception {
        try (Environment e = new Environment()) {
            java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.atomic.AtomicReference<String> result =
                    new java.util.concurrent.atomic.AtomicReference<>();
            e.interpreter.set("diagnosticLatch", latch);
            e.interpreter.set("diagnosticResult", result);
            e.interpreter.eval(
                    "final String capturedTalker = \"synthetic-room\"; " +
                    "final String capturedPrompt = \"synthetic-query\"; " +
                    "new Thread(() -> { diagnosticResult.set(capturedTalker + \"|\" + capturedPrompt); " +
                    "diagnosticLatch.countDown(); }).start(); " +
                    "diagnosticLatch.await(5, java.util.concurrent.TimeUnit.SECONDS);"
            );
            assertEquals("The Java Thread lambda must run and retain callback locals after eval returns",
                    "synthetic-room|synthetic-query", result.get());
        }
    }

    private static String requiredProperty(String key) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) throw new AssertionError("Runner must provide " + key);
        return value;
    }
    private static Object[] callbackArguments(String callback) {
        switch (callback) {
            case "onLoad": case "onUnload": case "openSettings": return new Object[0];
            case "onClickSendBtn": case "onLongClickSendBtn": return new Object[]{"synthetic text"};
            case "onHandleMsg": return new Object[]{new MsgInfoBean()};
            case "onProtobufPacket": return new Object[]{new Object()};
            case "onImageDownload": case "onVideoDownload": case "onFinderMediaDownload":
                return new Object[]{new MsgInfoBean(), "/tmp/synthetic-media", "fixture-room", "fixture-sender"};
            case "onMemberChange": return new Object[]{"join", "fixture-room", "fixture-user", "Fixture User"};
            case "onNewFriend": return new Object[]{"fixture-user", "fixture-ticket", 17};
            default: throw new AssertionError("Unknown extracted callback: " + callback);
        }
    }
}
