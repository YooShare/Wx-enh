package futurehostcompat

import android.content.SharedPreferences
import dev.yoo.compat.WeChatHostCompatibility
import dev.yoo.compat.WeChatHostProfile
import dev.yoo.dexkit.DexCacheIdentity
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.event.EventBus
import dev.yoo.event.Events
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.Feature
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.FeatureManager
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.hooks.items.conversationgroup.ConversationGroupHomeProjection
import dev.yoo.preferences.ConfigStore
import dev.yoo.utils.HLog
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Method

/** Synthetic reflection targets; these are not WeChat classes or API mappings. */
class CacheTarget {
    constructor()
    constructor(text: String, flags: IntArray)
    fun first(value: Int): String = value.toString()
    fun second(value: String, names: Array<String>, flags: IntArray): Long =
        (value.length + names.size + flags.size).toLong()
}

/** In-memory Android preference boundary, including injected synchronous commit failure. */
private class MemoryPreferences : SharedPreferences {
    private val values = LinkedHashMap<String, String>()
    var editCalls = 0
    var clearCalls = 0
    var commitCalls = 0
    var applyCalls = 0
    var rejectCommits = false
    var throwOnCommit = false
    var keepMemoryWritesOnFailedCommit = false

    override fun getString(key: String, defValue: String?): String? = values[key] ?: defValue
    fun snapshot(): Map<String, String> = values.toMap()
    fun writes(): Int = commitCalls + applyCalls

    override fun edit(): SharedPreferences.Editor {
        editCalls++
        return object : SharedPreferences.Editor {
            private var clearRequested = false
            private val changes = LinkedHashMap<String, String?>()
            override fun clear(): SharedPreferences.Editor {
                clearCalls++
                clearRequested = true
                return this
            }
            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                changes[key] = value
                return this
            }
            override fun remove(key: String): SharedPreferences.Editor {
                changes[key] = null
                return this
            }
            private fun writeMemory() {
                // Android Editor.clear is applied before its pending put/remove changes.
                if (clearRequested) values.clear()
                for ((key, value) in changes) {
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
            override fun commit(): Boolean {
                commitCalls++
                if (throwOnCommit) error("injected preference commit exception")
                if (!rejectCommits || keepMemoryWritesOnFailedCommit) writeMemory()
                return !rejectCommits
            }
            override fun apply() {
                applyCalls++
                writeMemory()
            }
        }
    }
}

private class ProbeFeature(
    private val id: String,
    private val trace: MutableList<String>,
) : Feature {
    var failInit = false
    var failEnabled = false
    var failInstall = false
    var failName = false
    var failConfig = false
    var failDestroy = false
    var initCalls = 0
    var enabledCalls = 0
    var installCalls = 0
    var configCalls = 0
    var destroyCalls = 0

    override fun featureId(): String = id
    override fun name(): String {
        if (failName) error("injected name failure: $id")
        return id
    }
    override fun onInit(context: FeatureContext) {
        initCalls++
        trace.add("$id.init")
        if (failInit) error("injected onInit failure: $id")
    }
    override fun isEnabled(context: FeatureContext): Boolean {
        enabledCalls++
        trace.add("$id.enabled")
        if (failEnabled) error("injected isEnabled failure: $id")
        return super<Feature>.isEnabled(context)
    }
    override fun install(context: FeatureContext) {
        installCalls++
        trace.add("$id.install")
        if (failInstall) error("injected install failure: $id")
    }
    override fun onConfigChanged(context: FeatureContext, key: String?) {
        configCalls++
        trace.add("$id.config")
        if (failConfig) error("injected config failure: $id")
    }
    override fun onDestroy(context: FeatureContext) {
        destroyCalls++
        trace.add("$id.destroy")
        if (failDestroy) error("injected destroy failure: $id")
    }
}

/** Tests the actual production policy/cache/manager; only imported framework edges are stubs. */
object FutureHostCompatibilitySuite {
    private const val RUNTIME_A = "com.tencent.mm|8.0.80|3220|client-a|tinker-a|patch-a|100|loader-a"
    private const val RUNTIME_B = "com.tencent.mm|8.0.999|9999|client-b|tinker-b|patch-b|200|loader-b"
    private const val SAME_HOST_OTHER_LOADER = "com.tencent.mm|8.0.80|3220|client-a|tinker-a|patch-a|100|loader-other"
    private const val SCHEMA_KEY = "cache.schema"
    private const val SCHEMA_V1 = "fixture-contract-v1"
    private const val SCHEMA_V2 = "fixture-contract-v2"
    private const val FIRST_DESCRIPTOR = "Lfuturehostcompat/CacheTarget;->first(I)Ljava/lang/String;"
    private const val SECOND_DESCRIPTOR = "Lfuturehostcompat/CacheTarget;->second(Ljava/lang/String;[Ljava/lang/String;[I)J"
    private const val CTOR_DESCRIPTOR = "Lfuturehostcompat/CacheTarget;-><init>()V"
    private const val TYPED_CTOR_DESCRIPTOR = "Lfuturehostcompat/CacheTarget;-><init>(Ljava/lang/String;[I)V"
    private const val INVALID_DESCRIPTOR = "Lfixture/Missing;->absent()V"
    private val loader: ClassLoader = CacheTarget::class.java.classLoader
    private val first = CacheTarget::class.java.getDeclaredMethod("first", Int::class.javaPrimitiveType!!)
    private val second = CacheTarget::class.java.getDeclaredMethod(
        "second", String::class.java, Array<String>::class.java, IntArray::class.java)
    private val constructor = CacheTarget::class.java.getDeclaredConstructor()
    private val typedConstructor = CacheTarget::class.java.getDeclaredConstructor(String::class.java, IntArray::class.java)
    private var assertions = 0
    private val cases = ArrayList<String>()

