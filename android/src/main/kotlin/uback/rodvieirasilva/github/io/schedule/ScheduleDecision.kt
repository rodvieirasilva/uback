package uback.rodvieirasilva.github.io.schedule

/** Inputs for the pure scheduling decision (no Android dependencies, JVM-testable). */
data class ScheduleDecisionInput(
    val wifiConnected: Boolean,
    val wifiOnly: Boolean,
    val nasReachable: Boolean,
    val batteryPercent: Int,
    val charging: Boolean,
    val chargingOnly: Boolean,
    val batteryFloorPercent: Int,
    val backupRunning: Boolean,
    /** null = no home SSID configured (or permission unavailable), true/false otherwise. */
    val homeSsidMatched: Boolean? = null,
)

enum class ScheduleDecision {
    RUN,
    SKIP_RUNNING,
    SKIP_NETWORK,
    SKIP_HOME_NETWORK,
    SKIP_BATTERY,
}

/** Decides whether an automated run may start, in priority order. */
object ScheduleDecisionEngine {
    fun decide(input: ScheduleDecisionInput): ScheduleDecision {
        if (input.backupRunning) return ScheduleDecision.SKIP_RUNNING
        if (input.wifiOnly && !input.wifiConnected) return ScheduleDecision.SKIP_NETWORK
        if (!input.nasReachable) return ScheduleDecision.SKIP_NETWORK
        if (input.homeSsidMatched == false) return ScheduleDecision.SKIP_HOME_NETWORK
        val batteryOk = input.charging || input.batteryPercent >= input.batteryFloorPercent
        if (!batteryOk) return ScheduleDecision.SKIP_BATTERY
        if (input.chargingOnly && !input.charging) return ScheduleDecision.SKIP_BATTERY
        return ScheduleDecision.RUN
    }
}
