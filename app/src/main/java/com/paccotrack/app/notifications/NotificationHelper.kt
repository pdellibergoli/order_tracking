package com.paccotrack.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.paccotrack.app.MainActivity
import com.paccotrack.app.R
import com.paccotrack.app.domain.model.ParcelUpdateNotification

object NotificationHelper {

    const val CHANNEL_DELIVERY_ALERTS = "parcel_delivery_alerts"
    const val CHANNEL_STATUS_UPDATES = "parcel_status_updates"
    const val EXTRA_PARCEL_ID = "extra_parcel_id"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val deliveryChannel = NotificationChannel(
            CHANNEL_DELIVERY_ALERTS,
            context.getString(R.string.notification_channel_delivery_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_delivery_desc)
            enableVibration(true)
        }

        val updatesChannel = NotificationChannel(
            CHANNEL_STATUS_UPDATES,
            context.getString(R.string.notification_channel_updates_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_updates_desc)
        }

        manager.createNotificationChannel(deliveryChannel)
        manager.createNotificationChannel(updatesChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notifyParcelUpdates(context: Context, updates: List<ParcelUpdateNotification>) {
        if (updates.isEmpty() || !hasNotificationPermission(context)) return
        ensureChannels(context)

        val nm = NotificationManagerCompat.from(context)
        for (update in updates) {
            val channelId = if (update.newStatus.isHighPriorityAlert) {
                CHANNEL_DELIVERY_ALERTS
            } else {
                CHANNEL_STATUS_UPDATES
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_PARCEL_ID, update.parcelId)
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                update.parcelId.toInt(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val title = "${update.newStatus.labelIt}: ${update.parcelTitle}"
            val body = buildString {
                append(update.latestEventDescription)
                if (!update.latestLocation.isNullOrBlank()) {
                    append(" • ")
                    append(update.latestLocation)
                }
            }

            val notification = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification_parcel)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setSubText(update.courier.displayName)
                .setPriority(
                    if (update.newStatus.isHighPriorityAlert) {
                        NotificationCompat.PRIORITY_HIGH
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    }
                )
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            try {
                nm.notify((10_000 + update.parcelId).toInt(), notification)
            } catch (_: SecurityException) {
                // Permission revoked concurrently
            }
        }
    }
}
