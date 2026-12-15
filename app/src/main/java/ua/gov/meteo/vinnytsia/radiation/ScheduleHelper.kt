package ua.gov.meteo.vinnytsia.radiation

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class ControlSlot(
    val mode: String,
    val slotLocal: LocalDateTime,
    val utcSlot: Instant,
    val measureTime: LocalDateTime,
    val windowStart: LocalDateTime,
    val windowEnd: LocalDateTime,
    val windowStartUtc: Instant,
    val windowEndUtc: Instant
) {
    val utcSlotKey: String
        get() = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
            .withZone(ZoneOffset.UTC)
            .format(utcSlot)
}

object ScheduleHelper {
    val kyivZone: ZoneId = ZoneId.of("Europe/Kyiv")
    private val summerControlHours = listOf(0, 3, 6, 9, 12, 15, 18, 21)
    private val configFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val dateFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    val monthNames = mapOf(
        1 to "Січень", 2 to "Лютий", 3 to "Березень", 4 to "Квітень",
        5 to "Травень", 6 to "Червень", 7 to "Липень", 8 to "Серпень",
        9 to "Вересень", 10 to "Жовтень", 11 to "Листопад", 12 to "Грудень"
    )

    fun kyivNow(utcNow: Instant = Instant.now()): ZonedDateTime {
        return utcNow.atZone(kyivZone)
    }

    private fun convertScheduleLocalToUtc(localTime: LocalDateTime, mode: String): Instant {
        val offset = if (mode == "Summer") ZoneOffset.ofHours(3) else ZoneOffset.ofHours(2)
        return localTime.toInstant(offset)
    }

    private fun getConfiguredTransitionsUtc(): Pair<Instant, Instant> {
        val winterLocal = LocalDateTime.parse(AppConfig.WINTER_MODE_START, configFmt)
        val summerLocal = LocalDateTime.parse(AppConfig.SUMMER_MODE_START, configFmt)
        val winterUtc = convertScheduleLocalToUtc(winterLocal, "Summer")
        val summerUtc = convertScheduleLocalToUtc(summerLocal, "Winter")
        return Pair(winterUtc, summerUtc)
    }

    private fun getScheduleModeForUtc(utcTime: Instant): String {
        val (winterUtc, summerUtc) = getConfiguredTransitionsUtc()
        if (!utcTime.isBefore(winterUtc) && utcTime.isBefore(summerUtc)) {
            return "Winter"
        }
        return if (kyivZone.rules.isDaylightSavings(utcTime)) "Summer" else "Winter"
    }

    private fun getControlHoursForMode(mode: String): List<Int> {
        if (mode == "Summer") return summerControlHours
        val shift = AppConfig.WINTER_SHIFT_HOURS
        return summerControlHours.map { h ->
            var shifted = (h + shift) % 24
            if (shifted < 0) shifted += 24
            shifted
        }.distinct().sorted()
    }

    private fun getScheduleCandidates(localCenter: LocalDateTime, dayOffsets: List<Long>): List<ControlSlot> {
        val items = mutableListOf<ControlSlot>()
        val seenUtc = mutableSetOf<Instant>()

        for (dayOffset in dayOffsets) {
            val baseDate = localCenter.toLocalDate().plusDays(dayOffset).atStartOfDay()
            for (mode in listOf("Summer", "Winter")) {
                for (hour in getControlHoursForMode(mode)) {
                    val slotLocal = baseDate.plusHours(hour.toLong())
                    val slotUtc = convertScheduleLocalToUtc(slotLocal, mode)
                    if (getScheduleModeForUtc(slotUtc) != mode) continue
                    if (!seenUtc.add(slotUtc)) continue

                    items.add(
                        ControlSlot(
                            mode = mode,
                            slotLocal = slotLocal,
                            utcSlot = slotUtc,
                            measureTime = slotLocal.minusMinutes(20),
                            windowStart = slotLocal.minusMinutes(20),
                            windowEnd = slotLocal.plusMinutes(20),
                            windowStartUtc = slotUtc.minus(20, ChronoUnit.MINUTES),
                            windowEndUtc = slotUtc.plus(20, ChronoUnit.MINUTES)
                        )
                    )
                }
            }
        }
        return items.sortedBy { it.utcSlot }
    }

    fun getCurrentControlSlot(utcNow: Instant = Instant.now()): ControlSlot? {
        val localNow = kyivNow(utcNow).toLocalDateTime()
        val matches = getScheduleCandidates(localNow, listOf(-1, 0, 1)).filter {
            !utcNow.isBefore(it.windowStartUtc) && !utcNow.isAfter(it.windowEndUtc)
        }
        if (matches.isEmpty()) return null
        return matches.minByOrNull { abs(ChronoUnit.SECONDS.between(it.utcSlot, utcNow)) }
    }

    fun getNextControlSlot(utcNow: Instant = Instant.now()): ControlSlot {
        val localNow = kyivNow(utcNow).toLocalDateTime()
        return getScheduleCandidates(localNow, listOf(0, 1, 2))
            .first { it.utcSlot.isAfter(utcNow) }
    }

    fun getNextReminderSlot(utcNow: Instant = Instant.now()): ControlSlot {
        val localNow = kyivNow(utcNow).toLocalDateTime()
        return getScheduleCandidates(localNow, listOf(0, 1, 2))
            .first { it.utcSlot.minus(5, ChronoUnit.MINUTES).isAfter(utcNow) }
    }

    fun formatTransferWindow(start: LocalDateTime, end: LocalDateTime): String {
        return if (start.toLocalDate() != end.toLocalDate()) {
            "з ${start.format(timeFmt)} ${start.format(dateFmt)} до ${end.format(timeFmt)} ${end.format(dateFmt)}"
        } else {
            "з ${start.format(timeFmt)} до ${end.format(timeFmt)}   ${end.format(dateFmt)}"
        }
    }
}
