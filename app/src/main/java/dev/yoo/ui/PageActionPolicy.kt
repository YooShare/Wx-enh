package dev.yoo.ui

/** An action is a real callback, not a navigation hint. Ordering is stable and testable. */
internal data class PageAction(
    val text: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val emphasized: Boolean = false
)

internal object PageActionPolicy {
    /** Secondary controls precede the main commit action; navigation stays in the header/gesture. */
    fun arrange(primary: PageAction, secondary: PageAction? = null, middle: PageAction? = null): List<PageAction> =
        listOfNotNull(secondary, middle, primary).filter { it.text.isNotBlank() && it.text != "返回" }
}
