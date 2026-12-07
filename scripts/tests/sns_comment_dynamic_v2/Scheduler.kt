package dev.yoo.hooks.core

import java.util.concurrent.CancellationException

/** Deterministic background queue. Tests explicitly drain it, never sleeps or runs ART. */
object DexInstallScheduler {
    private class Task(val installer: () -> Boolean, var attempts: Int = 0)
    private val tasks = linkedMapOf<String, Task>()
    private var retryTask: Task? = null
    val results = mutableListOf<Boolean>()
    val lastResult: Boolean? get() = results.lastOrNull()
    var running = false
    val pending: Int get() = tasks.size
    fun schedule(key: String, label: String = key, installer: () -> Boolean) { tasks.putIfAbsent(key, Task(installer)) }
    private fun execute(task: Task): Boolean {
        check(task.attempts < 6) { "synthetic scheduler retry bound" }
        task.attempts++
        retryTask = null
        running = true
        return try {
            val result = task.installer()
            results.add(result)
            if (!result && task.attempts < 6) retryTask = task
            result
        } finally { running = false }
    }
    fun drain() {
        while (tasks.isNotEmpty()) {
            val task = tasks.entries.first()
            tasks.remove(task.key)
            execute(task.value)
        }
    }
    /** Manually deliver the existing scheduler's next finite retry, without a new request or timer. */
    fun retryLast(): Boolean = execute(checkNotNull(retryTask) { "no scheduled retry" })
    @JvmStatic fun rethrowIfCancelled(error: Throwable) {
        var cause: Throwable? = error
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        while (cause != null && seen.add(cause)) {
            if (cause is CancellationException) throw cause
            if (cause is InterruptedException) {
                Thread.currentThread().interrupt()
                throw CancellationException("interrupted fixture").apply { initCause(error) }
            }
            cause = cause.cause
        }
    }
}
