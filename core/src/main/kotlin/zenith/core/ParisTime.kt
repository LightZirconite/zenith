package zenith.core

/**
 * Clock of France (Europe/Paris) from an instant, without the JVM's time zones: UTC+1, and UTC+2
 * from the last Sunday of March to the last Sunday of October, both at 01:00 UTC (the European
 * rule since 1996).
 */
object ParisTime {
    /** [weekday]: 0 Monday to 6 Sunday. */
    data class Local(val weekday: Int, val hour: Int, val minute: Int)

    fun of(epochMs: Long): Local {
        val local = epochMs + offsetMs(epochMs)
        val days = floorDiv(local, DAY_MS)
        val msOfDay = local - days * DAY_MS
        return Local(weekday(days), (msOfDay / HOUR_MS).toInt(), (msOfDay / 60_000 % 60).toInt())
    }

    /** What Paris adds to UTC at that instant. */
    fun offsetMs(epochMs: Long): Long {
        val year = yearOf(floorDiv(epochMs, DAY_MS))
        val summer = epochMs >= lastSunday(year, 3) * DAY_MS + HOUR_MS && epochMs < lastSunday(year, 10) * DAY_MS + HOUR_MS
        return if (summer) 2 * HOUR_MS else HOUR_MS
    }

    /** 1970-01-01 was a Thursday. */
    private fun weekday(days: Long): Int = (((days + 3) % 7 + 7) % 7).toInt()

    /** Day number of the last Sunday of a 31-day month. */
    private fun lastSunday(year: Long, month: Long): Long {
        val end = daysFromCivil(year, month, 31)
        return end - (weekday(end) + 1) % 7
    }

    private fun yearOf(days: Long): Long {
        var year = 1970 + floorDiv(days * 400, 146_097)
        while (daysFromCivil(year, 1, 1) > days) year--
        while (daysFromCivil(year + 1, 1, 1) <= days) year++
        return year
    }

    /** Days since 1970-01-01 of a civil date (H. Hinnant's algorithm). */
    private fun daysFromCivil(year: Long, month: Long, day: Long): Long {
        val y = if (month <= 2) year - 1 else year
        val era = floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
        return era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
    }

    private fun floorDiv(a: Long, b: Long): Long {
        val q = a / b
        return if ((a % b != 0L) && ((a < 0) != (b < 0))) q - 1 else q
    }

    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
}
