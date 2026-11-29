package dev.yoo.event

fun interface EventHandler<E> {
    fun handleEvent(event: E)
}
