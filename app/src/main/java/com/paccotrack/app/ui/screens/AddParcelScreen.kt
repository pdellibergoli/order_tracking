package com.paccotrack.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.paccotrack.app.data.tracking.DirectCourierProvider
import com.paccotrack.app.domain.detection.CourierDetector
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.ui.components.CourierBadge
import com.paccotrack.app.ui.util.DateFormatters

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddParcelScreen(
    scannedCode: String?,
    onConsumeScannedCode: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenAmazonImport: () -> Unit,
    onSave: (
        trackingNumber: String,
        courier: Courier,
        title: String,
        notes: String,
        manualEtaEpochMs: Long?,
        customTrackingUrl: String?
    ) -> Unit,
    onBack: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current

    var trackingNumber by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var customUrl by rememberSaveable { mutableStateOf("") }
    var manualEtaMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var selectedCourierCode by rememberSaveable { mutableStateOf<String?>(null) }
    var userManuallyPickedCourier by rememberSaveable { mutableStateOf(false) }
    var courierMenuExpanded by remember { mutableStateOf(false) }

    fun applySmartInput(raw: String) {
        val trimmed = raw.trim()
        if (DirectCourierProvider.isDhlSupplyChainUrl(trimmed)) {
            val extracted = DirectCourierProvider.extractTrackingNumberFromDhlSupplyChainUrl(trimmed)
            customUrl = trimmed
            if (!extracted.isNullOrBlank()) {
                trackingNumber = extracted
            }
            selectedCourierCode = Courier.DHL.code
            userManuallyPickedCourier = true
        } else {
            trackingNumber = raw
            userManuallyPickedCourier = false
        }
    }

    // Detect tracking candidate or DHL Supply Chain URL in clipboard when opening the screen
    val rawClipboardText = remember { clipboardManager.getText()?.text?.trim().orEmpty() }
    val clipboardIsMyScUrl = remember(rawClipboardText) {
        DirectCourierProvider.isDhlSupplyChainUrl(rawClipboardText)
    }
    val clipboardCandidate = remember(rawClipboardText) {
        if (clipboardIsMyScUrl) {
            DirectCourierProvider.extractTrackingNumberFromDhlSupplyChainUrl(rawClipboardText)
        } else {
            CourierDetector.extractTrackingCandidateFromText(rawClipboardText)
        }
    }

    // Consume barcode result when returning from CameraX scanner
    LaunchedEffect(scannedCode) {
        if (!scannedCode.isNullOrBlank()) {
            if (DirectCourierProvider.isDhlSupplyChainUrl(scannedCode)) {
                applySmartInput(scannedCode)
            } else {
                val extracted = CourierDetector.extractTrackingCandidateFromText(scannedCode)
                    ?: CourierDetector.normalize(scannedCode)
                trackingNumber = extracted
                userManuallyPickedCourier = false
            }
            onConsumeScannedCode()
        }
    }

    val suggestions = remember(trackingNumber) {
        CourierDetector.suggest(trackingNumber)
    }

    // Automatically pick top-confidence suggested courier unless the user manually overrode it
    LaunchedEffect(suggestions) {
        if (!userManuallyPickedCourier && suggestions.isNotEmpty()) {
            selectedCourierCode = suggestions.first().courier.code
        }
    }

    val selectedCourier = selectedCourierCode?.let { Courier.fromCode(it) }
        ?: suggestions.firstOrNull()?.courier
        ?: Courier.OTHER

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nuova spedizione") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Direct Amazon.it login & orders import card
            Card(
                onClick = onOpenAmazonImport,
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CourierBadge(courier = Courier.AMAZON, width = 46.dp, height = 32.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Hai ordini su Amazon.it?",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Accedi su Amazon.it e importa automaticamente i pacchi in arrivo",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Smart clipboard suggestion banner
            if (!clipboardCandidate.isNullOrBlank() &&
                CourierDetector.normalize(trackingNumber) != CourierDetector.normalize(clipboardCandidate)
            ) {
                val clipSuggestions = remember(clipboardCandidate) {
                    CourierDetector.suggest(clipboardCandidate, maxSuggestions = 1)
                }
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (clipboardIsMyScUrl) {
                                    "Link DHL Supply Chain rilevato negli appunti"
                                } else {
                                    "Codice rilevato negli appunti"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = buildString {
                                    append(clipboardCandidate)
                                    if (clipboardIsMyScUrl) {
                                        append(" (DHL Supply Chain)")
                                    } else {
                                        clipSuggestions.firstOrNull()?.let {
                                            append(" (${it.courier.shortCode})")
                                        }
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        TextButton(
                            onClick = {
                                if (clipboardIsMyScUrl) {
                                    applySmartInput(rawClipboardText)
                                } else {
                                    trackingNumber = clipboardCandidate
                                    userManuallyPickedCourier = false
                                }
                            }
                        ) {
                            Text("Usa", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Tracking code input + quick Paste & Scan actions
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = trackingNumber,
                    onValueChange = { applySmartInput(it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Codice di tracciamento o link DHL *") },
                    placeholder = { Text("es. 1Z999AA10123456784, o link mysctrackandtrace.dhl.com...") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val clipText = clipboardManager.getText()?.text?.trim().orEmpty()
                            if (DirectCourierProvider.isDhlSupplyChainUrl(clipText)) {
                                applySmartInput(clipText)
                            } else {
                                val extracted = CourierDetector.extractTrackingCandidateFromText(clipText)
                                    ?: clipText
                                if (extracted.isNotBlank()) {
                                    trackingNumber = extracted
                                    userManuallyPickedCourier = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Incolla")
                    }

                    OutlinedButton(
                        onClick = onOpenScanner,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Scansiona")
                    }
                }
            }

            // Live Auto-Suggested Couriers section
            if (suggestions.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (suggestions.size == 1) {
                                    "Corriere suggerito"
                                } else {
                                    "Corrieri suggeriti (${suggestions.size})"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            suggestions.forEach { suggestion ->
                                val isSelected = selectedCourier == suggestion.courier
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        selectedCourierCode = suggestion.courier.code
                                        userManuallyPickedCourier = true
                                    },
                                    leadingIcon = {
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        } else {
                                            CourierBadge(
                                                courier = suggestion.courier,
                                                width = 30.dp,
                                                height = 20.dp
                                            )
                                        }
                                    },
                                    label = {
                                        Text("${suggestion.courier.displayName} • ${suggestion.confidence.labelIt}")
                                    }
                                )
                            }
                        }

                        suggestions.firstOrNull { it.courier == selectedCourier }?.let { activeSuggestion ->
                            Text(
                                text = activeSuggestion.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Full courier selector dropdown
            ExposedDropdownMenuBox(
                expanded = courierMenuExpanded,
                onExpandedChange = { courierMenuExpanded = !courierMenuExpanded }
            ) {
                OutlinedTextField(
                    value = selectedCourier.displayName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Corriere") },
                    leadingIcon = {
                        CourierBadge(
                            courier = selectedCourier,
                            width = 44.dp,
                            height = 28.dp,
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp)
                        )
                    },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = courierMenuExpanded)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    shape = RoundedCornerShape(12.dp)
                )

                ExposedDropdownMenu(
                    expanded = courierMenuExpanded,
                    onDismissRequest = { courierMenuExpanded = false }
                ) {
                    Courier.entries.forEach { courier ->
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CourierBadge(courier = courier, width = 44.dp, height = 28.dp)
                                    Text(courier.displayName)
                                }
                            },
                            onClick = {
                                selectedCourierCode = courier.code
                                userManuallyPickedCourier = true
                                courierMenuExpanded = false
                            }
                        )
                    }
                }
            }

            // Optional title & notes
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Nome del pacco (opzionale)") },
                placeholder = { Text("es. Cuffie Sony, Regalo compleanno...") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            // Optional manual ETA picker (helpful for Amazon or carriers without ETA)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = manualEtaMs?.let { DateFormatters.formatEtaBadge(it) }
                            ?: "Consegna stimata (opzionale)"
                    )
                }
                if (manualEtaMs != null) {
                    IconButton(onClick = { manualEtaMs = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Rimuovi data")
                    }
                }
            }

            OutlinedTextField(
                value = customUrl,
                onValueChange = { customUrl = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Link tracking personalizzato (opzionale)") },
                placeholder = { Text("es. link 'Condividi tracciamento' di Amazon.it") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Note (opzionale)") },
                placeholder = { Text("es. Negozio, codice ordine, istruzioni ritiro...") },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = {
                    onSave(
                        trackingNumber,
                        selectedCourier,
                        title,
                        notes,
                        manualEtaMs,
                        customUrl.trim().takeIf { it.isNotBlank() }
                    )
                },
                enabled = CourierDetector.normalize(trackingNumber).length >= 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = "Salva e traccia spedizione",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = manualEtaMs ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        // Set time to 18:00 local-ish offset so ETA countdown aligns with chosen day
                        manualEtaMs = datePickerState.selectedDateMillis?.plus(18 * 3_600_000L)
                        showDatePicker = false
                    }
                ) {
                    Text("Conferma")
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