    private fun expect(condition: Boolean, message: String) {
        assertions++
        if (!condition) throw AssertionError(message)
    }
    private fun equal(expected: Any?, actual: Any?, message: String) {
        expect(expected == actual, "$message: expected=$expected, actual=$actual")
    }
    private fun runCase(name: String, block: () -> Unit) {
        expect(name !in cases, "duplicate test case: $name")
        DexMethod.reset()
        DexInstallScheduler.reset()
        HookRegistry.unhookCalls = 0
        ConversationGroupHomeProjection.resetCalls = 0
        HLog.reset()
        block()
        cases.add(name)
        println("PASS $name")
    }
    private fun bindMembers(targetLoader: ClassLoader = loader) {
        DexMethod.bindMethod(targetLoader, FIRST_DESCRIPTOR, first)
        DexMethod.bindMethod(targetLoader, SECOND_DESCRIPTOR, second)
        DexMethod.bindConstructor(targetLoader, CTOR_DESCRIPTOR, constructor)
        DexMethod.bindConstructor(targetLoader, TYPED_CTOR_DESCRIPTOR, typedConstructor)
    }
    private fun seededPrefs(): MemoryPreferences = MemoryPreferences().also { prefs ->
        expect(DexMethodCache.ensureSchema(prefs, SCHEMA_V1), "seed schema established")
        expect(prefs.edit().putString("cache.key", RUNTIME_A)
            .putString("stale.target", INVALID_DESCRIPTOR).commit(), "seed identity committed")
    }
    private fun expectNewIdentity(prefs: MemoryPreferences, label: String) {
        equal(RUNTIME_B, prefs.getString("cache.key", null), "$label updates host identity")
        equal(SCHEMA_V1, prefs.getString(SCHEMA_KEY, null), "$label preserves independent schema")
        expect("stale.target" !in prefs.snapshot(), "$label clears prior-host descriptor")
        val writes = prefs.writes()
        expect(DexMethodCache.ensureSchema(prefs, SCHEMA_V1), "$label schema remains reusable")
        equal(writes, prefs.writes(), "$label does not repeatedly clear after host change")
    }

