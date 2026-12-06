#!/usr/bin/env python3
"""Offline JVM contracts for loading eligibility, descriptor cache and feature isolation.

Compiles the actual production WeChatHostCompatibility/WeChatHostProfile Java and
DexCacheIdentity/DexMethodCache/Feature/FeatureManager Kotlin sources, unchanged.
Only Android preferences/context, DexMethod resolution, events, logging and lifecycle
edges are minimal generated boundary stubs. DexMethod is an explicit descriptor +
ClassLoader registry, NOT a replica or test of DexKit parsing/ART resolution. The
cache-miss recovery caller is synthetic; production resolver discovery is not tested.

No Gradle, Android SDK, downloads, network, installed/user plugins, WeChat, account,
chat data or device UI. Cached Kotlin compiler jars must already exist. The scheduler
is a call-counting boundary here; Boolean retry/lifecycle scheduling is not executed
or certified by this runner. This runner does not run
other scripts automatically and keeps every generated source/class under one temp dir.
"""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys
import tempfile
import textwrap

from run_notice_fix_tests import cached

ROOT = Path(__file__).resolve().parents[1]
JAVA_ROOT = ROOT / "app/src/main/java/dev/yoo"
SUITE = ROOT / "scripts/tests/future_host_compat/FutureHostCompatibilitySuite.kt"
RESULT_PREFIX = "FUTURE_HOST_COMPAT_RESULT="
EXPECTED_CASES = (
    "metadataEligibilityAndExactProfiles",
    "cacheIdentityUsesHostNotLoaderSuffix",
    "schemaUpgradeInvalidatesDescriptors",
    "sameSchemaAvoidsCacheWrites",
    "schemaFailuresFailClosed",
    "runtimeInvalidationPreservesSchemaOnEveryPath",
    "methodConstructorAndListRoundTrip",
    "invalidDescriptorCanBeRediscoveredByCaller",
    "invalidListNeverReturnsPartialBinding",
    "crossProcessReadsAreIdentityScopedAndReadOnly",
    "featureFailuresAreLocalAndEnabledErrorsFailClosed",
    "featureDefaultsAndConfigFilteringArePreserved",
    "nameAndEventFailuresDoNotBlockLaterFeatures",
    "destroyFailureStillCleansUpInReverseOrder",
)
JAVA_SOURCES = [JAVA_ROOT / f"compat/{name}.java" for name in
                ("WeChatHostProfile", "WeChatHostCompatibility")]
KOTLIN_SOURCES = [JAVA_ROOT / relative for relative in (
    "dexkit/DexCacheIdentity.kt", "dexkit/DexMethodCache.kt",
    "hooks/core/Feature.kt", "hooks/core/FeatureManager.kt",
)]

