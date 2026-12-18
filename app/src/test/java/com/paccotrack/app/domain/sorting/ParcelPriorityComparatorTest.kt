package com.paccotrack.app.domain.sorting

import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ShipmentStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ParcelPriorityComparatorTest {

    private val now = 1_700_000_000_000L
    private val day = 86_400_000L

    @Test
    fun sortsOutForDeliveryFirstThenPickupThenSoonestEta() {
        val inTransitNextWeek = parcel(
            id = 1,
            status = ShipmentStatus.IN_TRANSIT,
            eta = now + 5 * day
        )
        val inTransitTomorrow = parcel(
            id = 2,
            status = ShipmentStatus.IN_TRANSIT,
            eta = now + 1 * day
        )
        val outForDelivery = parcel(
            id = 3,
            status = ShipmentStatus.OUT_FOR_DELIVERY,
            eta = now + 3_600_000L
        )
        val readyForPickup = parcel(
            id = 4,
            status = ShipmentStatus.READY_FOR_PICKUP,
            eta = now + 7_200_000L
        )
        val noEtaInfoReceived = parcel(
            id = 5,
            status = ShipmentStatus.INFO_RECEIVED,
            eta = null
        )
        val noEtaInTransit = parcel(
            id = 6,
            status = ShipmentStatus.IN_TRANSIT,
            eta = null
        )
        val exceptionParcel = parcel(
            id = 7,
            status = ShipmentStatus.EXCEPTION,
            eta = null
        )

        val sorted = listOf(
            noEtaInfoReceived,
            inTransitNextWeek,
            noEtaInTransit,
            inTransitTomorrow,
            exceptionParcel,
            readyForPickup,
            outForDelivery
        ).sortedWith(ParcelPriorityComparator)

        assertEquals(
            listOf(3L, 4L, 7L, 2L, 1L, 6L, 5L),
            sorted.map { it.id }
        )
    }

    @Test
    fun sortsDeliveredParcelsByMostRecentFirst() {
        val older = parcel(id = 10, status = ShipmentStatus.DELIVERED, deliveredAt = now - 3 * day)
        val newer = parcel(id = 11, status = ShipmentStatus.DELIVERED, deliveredAt = now - 1 * day)

        val sorted = listOf(older, newer).sortedWith(ParcelPriorityComparator)
        assertEquals(listOf(11L, 10L), sorted.map { it.id })
    }

    private fun parcel(
        id: Long,
        status: ShipmentStatus,
        eta: Long? = null,
        deliveredAt: Long? = null
    ) = Parcel(
        id = id,
        trackingNumber = "TRACK$id",
        courier = Courier.BRT,
        title = "Parcel $id",
        status = status,
        estimatedDeliveryEpochMs = eta,
        deliveredAtEpochMs = deliveredAt,
        lastEventEpochMs = now - id * 1000L
    )
}
