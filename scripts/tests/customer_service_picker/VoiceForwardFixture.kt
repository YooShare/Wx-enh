package dev.yoo.ui.miuix

/** Value-only boundary; real Compose search/rendering is checked as source contracts. */
object VoiceForwardMiuixDialog {
    data class ContactItem(
        val id: String,
        val label: String,
        val group: Boolean,
        val avatarUrl: String = "",
        val avatarBackupUrl: String = "",
        val labels: List<String> = emptyList(),
        val official: Boolean = false,
        val searchAliases: List<String> = emptyList()
    )
}