# These are framework boundary stubs only. None supplies production cache,
# compatibility or feature-dispatch algorithms; those sources compile directly.
BOUNDARIES = {
    "android/content/Boundaries.kt": r'''
        package android.content

        open class Context

        interface SharedPreferences {
            fun getString(key: String, defValue: String?): String?
            fun edit(): Editor
            interface Editor {
                fun clear(): Editor
                fun putString(key: String, value: String?): Editor
                fun remove(key: String): Editor
                fun commit(): Boolean
                fun apply()
            }
        }
    ''',
    "dev/yoo/hooks/api/runtime/WeChatVersionApi.kt": r'''
        package dev.yoo.hooks.api.runtime
        import android.content.Context

        object WeChatVersionApi {
            @JvmStatic
            fun buildCacheKey(context: Context, classLoader: ClassLoader): String =
                error("Android runtime-key construction is outside this fixture")
        }
    ''',
    "dev/yoo/preferences/Boundaries.kt": r'''
        package dev.yoo.preferences
        import android.content.Context
        import android.content.SharedPreferences

        object YooStorage {
            @JvmStatic
            fun preferences(context: Context, name: String): SharedPreferences =
                error("Real Android storage must not be accessed in this fixture")
        }

        class ConfigStore {
            val values = LinkedHashMap<String, Boolean>()
            val reads = ArrayList<Pair<String, Boolean>>()
            fun getGlobalBoolean(key: String, defaultValue: Boolean): Boolean {
                reads.add(key to defaultValue)
                return values[key] ?: defaultValue
            }
        }
    ''',
    "org/luckypray/dexkit/wrap/DexMethod.kt": r'''
        package org.luckypray.dexkit.wrap
        import java.lang.reflect.Constructor
        import java.lang.reflect.Method

        /** Explicit fixture registry, not DexKit descriptor parsing or ART. */
        class DexMethod(private val descriptor: String) {
            fun getMethodInstance(classLoader: ClassLoader): Method {
                methodLookups++
                lastMethodLoader = classLoader
                return methods[Slot(classLoader, descriptor)]
                    ?: throw NoSuchMethodException("unregistered fixture descriptor: $descriptor")
            }
            fun getConstructorInstance(classLoader: ClassLoader): Constructor<*> {
                constructorLookups++
                lastConstructorLoader = classLoader
                return constructors[Slot(classLoader, descriptor)]
                    ?: throw NoSuchMethodException("unregistered fixture constructor: $descriptor")
            }
            companion object {
                private data class Slot(val loader: ClassLoader, val descriptor: String)
                private val methods = LinkedHashMap<Slot, Method>()
                private val constructors = LinkedHashMap<Slot, Constructor<*>>()
                var methodLookups = 0
                var constructorLookups = 0
                var lastMethodLoader: ClassLoader? = null
                var lastConstructorLoader: ClassLoader? = null
                fun bindMethod(loader: ClassLoader, descriptor: String, method: Method) {
                    methods[Slot(loader, descriptor)] = method
                }
                fun bindConstructor(loader: ClassLoader, descriptor: String, constructor: Constructor<*>) {
                    constructors[Slot(loader, descriptor)] = constructor
                }
                fun reset() {
                    methods.clear()
                    constructors.clear()
                    methodLookups = 0
                    constructorLookups = 0
                    lastMethodLoader = null
                    lastConstructorLoader = null
                }
            }
        }
    ''',
    "dev/yoo/event/Boundaries.kt": r'''
        package dev.yoo.event

        object Events {
            data class FeatureInstalled(val displayName: String)
        }
        class EventBus {
            val events = ArrayList<Any>()
            var failPosts = false
            fun post(event: Any) {
                if (failPosts) error("injected event boundary failure")
                events.add(event)
            }
        }
    ''',
    "dev/yoo/hooks/core/Boundaries.kt": r'''
        package dev.yoo.hooks.core
        import dev.yoo.event.EventBus
        import dev.yoo.preferences.ConfigStore

        class FeatureContext(
            private val config: ConfigStore = ConfigStore(),
            private val bus: EventBus = EventBus(),
        ) {
            fun configStore(): ConfigStore = config
            fun eventBus(): EventBus = bus
        }

        /** Call-counting scheduler edge only; no scheduling/retry algorithm here. */
        object DexInstallScheduler {
            var readyCalls = 0
            var cancelCalls = 0
            fun markDexBridgeReady() { readyCalls++ }
            fun cancelAll() { cancelCalls++ }
            fun reset() { readyCalls = 0; cancelCalls = 0 }
        }
        class HookRegistry private constructor() {
            fun unhookAll() { unhookCalls++ }
            companion object {
                private val instance = HookRegistry()
                var unhookCalls = 0
                @JvmStatic fun get(): HookRegistry = instance
            }
        }
    ''',
    "dev/yoo/hooks/items/conversationgroup/ConversationGroupHomeProjection.kt": r'''
        package dev.yoo.hooks.items.conversationgroup

        object ConversationGroupHomeProjection {
            var resetCalls = 0
            fun resetAfterUnhookAll() { resetCalls++ }
        }
    ''',
    "dev/yoo/utils/HLog.kt": r'''
        package dev.yoo.utils

        object HLog {
            data class Entry(val message: String, val failure: Throwable?)
            val errors = ArrayList<Entry>()
            @JvmStatic fun e(message: String, failure: Throwable?) {
                errors.add(Entry(message, failure))
            }
            fun reset() { errors.clear() }
        }
    ''',
}


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def kotlin_toolchain() -> tuple[str, list[Path], list[Path]]:
    compiler = (cached("org.jetbrains.kotlin", "kotlin-compiler-embeddable", "2.4.20", False)
                or cached("org.jetbrains.kotlin", "kotlin-compiler-embeddable"))
    version = compiler.parents[1].name
    stdlib = cached("org.jetbrains.kotlin", "kotlin-stdlib", version)
    jars = [compiler, stdlib]
    for artifact in ("kotlin-script-runtime", "kotlin-reflect", "kotlin-daemon-embeddable"):
        jar = (cached("org.jetbrains.kotlin", artifact, version, False)
               or cached("org.jetbrains.kotlin", artifact, required=False))
        if jar:
            jars.append(jar)
    runtime = [stdlib]
    for group, artifact in (("org.jetbrains.kotlinx", "kotlinx-coroutines-core-jvm"),
                            ("org.jetbrains.intellij.deps", "trove4j"),
                            ("org.jetbrains", "annotations")):
        jar = cached(group, artifact, required=False)
        if jar:
            jars.append(jar)
            if artifact == "annotations":
                runtime.append(jar)
    return version, jars, runtime