    private fun metadataEligibilityAndExactProfiles() {
        for ((name, code) in listOf("8.0.78" to 3180L, "8.0.80" to 3220L)) {
            expect(WeChatHostCompatibility.canAttempt(name, code), "$name may load")
            expect(WeChatHostCompatibility.isVerifiedHostVersion(name, code), "$name remains verified")
            expect(WeChatHostProfile.forVersion(name, code) != null, "$name retains exact profile")
        }
        for ((name, code) in listOf("8.0.78" to 3220L, "8.0.80" to 3180L,
                                   "8.0.79" to 3200L, "8.0.999" to 9999L,
                                   "future-channel" to Long.MAX_VALUE, " 8.0.80 " to 3220L)) {
            expect(WeChatHostCompatibility.canAttempt(name, code), "$name/$code may attempt discovery")
            expect(!WeChatHostCompatibility.isVerifiedHostVersion(name, code), "$name/$code is not verified")
            equal(null, WeChatHostProfile.forVersion(name, code), "$name/$code must not borrow 78/80 bindings")
        }
        for (name in listOf<String?>(null, "", " ", "\t\r\n")) {
            expect(!WeChatHostCompatibility.canAttempt(name, 9999L), "null/blank name fails eligibility")
            expect(!WeChatHostCompatibility.isVerifiedHostVersion(name, 9999L), "null/blank name not verified")
            equal(null, WeChatHostProfile.forVersion(name, 9999L), "null/blank name gets no profile")
        }
        for (code in listOf(Long.MIN_VALUE, -1L, 0L)) {
            expect(!WeChatHostCompatibility.canAttempt("8.0.999", code), "non-positive code fails eligibility")
            equal(null, WeChatHostProfile.forVersion("8.0.999", code), "non-positive code gets no profile")
        }
        expect(WeChatHostProfile.forVersion("8.0.78", 3180L) === WeChatHostProfile.WX_8078,
            "verified 78 profile identity unchanged")
        expect(WeChatHostProfile.forVersion("8.0.80", 3220L) === WeChatHostProfile.WX_8080,
            "verified 80 profile identity unchanged")
    }

    private fun cacheIdentityUsesHostNotLoaderSuffix() {
        expect(DexCacheIdentity.sameRuntime(RUNTIME_A, RUNTIME_A), "identical runtime accepted")
        expect(DexCacheIdentity.sameRuntime(RUNTIME_A, SAME_HOST_OTHER_LOADER), "loader suffix alone does not invalidate")
        expect(DexCacheIdentity.sameRuntime(RUNTIME_A, "$RUNTIME_A|different-schema"),
            "appending schema is not a substitute for explicit schema validation")
        expect(!DexCacheIdentity.sameRuntime(RUNTIME_A, RUNTIME_B), "future host identity invalidates old runtime")
        for (index in 0..6) {
            val changed = RUNTIME_A.split('|').toMutableList().also { it[index] += "-changed" }.joinToString("|")
            expect(!DexCacheIdentity.sameRuntime(RUNTIME_A, changed), "identity segment $index must match")
        }
        for (missing in listOf<String?>(null, "", " ")) {
            expect(!DexCacheIdentity.sameRuntime(missing, RUNTIME_A), "missing cached identity rejected")
            expect(!DexCacheIdentity.sameRuntime(RUNTIME_A, missing), "missing current identity rejected")
        }
        expect(!DexCacheIdentity.sameRuntime("incomplete", RUNTIME_A), "unequal truncated identity rejected")
    }

    private fun schemaUpgradeInvalidatesDescriptors() {
        val prefs = MemoryPreferences()
        prefs.edit().putString("cache.key", "$RUNTIME_A|schema-as-suffix")
            .putString("method", FIRST_DESCRIPTOR).putString("constructor", CTOR_DESCRIPTOR)
            .putString("list", "$FIRST_DESCRIPTOR\n$SECOND_DESCRIPTOR").commit()
        expect(DexMethodCache.ensureSchema(prefs, SCHEMA_V1), "legacy cache obtains independent schema")
        equal(mapOf(SCHEMA_KEY to SCHEMA_V1), prefs.snapshot(), "legacy descriptors and runtime are cleared")
        prefs.edit().putString("cache.key", RUNTIME_A).putString("method", FIRST_DESCRIPTOR)
            .putString("constructor", CTOR_DESCRIPTOR).putString("list", SECOND_DESCRIPTOR).commit()
        expect(DexMethodCache.ensureSchema(prefs, SCHEMA_V2), "contract revision establishes new schema")
        equal(mapOf(SCHEMA_KEY to SCHEMA_V2), prefs.snapshot(), "schema revision clears every old descriptor")
    }

