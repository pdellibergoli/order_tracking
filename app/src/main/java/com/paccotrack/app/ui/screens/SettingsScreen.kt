package com.paccotrack.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.paccotrack.app.data.settings.UserSettings
import com.paccotrack.app.data.tracking.AggregatorType
import com.paccotrack.app.data.tracking.TrackingProviderMode
import com.paccotrack.app.notifications.NotificationHelper

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    onProviderModeChange: (TrackingProviderMode) -> Unit,
    onAggregatorTypeChange: (AggregatorType) -> Unit,
    onSaveSeventeenTrackKey: (String) -> Unit,
    onSaveShip24Key: (String) -> Unit,
    onDemoFallbackChange: (Boolean) -> Unit,
    onNotificationsEnabledChange: (Boolean) -> Unit,
    onSyncIntervalChange: (Int) -> Unit,
    onAutoArchiveChange: (Boolean) -> Unit,
    onAutoRefreshOnOpenChange: (Boolean) -> Unit,
    onOpenAmazonImport: () -> Unit,
    onSeedDemo: () -> Unit,
    onSimulateDemoAdvance: () -> Unit
) {
    val context = LocalContext.current
    var seventeenKeyInput by remember(settings.seventeenTrackApiKey) {
        mutableStateOf(settings.seventeenTrackApiKey)
    }
    var ship24KeyInput by remember(settings.ship24ApiKey) {
        mutableStateOf(settings.ship24ApiKey)
    }
    var hasNotifPerm by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPerm = granted
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Impostazioni", fontWeight = FontWeight.Bold) }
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
            // Section 1: Notifications & Background Sync
            SettingsCard(title = "Notifiche e controllo in background") {
                if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Button(
                        onClick = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Abilita permesso notifiche Android")
                    }
                }

                SettingsToggleRow(
                    title = "Notifiche di aggiornamento",
                    subtitle = "Avvisa quando un pacco cambia stato o entra in consegna",
                    checked = settings.notificationsEnabled,
                    onCheckedChange = onNotificationsEnabledChange
                )

                HorizontalDivider()

                SettingsToggleRow(
                    title = "Aggiorna all'apertura dell'app",
                    subtitle = "Controlla automaticamente tutte le spedizioni attive quando apri l'app",
                    checked = settings.autoRefreshOnOpen,
                    onCheckedChange = onAutoRefreshOnOpenChange
                )

                HorizontalDivider()

                Text(
                    text = "Frequenza controllo automatico",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                val intervals = listOf(
                    0 to "Spento",
                    15 to "15 min",
                    30 to "30 min",
                    60 to "1 ora",
                    120 to "2 ore",
                    240 to "4 ore",
                    720 to "12 ore"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    intervals.forEach { (minutes, label) ->
                        FilterChip(
                            selected = settings.syncIntervalMinutes == minutes,
                            onClick = { onSyncIntervalChange(minutes) },
                            label = { Text(label) }
                        )
                    }
                }

                HorizontalDivider()

                SettingsToggleRow(
                    title = "Archivia automaticamente i consegnati",
                    subtitle = "Sposta i pacchi in Archivio appena risultano consegnati",
                    checked = settings.autoArchiveDelivered,
                    onCheckedChange = onAutoArchiveChange
                )
            }

            // Section 2: Modular Tracking Provider Strategy
            SettingsCard(title = "Fonte dati corrieri (Architettura modulare)") {
                TrackingProviderMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.providerMode == mode,
                            onClick = { onProviderModeChange(mode) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.labelIt,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = mode.descriptionIt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (settings.providerMode == TrackingProviderMode.AUTO) {
                    HorizontalDivider()
                    SettingsToggleRow(
                        title = "Fallback Demo se nessuna API è configurata",
                        subtitle = "Usa il simulatore locale per i corrieri senza connettore diretto",
                        checked = settings.demoFallbackEnabled,
                        onCheckedChange = onDemoFallbackChange
                    )
                }
            }

            // Section 3: Aggregator API Keys
            SettingsCard(title = "API Aggregatore (17TRACK / Ship24)") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AggregatorType.entries.forEach { agg ->
                        FilterChip(
                            selected = settings.aggregatorType == agg,
                            onClick = { onAggregatorTypeChange(agg) },
                            label = { Text(agg.labelIt) }
                        )
                    }
                }

                OutlinedTextField(
                    value = seventeenKeyInput,
                    onValueChange = { seventeenKeyInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("17TRACK API Key (17token)") },
                    placeholder = { Text("Incolla la tua API key 17TRACK...") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
                OutlinedButton(
                    onClick = { onSaveSeventeenTrackKey(seventeenKeyInput) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Salva chiave 17TRACK")
                }

                OutlinedTextField(
                    value = ship24KeyInput,
                    onValueChange = { ship24KeyInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Ship24 API Key (Bearer)") },
                    placeholder = { Text("Incolla la tua API key Ship24...") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )
                OutlinedButton(
                    onClick = { onSaveShip24Key(ship24KeyInput) },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Salva chiave Ship24")
                }
            }

            // Section 4: Amazon.it integration
            SettingsCard(title = "Account Amazon.it") {
                Text(
                    text = "Accedi direttamente su amazon.it dentro l'app per importare e aggiornare i tuoi ordini in arrivo (la sessione resta salvata solo sul telefono; nessuna password viene mai salvata da PaccoTrack).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onOpenAmazonImport,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Apri Amazon.it e importa ordini")
                }
            }

            // Section 5: Demo & Testing tools
            SettingsCard(title = "Test rapido e Modalità Demo") {
                Text(
                    text = "Carica 6 spedizioni realistiche (UPS, InPost, BRT, GLS, Poste, DHL) e simula l'avanzamento degli stati per testare ordinamento prioritario e notifiche.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onSeedDemo,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Carica pacchi demo")
                    }
                    Button(
                        onClick = onSimulateDemoAdvance,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Avanza stati demo")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
