package dev.yoo.feature.music

data class QQMusicTrack(
    val title: String,
    val singer: String,
    val mid: String,
    val playUrl: String,
    val lyric: String,
    val durationSeconds: Int,
    val coverUrl: String,
    val landingUrl: String,
    val musicVideoLandingUrl: String
)

sealed class QQMusicSearchResult {
    data class Success(val track: QQMusicTrack) : QQMusicSearchResult()
    data object NotFound : QQMusicSearchResult()
    data object Unavailable : QQMusicSearchResult()
}

/** Test boundary only: no HTTP client or network access is compiled into this fixture. */
class QQMusicClient {
    fun search(keyword: String): QQMusicSearchResult = QQMusicSearchResult.Unavailable
}

object QQMusicOrderFeature {
    const val ID = "qq_music_order"
}
