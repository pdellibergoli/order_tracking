package com.paccotrack.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.paccotrack.app.R
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ShipmentStatus
import com.paccotrack.app.ui.theme.badgeColors
import com.paccotrack.app.ui.util.DateFormatters

@DrawableRes
fun Courier.logoDrawableRes(): Int? = when (this) {
    Courier.POSTE_ITALIANE -> R.drawable.ic_courier_poste_italiane
    Courier.BRT -> R.drawable.ic_courier_brt
    Courier.GLS -> R.drawable.ic_courier_gls
    Courier.DHL -> R.drawable.ic_courier_dhl
    Courier.UPS -> R.drawable.ic_courier_ups
    Courier.FEDEX -> R.drawable.ic_courier_fedex
    Courier.INPOST -> R.drawable.ic_courier_inpost
    Courier.AMAZON -> R.drawable.ic_courier_amazon
    Courier.TNT -> R.drawable.ic_courier_tnt
    Courier.DPD -> R.drawable.ic_courier_dpd
    Courier.CAINIAO -> R.drawable.ic_courier_cainiao
    Courier.INTERNATIONAL_POST, Courier.OTHER -> null
}

@Composable
fun CourierBadge(
    courier: Courier,
    modifier: Modifier = Modifier,
    width: Dp = 54.dp,
    height: Dp = 36.dp
) {
    val logoRes = courier.logoDrawableRes()

    if (logoRes != null) {
        Surface(
            modifier = modifier.size(width = width, height = height),
            shape = RoundedCornerShape(10.dp),
            color = Color.White,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            shadowElevation = 0.5.dp
        ) {
            Image(
                painter = painterResource(id = logoRes),
                contentDescription = courier.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 3.dp, vertical = 2.dp)
            )
        }
    } else {
        val bgColor = Color(courier.brandColorHex)
        val fallbackIcon = if (courier == Courier.INTERNATIONAL_POST) {
            Icons.Default.Public
        } else {
            Icons.Default.LocalShipping
        }
        Surface(
            modifier = modifier.size(width = width, height = height),
            shape = RoundedCornerShape(10.dp),
            color = bgColor
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = courier.displayName,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    status: ShipmentStatus,
    modifier: Modifier = Modifier
) {
    val (container, content) = status.badgeColors()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = status.statusIcon(),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = status.labelIt,
                color = content,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

fun ShipmentStatus.statusIcon(): ImageVector = when (this) {
    ShipmentStatus.OUT_FOR_DELIVERY -> Icons.Default.LocalShipping
    ShipmentStatus.READY_FOR_PICKUP -> Icons.Default.Storefront
    ShipmentStatus.EXCEPTION -> Icons.Default.ErrorOutline
    ShipmentStatus.IN_TRANSIT -> Icons.Default.Inventory2
    ShipmentStatus.INFO_RECEIVED, ShipmentStatus.PENDING -> Icons.Default.Schedule
    ShipmentStatus.DELIVERED -> Icons.Default.CheckCircle
}

@Composable
fun ShipmentProgressBar(
    status: ShipmentStatus,
    modifier: Modifier = Modifier
) {
    val (_, activeColor) = status.badgeColors()
    val inactiveColor = MaterialTheme.colorScheme.surfaceVariant
    val totalSteps = 4
    val currentStep = status.progressStep.coerceIn(0, totalSteps)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (step in 1..totalSteps) {
            val filled = step <= currentStep
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (filled) activeColor else inactiveColor)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParcelCard(
    parcel: Parcel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUrgent = !parcel.isArchived && (
        parcel.status == ShipmentStatus.OUT_FOR_DELIVERY ||
            parcel.status == ShipmentStatus.READY_FOR_PICKUP
        )
    val (_, accentColor) = parcel.status.badgeColors()
    val etaLabel = if (parcel.status != ShipmentStatus.DELIVERED) {
        DateFormatters.formatEtaBadge(parcel.estimatedDeliveryEpochMs)
    } else {
        null
    }

    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isUrgent) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = if (isUrgent) BorderStroke(1.5.dp, accentColor.copy(alpha = 0.7f)) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isUrgent) 4.dp else 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Row: Courier badge + Title + Mute icon
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CourierBadge(courier = parcel.courier)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = parcel.title.ifBlank { parcel.courier.displayName },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = parcel.trackingNumber,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (parcel.notificationsMuted) {
                    Icon(
                        imageVector = Icons.Default.NotificationsOff,
                        contentDescription = "Notifiche silenziate",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .size(18.dp)
                    )
                }
            }

            // Status & ETA pills
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(status = parcel.status)

                if (etaLabel != null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = etaLabel,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                if (parcel.isDemo) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "DEMO",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Progress bar
            ShipmentProgressBar(status = parcel.status)

            // Latest status description
            if (parcel.statusDetail.isNotBlank()) {
                Text(
                    text = parcel.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Footer: Location + last event time
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (!parcel.lastLocation.isNullOrBlank()) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = parcel.lastLocation,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = DateFormatters.formatEventTimestamp(parcel.lastEventEpochMs ?: parcel.createdAtEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!parcel.lastError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = parcel.lastError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    count: Int,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(accentColor)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = accentColor.copy(alpha = 0.14f)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}
