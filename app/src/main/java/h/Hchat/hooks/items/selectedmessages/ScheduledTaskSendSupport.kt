package h.Hchat.hooks.items.selectedmessages

import h.Hchat.hooks.core.FeatureContext

/**
 * Hchat's full sender lifecycle, owned by the chat scheduler instead of exposing an extra feature.
 * Only the scheduled-forward menu is visible; ordinary mass-send menus/providers stay absent.
 * Creates senders only: task execution remains an explicit scheduler/user action.
 */
object ScheduledTaskSendSupport {
    private var hooker: SelectedMessagesHooker? = null

    @JvmStatic
    @Synchronized
    fun attach(context: FeatureContext, logger: (String, Throwable?) -> Unit) {
        if (hooker != null) return
        hooker = SelectedMessagesHooker(context, logger, scheduleOnly = true).also { it.attach() }
    }

    @JvmStatic
    @Synchronized
    fun install(): Boolean = hooker?.install() == true

    @JvmStatic
    @Synchronized
    fun detach() {
        hooker?.detach()
        hooker = null
    }
}
