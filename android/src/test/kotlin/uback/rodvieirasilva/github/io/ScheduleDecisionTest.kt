package uback.rodvieirasilva.github.io

import org.junit.Assert.assertEquals
import org.junit.Test
import uback.rodvieirasilva.github.io.schedule.ScheduleDecision
import uback.rodvieirasilva.github.io.schedule.ScheduleDecisionEngine
import uback.rodvieirasilva.github.io.schedule.ScheduleDecisionInput

class ScheduleDecisionTest {
    private fun input(
        wifiConnected: Boolean = true,
        wifiOnly: Boolean = true,
        nasReachable: Boolean = true,
        batteryPercent: Int = 80,
        charging: Boolean = false,
        chargingOnly: Boolean = false,
        batteryFloorPercent: Int = 20,
        backupRunning: Boolean = false,
        homeSsidMatched: Boolean? = null,
    ) = ScheduleDecisionInput(
        wifiConnected = wifiConnected,
        wifiOnly = wifiOnly,
        nasReachable = nasReachable,
        batteryPercent = batteryPercent,
        charging = charging,
        chargingOnly = chargingOnly,
        batteryFloorPercent = batteryFloorPercent,
        backupRunning = backupRunning,
        homeSsidMatched = homeSsidMatched,
    )

    @Test
    fun `runs when every gate passes`() {
        assertEquals(ScheduleDecision.RUN, ScheduleDecisionEngine.decide(input()))
    }

    @Test
    fun `skips while a backup is already running`() {
        assertEquals(
            ScheduleDecision.SKIP_RUNNING,
            ScheduleDecisionEngine.decide(input(backupRunning = true)),
        )
    }

    @Test
    fun `wifi only requires wifi transport`() {
        assertEquals(
            ScheduleDecision.SKIP_NETWORK,
            ScheduleDecisionEngine.decide(input(wifiConnected = false)),
        )
        assertEquals(
            ScheduleDecision.RUN,
            ScheduleDecisionEngine.decide(input(wifiConnected = false, wifiOnly = false)),
        )
    }

    @Test
    fun `unreachable nas skips the run`() {
        assertEquals(
            ScheduleDecision.SKIP_NETWORK,
            ScheduleDecisionEngine.decide(input(nasReachable = false)),
        )
    }

    @Test
    fun `home ssid mismatch skips but unknown ssid does not`() {
        assertEquals(
            ScheduleDecision.SKIP_HOME_NETWORK,
            ScheduleDecisionEngine.decide(input(homeSsidMatched = false)),
        )
        assertEquals(
            ScheduleDecision.RUN,
            ScheduleDecisionEngine.decide(input(homeSsidMatched = null)),
        )
    }

    @Test
    fun `battery floor blocks unless charging`() {
        assertEquals(
            ScheduleDecision.SKIP_BATTERY,
            ScheduleDecisionEngine.decide(input(batteryPercent = 10)),
        )
        assertEquals(
            ScheduleDecision.RUN,
            ScheduleDecisionEngine.decide(input(batteryPercent = 10, charging = true)),
        )
    }

    @Test
    fun `charging only requires charging`() {
        assertEquals(
            ScheduleDecision.SKIP_BATTERY,
            ScheduleDecisionEngine.decide(input(chargingOnly = true)),
        )
        assertEquals(
            ScheduleDecision.RUN,
            ScheduleDecisionEngine.decide(input(chargingOnly = true, charging = true)),
        )
    }
}
