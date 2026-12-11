package dev.yoo.hooks.items.shortvideo

import dev.yoo.compat.FinderDetailContract
import dev.yoo.compat.WeChatHostProfile
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.dexkit.FinderCgiDexEvidenceReader as Reader
import dev.yoo.dexkit.WxEnhFinderDetailLocator as Locator
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.hooks.core.HookRegistry
import dev.yoo.test.EvidenceLoader
import dev.yoo.test.HostSignals
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import java.io.File
import java.lang.reflect.Method
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.ZipFile

private var assertions = 0
private fun ensure(value: Boolean, message: String) { assertions++; check(value) { message } }
private lateinit var hosts: String
private lateinit var scratch: File
private const val URI = "/cgi-bin/micromsg-bin/findergetcommentdetail"
private val constructorStrings = arrayOf(URI, "feedUsername", "username", "encryptedObjectId", "clientUdfKv", "getIdScene scene:", "CgiGetFinderFeedComment init pullScene:")
private val nativeStrings = arrayOf("tryGetFinderObject ", "requestFinderObject wait ", "requestFinderObject notify ")
private val callbackStrings = arrayOf("[onCgiBack] errType=", " errCode=", "[onCgiBack] feedId=", "FinderFeedCgi")
private fun reset() { DexMethodCache.reset(); HookRegistry.reset(); HostSignals.reset(); EvidenceLoader.Source.available = true; EvidenceLoader.Source.reads = 0 }
private fun loader(vararg names: String): EvidenceLoader = EvidenceLoader(hosts, *names.map { File(scratch, it).absolutePath }.toTypedArray())
private fun m(loader: ClassLoader, owner: String, name: String): Method = loader.loadClass(owner).declaredMethods.single { it.name == name }
private fun add(bridge: DexKitBridge, method: Method, vararg anchors: String): MethodData = MethodData(method, *anchors).also { bridge.entries.add(it) }
private data class Modern(val bridge: DexKitBridge, val callback: MethodData, val dispatch: MethodData,
                          val route: MethodData, val native: MethodData, val constructor: MethodData)
private fun addModern(loader: ClassLoader, suffix: String = "A", bridge: DexKitBridge = DexKitBridge()): Modern {
    val (send, respond, routeName) = if (suffix == "A") Triple("sendZ", "respondZ", "endZ") else Triple("sendQ", "respondQ", "endQ")
    val constructor = MethodData(loader.loadClass("fixture.Request$suffix").declaredConstructors.single(), *constructorStrings)
    bridge.entries.add(constructor)
    val parentCallback = add(bridge, m(loader, "fixture.Parent$suffix", respond))
    val callback = add(bridge, m(loader, "fixture.Request$suffix", respond), *callbackStrings)
    callback.invokes.add(parentCallback)
    val rootDispatch = add(bridge, m(loader, "com.tencent.mm.modelbase.RenamedCgi", send), "RunCgi NetSceneQueue not ready!")
    val dispatch = add(bridge, m(loader, "fixture.Request$suffix", send))
    dispatch.invokes.add(rootDispatch)
    val route = add(bridge, m(loader, "fixture.Parent$suffix", routeName))
    val boolBridge = add(bridge, m(loader, "fixture.Parent$suffix", "bridge$suffix"))
    route.invokes.add(boolBridge); boolBridge.invokes.add(parentCallback)
    val native = add(bridge, m(loader, "fixture.Native$suffix", "fetch"), *nativeStrings)
    native.invokes.add(constructor); native.invokes.add(dispatch); constructor.callers.add(native)
    return Modern(bridge, callback, dispatch, route, native, constructor)
}

