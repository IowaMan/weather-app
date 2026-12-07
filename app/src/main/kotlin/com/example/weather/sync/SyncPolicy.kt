package com.example.weather.sync

/** Pure policy for periodic background sync aligned with Wear OS battery-first guidelines. */
object SyncPolicy {
    val SUPPORTED_INTERVALS_MINUTES: IntArray = intArrayOf(15, 30, 60, 180)
    const val DEFAULT_INTERVAL_MINUTES = 60
    const val MIN_INTERVAL_MINUTES = 15
    const val MAX_INTERVAL_MINUTES = 180

    data class SyncSettings(
        val enabled: Boolean,
        val intervalMinutes: Int,
        val pauseOnLowBattery: Boolean = true
    ) {
        companion object { val DEFAULT = SyncSettings(false, DEFAULT_INTERVAL_MINUTES, true) }
    }
    data class Decision(
        val action: Action,
        val normalizedIntervalMinutes: Int,
        val requiresNetwork: Boolean,
        val isPeriodic: Boolean,
        val requiresBatteryNotLow: Boolean = true,
        val flexIntervalMinutes: Long = 15L
    )
    enum class Action { SCHEDULE, CANCEL }

    fun normalizeInterval(intervalMinutes: Int): Int = SUPPORTED_INTERVALS_MINUTES.minWithOrNull(
        compareBy<Int> { kotlin.math.abs(it - intervalMinutes) }.thenBy { it }
    ) ?: DEFAULT_INTERVAL_MINUTES

    fun decide(settings: SyncSettings): Decision {
        val interval = normalizeInterval(settings.intervalMinutes)
        val flex = (interval / 4L).coerceIn(5L, 15L)
        return if (settings.enabled) {
            Decision(
                action = Action.SCHEDULE,
                normalizedIntervalMinutes = interval,
                requiresNetwork = true,
                isPeriodic = true,
                requiresBatteryNotLow = settings.pauseOnLowBattery,
                flexIntervalMinutes = flex
            )
        } else {
            Decision(
                action = Action.CANCEL,
                normalizedIntervalMinutes = interval,
                requiresNetwork = false,
                isPeriodic = false,
                requiresBatteryNotLow = false,
                flexIntervalMinutes = flex
            )
        }
    }

    fun persistedSettings(settings: SyncSettings) = settings.copy(intervalMinutes = normalizeInterval(settings.intervalMinutes))
}
