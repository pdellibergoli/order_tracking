package com.paccotrack.app.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ShipmentStatus
import com.paccotrack.app.domain.model.TrackingEvent

@Entity(
    tableName = "parcels",
    indices = [
        Index(value = ["trackingNumber", "courierCode"], unique = true),
        Index(value = ["isArchived"])
    ]
)
data class ParcelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackingNumber: String,
    val courierCode: String,
    val title: String,
    val notes: String = "",
    val status: String = ShipmentStatus.PENDING.name,
    val statusDetail: String = "",
    val lastLocation: String? = null,
    val estimatedDeliveryEpochMs: Long? = null,
    val lastEventEpochMs: Long? = null,
    val lastCheckedEpochMs: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val deliveredAtEpochMs: Long? = null,
    val isArchived: Boolean = false,
    val notificationsMuted: Boolean = false,
    val isDemo: Boolean = false,
    val demoStage: Int = 0,
    val lastError: String? = null,
    val customTrackingUrl: String? = null,
    val lastNotifiedKey: String? = null
)

@Entity(
    tableName = "tracking_events",
    foreignKeys = [
        ForeignKey(
            entity = ParcelEntity::class,
            parentColumns = ["id"],
            childColumns = ["parcelId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["parcelId"]),
        Index(value = ["parcelId", "eventHash"], unique = true)
    ]
)
data class TrackingEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val parcelId: Long,
    val timestampEpochMs: Long,
    val description: String,
    val location: String? = null,
    val statusCode: String = ShipmentStatus.IN_TRANSIT.name,
    val eventHash: String
)

data class ParcelWithEvents(
    @Embedded val parcel: ParcelEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "parcelId"
    )
    val events: List<TrackingEventEntity>
) {
    fun toDomain(): Parcel = Parcel(
        id = parcel.id,
        trackingNumber = parcel.trackingNumber,
        courier = Courier.fromCode(parcel.courierCode),
        title = parcel.title,
        notes = parcel.notes,
        status = ShipmentStatus.fromCode(parcel.status),
        statusDetail = parcel.statusDetail,
        lastLocation = parcel.lastLocation,
        estimatedDeliveryEpochMs = parcel.estimatedDeliveryEpochMs,
        lastEventEpochMs = parcel.lastEventEpochMs,
        lastCheckedEpochMs = parcel.lastCheckedEpochMs,
        createdAtEpochMs = parcel.createdAtEpochMs,
        deliveredAtEpochMs = parcel.deliveredAtEpochMs,
        isArchived = parcel.isArchived,
        notificationsMuted = parcel.notificationsMuted,
        isDemo = parcel.isDemo,
        demoStage = parcel.demoStage,
        lastError = parcel.lastError,
        customTrackingUrl = parcel.customTrackingUrl,
        events = events
            .sortedByDescending { it.timestampEpochMs }
            .map {
                TrackingEvent(
                    id = it.id,
                    parcelId = it.parcelId,
                    timestampEpochMs = it.timestampEpochMs,
                    description = it.description,
                    location = it.location,
                    status = ShipmentStatus.fromCode(it.statusCode),
                    eventHash = it.eventHash
                )
            }
    )
}
