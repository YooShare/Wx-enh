package android.media

class MediaMetadataRetriever {
    fun setDataSource(path: String) = Unit
    fun extractMetadata(key: Int): String? = null
    fun release() = Unit

    companion object {
        const val METADATA_KEY_DURATION = 9
    }
}