    private fun sameSchemaAvoidsCacheWrites() {
        val prefs = seededPrefs()
        prefs.edit().putString("method", FIRST_DESCRIPTOR).commit()
        val before = prefs.snapshot()
        val writes = prefs.writes()
        val clears = prefs.clearCalls
        repeat(3) { expect(DexMethodCache.ensureSchema(prefs, SCHEMA_V1), "matching schema is ready") }
        equal(before, prefs.snapshot(), "matching schema preserves cache contents")
        equal(writes, prefs.writes(), "matching schema avoids repeated writes")
        equal(clears, prefs.clearCalls, "matching schema avoids repeated clears")
    }

    private fun schemaFailuresFailClosed() {
        val invalid = seededPrefs()
        val before = invalid.snapshot()
        val edits = invalid.editCalls
        for (schema in listOf<String?>(null, "", " \t\n")) {
            expect(!DexMethodCache.ensureSchema(invalid, schema), "null/blank schema cannot authorize cache use")
        }
        equal(before, invalid.snapshot(), "invalid schema never changes stored data")
        equal(edits, invalid.editCalls, "invalid schema never edits preferences")
        val failed = seededPrefs().also { it.rejectCommits = true }
        val failedBefore = failed.snapshot()
        expect(!DexMethodCache.ensureSchema(failed, SCHEMA_V2), "failed schema commit is not ready")
        equal(failedBefore, failed.snapshot(), "no-memory-write failure leaves old cache unchanged")
        val failedWithMemoryWrites = seededPrefs().also {
            it.rejectCommits = true
            it.keepMemoryWritesOnFailedCommit = true
        }
        expect(!DexMethodCache.ensureSchema(failedWithMemoryWrites, SCHEMA_V2),
            "commit false fails closed even if in-memory preferences reflect the new schema")
        val throwing = seededPrefs().also { it.throwOnCommit = true }
        expect(!DexMethodCache.ensureSchema(throwing, SCHEMA_V2), "schema commit exception is isolated")
    }

    private fun runtimeInvalidationPreservesSchemaOnEveryPath() {
        val readPaths: List<Pair<String, (MemoryPreferences) -> Unit>> = listOf(
            "load" to { prefs -> equal(null, DexMethodCache.load(prefs, RUNTIME_B, loader, "method"), "new host method miss") },
            "loadConstructor" to { prefs -> equal(null, DexMethodCache.loadConstructor(prefs, RUNTIME_B, loader, "constructor"), "new host constructor miss") },
            "loadList" to { prefs -> equal(emptyList<Method>(), DexMethodCache.loadList(prefs, RUNTIME_B, loader, "list"), "new host list miss") },
        )
        for ((name, invoke) in readPaths) {
            val prefs = seededPrefs()
            prefs.edit().putString("method", FIRST_DESCRIPTOR).putString("constructor", CTOR_DESCRIPTOR)
                .putString("list", SECOND_DESCRIPTOR).commit()
            invoke(prefs)
            expectNewIdentity(prefs, name)
            expect("method" !in prefs.snapshot() && "constructor" !in prefs.snapshot() && "list" !in prefs.snapshot(),
                "$name invalidates all prior-host bindings")
        }
        val writePaths: List<Pair<String, (MemoryPreferences) -> Unit>> = listOf(
            "save" to { prefs -> DexMethodCache.save(prefs, RUNTIME_B, "method", first) },
            "saveConstructor" to { prefs -> DexMethodCache.saveConstructor(prefs, RUNTIME_B, "constructor", constructor) },
            "saveList" to { prefs -> DexMethodCache.saveList(prefs, RUNTIME_B, "list", listOf(first, second)) },
            "clear" to { prefs -> DexMethodCache.clear(prefs, RUNTIME_B, "method") },
        )
        for ((name, invoke) in writePaths) {
            val prefs = seededPrefs()
            prefs.edit().putString("method", INVALID_DESCRIPTOR).commit()
            invoke(prefs)
            expectNewIdentity(prefs, name)
            when (name) {
                "save" -> equal(FIRST_DESCRIPTOR, prefs.getString("method", null), "save serializes new method")
                "saveConstructor" -> equal(CTOR_DESCRIPTOR, prefs.getString("constructor", null), "save serializes new constructor")
                "saveList" -> equal("$FIRST_DESCRIPTOR\n$SECOND_DESCRIPTOR", prefs.getString("list", null), "save serializes new list")
                "clear" -> expect("method" !in prefs.snapshot(), "clear removes target without losing schema")
            }
        }
    }

