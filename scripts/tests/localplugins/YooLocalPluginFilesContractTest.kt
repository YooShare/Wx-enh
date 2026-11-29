package dev.yoo.hooks.items.script

import android.content.Context
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Runs only against temporary JVM host fixtures; no interpreter is present. */
class YooLocalPluginFilesContractTest {
    private lateinit var root: File
    private lateinit var context: Context
    private lateinit var source: File

    @Before fun prepare() {
        root = Files.createTempDirectory("wxenh-local-plugin-").toFile()
        context = Context(root)
        source = File(File(root, "fixture").apply { mkdirs() }, "main.java")
        source.writeText("// Chinese 文本 and emoji 🎵\nvoid onLoad() {}\n")
        ScriptPluginRuntime.reset()
    }

    @After fun cleanup() { root.deleteRecursively() }

    @Test fun onlyLocalCapabilitiesAreEnabled() {
        assertTrue(YooLocalPluginPolicy.LOCAL_PLUGINS_ENABLED)
        assertFalse(YooLocalPluginPolicy.AGENT_ENABLED)
        assertFalse(YooLocalPluginPolicy.ONLINE_PLUGINS_ENABLED)
        assertFalse(YooLocalPluginPolicy.MODULE_UPDATES_ENABLED)
        assertTrue(runCatching { YooLocalPluginPolicy.requireAgent() }.isFailure)
        assertTrue(runCatching { YooLocalPluginPolicy.requireOnlinePlugins() }.isFailure)
        assertTrue(runCatching { YooLocalPluginPolicy.requireModuleUpdates() }.isFailure)
    }

    @Test fun readReturnsExactUtf8WithoutRunningOrStoppingAnything() {
        val result = YooLocalPluginFiles.readSource(context, "fixture").getOrThrow()
        assertEquals(source.readText(), result.text)
        assertEquals(source.canonicalPath, result.canonicalPath)
        assertEquals(64, result.sha256.length)
        assertEquals(0, ScriptPluginRuntime.disableCalls)
        assertEquals(0, ScriptPluginRuntime.reloadCalls)
    }

    @Test fun savingStopsPluginOnceAndNeverLoadsNewCode() {
        val before = YooLocalPluginFiles.readSource(context, "fixture").getOrThrow()
        val text = "// save only; preserved as data\nvoid onLoad() { throw new RuntimeException(); }\n"
        YooLocalPluginFiles.saveSource(context, before, text).getOrThrow()
        assertEquals(text, source.readText())
        assertEquals(1, ScriptPluginRuntime.disableCalls)
        assertFalse(ScriptPluginRuntime.enabled)
        assertEquals(0, ScriptPluginRuntime.reloadCalls)
        assertEquals(1, ScriptPluginRuntime.observerRefreshCalls)
        assertEquals(listOf("main.java"), source.parentFile.list()!!.toList())
    }

    @Test fun concurrentExternalChangeIsPreservedWithoutStopping() {
        val before = YooLocalPluginFiles.readSource(context, "fixture").getOrThrow()
        source.writeText("// external edit\n")
        assertTrue(YooLocalPluginFiles.saveSource(context, before, "// editor edit").isFailure)
        assertEquals("// external edit\n", source.readText())
        assertEquals(0, ScriptPluginRuntime.disableCalls)
    }

    @Test fun stoppingFailurePreservesOriginalSource() {
        val before = YooLocalPluginFiles.readSource(context, "fixture").getOrThrow()
        ScriptPluginRuntime.disableFailure = IllegalStateException("fixture stop failure")
        assertTrue(YooLocalPluginFiles.saveSource(context, before, "// editor edit").isFailure)
        assertEquals(before.text, source.readText())
        assertEquals(0, ScriptPluginRuntime.observerRefreshCalls)
    }

    @Test fun unsafeIdsAndSymlinksRemainOutsideEditor() {
        for (id in listOf("..", "../fixture", "fixture/main.java", "fixture\\main.java", "")) {
            assertTrue(YooLocalPluginFiles.readSource(context, id).isFailure)
        }
        val linked = File(root, "linked")
        Files.createSymbolicLink(linked.toPath(), source.parentFile.toPath())
        assertTrue(YooLocalPluginFiles.readSource(context, "linked").isFailure)
        Files.delete(linked.toPath())
        assertEquals(0, ScriptPluginRuntime.disableCalls)
    }

    @Test fun sourceSizeLimitAppliesBeforeStopOrWrite() {
        val before = YooLocalPluginFiles.readSource(context, "fixture").getOrThrow()
        val oversized = "x".repeat(YooLocalPluginFiles.MAX_EDITOR_BYTES + 1)
        assertTrue(YooLocalPluginFiles.saveSource(context, before, oversized).isFailure)
        assertEquals(before.text, source.readText())
        assertEquals(0, ScriptPluginRuntime.disableCalls)
        source.writeText(oversized)
        assertTrue(YooLocalPluginFiles.readSource(context, "fixture").isFailure)
    }

    @Test fun reloadRequiresBothSwitchesAndReportsRealResult() {
        ScriptPluginRuntime.globalEnabled = false
        assertTrue(YooLocalPluginFiles.reloadEnabledPlugin(context, "fixture").isFailure)
        ScriptPluginRuntime.globalEnabled = true
        ScriptPluginRuntime.enabled = false
        assertTrue(YooLocalPluginFiles.reloadEnabledPlugin(context, "fixture").isFailure)
        assertEquals(0, ScriptPluginRuntime.reloadCalls)
        ScriptPluginRuntime.enabled = true
        YooLocalPluginFiles.reloadEnabledPlugin(context, "fixture").getOrThrow()
        assertEquals(1, ScriptPluginRuntime.reloadCalls)
    }
}