private fun renamedAndFullResolver() {
    for (suffix in listOf("A", "B")) {
        reset()
        loader("$suffix-valid.dex").use { cl ->
            val evidence = addModern(cl, suffix)
            // A URI on a wrong constructor is inert noise, not an alternative ABI.
            evidence.bridge.entries.add(MethodData(cl.loadClass("fixture.Native$suffix").declaredConstructors.single(), URI))
            val context = FeatureContext(evidence.bridge, cl)
            val binding = Locator.locate(context)
            ensure(binding?.contract?.usesCgi == true && binding.dispatch == evidence.dispatch.member, "renamed owner/callback/run is inferred $suffix")
            ensure(HostSignals.constructed == 0 && HostSignals.cgiCalls == 0 && HostSignals.networkCalls == 0, "discovery never probes host methods")
            val arguments = binding!!.contract.arguments(0xfedcba9876543210UL.toLong(), "nonce", 27, 123)
            ensure(arguments.size == 34 && arguments.take(6) == listOf(0xfedcba9876543210UL.toLong(), "nonce", 27, 2, "", true), "all required native argument roles preserved")
            ensure(arguments[13] == null && arguments[32] == -8256 && arguments[33] == null, "native null context/mask/marker preserved")
            val resolver = FinderFeedDetailResolver.locate(context)
            ensure(resolver != null, "complete resolver installs dynamic CGI callback")
            ensure(resolver!!.resolve("18446744073709551615", "nonce", 27) is com.tencent.mm.protocal.protobuf.FinderObject, "unsigned feed ID roundtrip through complete resolver")
            ensure(HostSignals.lastArguments[0] == -1L && HostSignals.lastArguments[3] == 2, "resolver sends native ID/scene without identity hash")
            ensure(HostSignals.cgiCalls == 1 && HostSignals.networkCalls == 0, "dynamic dispatch is propagated into resolver")
            val queryCount = evidence.bridge.queries
            val sourceReads = EvidenceLoader.Source.reads
            EvidenceLoader.Source.available = false
            evidence.bridge.failure = IllegalStateException("cached success must not scan")
            ensure(Locator.locate(context) != null && evidence.bridge.queries == queryCount && EvidenceLoader.Source.reads == sourceReads, "valid v2 descriptors bypass DexKit and DEX reads")
            EvidenceLoader.Source.available = true; evidence.bridge.failure = null
            DexMethodCache.runtime = "same-code-3220-new-client-or-patch"
            ensure(Locator.locate(context) != null && evidence.bridge.queries > queryCount && EvidenceLoader.Source.reads > sourceReads, "client/patch runtime change re-proves native call")
            HostSignals.asynchronous = true
            ensure(FinderFeedDetailResolver.locate(context)!!.resolve("79", "async", 20) != null, "pending registration precedes async callback")
            HostSignals.awaitDelivery()
            HookRegistry.reset()
            ensure(FinderFeedDetailResolver.locate(context) != null && HookRegistry.hookCalls == 1, "same descriptors rehook after installation generation changes")
        }
    }
}

private fun rejectedNativeEvidence() {
    for (variant in listOf("wrong-mask", "wrong-scene", "wrong-id", "wrong-get-id-scene", "context-object", "branch", "wrong-receiver", "owner-without-method")) {
        reset()
        loader("A-$variant.dex").use { cl ->
            val evidence = addModern(cl)
            ensure(Locator.locate(FeatureContext(evidence.bridge, cl)) == null, "rejects native $variant")
            ensure(DexMethodCache.saves == 0 && HostSignals.constructed == 0, "rejected $variant caches/invokes nothing")
        }
    }
    reset()
    loader("A-valid.dex", "A-duplicate.dex").use { cl ->
        ensure(Locator.locate(FeatureContext(addModern(cl).bridge, cl)) == null, "duplicate loaded patch/base definitions fail closed")
    }
    for (patch in listOf("A-wrong-mask.dex", "A-owner-without-method.dex")) {
        reset()
        loader(patch, "A-valid.dex").use { cl ->
            ensure(Locator.locate(FeatureContext(addModern(cl).bridge, cl)) == null, "bad/shadowing loaded patch cannot fall through to valid base: $patch")
        }
    }
    reset()
    loader("A-valid.dex").use { cl ->
        EvidenceLoader.Source.available = false
        ensure(Locator.locate(FeatureContext(addModern(cl).bridge, cl)) == null, "unreadable/in-memory code source is not base-APK evidence")
    }
    EvidenceLoader.Source.available = true
}

private fun missingEdgesAndAmbiguity() {
    val changes: List<Pair<String, (Modern) -> Unit>> = listOf(
        "callback super" to { it.callback.invokes.clear() },
        "framework route" to { it.route.invokes.clear() },
        "native constructor caller" to { it.constructor.callers.clear() },
        "dispatch super" to { it.dispatch.invokes.clear() },
        "root CGI anchor" to { e -> e.bridge.entries.removeIf { "RunCgi NetSceneQueue not ready!" in it.strings } },
        "callback business anchor" to { e -> e.bridge.entries.remove(e.callback) },
        "native caller business anchor" to { e -> e.constructor.callers.clear(); e.constructor.callers.add(MethodData(e.native.member)) }
    )
    for ((label, change) in changes) {
        reset()
        loader("A-valid.dex").use { cl ->
            val evidence = addModern(cl); change(evidence)
            ensure(Locator.locate(FeatureContext(evidence.bridge, cl)) == null, "missing $label is unavailable")
        }
    }
    reset()
    loader("A-valid.dex").use { cl -> ensure(Locator.locate(FeatureContext(DexKitBridge(), cl)) == null, "zero URI candidates") }
    reset()
    loader("A-valid.dex", "B-valid.dex").use { cl ->
        val bridge = addModern(cl).bridge; addModern(cl, "B", bridge)
        ensure(Locator.locate(FeatureContext(bridge, cl)) == null && DexMethodCache.saves == 0, "two complete semantically valid candidates are ambiguous")
    }
}