def parse_result(output: str) -> dict:
    reports = [line[len(RESULT_PREFIX):] for line in output.splitlines()
               if line.startswith(RESULT_PREFIX)]
    if len(reports) != 1:
        raise AssertionError("Expected exactly one fixture result, not a partial test run")
    result = json.loads(reports[0])
    if (result.get("status") != "PASS" or tuple(result.get("cases", ())) != EXPECTED_CASES
            or not isinstance(result.get("assertions"), int) or result["assertions"] <= 0):
        raise AssertionError("Future-host contract inventory/assertions incomplete: " + str(result))
    return result


def main() -> None:
    tracked = JAVA_SOURCES + KOTLIN_SOURCES + [SUITE, Path(__file__).resolve()]
    for source in tracked:
        if not source.is_file():
            raise SystemExit(f"Missing production/contract source: {source}")
    digests = {path: sha256(path) for path in tracked}
    version, compiler, runtime = kotlin_toolchain()
    java = shlex.split(os.environ.get("JAVA", "java"))
    javac = shlex.split(os.environ.get("JAVAC", "javac"))
    print(f"Offline production future-host contracts; cached Kotlin compiler/stdlib={version}", flush=True)
    print("Boundary stubs only: no real DexKit/ART, Android storage, host APK, UI or scheduler execution.", flush=True)
    try:
        with tempfile.TemporaryDirectory(prefix="yoo-future-host-compat-") as temporary:
            temp = Path(temporary).resolve()
            classes = temp / "classes"
            classes.mkdir()
            generated = []
            for relative, text in BOUNDARIES.items():
                destination = temp / "boundaries" / relative
                destination.parent.mkdir(parents=True, exist_ok=True)
                destination.write_text(textwrap.dedent(text).lstrip(), encoding="utf-8")
                generated.append(destination)
            classpath = os.pathsep.join(map(str, [classes] + runtime))
            subprocess.run(javac + ["-encoding", "UTF-8", "--release", "17", "-d", str(classes)]
                           + list(map(str, JAVA_SOURCES)), check=True, timeout=120)
            subprocess.run(java + ["-Xmx512m", "-cp", os.pathsep.join(map(str, compiler)),
                                   "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                                   "-jvm-target", "17", "-module-name", "future_host_compat_contract",
                                   "-classpath", classpath, "-d", str(classes)]
                           + list(map(str, KOTLIN_SOURCES + generated + [SUITE])), check=True, timeout=180)
            completed = subprocess.run(java + ["-Xmx256m", "-cp", classpath,
                                               "futurehostcompat.FutureHostCompatibilitySuite"],
                                       capture_output=True, text=True, encoding="utf-8", timeout=60)
            if completed.stdout:
                print(completed.stdout, end="")
            if completed.stderr:
                print(completed.stderr, end="", file=sys.stderr)
            completed.check_returncode()
            result = parse_result(completed.stdout)
    finally:
        for path, digest in digests.items():
            if not path.is_file() or sha256(path) != digest:
                raise AssertionError("Source changed during regression; freeze the source first: " + str(path))
    report = {
        "schema": "wxenh-future-host-contract/v1",
        "status": "PASS",
        "kotlin_version": version,
        "result": result,
        "production_sources_sha256": {
            str(path.relative_to(ROOT)): digests[path] for path in JAVA_SOURCES + KOTLIN_SOURCES
        },
        "boundaries": [
            "Actual production host policy, exact profile, cache identity/cache and Feature/FeatureManager compiled unchanged",
            "Generated Android prefs, DexMethod lookup, event, logging and lifecycle boundary stubs only",
            "Descriptor parsing/ART/production locator discovery and actual Boolean scheduler retries not exercised",
            "Synthetic cache-miss caller demonstrates boundary recovery, not automatic production discovery",
            "No Gradle, network, APK, device UI, installed plugin, user config/account/chat or file-backed Android prefs",
        ],
    }
    print(json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
