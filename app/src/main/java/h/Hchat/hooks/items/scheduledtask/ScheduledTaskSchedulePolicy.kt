package h.Hchat.hooks.items.scheduledtask

/** Pure occurrence gate shared by the live scheduler and isolated JVM regressions. */
internal object ScheduledTaskSchedulePolicy {
    const val ON_TIME_GRACE_MS = 60_000L
    const val SINGLE_TIMEOUT_WINDOW_MS = 600_000L

    enum class Decision { STALE, EARLY, DUE, SKIP_MISSED }

    fun evaluate(task: ScheduledTaskItem, expectedPlanTime: Long, now: Long): Decision {
        if (!ScheduledTaskSettings.isSupportedChatTask(task) ||
            task.status == ScheduledTaskSettings.STATUS_RUNNING || expectedPlanTime <= 0L ||
            task.planTime != expectedPlanTime ||
            ScheduledTaskSettings.normalizedPlanTimes(task).firstOrNull() != expectedPlanTime) {
            return Decision.STALE
        }
        if (now < expectedPlanTime) return Decision.EARLY
        val lateness = now - expectedPlanTime
        if (lateness <= ON_TIME_GRACE_MS) return Decision.DUE
        if (!task.sendOnTimeout) return Decision.SKIP_MISSED
        return if (task.repeatType != ScheduledTaskSettings.REPEAT_NONE ||
            lateness < SINGLE_TIMEOUT_WINDOW_MS) Decision.DUE else Decision.SKIP_MISSED
    }
}
