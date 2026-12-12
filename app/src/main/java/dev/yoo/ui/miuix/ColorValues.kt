package dev.yoo.ui.miuix

internal fun cleanUiColor(value: String?): String {
    val text = value?.trim().orEmpty()
    if (text.isEmpty()) return ""
    val normalized = if (text.startsWith("#")) text else "#$text"
    val hex = normalized.substring(1)
    return if ((hex.length == 6 || hex.length == 8) &&
        hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    ) "#${hex.uppercase()}" else ""
}

internal fun cleanUiColorSpec(value: String?): String = value?.trim().orEmpty()
    .split(',', '-', '，')
    .map(::cleanUiColor)
    .filter { it.isNotEmpty() }
    .take(2)
    .joinToString(",")