    private fun methodConstructorAndListRoundTrip() {
        bindMembers()
        val prefs = MemoryPreferences()
        expect(DexMethodCache.ensureSchema(prefs, SCHEMA_V1), "fresh schema ready")
        DexMethodCache.save(prefs, RUNTIME_A, "method", first)
        equal(FIRST_DESCRIPTOR, prefs.getString("method", null), "production method descriptor serialization")
        equal(first, DexMethodCache.load(prefs, RUNTIME_A, loader, "method"), "production method round trip")
        DexMethodCache.saveConstructor(prefs, RUNTIME_A, "constructor", constructor)
        equal(CTOR_DESCRIPTOR, prefs.getString("constructor", null), "empty constructor serialization")
        equal(constructor, DexMethodCache.loadConstructor(prefs, RUNTIME_A, loader, "constructor"), "empty constructor round trip")
        DexMethodCache.saveConstructor(prefs, RUNTIME_A, "typedConstructor", typedConstructor)
        equal(TYPED_CTOR_DESCRIPTOR, prefs.getString("typedConstructor", null), "typed constructor serialization")
        equal(typedConstructor, DexMethodCache.loadConstructor(prefs, RUNTIME_A, loader, "typedConstructor"), "typed constructor round trip")
        DexMethodCache.saveList(prefs, RUNTIME_A, "list", listOf(first, second, first))
        equal("$FIRST_DESCRIPTOR\n$SECOND_DESCRIPTOR", prefs.getString("list", null), "list is deduplicated without changing order")
        equal(listOf(first, second), DexMethodCache.loadList(prefs, RUNTIME_A, loader, "list"), "complete method list round trip")
        equal(SCHEMA_V1, prefs.getString(SCHEMA_KEY, null), "initial identity/save retains independent schema")
        val otherLoader = object : ClassLoader(loader) {}
        bindMembers(otherLoader)
        val before = prefs.snapshot()
        val writes = prefs.writes()
        equal(first, DexMethodCache.load(prefs, SAME_HOST_OTHER_LOADER, otherLoader, "method"), "same-host descriptor re-resolves in supplied loader")
        expect(DexMethod.lastMethodLoader === otherLoader, "method boundary receives the current loader")
        equal(constructor, DexMethodCache.loadConstructor(prefs, SAME_HOST_OTHER_LOADER, otherLoader, "constructor"), "constructor re-resolves in supplied loader")
        expect(DexMethod.lastConstructorLoader === otherLoader, "constructor boundary receives the current loader")
        equal(before, prefs.snapshot(), "same-host loader change does not clear descriptors")
        equal(writes, prefs.writes(), "same-host loader change avoids writes")
        val lookups = DexMethod.methodLookups
        equal(null, DexMethodCache.load(prefs, " ", loader, "method"), "blank runtime is a miss")
        equal(lookups, DexMethod.methodLookups, "blank runtime does not resolve descriptor")
        DexMethodCache.save(prefs, "", "method", first)
        DexMethodCache.save(prefs, RUNTIME_A, "method", null)
        DexMethodCache.saveConstructor(prefs, "", "constructor", constructor)
        DexMethodCache.saveConstructor(prefs, RUNTIME_A, "constructor", null)
        DexMethodCache.saveList(prefs, RUNTIME_A, "list", emptyList())
        equal(before, prefs.snapshot(), "invalid/empty saves do not overwrite valid bindings")
    }

