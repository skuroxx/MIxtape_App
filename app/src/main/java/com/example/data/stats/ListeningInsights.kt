package com.example.data.stats

import java.util.Calendar
import java.util.TimeZone

/** One listen, reduced to what the insights need. */
data class ListenPoint(
    val videoId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val listenedMs: Long,
    val at: Long
)

/**
 * Habit figures worked out from the listening history: days, sessions, streaks and the last 12 weeks.
 * A "day" is the local calendar day, held as days since 1 January 1970.
 */
data class ListeningInsights(
    /** Plays for each of the last [CHART_DAYS] days, oldest first; the last one is today. */
    val recentDays: List<Int>,
    /** Plays per day for 12 Monday-to-Sunday weeks, oldest first. Days after today are -1. */
    val heatmap: List<Int>,
    val today: Long,
    val sessions: Int,
    val averageSessionSeconds: Long,
    val bestWeekStart: Long,
    val bestWeekPlays: Int,
    /** A day inside the best month. */
    val bestMonthDay: Long,
    val bestMonthPlays: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    /** 0 = Monday ... 6 = Sunday. */
    val favouriteWeekday: Int,
    val weekdayPlays: List<Int>,
    /** This calendar month's most repeated songs (two plays or more), with their play counts. */
    val onRepeat: List<Pair<ListenPoint, Int>>,
    /** Time listened in the morning (5-12), afternoon (12-17), evening (17-21) and night (21-5), local time. */
    val dayPartMs: List<Long> = List(4) { 0L }
) {
    companion object {
        const val CHART_DAYS = 14
        const val WEEKS = 12
        private const val DAY_MS = 86_400_000L
        private const val SESSION_GAP_MS = 30 * 60_000L

        fun dayOf(at: Long, zone: TimeZone): Long = Math.floorDiv(at + zone.getOffset(at), DAY_MS)

        /** 1970-01-01 was a Thursday. */
        fun weekdayOf(day: Long): Int = Math.floorMod(day + 3, 7L).toInt()

        fun from(listens: List<ListenPoint>, now: Long, zone: TimeZone = TimeZone.getDefault()): ListeningInsights? {
            if (listens.isEmpty()) return null
            val sorted = listens.sortedBy { it.at }
            val today = dayOf(now, zone)
            val perDay = sorted.groupingBy { dayOf(it.at, zone) }.eachCount()

            // A listen is logged when it ends, so it started `listenedMs` earlier. A half-hour silence ends a session.
            var sessions = 0
            var sessionMs = 0L
            var lastEnd = Long.MIN_VALUE
            for (listen in sorted) {
                if (lastEnd == Long.MIN_VALUE || listen.at - listen.listenedMs - lastEnd > SESSION_GAP_MS) sessions++
                sessionMs += listen.listenedMs
                lastEnd = listen.at
            }

            val weeks = perDay.entries.groupBy({ it.key - weekdayOf(it.key) }, { it.value }).mapValues { it.value.sum() }
            val bestWeek = weeks.maxByOrNull { it.value }!!

            val calendar = Calendar.getInstance(zone)
            fun monthOf(at: Long): Int {
                calendar.timeInMillis = at
                return calendar.get(Calendar.YEAR) * 12 + calendar.get(Calendar.MONTH)
            }
            val months = sorted.groupBy { monthOf(it.at) }
            val bestMonth = months.values.maxByOrNull { it.size }!!

            var longest = 0
            var run = 0
            var previous = Long.MIN_VALUE
            for (day in perDay.keys.sorted()) {
                run = if (day == previous + 1) run + 1 else 1
                previous = day
                if (run > longest) longest = run
            }
            // still running if the last listening day is today or yesterday
            var cursor = if (today in perDay) today else today - 1
            var current = 0
            while (cursor in perDay) {
                current++
                cursor--
            }

            val weekdays = IntArray(7)
            perDay.forEach { (day, plays) -> weekdays[weekdayOf(day)] += plays }

            val dayParts = LongArray(4)
            for (listen in sorted) {
                // counted where the song started, not where it was logged
                calendar.timeInMillis = listen.at - listen.listenedMs
                val part = when (calendar.get(Calendar.HOUR_OF_DAY)) {
                    in 5..11 -> 0
                    in 12..16 -> 1
                    in 17..20 -> 2
                    else -> 3
                }
                dayParts[part] += listen.listenedMs
            }

            val gridStart = today - weekdayOf(today) - (WEEKS - 1) * 7
            val onRepeat = months[monthOf(now)].orEmpty()
                .groupBy { it.videoId }
                .values
                .filter { it.size >= 2 }
                .sortedByDescending { it.size }
                .take(5)
                .map { it.last() to it.size }

            return ListeningInsights(
                recentDays = (CHART_DAYS - 1 downTo 0).map { perDay[today - it] ?: 0 },
                heatmap = (0 until WEEKS * 7).map { i ->
                    val day = gridStart + i
                    if (day > today) -1 else perDay[day] ?: 0
                },
                today = today,
                sessions = sessions,
                averageSessionSeconds = sessionMs / 1000 / sessions,
                bestWeekStart = bestWeek.key,
                bestWeekPlays = bestWeek.value,
                bestMonthDay = dayOf(bestMonth.first().at, zone),
                bestMonthPlays = bestMonth.size,
                currentStreak = current,
                longestStreak = longest,
                favouriteWeekday = weekdays.indices.maxByOrNull { weekdays[it] }!!,
                weekdayPlays = weekdays.toList(),
                onRepeat = onRepeat,
                dayPartMs = dayParts.toList()
            )
        }
    }
}
