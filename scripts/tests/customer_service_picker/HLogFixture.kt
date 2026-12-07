package dev.yoo.utils

object HLog {
    data class Error(val message: String, val throwable: Throwable)
    val errors = mutableListOf<Error>()

    @JvmStatic
    fun e(message: String, throwable: Throwable) {
        errors += Error(message, throwable)
    }
}
