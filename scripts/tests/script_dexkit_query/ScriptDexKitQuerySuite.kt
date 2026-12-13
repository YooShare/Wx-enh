package dev.yoo.hooks.items.script

import android.content.Context
import dev.yoo.dexkit.DexBridgeHolder
import dev.yoo.dexkit.DexMethodCache
import dev.yoo.hooks.core.DexInstallScheduler
import dev.yoo.utils.HLog
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Constructor
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.net.URLClassLoader
import java.nio.file.Paths
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val OWNER = "fixture.SyntheticTargets\$Owner"
private const val OTHER = "fixture.SyntheticTargets\$Other"
private const val CTOR = "fixture.SyntheticTargets\$ConstructorOwner"
private val loader = ScriptDexKitBridge::class.java.classLoader
private var assertions = 0
private val cases = mutableListOf<String>()

private fun verify(value: Boolean, reason: String) {
    assertions++
    check(value) { reason }
}

private fun test(name: String, body: () -> Unit) {
    HLog.errors.set(0)
    MethodData.methodResolutions.set(0)
    MethodData.constructorResolutions.set(0)
    body()
    verify(cases.add(name), "duplicate test name")
    println("PASS $name")
}

private fun direct() = MethodData(OWNER, "direct", "java.lang.String")
private fun other() = MethodData(OTHER, "other")
private fun ctor() = MethodData(CTOR, "<init>", "java.lang.String")
private fun owner() = Class.forName(OWNER, false, loader)
private fun otherClass() = Class.forName(OTHER, false, loader)
private fun ctorClass() = Class.forName(CTOR, false, loader)
private fun bridge(native: DexKitBridge, context: Context = Context(), hostLoader: ClassLoader = loader) =
    ScriptDexKitBridge(native, null, hostLoader, context)

private fun await(latch: CountDownLatch, purpose: String) {
    verify(latch.await(10, TimeUnit.SECONDS), "timed out: $purpose")
}

private fun mutateMembers(values: List<Member>) {
    (values as MutableList<Member>).clear()
    values.add(otherClass().getDeclaredMethod("other"))
}

