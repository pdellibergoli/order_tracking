package com.paccotrack.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.paccotrack.app.domain.model.ShipmentStatus

val BrandNavy = Color(0xFF1B3A5C)
val BrandOrange = Color(0xFFFF7A00)
val BrandTeal = Color(0xFF00897B)

val StatusOutForDelivery = Color(0xFFE65100)
val StatusOutForDeliveryContainer = Color(0xFFFFE0B2)
val StatusReadyForPickup = Color(0xFF6A1B9A)
val StatusReadyForPickupContainer = Color(0xFFF3E5F5)
val StatusException = Color(0xFFC62828)
val StatusExceptionContainer = Color(0xFFFFCDD2)
val StatusInTransit = Color(0xFF1565C0)
val StatusInTransitContainer = Color(0xFFBBDEFB)
val StatusInfoReceived = Color(0xFF455A64)
val StatusInfoReceivedContainer = Color(0xFFCFD8DC)
val StatusDelivered = Color(0xFF2E7D32)
val StatusDeliveredContainer = Color(0xFFC8E6C9)

private val LightColors = lightColorScheme(
    primary = BrandNavy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4FF),
    onPrimaryContainer = Color(0xFF001C38),
    secondary = BrandOrange,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCC2),
    onSecondaryContainer = Color(0xFF331400),
    tertiary = BrandTeal,
    onTertiary = Color.White,
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF181C20),
    surface = Color.White,
    onSurface = Color(0xFF181C20),
    surfaceVariant = Color(0xFFE9EEF5),
    onSurfaceVariant = Color(0xFF42474E)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA2C9FF),
    onPrimary = Color(0xFF00325B),
    primaryContainer = Color(0xFF004881),
    onPrimaryContainer = Color(0xFFD3E4FF),
    secondary = Color(0xFFFFB77C),
    onSecondary = Color(0xFF4F2500),
    secondaryContainer = Color(0xFF703700),
    onSecondaryContainer = Color(0xFFFFDCC2),
    tertiary = Color(0xFF4DB6AC),
    onTertiary = Color(0xFF003731),
    background = Color(0xFF111418),
    onBackground = Color(0xFFE2E2E6),
    surface = Color(0xFF191D23),
    onSurface = Color(0xFFE2E2E6),
    surfaceVariant = Color(0xFF252B34),
    onSurfaceVariant = Color(0xFFC2C7CF)
)

@Composable
fun PaccoTrackTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

fun ShipmentStatus.badgeColors(): Pair<Color, Color> = when (this) {
    ShipmentStatus.OUT_FOR_DELIVERY -> StatusOutForDeliveryContainer to StatusOutForDelivery
    ShipmentStatus.READY_FOR_PICKUP -> StatusReadyForPickupContainer to StatusReadyForPickup
    ShipmentStatus.EXCEPTION -> StatusExceptionContainer to StatusException
    ShipmentStatus.IN_TRANSIT -> StatusInTransitContainer to StatusInTransit
    ShipmentStatus.INFO_RECEIVED, ShipmentStatus.PENDING -> StatusInfoReceivedContainer to StatusInfoReceived
    ShipmentStatus.DELIVERED -> StatusDeliveredContainer to StatusDelivered
}
