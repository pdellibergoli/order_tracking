package com.paccotrack.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ParcelDao {

    @Transaction
    @Query("SELECT * FROM parcels WHERE isArchived = 0")
    fun observeActiveParcels(): Flow<List<ParcelWithEvents>>

    @Transaction
    @Query("SELECT * FROM parcels WHERE isArchived = 1")
    fun observeArchivedParcels(): Flow<List<ParcelWithEvents>>

    @Transaction
    @Query("SELECT * FROM parcels WHERE id = :parcelId")
    fun observeParcelById(parcelId: Long): Flow<ParcelWithEvents?>

    @Transaction
    @Query("SELECT * FROM parcels WHERE id = :parcelId")
    suspend fun getParcelById(parcelId: Long): ParcelWithEvents?

    @Transaction
    @Query("SELECT * FROM parcels WHERE isArchived = 0")
    suspend fun getActiveParcelsSnapshot(): List<ParcelWithEvents>

    @Query("SELECT * FROM parcels WHERE trackingNumber = :trackingNumber AND courierCode = :courierCode LIMIT 1")
    suspend fun findByTrackingAndCourier(trackingNumber: String, courierCode: String): ParcelEntity?

    @Query("SELECT * FROM parcels WHERE trackingNumber = :trackingNumber LIMIT 1")
    suspend fun findByTrackingNumber(trackingNumber: String): ParcelEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertParcel(parcel: ParcelEntity): Long

    @Update
    suspend fun updateParcel(parcel: ParcelEntity)

    @Query("DELETE FROM parcels WHERE id = :parcelId")
    suspend fun deleteParcelById(parcelId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvents(events: List<TrackingEventEntity>): List<Long>

    @Query("SELECT eventHash FROM tracking_events WHERE parcelId = :parcelId")
    suspend fun getEventHashes(parcelId: Long): List<String>

    @Query("UPDATE parcels SET isArchived = :archived WHERE id = :parcelId")
    suspend fun setArchived(parcelId: Long, archived: Boolean)

    @Query("UPDATE parcels SET notificationsMuted = :muted WHERE id = :parcelId")
    suspend fun setNotificationsMuted(parcelId: Long, muted: Boolean)

    @Query(
        """
        UPDATE parcels
        SET title = :title,
            notes = :notes,
            courierCode = :courierCode,
            estimatedDeliveryEpochMs = :estimatedDeliveryEpochMs,
            customTrackingUrl = :customTrackingUrl
        WHERE id = :parcelId
        """
    )
    suspend fun updateMetadata(
        parcelId: Long,
        title: String,
        notes: String,
        courierCode: String,
        estimatedDeliveryEpochMs: Long?,
        customTrackingUrl: String?
    )
}
