package com.paccotrack.app.ui.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

object DateFormatters {
    private val italianLocale = Locale.ITALIAN
    private val dayMonthFormatter = DateTimeFormatter.ofPattern("d MMM", italianLocale)
    private val fullDateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", italianLocale)
    private val timeOnlyFormatter = DateTimeFormatter.ofPattern("HH:mm", italianLocale)

    fun formatEtaBadge(etaEpochMs: Long?, nowMs: Long = System.currentTimeMillis()): String? {
        if (etaEpochMs == null) return null
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val etaDate = Instant.ofEpochMilli(etaEpochMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(today, etaDate)

        return when {
            days < 0 -> "In ritardo (${etaDate.format(dayMonthFormatter)})"
            days == 0L -> "Arriva oggi"
            days == 1L -> "Arriva domani"
            days <= 6L -> "Tra $days giorni (${etaDate.format(dayMonthFormatter)})"
            else -> "Previsto ${etaDate.format(dayMonthFormatter)}"
        }
    }

    fun formatEventTimestamp(epochMs: Long?): String {
        if (epochMs == null) return "—"
        val zone = ZoneId.systemDefault()
        val zdt = Instant.ofEpochMilli(epochMs).atZone(zone)
        val today = LocalDate.now(zone)
        return when (zdt.toLocalDate()) {
            today -> "Oggi, ${zdt.format(timeOnlyFormatter)}"
            today.minusDays(1) -> "Ieri, ${zdt.format(timeOnlyFormatter)}"
            else -> zdt.format(fullDateTimeFormatter)
        }
    }

    fun formatRelativeChecked(epochMs: Long?, nowMs: Long = System.currentTimeMillis()): String {
        if (epochMs == null) return "Mai aggiornato"
        val diffMin = ((nowMs - epochMs) / 60_000L).coerceAtLeast(0L)
        return when {
            diffMin < 1 -> "Aggiornato ora"
            diffMin < 60 -> "Aggiornato $diffMin min fa"
            diffMin < 1440 -> "Aggiornato ${diffMin / 60} ore fa"
            else -> "Aggiornato ${formatEventTimestamp(epochMs)}"
        }
    }
}
