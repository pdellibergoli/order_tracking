package com.paccotrack.app.data.tracking

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.ShipmentStatus
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Built-in realistic tracking simulator for immediate testing and Demo mode.
 * Supports deterministic timelines per tracking number and step-by-step status advancement
 * so notifications, priority sorting, and auto-archiving can be tested without an API key.
 */
class DemoTrackingProvider : TrackingProvider {

    override val id: String = "demo"
    override val displayName: String = "Demo Simulator"

    override suspend fun fetchTracking(request: TrackingRequest): TrackingFetchResult {
        val hourMs = 3_600_000L
        val dayMs = 86_400_000L
        // Anchor timestamps to parcel creation time so refreshing the same stage is 100% deterministic
        val baseTime = if (request.anchorEpochMs > 0L) {
            (request.anchorEpochMs / 60_000L) * 60_000L
        } else {
            (System.currentTimeMillis() / 3_600_000L) * 3_600_000L
        }

        val seed = abs(request.trackingNumber.hashCode())
        val hubs = listOf(
            "Hub Smistamento Milano Roserio",
            "Centro Operativo Bologna Interporto",
            "Filiale Roma Fiumicino",
            "Hub Torino Nord",
            "Centro Smistamento Padova"
        )
        val destinationCities = listOf("Milano", "Roma", "Torino", "Firenze", "Bologna", "Napoli")
        val originHub = hubs[seed % hubs.size]
        val transitHub = hubs[(seed + 2) % hubs.size]
        val destCity = destinationCities[seed % destinationCities.size]

        // Stages: 0 = INFO_RECEIVED, 1 = IN_TRANSIT, 2 = OUT_FOR_DELIVERY, 3 = DELIVERED
        val targetStage = if (request.advanceDemoStage) {
            (request.demoStage + 1).coerceAtMost(3)
        } else {
            request.demoStage.coerceIn(0, 3)
        }

        val events = mutableListOf<RawTrackingEvent>()

        // Stage 0: Label created
        events += RawTrackingEvent(
            timestampEpochMs = baseTime - 36 * hourMs,
            description = "Spedizione registrata presso ${request.courier.displayName}. Dati trasmessi dal mittente.",
            location = originHub,
            status = ShipmentStatus.INFO_RECEIVED
        )

        if (targetStage >= 1) {
            events += RawTrackingEvent(
                timestampEpochMs = baseTime - 22 * hourMs,
                description = "Pacco ritirato e preso in carico dal corriere.",
                location = originHub,
                status = ShipmentStatus.IN_TRANSIT
            )
            events += RawTrackingEvent(
                timestampEpochMs = baseTime - 8 * hourMs,
                description = "In transito verso la filiale di destinazione.",
                location = transitHub,
                status = ShipmentStatus.IN_TRANSIT
            )
        }

        if (targetStage >= 2) {
            events += RawTrackingEvent(
                timestampEpochMs = baseTime - 2 * hourMs,
                description = "Arrivato alla filiale locale di $destCity.",
                location = "Filiale $destCity",
                status = ShipmentStatus.IN_TRANSIT
            )
            val isPickup = request.courier == Courier.INPOST
            events += RawTrackingEvent(
                timestampEpochMs = baseTime - 35 * 60_000L,
                description = if (isPickup) {
                    "Pacco depositato nel Locker InPost $destCity Centro. Pronto per il ritiro!"
                } else {
                    "In consegna oggi con corriere locale ${request.courier.shortCode}."
                },
                location = "$destCity, IT",
                status = if (isPickup) ShipmentStatus.READY_FOR_PICKUP else ShipmentStatus.OUT_FOR_DELIVERY
            )
        }

        if (targetStage >= 3) {
            events += RawTrackingEvent(
                timestampEpochMs = baseTime - 5 * 60_000L,
                description = "Consegnato al destinatario. Firma acquisita.",
                location = "$destCity, IT",
                status = ShipmentStatus.DELIVERED
            )
        }

        val sortedEvents = events.sortedByDescending { it.timestampEpochMs }
        val latest = sortedEvents.first()

        val eta = when (latest.status) {
            ShipmentStatus.OUT_FOR_DELIVERY,
            ShipmentStatus.READY_FOR_PICKUP -> baseTime + 3 * hourMs
            ShipmentStatus.IN_TRANSIT -> baseTime + ((seed % 3) + 1) * dayMs
            ShipmentStatus.INFO_RECEIVED -> baseTime + 3 * dayMs
            ShipmentStatus.DELIVERED -> latest.timestampEpochMs
            else -> null
        }

        return TrackingFetchResult.Success(
            status = latest.status,
            statusDetail = latest.description,
            lastLocation = latest.location,
            estimatedDeliveryEpochMs = eta,
            events = sortedEvents,
            detectedCourier = request.courier,
            providerName = displayName,
            nextDemoStage = targetStage
        )
    }
}

internal object TrackingDateParser {
    private val commonDateTimePatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")
    )

    fun parseToEpochMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()

        // Try ISO Instant / OffsetDateTime first
        runCatching { return Instant.parse(cleaned).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(cleaned).toInstant().toEpochMilli() }

        val zone = ZoneId.systemDefault()
        for (formatter in commonDateTimePatterns) {
            runCatching {
                val ldt = LocalDateTime.parse(cleaned, formatter)
                return ldt.atZone(zone).toInstant().toEpochMilli()
            }
        }

        // Date-only formats (common for ETA fields)
        runCatching {
            val ld = LocalDate.parse(cleaned.take(10), DateTimeFormatter.ISO_LOCAL_DATE)
            return ld.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        }

        return null
    }
}