private fun cacheAndCallbackFailures() {
    reset()
    loader("A-valid.dex").use { cl ->
        val evidence = addModern(cl); val context = FeatureContext(evidence.bridge, cl)
        ensure(Locator.locate(context) != null, "prime v2 cache")
        var count = evidence.bridge.queries
        DexMethodCache.corrupt("dispatch_v2", m(cl, "fixture.RequestA", "wrongDispatch"))
        ensure(Locator.locate(context) != null && evidence.bridge.queries > count, "wrong cached dispatch shape rebuilds")
        count = evidence.bridge.queries
        DexMethodCache.corrupt("callback_v2", m(cl, "fixture.RequestA", "wrongCallback"))
        ensure(Locator.locate(context) != null && evidence.bridge.queries > count, "wrong cached callback shape rebuilds")
        ensure(DexMethodCache.values.keys.all { "finder-detail-native-v2" in it }, "v2 namespace never aliases legacy v1")
        HookRegistry.returnHandle = false
        ensure(FinderFeedDetailResolver.locate(context) == null, "null callback hook handle remains unavailable")
        HookRegistry.returnHandle = true
        ensure(FinderFeedDetailResolver.locate(context) != null, "hook failure is retryable")
        HostSignals.errType = 4; HostSignals.errCode = -1
        ensure(FinderFeedDetailResolver.locate(context)!!.resolve("81", "error", 20) == null, "native callback error slots fail request")
        HostSignals.errType = 0; HostSignals.errCode = 0; HostSignals.responseFeedId = 123
        ensure(FinderFeedDetailResolver.locate(context)!!.resolve("81", "wrong-feed", 20) == null, "callback cannot satisfy a different feed")
        HostSignals.responseFeedId = Long.MIN_VALUE
        ensure(FinderFeedDetailResolver.locate(context)!!.resolve("81", "okay", 20) != null, "failed callback leaves subsequent request usable")
        ensure(HookRegistry.interceptions == 0, "after hook preserves host callback result/throwable")
        loader("A-valid.dex").use { other ->
            val otherEvidence = addModern(other)
            ensure(Locator.locate(FeatureContext(otherEvidence.bridge, other)) != null && otherEvidence.bridge.queries > 0, "different loader cannot reuse reflected members")
        }
    }
    reset()
    loader("A-valid.dex").use { cl ->
        val evidence = addModern(cl); evidence.bridge.failure = CancellationException("test")
        val failure = runCatching { Locator.locate(FeatureContext(evidence.bridge, cl)) }.exceptionOrNull()
        ensure(failure is CancellationException && DexMethodCache.saves == 0, "worker cancellation propagates")
    }
}

private fun establishedPaths() {
    for (profile in listOf(WeChatHostProfile.WX_8078, WeChatHostProfile.WX_8080)) {
        reset()
        loader("A-valid.dex").use { cl ->
            val bridge = DexKitBridge(); val context = FeatureContext(bridge, cl); context.dexFinder().hostProfile = profile
            val resolver = FinderFeedDetailResolver.locate(context)
            ensure(resolver != null && resolver.resolve("78", "known", 20) != null, "verified ${profile.versionName} contract remains usable")
            ensure(bridge.queries == 0 && EvidenceLoader.Source.reads == 0, "verified ${profile.versionName} fast path remains reflection only")
            ensure(if (profile == WeChatHostProfile.WX_8078) HostSignals.networkCalls == 1 else HostSignals.cgiCalls == 1, "verified transport preserved")
        }
    }
    reset()
    loader("A-valid.dex").use { cl ->
        val bridge = DexKitBridge(); bridge.entries.add(MethodData(cl.loadClass("fixture.Legacy").declaredConstructors.single(), URI))
        val resolver = FinderFeedDetailResolver.locate(FeatureContext(bridge, cl))
        ensure(resolver?.resolve("77", "legacy", 20) != null && HostSignals.networkCalls == 1 && HostSignals.cgiCalls == 0, "unknown URI/four-argument legacy path retained")
        ensure(FinderDetailContract.forHost(null) == null, "unknown profile is never converted to an 81 allowlist entry")
    }
}

