package com.paccotrack.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.paccotrack.app.data.amazon.AmazonOrderParser
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ShipmentStatus
import com.paccotrack.app.domain.model.TrackingEvent
import com.paccotrack.app.ui.components.CourierBadge
import com.paccotrack.app.ui.components.ShipmentProgressBar
import com.paccotrack.app.ui.components.StatusPill
import com.paccotrack.app.ui.theme.badgeColors
import com.paccotrack.app.ui.util.DateFormatters

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ParcelDetailScreen(
    parcel: Parcel?,
    onBack: () -> Unit,
    onRefresh: (advanceDemo: Boolean) -> Unit,
    onOpenAmazonSync: (url: String) -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onToggleArchive: (Boolean) -> Unit,
    onUpdateMetadata: (
        title: String,
        notes: String,
        courier: Courier,
        estimatedDeliveryEpochMs: Long?,
        customTrackingUrl: String?
    ) -> Unit,
    onDelete: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(parcel?.title?.ifBlank { parcel.courier.displayName } ?: "Dettaglio pacco") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    if (parcel != null) {
                        IconButton(onClick = { onRefresh(false) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Aggiorna ora")
                        }
                        IconButton(onClick = { showEditDialog = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Modifica")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Elimina")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (parcel == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Spedizione non trovata.")
            }
            return@Scaffold
        }

        val etaLabel = if (parcel.status != ShipmentStatus.DELIVERED) {
            DateFormatters.formatEtaBadge(parcel.estimatedDeliveryEpochMs)
        } else {
            "Consegnato il ${DateFormatters.formatEventTimestamp(parcel.deliveredAtEpochMs ?: parcel.lastEventEpochMs)}"
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero summary card
            item(key = "hero") {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CourierBadge(courier = parcel.courier)
                                Text(
                                    text = parcel.courier.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            StatusPill(status = parcel.status)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = parcel.trackingNumber,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(parcel.trackingNumber))
                                    onShowMessage("Codice tracking copiato negli appunti.")
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copia codice",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        ShipmentProgressBar(status = parcel.status)

                        if (etaLabel != null) {
                            Text(
                                text = etaLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (parcel.statusDetail.isNotBlank()) {
                            Text(
                                text = parcel.statusDetail,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        if (parcel.notes.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = "Note: ${parcel.notes}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                )
                            }
                        }

                        Text(
                            text = DateFormatters.formatRelativeChecked(parcel.lastCheckedEpochMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!parcel.lastError.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Text(
                                    text = parcel.lastError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Action chips row
            item(key = "actions") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistChip(
                        onClick = { onToggleMute(!parcel.notificationsMuted) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (parcel.notificationsMuted) {
                                    Icons.Default.NotificationsOff
                                } else {
                                    Icons.Default.NotificationsActive
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = {
                            Text(if (parcel.notificationsMuted) "Notifiche silenziate" else "Notifiche attive")
                        }
                    )

                    AssistChip(
                        onClick = { onToggleArchive(!parcel.isArchived) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (parcel.isArchived) Icons.Default.Unarchive else Icons.Default.Archive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text(if (parcel.isArchived) "Ripristina" else "Archivia") }
                    )

                    AssistChip(
                        onClick = {
                            val url = parcel.effectiveTrackingUrl
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                onShowMessage("Impossibile aprire il browser.")
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text("Sito corriere") }
                    )

                    if (parcel.courier == Courier.AMAZON ||
                        parcel.customTrackingUrl?.contains("amazon.it", ignoreCase = true) == true
                    ) {
                        AssistChip(
                            onClick = {
                                val target = parcel.customTrackingUrl
                                    ?.takeIf { it.contains("amazon.it", ignoreCase = true) }
                                    ?: AmazonOrderParser.ORDERS_URL
                                onOpenAmazonSync(target)
                            },
                            leadingIcon = {
                                CourierBadge(courier = Courier.AMAZON, width = 26.dp, height = 18.dp)
                            },
                            label = { Text("Aggiorna da Amazon.it") }
                        )
                    }

                    if (parcel.isDemo && parcel.status != ShipmentStatus.DELIVERED) {
                        AssistChip(
                            onClick = { onRefresh(true) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.FastForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = { Text("Simula prossimo stato") }
                        )
                    }
                }
            }

            // Timeline section header
            item(key = "timeline_header") {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = "Cronologia movimenti (${parcel.events.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (parcel.events.isEmpty()) {
                item(key = "no_events") {
                    Text(
                        text = "Nessun evento di tracciamento ancora ricevuto. Premi Aggiorna o controlla più tardi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                itemsIndexed(parcel.events, key = { _, ev -> ev.eventHash }) { index, event ->
                    TimelineEventRow(
                        event = event,
                        isFirst = index == 0,
                        isLast = index == parcel.events.lastIndex
                    )
                }
            }
        }
    }

    if (showEditDialog && parcel != null) {
        EditParcelDialog(
            parcel = parcel,
            onDismiss = { showEditDialog = false },
            onSave = { newTitle, newNotes, newCourier, newEtaMs, newCustomUrl ->
                onUpdateMetadata(newTitle, newNotes, newCourier, newEtaMs, newCustomUrl)
                showEditDialog = false
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Eliminare questa spedizione?") },
            text = { Text("Il pacco e tutta la sua cronologia verranno rimossi dal dispositivo.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    }
                ) {
                    Text("Elimina", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Annulla")
                }
            }
        )
    }
}

@Composable
private fun TimelineEventRow(
    event: TrackingEvent,
    isFirst: Boolean,
    isLast: Boolean
) {
    val (_, dotColor) = event.status.badgeColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.width(20.dp).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(if (isFirst) 14.dp else 10.dp)
                    .clip(CircleShape)
                    .background(if (isFirst) dotColor else MaterialTheme.colorScheme.outlineVariant)
            )
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 4.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = event.description,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isFirst) FontWeight.SemiBold else FontWeight.Normal
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = DateFormatters.formatEventTimestamp(event.timestampEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!event.location.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = event.location,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditParcelDialog(
    parcel: Parcel,
    onDismiss: () -> Unit,
    onSave: (String, String, Courier, Long?, String?) -> Unit
) {
    var title by remember { mutableStateOf(parcel.title) }
    var notes by remember { mutableStateOf(parcel.notes) }
    var courier by remember { mutableStateOf(parcel.courier) }
    var etaMs by remember { mutableStateOf(parcel.estimatedDeliveryEpochMs) }
    var customUrl by remember { mutableStateOf(parcel.customTrackingUrl.orEmpty()) }
    var expanded by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifica spedizione") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Nome pacco") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Note") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = courier.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Corriere") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        Courier.entries.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CourierBadge(courier = item, width = 40.dp, height = 26.dp)
                                        Text(item.displayName)
                                    }
                                },
                                onClick = {
                                    courier = item
                                    expanded = false
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(etaMs?.let { DateFormatters.formatEtaBadge(it) } ?: "Imposta data stimata")
                    }
                    if (etaMs != null) {
                        IconButton(onClick = { etaMs = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Rimuovi data")
                        }
                    }
                }

                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    label = { Text("Link tracking personalizzato") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        title,
                        notes,
                        courier,
                        etaMs,
                        customUrl.trim().takeIf { it.isNotBlank() }
                    )
                }
            ) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = etaMs ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        etaMs = datePickerState.selectedDateMillis?.plus(18 * 3_600_000L)
                        showDatePicker = false
                    }
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Annulla")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}
