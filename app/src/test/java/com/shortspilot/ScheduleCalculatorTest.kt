package com.shortspilot

import com.shortspilot.data.local.entity.ScheduleSlotEntity
import com.shortspilot.domain.usecase.ScheduleCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleCalculatorTest {

    private val istZone = ZoneId.of("Asia/Kolkata")
    private val defaultSlots = listOf(
        ScheduleSlotEntity(1, 9, 0, "Morning Short", true),
        ScheduleSlotEntity(2, 14, 0, "Afternoon Short", true),
        ScheduleSlotEntity(3, 20, 0, "Evening Short", true)
    )

    @Test
    fun findsNextFutureSlotTodayRespectingFiveMinuteLeadTime() {
        // 08:57 IST -> Morning 09:00 is only 3 min away (< 5 min lead), so must pick 14:00 IST today
        val now = ZonedDateTime.of(LocalDate.of(2026, 6, 10), LocalTime.of(8, 57), istZone)
            .toInstant().toEpochMilli()

        val next = ScheduleCalculator.findNextAvailableSlotUtcMillis(
            enabledSlots = defaultSlots,
            occupiedUtcMillis = emptyList(),
            dailyLimit = 3,
            nowMillis = now
        )

        assertNotNull(next)
        val picked = Instant.ofEpochMilli(next!!).atZone(istZone)
        assertEquals(LocalDate.of(2026, 6, 10), picked.toLocalDate())
        assertEquals(LocalTime.of(14, 0), picked.toLocalTime())
    }

    @Test
    fun skipsOccupiedSlotsAndRollsOverWhenDailyLimitReached() {
        val baseDate = LocalDate.of(2026, 6, 10)
        val now = ZonedDateTime.of(baseDate, LocalTime.of(7, 0), istZone).toInstant().toEpochMilli()
        val slot9 = ZonedDateTime.of(baseDate, LocalTime.of(9, 0), istZone).toInstant().toEpochMilli()
        val slot14 = ZonedDateTime.of(baseDate, LocalTime.of(14, 0), istZone).toInstant().toEpochMilli()
        val slot20 = ZonedDateTime.of(baseDate, LocalTime.of(20, 0), istZone).toInstant().toEpochMilli()

        // 2 occupied with dailyLimit=2 -> must roll over to next day 09:00 IST
        val nextWithLimit2 = ScheduleCalculator.findNextAvailableSlotUtcMillis(
            enabledSlots = defaultSlots,
            occupiedUtcMillis = listOf(slot9, slot14),
            dailyLimit = 2,
            nowMillis = now
        )
        val pickedLimit2 = Instant.ofEpochMilli(nextWithLimit2!!).atZone(istZone)
        assertEquals(LocalDate.of(2026, 6, 11), pickedLimit2.toLocalDate())
        assertEquals(LocalTime.of(9, 0), pickedLimit2.toLocalTime())

        // All 3 occupied with dailyLimit=3 -> must roll over to next day 09:00 IST
        val nextWithLimit3 = ScheduleCalculator.findNextAvailableSlotUtcMillis(
            enabledSlots = defaultSlots,
            occupiedUtcMillis = listOf(slot9, slot14, slot20),
            dailyLimit = 3,
            nowMillis = now
        )
        val pickedLimit3 = Instant.ofEpochMilli(nextWithLimit3!!).atZone(istZone)
        assertEquals(LocalDate.of(2026, 6, 11), pickedLimit3.toLocalDate())
        assertEquals(LocalTime.of(9, 0), pickedLimit3.toLocalTime())
    }

    @Test
    fun returnsNullWhenNoSlotsEnabled() {
        val next = ScheduleCalculator.findNextAvailableSlotUtcMillis(
            enabledSlots = emptyList(),
            occupiedUtcMillis = emptyList(),
            dailyLimit = 3
        )
        assertNull(next)
    }
}