    private fun invalidDescriptorCanBeRediscoveredByCaller() {
        bindMembers()
        val prefs = seededPrefs()
        prefs.edit().putString("method", INVALID_DESCRIPTOR).putString("constructor", INVALID_DESCRIPTOR).commit()
        equal(null, DexMethodCache.load(prefs, RUNTIME_A, loader, "method"), "unresolvable descriptor returns a miss")
        var discoveries = 0
        // Synthetic caller boundary only. No production DexFinder discovery is claimed.
        fun resolveByCaller(): Method {
            DexMethodCache.load(prefs, RUNTIME_A, loader, "method")?.let { return it }
            discoveries++
            DexMethodCache.save(prefs, RUNTIME_A, "method", first)
            return first
        }
        equal(first, resolveByCaller(), "caller can replace stale descriptor with newly discovered target")
        equal(first, resolveByCaller(), "later caller uses repaired cache")
        equal(1, discoveries, "invalid descriptor does not permanently suppress caller discovery")
        equal(FIRST_DESCRIPTOR, prefs.getString("method", null), "new descriptor replaces invalid value")
        equal(null, DexMethodCache.loadConstructor(prefs, RUNTIME_A, loader, "constructor"), "invalid constructor is isolated")
        DexMethodCache.saveConstructor(prefs, RUNTIME_A, "constructor", constructor)
        equal(constructor, DexMethodCache.loadConstructor(prefs, RUNTIME_A, loader, "constructor"), "constructor can be rediscovered and saved")
        equal(SCHEMA_V1, prefs.getString(SCHEMA_KEY, null), "descriptor repair preserves schema")
    }

    private fun invalidListNeverReturnsPartialBinding() {
        bindMembers()
        val prefs = seededPrefs()
        prefs.edit().putString("list", "$FIRST_DESCRIPTOR\n$INVALID_DESCRIPTOR\n$SECOND_DESCRIPTOR").commit()
        equal(emptyList<Method>(), DexMethodCache.loadList(prefs, RUNTIME_A, loader, "list"),
            "one unresolved member invalidates the complete list instead of returning partial capability")
        equal(SCHEMA_V1, prefs.getString(SCHEMA_KEY, null), "invalid list does not lose schema")
        val crossPrefs = seededPrefs()
        crossPrefs.edit().putString("list", "$FIRST_DESCRIPTOR\n$INVALID_DESCRIPTOR").commit()
        val before = crossPrefs.snapshot()
        val edits = crossPrefs.editCalls
        equal(emptyList<Method>(), DexMethodCache.loadListCrossProcess(crossPrefs, SAME_HOST_OTHER_LOADER, loader, "list"),
            "cross-process list also refuses partial result")
        equal(before, crossPrefs.snapshot(), "cross-process list failure does not alter shared cache")
        equal(edits, crossPrefs.editCalls, "cross-process list failure never edits shared cache")
        DexMethodCache.saveList(prefs, RUNTIME_A, "list", listOf(first, second))
        equal(listOf(first, second), DexMethodCache.loadList(prefs, RUNTIME_A, loader, "list"),
            "complete rediscovered list can replace invalid group")
    }

    private fun crossProcessReadsAreIdentityScopedAndReadOnly() {
        val otherLoader = object : ClassLoader(loader) {}
        bindMembers(otherLoader)
        val prefs = seededPrefs()
        prefs.edit().putString("method", FIRST_DESCRIPTOR).putString("list", "$FIRST_DESCRIPTOR\n$SECOND_DESCRIPTOR").commit()
        val before = prefs.snapshot()
        val edits = prefs.editCalls
        equal(null, DexMethodCache.loadCrossProcess(prefs, RUNTIME_B, otherLoader, "method"), "other host cannot read cached method")
        equal(emptyList<Method>(), DexMethodCache.loadListCrossProcess(prefs, RUNTIME_B, otherLoader, "list"), "other host cannot read cached list")
        equal(0, DexMethod.methodLookups, "identity rejection occurs before descriptor resolution")
        equal(first, DexMethodCache.loadCrossProcess(prefs, SAME_HOST_OTHER_LOADER, otherLoader, "method"), "same host may re-resolve cross-process method")
        equal(listOf(first, second), DexMethodCache.loadListCrossProcess(prefs, SAME_HOST_OTHER_LOADER, otherLoader, "list"), "same host may re-resolve complete list")
        expect(DexMethod.lastMethodLoader === otherLoader, "cross-process load uses supplied current loader")
        equal(null, DexMethodCache.loadCrossProcess(prefs, "", otherLoader, "method"), "blank cross-process runtime rejected")
        equal(emptyList<Method>(), DexMethodCache.loadListCrossProcess(prefs, "", otherLoader, "list"), "blank cross-process list runtime rejected")
        equal(before, prefs.snapshot(), "cross-process success/failure never modifies shared descriptors or schema")
        equal(edits, prefs.editCalls, "cross-process reads do not create an editor")
    }

