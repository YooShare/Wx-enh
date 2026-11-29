package android.content

import java.io.File

open class Context {
    open val applicationContext: Context? get() = this
    open val cacheDir: File get() = File(System.getProperty("java.io.tmpdir"), "qq-music-runtime-fixture")
}
