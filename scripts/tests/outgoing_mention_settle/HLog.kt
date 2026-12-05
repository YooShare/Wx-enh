package dev.yoo.utils

/** Counts only; no synthetic message body, identity, XML or URL is logged. */
object HLog {
    private val errors = java.util.concurrent.atomic.AtomicInteger()
    @JvmStatic fun e(text: String) { errors.incrementAndGet() }
    @JvmStatic fun e(text: String, error: Throwable) { errors.incrementAndGet() }
    @JvmStatic fun fixtureErrors(): Int = errors.get()
}
