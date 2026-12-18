package com.paccotrack.app.domain.sorting

import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ShipmentStatus

/**
 * Sorts active incoming parcels so the ones out for delivery / ready for pickup
 * and arriving soonest are always placed at the very top of the list.
 *
 * Priority order:
 * 1. OUT_FOR_DELIVERY ("In consegna") — earliest ETA first, then newest event
 * 2. READY_FOR_PICKUP ("Pronto per il ritiro") — earliest ETA first, then newest event
 * 3. EXCEPTION ("Eccezione / Giacenza") — requires urgent user attention
 * 4. Active parcels WITH an estimated delivery date — closest ETA first
 * 5. Active parcels WITHOUT an ETA — furthest along in transit first, then most recent activity
 * 6. DELIVERED / Archived — most recently delivered first
 */
object ParcelPriorityComparator : Comparator<Parcel> {

    override fun compare(a: Parcel, b: Parcel): Int {
        val tierDiff = priorityTier(a).compareTo(priorityTier(b))
        if (tierDiff != 0) return tierDiff

        // Within delivered/archived tier, newest delivery first
        if (a.status == ShipmentStatus.DELIVERED || a.isArchived) {
            val aDel = a.deliveredAtEpochMs ?: a.lastEventEpochMs ?: a.createdAtEpochMs
            val bDel = b.deliveredAtEpochMs ?: b.lastEventEpochMs ?: b.createdAtEpochMs
            return bDel.compareTo(aDel)
        }

        // Within active tiers, earlier ETA comes first
        val etaDiff = compareNullableAsc(a.estimatedDeliveryEpochMs, b.estimatedDeliveryEpochMs)
        if (etaDiff != 0) return etaDiff

        // Next compare status progression (more advanced shipment first)
        val progressDiff = b.status.progressStep.compareTo(a.status.progressStep)
        if (progressDiff != 0) return progressDiff

        // Then most recent tracking event first
        val aLast = a.lastEventEpochMs ?: a.createdAtEpochMs
        val bLast = b.lastEventEpochMs ?: b.createdAtEpochMs
        val eventDiff = bLast.compareTo(aLast)
        if (eventDiff != 0) return eventDiff

        return a.id.compareTo(b.id)
    }

    fun priorityTier(parcel: Parcel): Int {
        if (parcel.isArchived || parcel.status == ShipmentStatus.DELIVERED) return 5
        return when (parcel.status) {
            ShipmentStatus.OUT_FOR_DELIVERY -> 0
            ShipmentStatus.READY_FOR_PICKUP -> 1
            ShipmentStatus.EXCEPTION -> 2
            ShipmentStatus.IN_TRANSIT,
            ShipmentStatus.INFO_RECEIVED,
            ShipmentStatus.PENDING -> if (parcel.estimatedDeliveryEpochMs != null) 3 else 4
            ShipmentStatus.DELIVERED -> 5
        }
    }

    private fun compareNullableAsc(a: Long?, b: Long?): Int = when {
        a == null && b == null -> 0
        a == null -> 1
        b == null -> -1
        else -> a.compareTo(b)
    }
}