fun main(args: Array<String>) {
    test("direct-member-does-not-expand-matching-class") {
        val native = DexKitBridge().apply {
            methods = java.util.function.Function { listOf(direct()) }
            classes = java.util.function.Function { listOf(ClassData(OWNER)) }
        }
        val result = bridge(native).findMemberList("scan-anchor")
        verify(result == listOf(owner().getDeclaredMethod("direct", String::class.java)), "only direct method")
        verify(result.none { it.name == "unrelatedZeroArg" || it is Constructor<*> }, "unrelated members excluded")
        verify(native.methodTotal() == 1 && native.classTotal() == 0, "no native class expansion")
    }
    test("class-only-anchor-does-not-return-members") {
        val native = DexKitBridge().apply { classes = java.util.function.Function { listOf(ClassData(OWNER)) } }
        verify(bridge(native).findMemberList("class-only").isEmpty(), "class-only has no direct member")
        verify(native.classTotal() == 0, "member lookup must not run class query")
    }
    test("method-constructor-and-static-initializer-metadata") {
        val native = DexKitBridge().apply {
            methods = java.util.function.Function { listOf(direct(), ctor(), MethodData(OWNER, "<clinit>")) }
        }
        val sdk = bridge(native)
        val result = sdk.findMemberList("mixed")
        verify(result.size == 2 && result[0] is Method && result[1] is Constructor<*>, "method/ctor returned")
        verify(result[1] == ctorClass().getDeclaredConstructor(String::class.java), "correct ctor reflection")
        verify(MethodData.methodResolutions.get() == 1 && MethodData.constructorResolutions.get() == 1,
            "metadata selects the correct reflection API; clinit is skipped")
        verify(sdk.findMemberList("mixed") == result && native.methodTotal() == 1, "mixed result cached")
        verify(HLog.errors.get() == 0, "static initializer is not a resolution failure")
    }
    test("duplicate-direct-members-keep-first-order") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct(), other(), direct(), ctor(), ctor()) } }
        val result = bridge(native).findMemberList("duplicates")
        verify(result.size == 3 && result.map { it.declaringClass.name } == listOf(OWNER, OTHER, CTOR), "stable dedup")
    }
    test("class-list-preserves-declared-classes-and-method-constructor-owners") {
        val native = DexKitBridge().apply {
            classes = java.util.function.Function { listOf(ClassData(OTHER), ClassData(OTHER)) }
            methods = java.util.function.Function { listOf(direct(), ctor()) }
        }
        val sdk = bridge(native)
        verify(sdk.findClassList("classes") == listOf(otherClass(), owner(), ctorClass()), "class then owner order")
        verify(sdk.findMemberList("classes").size == 2, "method cache shared with class lookup")
        verify(native.classTotal() == 1 && native.methodTotal() == 1, "each native subquery once")
    }
    test("joint-member-hit-skips-single-string-fallback") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { key -> if (key.size == 2) listOf(direct()) else listOf(other()) } }
        val sdk = bridge(native)
        verify(sdk.findMemberList("a", "b").single().declaringClass.name == OWNER, "joint direct hit")
        verify(native.methodTotal() == 1 && native.methodCount("a") == 0, "no unnecessary fallback")
    }
    test("joint-member-miss-fallback-and-all-subqueries-cached") {
        val native = DexKitBridge().apply {
            methods = java.util.function.Function { key -> when (key) {
                listOf("a") -> listOf(direct())
                listOf("b") -> listOf(other())
                else -> emptyList()
            } }
        }
        val sdk = bridge(native)
        repeat(3) { verify(sdk.findMemberList("a", "b").map { it.declaringClass.name } == listOf(OWNER, OTHER), "fallback order") }
        verify(native.methodCount("a", "b") == 1 && native.methodCount("a") == 1 && native.methodCount("b") == 1,
            "joint empty and single positive cached independently")
        verify(sdk.findMemberList("a").size == 1 && native.methodTotal() == 3, "standalone reuses fallback query")
    }
    test("joint-class-miss-fallback-and-subquery-cache") {
        val native = DexKitBridge().apply {
            classes = java.util.function.Function { key -> if (key == listOf("a")) listOf(ClassData(OTHER)) else emptyList() }
            methods = java.util.function.Function { key -> if (key == listOf("b")) listOf(ctor()) else emptyList() }
        }
        val sdk = bridge(native)
        repeat(3) { verify(sdk.findClassList("a", "b") == listOf(otherClass(), ctorClass()), "class fallback keeps owners") }
        verify(native.methodTotal() == 3 && native.classTotal() == 3, "joint miss and each single native query once")
    }
    test("single-and-joint-negative-results-are-cached") {
        val native = DexKitBridge()
        val sdk = bridge(native)
        repeat(3) {
            verify(sdk.findMemberList("a", "b").isEmpty(), "negative joint")
            verify(sdk.findMemberList("a").isEmpty(), "negative single")
        }
        verify(native.methodTotal() == 3 && native.classTotal() == 0, "negative fallback queries reused")
        repeat(2) { verify(sdk.findClassList("a", "b").isEmpty(), "negative classes") }
        verify(native.methodTotal() == 3 && native.classTotal() == 3, "negative method owners reused across APIs")
    }
    test("list-varargs-string-object-and-nested-arrays-normalize") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = bridge(native)
        val forms: List<Any> = listOf("one", listOf("one"), arrayOf("one"), arrayOf<Any?>(null, "one"))
        forms.forEach { verify(sdk.findMemberList(it).size == 1, "Any overload accepts ${it.javaClass.name}") }
        verify(sdk.findMemberList(listOf("one")).size == 1, "List overload")
        verify(sdk.findMemberList("one").size == 1, "vararg overload")
        verify(native.methodTotal() == 1, "all one-string forms share a cache entry")
        val nested: Any = arrayOf<Any?>("mix", intArrayOf(7, 8), listOf(null, " ", arrayOf("tail")))
        verify(sdk.findMemberList(nested).size == 1, "nested object/primitive arrays")
        verify(native.methodCount("mix", "7", "8", "tail") == 1, "recursive array normalization")
        val classForms: List<Any> = listOf("one", listOf("one"), arrayOf("one"), arrayOf<Any>(listOf("one")))
        classForms.forEach { verify(sdk.findClassList(it) == listOf(owner()), "class Any overload") }
        verify(sdk.findClassList(listOf("one")) == listOf(owner()), "class List overload")
        verify(sdk.findClassList("one") == listOf(owner()), "class vararg overload")
        verify(native.classTotal() == 1 && native.methodTotal() == 2, "class normalized forms reuse native member query")
    }
    test("blank-null-inputs-return-independent-mutable-empty-lists") {
        val native = DexKitBridge()
        val sdk = bridge(native)
        val a = sdk.findMemberList(null as Any?)
        val b = sdk.findMemberList(null as List<String>?)
        val c = sdk.findMemberList("", " ", "\n")
        val d = sdk.findMemberList()
        listOf(a, b, c, d).forEach { values -> verify(values.isEmpty(), "blank result"); mutateMembers(values) }
        val classes = sdk.findClassList(null as Any?)
        (classes as MutableList<Class<*>>).add(owner())
        verify(sdk.findClassList(" ").isEmpty() && sdk.findMemberList().isEmpty(), "empty callers cannot pollute others")
        verify(native.methodTotal() == 0 && native.classTotal() == 0, "no native query for empty input")
    }
    test("member-cache-returns-independent-mutable-copies") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = bridge(native)
        val first = sdk.findMemberList("copy")
        val second = sdk.findMemberList("copy")
        mutateMembers(first)
        verify(first !== second && second.single().declaringClass.name == OWNER, "independent lists")
        verify(sdk.findMemberList("copy") == second && native.methodTotal() == 1, "caller mutation cannot change cache")
    }
    test("class-cache-returns-independent-mutable-copies") {
        val native = DexKitBridge().apply { classes = java.util.function.Function { listOf(ClassData(OWNER)) } }
        val sdk = bridge(native)
        val first = sdk.findClassList("copy")
        (first as MutableList<Class<*>>).clear()
        first.add(otherClass())
        verify(sdk.findClassList("copy") == listOf(owner()), "class cache independent")
        verify(native.methodTotal() == 1 && native.classTotal() == 1, "class and method miss cached")
    }
    test("cached-empty-results-remain-mutable-and-unpolluted") {
        val native = DexKitBridge()
        val sdk = bridge(native)
        mutateMembers(sdk.findMemberList("empty"))
        (sdk.findClassList("empty") as MutableList<Class<*>>).add(owner())
        verify(sdk.findMemberList("empty").isEmpty() && sdk.findClassList("empty").isEmpty(), "cached empties independent")
        verify(native.methodTotal() == 1 && native.classTotal() == 1, "empty copies do not cause requery")
    }
    test("query-order-is-part-of-key-and-preserves-result-order") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { key -> if (key == listOf("a", "b")) listOf(direct()) else listOf(other()) } }
        val sdk = bridge(native)
        verify(sdk.findMemberList("a", "b").single().declaringClass.name == OWNER, "forward key")
        verify(sdk.findMemberList("b", "a").single().declaringClass.name == OTHER, "reverse key")
        sdk.findMemberList("a", "b")
        verify(native.methodTotal() == 2, "ordered list keys stay independent")
    }
    test("anchor-delimiters-and-hash-collisions-do-not-alias") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { key ->
            if (key == listOf("a|b", "c") || key == listOf("Aa")) listOf(direct()) else listOf(other())
        } }
        val sdk = bridge(native)
        verify(sdk.findMemberList("a|b", "c").single().declaringClass.name == OWNER, "first separator arrangement")
        verify(sdk.findMemberList("a", "b|c").single().declaringClass.name == OTHER, "second separator arrangement")
        verify("Aa".hashCode() == "BB".hashCode(), "fixture actually collides")
        verify(sdk.findMemberList("Aa").single().declaringClass.name == OWNER, "first hash collision")
        verify(sdk.findMemberList("BB").single().declaringClass.name == OTHER, "second hash collision")
        verify(native.methodTotal() == 4, "no key alias")
    }
    test("class-and-member-query-kinds-have-independent-cache-entries") {
        val native = DexKitBridge().apply {
            methods = java.util.function.Function { listOf(direct()) }
            classes = java.util.function.Function { listOf(ClassData(OTHER)) }
        }
        val sdk = bridge(native)
        verify(sdk.findMemberList("same").size == 1, "member query")
        verify(sdk.findClassList("same") == listOf(otherClass(), owner()), "class query not mistaken for member result")
        verify(native.methodTotal() == 1 && native.classTotal() == 1, "independent native kinds, shared member owners")
    }
    test("bridge-instances-do-not-share-resolved-member-cache") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val first = bridge(native)
        val second = bridge(native)
        verify(first.findMemberList("instance").single().declaringClass.name == OWNER, "first instance")
        native.methods = java.util.function.Function { listOf(other()) }
        verify(second.findMemberList("instance").single().declaringClass.name == OTHER, "second queries independently")
        verify(first.findMemberList("instance").single().declaringClass.name == OWNER, "first cache is instance scoped")
        verify(native.methodTotal() == 2, "no global Method cache")
    }
    test("runtime-key-fields-are-revalidated-for-every-query") {
        val context = Context()
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = bridge(native, context)
        val before = DexMethodCache.identityReads.get()
        sdk.findMemberList("runtime")
        sdk.findMemberList("runtime")
        verify(DexMethodCache.identityReads.get() - before == 7, "outer identity fence and each cold/warm query checked")
        val mutations: List<() -> Unit> = listOf(
            { context.versionName = "upgraded" }, { context.versionCode++ }, { context.clientVersion = "client-2" },
            { context.apkStamp = "apk-2" }, { context.patch = "patch-2" }, { context.loaderFingerprint = "loader-2" }
        )
        mutations.forEachIndexed { index, mutate ->
            mutate()
            sdk.findMemberList("runtime")
            sdk.findMemberList("runtime")
            verify(native.methodTotal() == index + 2, "runtime field $index invalidates exactly once")
        }
        context.versionName = "8.0.synthetic"
        sdk.findMemberList("runtime")
        verify(native.methodTotal() == 8, "runtime downgrade also invalidates")
    }
    test("missing-or-blank-runtime-identity-disables-cache-and-clears-old-results") {
        var identity: String? = "present"
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = ScriptDexKitBridge(native, null, loader, runtimeIdentity = { identity })
        sdk.findMemberList("identity")
        identity = null
        repeat(2) { sdk.findMemberList("identity") }
        identity = " "
        repeat(2) { sdk.findMemberList("identity") }
        identity = "present"
        sdk.findMemberList("identity")
        sdk.findMemberList("identity")
        verify(native.methodTotal() == 6, "no incomplete identity or stale old cache")
    }
    test("legacy-three-argument-constructor-is-preserved-without-unsafe-cache") {
        val signature = ScriptDexKitBridge::class.java.getConstructor(DexKitBridge::class.java, DexBridgeHolder::class.java, ClassLoader::class.java)
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = signature.newInstance(native, null, loader)
        repeat(2) { verify(sdk.findMemberList("old-signature").size == 1, "old constructor works") }
        verify(native.methodTotal() == 2, "missing Context does not use a fabricated stable identity")
    }
    test("context-constructor-calls-current-project-runtime-key") {
        val signature = ScriptDexKitBridge::class.java.getConstructor(DexKitBridge::class.java, DexBridgeHolder::class.java, ClassLoader::class.java, Context::class.java)
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val context = Context()
        val before = DexMethodCache.identityReads.get()
        val sdk = signature.newInstance(native, null, loader, context)
        verify(DexMethodCache.identityReads.get() == before, "identity not frozen at construction")
        repeat(2) { sdk.findMemberList("context") }
        context.patch = "new-patch"
        sdk.findMemberList("context")
        verify(native.methodTotal() == 2 && DexMethodCache.identityReads.get() - before == 11, "live project identity source")
    }
    test("classloader-boundaries-preserve-distinct-reflection-identities") {
        val url = Paths.get(args.single()).toUri().toURL()
        URLClassLoader(arrayOf(url), ClassLoader.getPlatformClassLoader()).use { firstLoader ->
            URLClassLoader(arrayOf(url), ClassLoader.getPlatformClassLoader()).use { secondLoader ->
                val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
                val first = bridge(native, hostLoader = firstLoader)
                val second = bridge(native, hostLoader = secondLoader)
                val a = first.findMemberList("loader").single()
                val b = second.findMemberList("loader").single()
                verify(a.declaringClass.name == b.declaringClass.name && a.declaringClass !== b.declaringClass, "same descriptor, distinct types")
                verify(a.declaringClass.classLoader === firstLoader && b.declaringClass.classLoader === secondLoader, "current loader resolution")
                verify(first.findMemberList("loader").single() == a && second.findMemberList("loader").single() == b, "each loader cache stable")
                verify(native.methodTotal() == 2, "loaders never share cached Method")
            }
        }
    }
    test("runtime-changing-during-native-query-cannot-cache-old-result-under-new-key") {
        val context = Context()
        val calls = AtomicInteger()
        val native = DexKitBridge().apply { methods = java.util.function.Function {
            if (calls.incrementAndGet() == 1) { context.patch = "patch-2"; listOf(direct()) } else listOf(other())
        } }
        val sdk = bridge(native, context)
        verify(sdk.findMemberList("in-flight").isEmpty(), "changed-runtime result must not reach a hook caller")
        repeat(2) { verify(sdk.findMemberList("in-flight").single().declaringClass.name == OTHER, "new runtime must requery") }
        verify(native.methodTotal() == 2, "old result not cached with new identity")
        context.patch = "patch-1"
        sdk.findMemberList("in-flight")
        verify(native.methodTotal() == 3, "old runtime entries were cleared")
    }
    test("runtime-change-with-concurrent-waiter-does-not-pollute-new-runtime") {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val waiting = CountDownLatch(1)
        val calls = AtomicInteger()
        val context = Context()
        val native = DexKitBridge().apply { methods = java.util.function.Function {
            if (calls.incrementAndGet() == 1) { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)); listOf(direct()) }
            else listOf(other())
        } }
        val sdk = bridge(native, context)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val first = pool.submit(Callable { sdk.findMemberList("waiting") })
            await(entered, "first native query")
            context.patch = "patch-2"
            val second = pool.submit(Callable { waiting.countDown(); sdk.findMemberList("waiting") })
            await(waiting, "second caller ready")
            release.countDown()
            verify(first.get(10, TimeUnit.SECONDS).isEmpty(), "old in-flight caller fails closed")
            verify(second.get(10, TimeUnit.SECONDS).single().declaringClass.name == OTHER, "new waiter receives new query")
            verify(sdk.findMemberList("waiting").single().declaringClass.name == OTHER && native.methodTotal() == 2, "new cache stable")
        } finally { release.countDown(); pool.shutdownNow() }
    }
    test("bounded-lru-evicts-whole-query-and-refreshes-hit-recency") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = bridge(native)
        repeat(64) { verify(sdk.findMemberList("key-$it").size == 1, "populate cache $it") }
        sdk.findMemberList("key-0")
        sdk.findMemberList("key-64")
        verify(native.methodTotal() == 65, "65th query loaded")
        sdk.findMemberList("key-0")
        verify(native.methodTotal() == 65, "recently accessed query retained")
        sdk.findMemberList("key-1")
        verify(native.methodTotal() == 66, "oldest query fully evicted")
    }
    test("query-result-larger-than-cache-limit-is-never-truncated") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { (0 until 96).map { MethodData("fixture.WideTargets", "m$it") } } }
        val sdk = bridge(native)
        val first = sdk.findMemberList("wide-direct-result")
        verify(first.size == 96 && first.map { it.name } == (0 until 96).map { "m$it" }, "all direct members retained")
        verify(sdk.findMemberList("wide-direct-result") == first && native.methodTotal() == 1, "whole result cached without cap")
    }
    test("concurrent-same-key-calls-run-native-once-and-get-independent-copies") {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val ready = CountDownLatch(8)
        val start = CountDownLatch(1)
        val native = DexKitBridge().apply { methods = java.util.function.Function {
            entered.countDown(); check(release.await(10, TimeUnit.SECONDS)); listOf(direct())
        } }
        val sdk = bridge(native)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val futures = (0 until 8).map { pool.submit(Callable {
                ready.countDown(); check(start.await(10, TimeUnit.SECONDS)); sdk.findMemberList("concurrent")
            }) }
            await(ready, "concurrent callers ready")
            start.countDown()
            await(entered, "native started")
            release.countDown()
            val results = futures.map { it.get(10, TimeUnit.SECONDS) }
            results.forEach { verify(it.single().declaringClass.name == OWNER, "each concurrent result") }
            verify(results.indices.all { a -> results.indices.all { b -> a == b || results[a] !== results[b] } }, "each caller gets new list")
            mutateMembers(results.first())
            verify(results.drop(1).all { it.single().declaringClass.name == OWNER }, "copies stay independent")
            verify(native.methodTotal() == 1 && sdk.findMemberList("concurrent").single().declaringClass.name == OWNER, "single native query")
        } finally { release.countDown(); pool.shutdownNow() }
    }
    test("concurrent-class-and-member-calls-share-one-method-subquery") {
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = bridge(native)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val members = pool.submit(Callable { ready.countDown(); check(start.await(10, TimeUnit.SECONDS)); sdk.findMemberList("shared") })
            val classes = pool.submit(Callable { ready.countDown(); check(start.await(10, TimeUnit.SECONDS)); sdk.findClassList("shared") })
            await(ready, "class/member callers")
            start.countDown()
            verify(members.get(10, TimeUnit.SECONDS).size == 1 && classes.get(10, TimeUnit.SECONDS) == listOf(owner()), "both API results")
            verify(native.methodTotal() == 1 && native.classTotal() == 1, "single shared member query")
        } finally { start.countDown(); pool.shutdownNow() }
    }
    test("shared-native-lane-is-reentrant-for-existing-lane-and-nested-query-callback") {
        val native = DexKitBridge()
        lateinit var sdk: ScriptDexKitBridge
        native.methods = java.util.function.Function { key ->
            verify(DexInstallScheduler.isInDexKitTask(), "native under shared lane")
            if (key == listOf("outer")) verify(sdk.findMemberList("inner").size == 1, "nested cache query completed")
            listOf(direct())
        }
        sdk = bridge(native)
        DexInstallScheduler.runDexKitTask { verify(sdk.findMemberList("outer").size == 1, "caller already owns lane") }
        val second = bridge(native)
        verify(second.findMemberList("other-bridge").size == 1, "separate bridge also uses shared native lane")
        verify(native.methodTotal() == 3, "nested key and each bridge query once")
    }
    test("native-method-and-class-errors-are-logged-and-not-cached") {
        val methodAttempts = AtomicInteger()
        val native = DexKitBridge().apply { this.methods = java.util.function.Function {
            if (methodAttempts.incrementAndGet() == 1) throw IllegalStateException("synthetic native method failure")
            listOf(direct())
        } }
        val sdk = bridge(native)
        verify(sdk.findMemberList("failure").isEmpty(), "native failure returns empty compatibility result")
        repeat(2) { verify(sdk.findMemberList("failure").size == 1, "native method failure retried") }
        verify(native.methodTotal() == 2 && HLog.errors.get() == 1, "native failure not cached, logged once")
        val classAttempts = AtomicInteger()
        val classNative = DexKitBridge().apply { this.classes = java.util.function.Function {
            if (classAttempts.incrementAndGet() == 1) throw IllegalStateException("synthetic native class failure")
            listOf(ClassData(OWNER))
        } }
        val classSdk = bridge(classNative)
        verify(classSdk.findClassList("failure").isEmpty(), "native class failure")
        repeat(2) { verify(classSdk.findClassList("failure") == listOf(owner()), "native class failure retried") }
        verify(classNative.classTotal() == 2 && classNative.methodTotal() == 1 && HLog.errors.get() == 2, "no cached class error")
    }
    test("partial-method-or-constructor-resolution-is-not-cached") {
        val calls = AtomicInteger()
        val native = DexKitBridge().apply { methods = java.util.function.Function {
            if (calls.incrementAndGet() == 1) listOf(direct(), MethodData(OTHER, "missing"), MethodData(CTOR, "<init>"))
            else listOf(direct(), other(), ctor())
        } }
        val sdk = bridge(native)
        verify(sdk.findMemberList("partial").size == 1, "partial valid member still returned")
        repeat(2) { verify(sdk.findMemberList("partial").size == 3, "incomplete result retried") }
        verify(native.methodTotal() == 2 && HLog.errors.get() == 2, "neither method nor constructor exception creates cached subset")
        verify(sdk.findClassList("partial") == listOf(owner(), otherClass(), ctorClass()), "owner API reuses complete corrected members")
        verify(native.methodTotal() == 2, "corrected result cached")
    }
    test("partial-class-resolution-does-not-cache-subset") {
        val calls = AtomicInteger()
        val native = DexKitBridge().apply { classes = java.util.function.Function {
            if (calls.incrementAndGet() == 1) listOf(ClassData(OWNER), ClassData("fixture.MissingClass"))
            else listOf(ClassData(OWNER), ClassData(OTHER))
        } }
        val sdk = bridge(native)
        verify(sdk.findClassList("partial-class") == listOf(owner()), "partial valid class returned")
        repeat(2) { verify(sdk.findClassList("partial-class") == listOf(owner(), otherClass()), "missing class retried") }
        verify(native.classTotal() == 2 && native.methodTotal() == 1, "incomplete class result not cached, negative owners reused")
    }
    test("runtime-identity-errors-are-not-cached-as-negative-query-results") {
        val reads = AtomicInteger()
        val native = DexKitBridge().apply { methods = java.util.function.Function { listOf(direct()) } }
        val sdk = ScriptDexKitBridge(native, null, loader, runtimeIdentity = {
            if (reads.incrementAndGet() == 1) throw IllegalStateException("synthetic identity failure")
            "healthy-runtime"
        })
        verify(sdk.findMemberList("identity-failure").isEmpty(), "identity failure")
        repeat(2) { verify(sdk.findMemberList("identity-failure").size == 1, "identity operation retried") }
        verify(native.methodTotal() == 1 && HLog.errors.get() == 1, "identity error cannot poison cache")
    }
    test("caller-owned-query-list-cannot-mutate-cached-key") {
        val native = DexKitBridge().apply { methods = java.util.function.Function { key -> if (key == listOf("a")) listOf(direct()) else listOf(other()) } }
        val sdk = bridge(native)
        val strings = mutableListOf("a")
        verify(sdk.findMemberList(strings).single().declaringClass.name == OWNER, "first query")
        strings[0] = "b"
        verify(sdk.findMemberList(strings).single().declaringClass.name == OTHER, "mutated caller list is new key")
        strings[0] = "a"
        verify(sdk.findMemberList(strings).single().declaringClass.name == OWNER && native.methodTotal() == 2, "original snapshot key retained")
    }
    test("absent-native-bridge-returns-independent-mutable-empty-values") {
        val holder = DexBridgeHolder()
        val sdk = ScriptDexKitBridge(null, holder, loader, Context())
        verify(sdk.bridge() == null && sdk.holder() === holder, "bridge/holder accessors unchanged")
        mutateMembers(sdk.findMemberList("unavailable"))
        (sdk.findClassList("unavailable") as MutableList<Class<*>>).add(owner())
        verify(sdk.findMemberList("unavailable").isEmpty() && sdk.findClassList("unavailable").isEmpty(), "missing bridge empties independent")
    }
    test("class-query-cannot-combine-different-runtime-subqueries") {
        var identity = "old-runtime"
        var reads = 0
        val native = DexKitBridge().apply {
            classes = java.util.function.Function { listOf(ClassData(OTHER)) }
            methods = java.util.function.Function { listOf(direct()) }
        }
        val sdk = ScriptDexKitBridge(native, null, loader, runtimeIdentity = {
            reads++
            // Outer start, class start/end, then a new identity before member lookup.
            if (reads == 4) identity = "new-runtime"
            identity
        })
        verify(sdk.findClassList("transition").isEmpty(), "old class and new member owner cannot be delivered together")
        verify(sdk.findClassList("transition") == listOf(otherClass(), owner()), "next query uses the current runtime")
        verify(native.classTotal() == 2 && native.methodTotal() == 1, "old class entry invalidated, new member entry reusable")
        verify(HLog.errors.get() == 1, "runtime transition is visible to diagnostics")
    }
    verify(cases.size == 37 && cases.toSet().size == 37, "complete test inventory")
    println("SCRIPT_DEXKIT_QUERY_RESULT={\"status\":\"PASS\",\"cases\":${cases.size},\"assertions\":$assertions}")
}