    private fun featureFailuresAreLocalAndEnabledErrorsFailClosed() {
        val config = ConfigStore().also { it.values["disabled_enabled"] = false }
        val context = FeatureContext(config, EventBus())
        val trace = ArrayList<String>()
        val initFailure = ProbeFeature("init-failure", trace).also { it.failInit = true }
        val enabledFailure = ProbeFeature("enabled-failure", trace).also { it.failEnabled = true }
        val disabled = ProbeFeature("disabled", trace)
        val installFailure = ProbeFeature("install-failure", trace).also { it.failInstall = true }
        val healthy = ProbeFeature("healthy", trace)
        val features = listOf(initFailure, enabledFailure, disabled, installFailure, healthy)
        val manager = FeatureManager().register(null)
        features.forEach { manager.register(it) }
        manager.installAll(context)
        equal(features.map { "${it.featureId()}.init" }, trace.take(features.size), "all initialization attempts precede installation phase")
        equal(features, manager.features(), "registered feature inventory unchanged")
        equal(listOf(healthy), manager.installedFeatures(), "only successfully installed feature is listed")
        equal(0, initFailure.enabledCalls, "failed initialization never reaches enabled check")
        equal(0, initFailure.installCalls, "failed initialization never installs")
        equal(1, enabledFailure.enabledCalls, "enabled predicate failure observed once")
        equal(0, enabledFailure.installCalls, "enabled predicate exception must fail closed, not default-enable")
        equal(0, disabled.installCalls, "user-disabled feature remains disabled")
        equal(1, installFailure.installCalls, "failing installer attempted once")
        equal(1, healthy.installCalls, "later healthy installer continues after every prior failure")
        equal(listOf(Events.FeatureInstalled("healthy")), context.eventBus().events, "failure never posts a successful-install event")
        equal(3, HLog.errors.size, "init/enabled/install failures are each logged")
        equal(1, DexInstallScheduler.readyCalls, "bridge-ready scheduling edge still reached")
        equal(mapOf("disabled_enabled" to false), config.values.toMap(), "feature failures never rewrite user preference values")
    }

    private fun featureDefaultsAndConfigFilteringArePreserved() {
        val config = ConfigStore().also { it.values["off_enabled"] = false }
        val context = FeatureContext(config, EventBus())
        val trace = ArrayList<String>()
        val defaultOn = ProbeFeature("default-on", trace)
        val off = ProbeFeature("off", trace)
        val other = ProbeFeature("other", trace)
        val manager = FeatureManager().register(defaultOn).register(off).register(other)
        manager.installAll(context)
        equal(listOf(defaultOn, other), manager.installedFeatures(), "ordinary default-on and explicit-off policy retained")
        expect(config.reads.contains("default-on_enabled" to true), "actual Feature default uses original saved-key/default contract")
        expect(config.reads.contains("off_enabled" to true), "explicit false preference still overrides normal true default")
        manager.notifyConfigChanged(context, "default-on", "changed-key")
        equal(1, defaultOn.configCalls, "matching feature receives configuration change")
        equal(0, other.configCalls, "nonmatching feature does not receive targeted configuration change")
        equal(0, off.configCalls, "not-installed disabled feature never receives change")
        defaultOn.failConfig = true
        manager.notifyConfigChanged(context, null, "changed-key")
        equal(2, defaultOn.configCalls, "first installed listener may fail")
        equal(1, other.configCalls, "later listener continues after prior configuration failure")
        equal(1, HLog.errors.size, "config failure recorded without losing later callbacks")
        var registeredReadOnly = false
        try { (manager.features() as MutableList<Feature>).clear() }
        catch (_: UnsupportedOperationException) { registeredReadOnly = true }
        expect(registeredReadOnly, "registered inventory remains unmodifiable")
        var installedReadOnly = false
        try { (manager.installedFeatures() as MutableList<Feature>).clear() }
        catch (_: UnsupportedOperationException) { installedReadOnly = true }
        expect(installedReadOnly, "installed inventory remains unmodifiable")
        equal(mapOf("off_enabled" to false), config.values.toMap(), "manager does not silently mutate stored switches")
    }

