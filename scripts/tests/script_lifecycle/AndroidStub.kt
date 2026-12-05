package android.os

class Looper { companion object { fun getMainLooper() = Looper() } }
object SystemClock { fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000 }
class Handler(looper: Looper) {
    fun postDelayed(task: Runnable, delay: Long): Boolean {
        if (throwOnPost) error("synthetic timer post failure")
        if (reject) return false
        synchronized(pending) { pending.add(task); postedDelays.add(delay) }
        return true
    }
    fun removeCallbacks(task: Runnable) { synchronized(pending) { pending.remove(task) } }
    companion object {
        val pending = java.util.concurrent.CopyOnWriteArrayList<Runnable>()
        val postedDelays = java.util.concurrent.CopyOnWriteArrayList<Long>()
        var reject = false
        var throwOnPost = false
        fun drain() {
            while (true) {
                val next = synchronized(pending) { if (pending.isEmpty()) null else pending.removeAt(0) } ?: break
                next.run()
            }
        }
    }
}
