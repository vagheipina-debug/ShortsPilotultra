package com.shortspilot.domain.usecase

import com.shortspilot.data.local.entity.ScheduleSlotEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object ScheduleCalculator {

    private val istZone: ZoneId = ZoneId.of("Asia/Kolkata")

    fun findNextAvailableSlotUtcMillis(
        enabledSlots: List<ScheduleSlotEntity>,
        occupiedUtcMillis: List<Long>,
        dailyLimit: Int,
        nowMillis: Long = System.currentTimeMillis(),
        minLeadMinutes: Long = 5L,
        maxLookaheadDays: Int = 30
    ): Long? {
        if (enabledSlots.isEmpty()) return null

        val minAllowedInstant = Instant.ofEpochMilli(nowMillis).plusSeconds(minLeadMinutes * 60)
        val todayIst = Instant.ofEpochMilli(nowMillis).atZone(istZone).toLocalDate()

        val occupiedZoned = occupiedUtcMillis.map { Instant.ofEpochMilli(it).atZone(istZone) }
        val occupiedExactMillis = occupiedUtcMillis.toSet()
        val sortedSlots = enabledSlots.sortedWith(compareBy({ it.hour }, { it.minute }))

        for (dayOffset in 0..maxLookaheadDays) {
            val targetDate: LocalDate = todayIst.plusDays(dayOffset.toLong())
            val countOnDay = occupiedZoned.count { it.toLocalDate() == targetDate }
            if (countOnDay >= dailyLimit) continue

            for (slot in sortedSlots) {
                val candidateZoned = ZonedDateTime.of(
                    targetDate,
                    LocalTime.of(slot.hour, slot.minute),
                    istZone
                )
                val candidateInstant = candidateZoned.toInstant()
                val candidateMillis = candidateInstant.toEpochMilli()

                if (candidateInstant.isAfter(minAllowedInstant) && candidateMillis !in occupiedExactMillis) {
                    return candidateMillis
                }
            }
        }
        return null
    }
}