    private fun nameAndEventFailuresDoNotBlockLaterFeatures() {
        val bus = EventBus().also { it.failPosts = true }
        val context = FeatureContext(ConfigStore(), bus)
        val trace = ArrayList<String>()
        val badName = ProbeFeature("bad-name", trace).also { it.failName = true }
        val later = ProbeFeature("later", trace)
        val manager = FeatureManager().register(badName).register(later)
        manager.installAll(context)
        equal(1, badName.installCalls, "display-name exception cannot block this installer")
        equal(1, later.installCalls, "event exception cannot block later installer")
        equal(listOf(badName, later), manager.installedFeatures(), "event delivery failure does not remove installed entries")
        equal(emptyList<Any>(), bus.events, "injected event bus truly rejects posts")
        equal(1, DexInstallScheduler.readyCalls, "event/name failures still reach scheduling edge")
    }

    private fun destroyFailureStillCleansUpInReverseOrder() {
        val config = ConfigStore().also { it.values["off_enabled"] = false }
        val context = FeatureContext(config, EventBus())
        val trace = ArrayList<String>()
        val firstFeature = ProbeFeature("first", trace)
        val secondFeature = ProbeFeature("second", trace).also { it.failDestroy = true }
        val thirdFeature = ProbeFeature("third", trace)
        val off = ProbeFeature("off", trace)
        val manager = FeatureManager().register(firstFeature).register(secondFeature).register(thirdFeature).register(off)
        manager.installAll(context)
        trace.clear()
        manager.destroyAll(context)
        equal(listOf("third.destroy", "second.destroy", "first.destroy"), trace, "all installed features destroyed in reverse order despite failure")
        equal(0, off.destroyCalls, "initialized but disabled feature is not treated as installed")
        equal(1, DexInstallScheduler.cancelCalls, "scheduled work cancellation retained")
        equal(1, HookRegistry.unhookCalls, "global hooks invalidated once")
        equal(1, ConversationGroupHomeProjection.resetCalls, "shared projection reset after global unhook")
        equal(emptyList<Feature>(), manager.installedFeatures(), "installed list cleared even after destroy failure")
        equal(1, HLog.errors.size, "destroy failure logged once")
        manager.notifyConfigChanged(context, null, "after-destroy")
        equal(0, firstFeature.configCalls + secondFeature.configCalls + thirdFeature.configCalls,
            "destroyed features no longer receive configuration callbacks")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        expect(args.isEmpty(), "no host or user-data arguments accepted")
        runCase("metadataEligibilityAndExactProfiles", ::metadataEligibilityAndExactProfiles)
        runCase("cacheIdentityUsesHostNotLoaderSuffix", ::cacheIdentityUsesHostNotLoaderSuffix)
        runCase("schemaUpgradeInvalidatesDescriptors", ::schemaUpgradeInvalidatesDescriptors)
        runCase("sameSchemaAvoidsCacheWrites", ::sameSchemaAvoidsCacheWrites)
        runCase("schemaFailuresFailClosed", ::schemaFailuresFailClosed)
        runCase("runtimeInvalidationPreservesSchemaOnEveryPath", ::runtimeInvalidationPreservesSchemaOnEveryPath)
        runCase("methodConstructorAndListRoundTrip", ::methodConstructorAndListRoundTrip)
        runCase("invalidDescriptorCanBeRediscoveredByCaller", ::invalidDescriptorCanBeRediscoveredByCaller)
        runCase("invalidListNeverReturnsPartialBinding", ::invalidListNeverReturnsPartialBinding)
        runCase("crossProcessReadsAreIdentityScopedAndReadOnly", ::crossProcessReadsAreIdentityScopedAndReadOnly)
        runCase("featureFailuresAreLocalAndEnabledErrorsFailClosed", ::featureFailuresAreLocalAndEnabledErrorsFailClosed)
        runCase("featureDefaultsAndConfigFilteringArePreserved", ::featureDefaultsAndConfigFilteringArePreserved)
        runCase("nameAndEventFailuresDoNotBlockLaterFeatures", ::nameAndEventFailuresDoNotBlockLaterFeatures)
        runCase("destroyFailureStillCleansUpInReverseOrder", ::destroyFailureStillCleansUpInReverseOrder)
        equal(14, cases.size, "complete fixed case inventory")
        val caseJson = cases.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        println("FUTURE_HOST_COMPAT_RESULT={\"status\":\"PASS\",\"assertions\":$assertions,\"cases\":$caseJson}")
    }
}
