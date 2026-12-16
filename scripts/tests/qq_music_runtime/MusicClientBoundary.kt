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
    val musicVideoLandingUrl: String,
    val songId: Long = 0L,
    val mediaMid: String = ""
)

sealed class QQMusicSearchResult {
    data class Success(val track: QQMusicTrack, val candidates: List<QQMusicTrack> = listOf(track)) : QQMusicSearchResult()
    data object NotFound : QQMusicSearchResult()
    data object Unavailable : QQMusicSearchResult()
}

data class QQMusicAccountConfig(val uin: String, val uid: String, val guid: String, val openUdid: String) {
    fun normalized() = copy(uin = uin.trim(), uid = uid.trim(), guid = guid.trim(), openUdid = openUdid.trim())
    companion object { val DEFAULT = QQMusicAccountConfig("3316236155", "3316236155", "leaf", "160036") }
}

data class QQMusicAccountStatus(
    val uin: String, val uid: String, val remainSeconds: Long?, val statusCode: Int?,
    val expireEpochSeconds: Long?, val alreadyClaimed: Int?, val claimLimit: Int?,
    val videoRewardSeconds: Long?, val signRewardSeconds: Long?, val canAudition: Boolean?,
    val queriedAtMillis: Long, val supplementalQuerySucceeded: Boolean
)

/** Test boundary only: no HTTP client or network access is compiled into this fixture. */
class QQMusicClient(private val logError: (String, Throwable) -> Unit = { _, _ -> }) {
    fun search(keyword: String): QQMusicSearchResult = QQMusicSearchResult.Unavailable
    fun searchCandidates(keyword: String, account: QQMusicAccountConfig, listLength: Int): QQMusicSearchResult =
        QQMusicSearchResult.Unavailable
    fun resolveTrack(candidate: QQMusicTrack, account: QQMusicAccountConfig): QQMusicSearchResult =
        QQMusicSearchResult.Unavailable
}

object QQMusicOrderFeature {
    const val ID = "qq_music_order"
}
