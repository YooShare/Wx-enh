package dev.yoo.hooks.items.selectedmessages

class SelectedMessageSendHandle internal constructor(
    private val cancelAction: () -> Unit
) {
    fun cancel() {
        cancelAction()
    }
}
