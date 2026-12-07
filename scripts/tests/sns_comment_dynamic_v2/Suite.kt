package snscontractv2

import dev.yoo.compat.SnsCommentLayout
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.dexkit.SnsCommentLayoutResolver
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.hooks.core.FeatureContext
import dev.yoo.utils.KavaReflector
import fixture.Models
import fixture.Wire
import java.util.concurrent.CancellationException

private var assertions = 0
private fun expect(wanted: Any?, actual: Any?, label: String) {
    check(wanted == actual) { "$label: wanted=[$wanted], actual=[$actual]" }; assertions++
}
private fun node(): Models.Renamed = Models.Renamed().apply {
    author = "alice"; words = "body"; kind = 2; born = 42; token = 0; server = 0L
    otherId = 901L; falseId = 902; other = "reply-user"
}
private fun mapping() {
    Wire.map(Models.Legacy::class.java, "d:1", "g:4", "h:5", "i:6", "m:7", "n:8", "q:11", "r:12", "reply:9")
    Wire.map(Models.Renamed::class.java, "author:1", "kind:4", "words:5", "born:6", "token:7", "falseId:8", "otherId:11", "server:12", "other:9")
    Wire.map(Models.WrongServer::class.java, "author:1", "kind:4", "words:5", "born:6", "token:7", "server:12", "otherId:11")
    Wire.map(Models.WrongLocal::class.java, "author:1", "kind:4", "words:5", "born:6", "token:7", "server:12")
}
private fun probeTests(): SnsCommentLayout {
    mapping(); Wire.reset()
    val legacy = checkNotNull(SnsCommentLayout.probe(Models.Legacy::class.java))
    expect(1, Wire.serialized, "one legacy serialization")
    expect(1, Wire.constructed, "one fresh legacy DTO")
    val old = Models.Legacy().apply { d = "old"; g = 2; h = "原文"; i = 81; m = 17; q = 9999L; r = 456L }
    expect("原文", legacy.content(old), "legacy content h proven")
    expect(81, legacy.createTime(old), "legacy time i proven")
    expect(17, legacy.localId(old), "legacy int m proven")
    expect(456L, legacy.serverId(old), "legacy r before q")
    val renamed = checkNotNull(SnsCommentLayout.probe(Models.Renamed::class.java))
    val user = node()
    val serialized = Wire.serialized
    expect("body", renamed.content(user), "renamed content")
    expect(42, renamed.createTime(user), "renamed time")
    expect(0L, renamed.serverId(user), "positive decoy long ignored")
    expect(0, renamed.localId(user), "positive decoy int ignored")
    expect(serialized, Wire.serialized, "reads do not serialize user")
    expect(null, legacy.content(user), "cross DTO read rejected")
    expect(false, legacy.markContent(user, "bad"), "cross DTO mutation rejected")
    expect(null, SnsCommentLayout.probe(Models.WrongServer::class.java), "int cannot prove 64 bit ID")
    expect(null, SnsCommentLayout.probe(Models.WrongLocal::class.java), "long cannot prove int ID")
    expect(null, SnsCommentLayout.probe(Models.WrongShape::class.java), "unrelated instance behavior rejected before construction")
    for (failure in listOf("empty", "missing", "duplicate", "oversize", "malformed")) {
        Wire.behavior = failure
        expect(null, SnsCommentLayout.probe(Models.Renamed::class.java), "reject wire $failure")
    }
    Wire.behavior = "throw"
    try { SnsCommentLayout.probe(Models.Renamed::class.java); error("serializer throw swallowed") }
    catch (failure: java.lang.reflect.InvocationTargetException) { expect(java.io.IOException::class.java, failure.cause?.javaClass, "serializer failure visible") }
    Wire.behavior = "ok"
    val descriptor = renamed.descriptor()
    val count = Wire.serialized
    val constructors = Wire.constructed
    expect(Models.Renamed::class.java, SnsCommentLayout.restore(descriptor, javaClassLoader)?.nodeClass(), "descriptor restores")
    expect(count, Wire.serialized, "cache restore has no sentinel serialize")
    expect(constructors, Wire.constructed, "cache restore has no DTO constructor")
    expect(null, SnsCommentLayout.restore(descriptor.replace("|words|", "|token|"), javaClassLoader), "descriptor type mismatch rejected")
    expect(null, SnsCommentLayout.restore(descriptor.replace("|server|long", "|otherId|int"), javaClassLoader), "descriptor claimed type rejected")
    expect(null, SnsCommentLayout.restore(descriptor.replace(SnsCommentLayout.SCHEMA, "old-schema"), javaClassLoader), "schema mismatch rejected")
    expect(null, SnsCommentLayout.restore(descriptor + "\nextra", javaClassLoader), "descriptor arity rejected")
    Thread.currentThread().interrupt()
    try { SnsCommentLayout.probe(Models.Renamed::class.java); error("interrupt swallowed") }
    catch (_: CancellationException) { assertions++ } finally { Thread.interrupted() }
    return renamed
}
private val javaClassLoader: ClassLoader = Models::class.java.classLoader
private fun resolverTests() {
    Wire.reset(); DexMethodCache.store.values.clear(); DexMethodCache.key = "sns-runtime-a"
    val context = FeatureContext(javaClassLoader)
    val first = SnsCommentLayoutResolver(context)
    first.warmup(); expect(0, Wire.serialized, "warmup only enqueues")
    expect(null, first.ready(), "first callback cannot claim protection")
    DexInstallScheduler.drain()
    expect(1, Wire.serialized, "background proves once")
    expect(true, DexInstallScheduler.lastResult, "task succeeds only after layout publication")
    expect(Models.Renamed::class.java, first.ready()?.nodeClass(), "generic class ready")
    first.observeCommentClass(Models.Renamed::class.java); DexInstallScheduler.drain()
    expect(1, Wire.serialized, "ready callbacks do not probe")
    val cold = SnsCommentLayoutResolver(context); cold.warmup(); DexInstallScheduler.drain()
    expect(true, cold.ready() != null, "cold startup cache restored")
    expect(1, Wire.serialized, "cold cache no serialization")
    for (part in listOf("name", "code", "apk", "patch", "loaderFingerprint", "abi", "sourceTimestamp")) {
        DexMethodCache.key = "sns-runtime-changed-$part"
        expect(null, cold.ready(), "runtime $part invalidates in memory")
        DexInstallScheduler.drain()
        expect(true, cold.ready() != null, "runtime $part reproves")
    }
    val beforeBack = Wire.serialized
    DexMethodCache.key = "sns-runtime-a"; expect(null, cold.ready(), "returning runtime not stale current")
    DexInstallScheduler.drain(); expect(true, cold.ready() != null, "returning runtime restores cache")
    expect(beforeBack, Wire.serialized, "returning runtime uses old partition without reprobe")
    DexMethodCache.key = "sns-runtime-during-probe"
    Wire.during = Runnable { DexMethodCache.key = "sns-runtime-after-probe" }
    expect(null, cold.ready(), "queue probe before runtime changes")
    DexInstallScheduler.drain()
    expect(false, DexMethodCache.store.values.keys.any { "sns-runtime-during-probe" in it }, "stale probe never caches")
    expect(null, cold.ready(), "stale probe not published")
    DexInstallScheduler.drain(); expect(true, cold.ready() != null, "new runtime succeeds")
    DexMethodCache.key = "sns-runtime-close"
    val closed = SnsCommentLayoutResolver(context); closed.warmup(); closed.close()
    val prior = Wire.serialized; DexInstallScheduler.drain()
    expect(false, DexInstallScheduler.lastResult, "closed request is not installed")
    expect(prior, Wire.serialized, "closed queued resolver never probes")
    expect(null, closed.ready(), "closed resolver stays unavailable")
    DexMethodCache.key = "sns-runtime-no-generic"; KavaReflector.snsOverride = fixture.RawSnsObject::class.java
    val raw = SnsCommentLayoutResolver(context); raw.warmup(); DexInstallScheduler.drain()
    expect(false, DexInstallScheduler.lastResult, "missing generic cannot claim installed")
    expect(false, DexInstallScheduler.retryLast(), "missing generic waits through existing finite retry")
    expect(null, raw.ready(), "raw generic remains unavailable")
    val beforeObserved = Wire.serialized
    raw.observeCommentClass(Models.Renamed::class.java)
    expect(null, raw.ready(), "class callback is still unprotected until queue drains")
    expect(beforeObserved, Wire.serialized, "observing Class does not serialize in callback")
    DexInstallScheduler.drain(); expect(true, raw.ready() != null, "observed Class proven later")
    KavaReflector.snsOverride = null
    for (behavior in listOf("missing", "duplicate")) {
        DexMethodCache.key = "sns-runtime-failed-$behavior"; Wire.behavior = behavior
        val failed = SnsCommentLayoutResolver(context); val start = Wire.serialized
        failed.warmup(); DexInstallScheduler.drain()
        expect(false, DexInstallScheduler.lastResult, "semantic $behavior task not installed")
        repeat(2) { expect(false, DexInstallScheduler.retryLast(), "semantic $behavior retry never claims ready") }
        failed.observeCommentClass(Models.Renamed::class.java); DexInstallScheduler.drain()
        repeat(3) { expect(null, failed.ready(), "failed $behavior remains unavailable") }
        expect(start + 1, Wire.serialized, "failed $behavior at most one probe per runtime/type")
        expect(false, DexMethodCache.store.values.keys.any { "sns-runtime-failed-$behavior" in it }, "failed $behavior no cache")
    }
    for (transient in listOf("throw", "budget")) {
        DexMethodCache.key = "sns-runtime-transient-$transient"
        Wire.behavior = if (transient == "throw") "throw" else "ok"
        // A synthetic serializer stall exercises the production post-call 250ms budget check.
        if (transient == "budget") Wire.during = Runnable { Thread.sleep(300) }
        val recovering = SnsCommentLayoutResolver(context); val start = Wire.serialized
        recovering.warmup(); DexInstallScheduler.drain()
        expect(false, DexInstallScheduler.lastResult, "transient $transient returns false to scheduler")
        expect(null, recovering.ready(), "transient $transient first attempt not ready")
        expect(start + 1, Wire.serialized, "transient $transient first probe executed once")
        expect(false, DexMethodCache.store.values.keys.any { "sns-runtime-transient-$transient" in it }, "transient $transient no failed cache")
        Wire.behavior = "ok"
        expect(true, DexInstallScheduler.retryLast(), "existing scheduler retry recovers $transient")
        expect(true, recovering.ready() != null, "retry $transient publishes layout")
        expect(start + 2, Wire.serialized, "transient $transient allows exactly the next attempt")
        expect(true, DexMethodCache.store.values.keys.any { "sns-runtime-transient-$transient" in it }, "recovered $transient layout cached")
        recovering.close()
    }
    for (behavior in listOf("cancel", "interrupt")) {
        DexMethodCache.key = "sns-runtime-$behavior"; Wire.behavior = behavior
        val cancelled = SnsCommentLayoutResolver(context); cancelled.warmup()
        try { DexInstallScheduler.drain(); error("$behavior swallowed") }
        catch (_: CancellationException) { assertions++ }
        if (behavior == "interrupt") expect(true, Thread.interrupted(), "wrapped interrupt flag preserved")
        expect(null, cancelled.ready(), "$behavior never publishes")
        expect(false, DexMethodCache.store.values.keys.any { "sns-runtime-$behavior" in it }, "$behavior never caches")
    }
    Wire.behavior = "ok"; DexMethodCache.key = ""
    val blankKey = SnsCommentLayoutResolver(context); blankKey.warmup()
    expect(null, blankKey.ready(), "blank runtime key disabled")
    expect(0, DexInstallScheduler.pending, "blank runtime does not queue work")
    first.close(); cold.close(); raw.close()
}
private fun commentTests(layout: SnsCommentLayout) {
    Wire.reset()
    val contract = CommentHarness("[deleted]")
    val fallback = "fallback:alice:42:body"
    expect("svr:123", contract.key(node().apply { server = 123L; token = 456 }, layout), "server before local")
    expect("local:456", contract.key(node().apply { token = 456 }, layout), "local before fallback")
    expect(fallback, contract.key(node(), layout), "positive decoy IDs ignored")
    expect(fallback, contract.key(node().apply { server = -1; token = -2 }, layout), "nonpositive IDs ignored")
    expect("fallback:alice:0:body", contract.key(node().apply { born = -42 }, layout), "nonpositive time preserves old fallback")
    expect("fallback:bob:42:body", contract.key(node().apply { author = "bob" }, layout), "username semantic retained")
    val faulty = node()
    KavaReflector.faultyReceiver = faulty
    for (field in listOf("server", "token")) {
        KavaReflector.faultyReads[field] = null
        expect(fallback, contract.key(faulty, layout), "missing $field falls back")
        KavaReflector.faultyReads.clear()
    }
    for (bad in listOf<Any?>(123, 123.0, 123.toShort(), "123", null)) {
        KavaReflector.faultyReads["server"] = bad
        expect(fallback, contract.key(faulty, layout), "server strictly boxed Long, no coercion")
    }
    KavaReflector.faultyReads.clear()
    for (bad in listOf<Any?>(456L, 4294967297L, 456.0, 456.toShort(), "456", null)) {
        KavaReflector.faultyReads["token"] = bad
        expect(fallback, contract.key(faulty, layout), "local strictly boxed Int, no coercion")
    }
    KavaReflector.faultyReads.clear()
    for (bad in listOf<Any?>(42L, 42.0, 42.toShort(), "42", null)) {
        KavaReflector.faultyReads["born"] = bad
        expect("fallback:alice:0:body", contract.key(faulty, layout), "time strictly boxed Int, no alternate numeric")
    }
    KavaReflector.faultyReads.clear()
    for (bad in listOf<Any?>(null, 7)) {
        KavaReflector.faultyReads["words"] = bad
        KavaReflector.faultyReads["token"] = "must-not-be-content"
        val writes = KavaReflector.writes.size
        expect(false, contract.mark(faulty, layout), "wrong/missing content never falls back to another String")
        expect("fallback:alice:42:", contract.key(faulty, layout), "wrong content and String ID rejected")
        expect(writes, KavaReflector.writes.size, "wrong content leaves every field untouched")
    }
    KavaReflector.faultyReads.clear(); KavaReflector.faultyReceiver = null
    val ordinary = node().apply { words = "正文" }
    KavaReflector.writes.clear()
    expect(true, contract.mark(ordinary, layout), "mark succeeds")
    expect("[deleted] 正文", ordinary.words, "prefix mark")
    expect(listOf("words"), KavaReflector.writes.toList(), "only verified content written")
    expect("fallback:alice:42:正文", contract.key(ordinary, layout), "identity stable after mark")
    expect(901L, ordinary.otherId, "mark preserves decoy long")
    expect(902, ordinary.falseId, "mark preserves decoy int")
    expect(true, contract.mark(ordinary, layout), "idempotent mark")
    expect("[deleted] 正文", ordinary.words, "does not duplicate")
    expect(listOf("words"), KavaReflector.writes.toList(), "second mark performs no write")
    val embedded = node().apply { words = "text [deleted] already" }
    expect(true, contract.mark(embedded, layout), "embedded mark retained")
    expect("text [deleted] already", embedded.words, "embedded not rewritten")
    val blank = node().apply { words = "" }
    expect(true, contract.mark(blank, layout), "blank marked")
    expect("[deleted]", blank.words, "blank mark only")
    expect("fallback:alice:42:", contract.key(blank, layout), "blank stable key")
    val absent = node().apply { words = null; other = "not body" }
    expect(false, contract.mark(absent, layout), "null body never uses another string")
    expect("fallback:alice:42:", contract.key(absent, layout), "null body empty key")
    val old = node().apply { server = 11 }
    val new = node().apply { server = 11; words = "body refreshed" }
    expect(null, contract.merge(listOf(old), mutableListOf(new), layout).first, "server identity dedup retained")
    val removed = node().apply { server = 22; words = "removed" }
    val fake = node().apply { token = 0x80000042.toInt(); server = 0 }
    val result = contract.merge(listOf(old, removed, fake), mutableListOf(new), layout)
    expect(true, result.first != null, "removed real node restored")
    expect(2, result.second.nodes.size, "fake excluded and existing deduped")
    expect("[deleted] removed", removed.words, "restored comment marked")
    expect(2, result.second.count, "comment count matches merged list")
    expect(null, contract.merge(listOf(removed), mutableListOf(removed), layout).first, "restored identity dedupes next write")
    val legacy = Models.Legacy().apply { h = "unproved" }
    expect(null, contract.merge(listOf(legacy), mutableListOf(new), layout).first, "mixed runtime classes fail whole merge")
    expect("unproved", legacy.h, "mixed merge no mutation")
    expect(0, Wire.serialized, "all key/mark/fake/merge callbacks avoid DTO serialization")
}
fun main() {
    val layout = probeTests(); resolverTests(); commentTests(layout)
    println("PASS: $assertions SNS dynamic v2 assertions; skipped=0")
    println("Production layout/resolver and extracted key/mark/merge bodies; synthetic JVM only, no APK classes/DB/ART/Gradle/network.")
}