private fun actualApkCertificates() {
    data class Sample(val apk: String, val size: Long, val sha: String, val dex: String, val caller: String, val ctor: String, val dispatch: String, val code: Int, val maskPc: Int)
    val samples = mutableListOf(
        Sample(System.getenv("WECHAT_APK_8080") ?: error("Set WECHAT_APK_8080 for --verify-apks"), 286320088L, "024c53bfc192c463d56b66a676d9133f6d5b1cdcd435601d02d4f6632a333152", "classes9.dex", "Lxa1/r7;->am(JLjava/lang/String;I)Lpa6/l;",
            "Lth2/g4;-><init>(JLjava/lang/String;IILjava/lang/String;ZLcom/tencent/mm/protobuf/g;Lcom/tencent/mm/plugin/finder/storage/yn0;JLjava/lang/String;ZZLjava/lang/String;Lgd5/z03;ILgd5/r92;ZLgd5/ho6;Lcom/tencent/mm/protobuf/g;Ljava/lang/String;Lgd5/bb4;Ljava/lang/String;IILjava/lang/String;Ljava/lang/Integer;Lcom/tencent/mm/protobuf/g;Lgd5/c33;ZLjava/lang/String;Lgd5/jq2;Lgd5/rq2;ILkotlin/jvm/internal/j;)V", "Lth2/g4;->k()Lf06/g;", 0x8ec804, 0x88),
    )
    val constructor81 = "Ltk2/h4;-><init>(JLjava/lang/String;IILjava/lang/String;ZLcom/tencent/mm/protobuf/g;Lcom/tencent/mm/plugin/finder/storage/zp0;JLjava/lang/String;ZZLjava/lang/String;Lci5/t33;ILci5/wb2;ZLci5/yr6;Lcom/tencent/mm/protobuf/g;Ljava/lang/String;Lci5/ke4;Ljava/lang/String;IILjava/lang/String;Ljava/lang/Integer;Lcom/tencent/mm/protobuf/g;Lci5/w53;ZLjava/lang/String;Lci5/bt2;Lci5/mt2;ILkotlin/jvm/internal/j;)V"
    System.getenv("WECHAT_APK_8081")?.takeIf { it.isNotBlank() }?.let { apk ->
        samples.add(Sample(apk, 296164820L, "4b79d12f6ef12b396d3ba766553563f5010d8886057f37de01abc615f6a36b7a", "classes12.dex",
            "Lcom/tencent/mm/plugin/a8;->Bm(JLjava/lang/String;I)Leg6/l;", constructor81,
            "Ltk2/h4;->l()Lg56/g;", 0x2b25d4, 0x86))
    }
    System.getenv("WECHAT_APK_8081_3240")?.takeIf { it.isNotBlank() }?.let { apk ->
        samples.add(Sample(apk, 296719379L, "60d653e1ab015a9f7a186771fcde6f9dfaccb20ef0de7f38bc7a917d157d83db", "classes12.dex",
            "Lcom/tencent/mm/plugin/a8;->Bm(JLjava/lang/String;I)Leg6/l;", constructor81,
            "Ltk2/h4;->l()Lg56/g;", 0x2b24a4, 0x86))
    }
    ensure(samples.size >= 2, "Set WECHAT_APK_8081 or WECHAT_APK_8081_3240 for --verify-apks")
    for (sample in samples) {
        val file = File(sample.apk); val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(1024 * 1024); while (true) { val n = input.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) } }
        ensure(file.length() == sample.size && hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == sample.sha, "exact sample SHA/bytes ${file.name}")
        ZipFile(file).use { archive ->
            val bytes = archive.getInputStream(archive.getEntry(sample.dex)).use { it.readBytes() }
            ensure(Reader.proveBytes(bytes, sample.caller, sample.ctor, sample.dispatch) == true, "production native register certificate accepts ${file.name}")
            val mutated = bytes.copyOf(); val maskOperand = sample.code + 16 + sample.maskPc * 2 + 2
            mutated[maskOperand] = (mutated[maskOperand].toInt() xor 1).toByte()
            ensure(Reader.proveBytes(mutated, sample.caller, sample.ctor, sample.dispatch) == false, "actual sample caller with one changed mask bit is rejected")
            ensure(Reader.proveBytes(bytes, sample.caller, sample.ctor, sample.dispatch.replace("()", "(I)")) == false, "actual sample requires the correct dispatch signature/receiver")
            println("PASS production Finder certificate and two negative mutations: ${sample.sha}")
        }
    }
}

fun main(args: Array<String>) {
    hosts = args[0]; scratch = File(args[1])
    renamedAndFullResolver()
    rejectedNativeEvidence()
    missingEdgesAndAmbiguity()
    cacheAndCallbackFailures()
    establishedPaths()
    if ("--verify-apks" in args) actualApkCertificates()
    println("Complete production Finder v2 contract/locator/reader/resolver: assertions=$assertions PASS; synthetic hooks/host metadata, read-only APK certificate when requested")
}
