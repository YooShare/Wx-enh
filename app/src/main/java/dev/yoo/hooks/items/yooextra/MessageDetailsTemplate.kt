package dev.yoo.hooks.items.yooextra

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Pure template/time logic used by the live row binder and offline regression. */
internal object MessageDetailsTemplate {
    private val pattern = Regex("\\$\\{([A-Za-z][A-Za-z0-9]*)\\}|\\$([A-Za-z][A-Za-z0-9]*)")

    fun tokens(source: String): Set<String> = pattern.findAll(source)
        .map { it.groups[1]?.value ?: it.groups[2]?.value.orEmpty() }.toSet()

    fun replace(source: String, valueFor: (String) -> String?): String = pattern.replace(source) { match ->
        valueFor(match.groups[1]?.value ?: match.groups[2]?.value.orEmpty()) ?: match.value
    }

    fun formatter(source: String): DateTimeFormatter = try { DateTimeFormatter.ofPattern(source) }
    catch (_: IllegalArgumentException) { DateTimeFormatter.ofPattern(YooExtraSettings.DEFAULT_MESSAGE_DETAILS_TIME_FORMAT) }

    fun time(timestamp: Long, formatter: DateTimeFormatter, zone: ZoneId = ZoneId.systemDefault()): String =
        if (timestamp <= 0L) "" else LocalDateTime.ofInstant(Instant.ofEpochMilli(timestamp), zone).format(formatter)

    fun relative(timestamp: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (timestamp <= 0L) return ""
        val days = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay() -
            Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate().toEpochDay()
        if (days > 1L) return "${days}天前"
        if (days == 1L) return "昨天"
        val diff = now - timestamp
        return when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L}分钟前"
            else -> "${diff / 3_600_000L}小时前"
        }
    }
}
