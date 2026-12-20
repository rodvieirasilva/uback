package uback.rodvieirasilva.github.io

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test
import uback.rodvieirasilva.github.io.schedule.ScheduleEntry
import uback.rodvieirasilva.github.io.schedule.ScheduleWork

class ScheduleWorkTest {
    private val zone = ZoneId.of("UTC")

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `next occurrence is today when the time is still ahead`() {
        // 2026-12-12 is a Saturday (dayOfWeek 6).
        val entry = ScheduleEntry(id = "s", days = setOf(6), hour = 23, minute = 30)
        assertEquals(at(12, 23) + 30 * 60_000L, ScheduleWork.nextOccurrence(entry, at(12, 10), zone))
    }

    @Test
    fun `next occurrence rolls to the next matching weekday`() {
        // Saturday 23:45 -> next Monday 09:00.
        val entry = ScheduleEntry(id = "s", days = setOf(1), hour = 9, minute = 0)
        assertEquals(at(14, 9), ScheduleWork.nextOccurrence(entry, at(12, 23) + 45 * 60_000L, zone))
    }

    @Test
    fun `multiple days pick the nearest`() {
        val entry = ScheduleEntry(id = "s", days = setOf(1, 3, 6), hour = 8, minute = 0)
        assertEquals(at(12, 8), ScheduleWork.nextOccurrence(entry, at(12, 7), zone))
    }

    @Test
    fun `no days yields zero`() {
        assertEquals(0L, ScheduleWork.nextOccurrence(ScheduleEntry(id = "s", days = emptySet()), 0L, zone))
    }
}
