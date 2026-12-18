package com.paccotrack.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.paccotrack.app.domain.model.Courier
import com.paccotrack.app.domain.model.Parcel
import com.paccotrack.app.domain.model.ShipmentStatus
import com.paccotrack.app.ui.ParcelFilterState
import com.paccotrack.app.ui.components.ParcelCard
import com.paccotrack.app.ui.components.SectionHeader
import com.paccotrack.app.ui.theme.StatusException
import com.paccotrack.app.ui.theme.StatusInTransit
import com.paccotrack.app.ui.theme.StatusOutForDelivery

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveParcelsScreen(
    parcels: List<Parcel>,
    allActiveCount: Int,
    filter: ParcelFilterState,
    isRefreshing: Boolean,
    onQueryChange: (String) -> Unit,
    onCourierFilterToggle: (Courier?) -> Unit,
    onStatusFilterToggle: (ShipmentStatus?) -> Unit,
    onClearFilters: () -> Unit,
    onRefreshAll: () -> Unit,
    onSimulateDemoStep: () -> Unit,
    onSeedDemo: () -> Unit,
    onImportAmazon: () -> Unit,
    onAddClick: () -> Unit,
    onParcelClick: (Long) -> Unit
) {
    val hasDemoParcels = remember(parcels) { parcels.any { it.isDemo } }
    val availableCouriers = remember(parcels) { parcels.map { it.courier }.distinct() }

    // Partition already-sorted list into clear priority sections
    val arrivingNow = remember(parcels) {
        parcels.filter {
            it.status == ShipmentStatus.OUT_FOR_DELIVERY || it.status == ShipmentStatus.READY_FOR_PICKUP
        }
    }
    val attentionNeeded = remember(parcels) {
        parcels.filter { it.status == ShipmentStatus.EXCEPTION }
    }
    val incomingWithEta = remember(parcels) {
        parcels.filter {
            it.status != ShipmentStatus.OUT_FOR_DELIVERY &&
                it.status != ShipmentStatus.READY_FOR_PICKUP &&
                it.status != ShipmentStatus.EXCEPTION &&
                it.estimatedDeliveryEpochMs != null
        }
    }
    val otherActive = remember(parcels) {
        parcels.filter {
            it.status != ShipmentStatus.OUT_FOR_DELIVERY &&
                it.status != ShipmentStatus.READY_FOR_PICKUP &&
                it.status != ShipmentStatus.EXCEPTION &&
                it.estimatedDeliveryEpochMs == null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "PaccoTrack",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (allActiveCount == 0) {
                                "Nessun pacco in arrivo"
                            } else {
                                "$allActiveCount in arrivo • ordinati per consegna"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onImportAmazon) {
                        com.paccotrack.app.ui.components.CourierBadge(
                            courier = Courier.AMAZON,
                            width = 30.dp,
                            height = 24.dp
                        )
                    }
                    if (hasDemoParcels) {
                        IconButton(onClick = onSimulateDemoStep) {
                            Icon(
                                imageVector = Icons.Default.FastForward,
                                contentDescription = "Simula aggiornamento demo"
                            )
                        }
                    }
                    IconButton(onClick = onRefreshAll, enabled = !isRefreshing) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Aggiorna tutti"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddClick,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Aggiungi track") }
            )
        }
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefreshAll,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (allActiveCount == 0) {
                EmptyActiveState(
                    onAddClick = onAddClick,
                    onImportAmazon = onImportAmazon,
                    onSeedDemo = onSeedDemo
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 96.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "search_filters") {
                        SearchAndFilterHeader(
                            filter = filter,
                            availableCouriers = availableCouriers,
                            showStatusFilters = true,
                            onQueryChange = onQueryChange,
                            onCourierFilterToggle = onCourierFilterToggle,
                            onStatusFilterToggle = onStatusFilterToggle
                        )
                    }

                    if (parcels.isEmpty()) {
                        item(key = "no_matches") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Nessun pacco corrisponde ai filtri.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = onClearFilters) {
                                    Text("Rimuovi filtri")
                                }
                            }
                        }
                    }

                    if (arrivingNow.isNotEmpty()) {
                        item(key = "header_urgent") {
                            SectionHeader(
                                title = "In consegna / Pronti al ritiro",
                                count = arrivingNow.size,
                                accentColor = StatusOutForDelivery
                            )
                        }
                        items(arrivingNow, key = { "urgent_${it.id}" }) { parcel ->
                            ParcelCard(parcel = parcel, onClick = { onParcelClick(parcel.id) })
                        }
                    }

                    if (attentionNeeded.isNotEmpty()) {
                        item(key = "header_exception") {
                            SectionHeader(
                                title = "Richiedono attenzione",
                                count = attentionNeeded.size,
                                accentColor = StatusException
                            )
                        }
                        items(attentionNeeded, key = { "exc_${it.id}" }) { parcel ->
                            ParcelCard(parcel = parcel, onClick = { onParcelClick(parcel.id) })
                        }
                    }

                    if (incomingWithEta.isNotEmpty()) {
                        item(key = "header_eta") {
                            SectionHeader(
                                title = "Prossimi arrivi (dal più vicino)",
                                count = incomingWithEta.size,
                                accentColor = StatusInTransit
                            )
                        }
                        items(incomingWithEta, key = { "eta_${it.id}" }) { parcel ->
                            ParcelCard(parcel = parcel, onClick = { onParcelClick(parcel.id) })
                        }
                    }

                    if (otherActive.isNotEmpty()) {
                        item(key = "header_other") {
                            SectionHeader(
                                title = "In transito / In preparazione",
                                count = otherActive.size
                            )
                        }
                        items(otherActive, key = { "other_${it.id}" }) { parcel ->
                            ParcelCard(parcel = parcel, onClick = { onParcelClick(parcel.id) })
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchivedParcelsScreen(
    parcels: List<Parcel>,
    allArchivedCount: Int,
    filter: ParcelFilterState,
    onQueryChange: (String) -> Unit,
    onCourierFilterToggle: (Courier?) -> Unit,
    onParcelClick: (Long) -> Unit
) {
    val availableCouriers = remember(parcels) { parcels.map { it.courier }.distinct() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = "Archivio", fontWeight = FontWeight.Bold)
                        Text(
                            text = "$allArchivedCount pacchi consegnati o archiviati",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (allArchivedCount == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Archive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "Nessun pacco in archivio",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "I pacchi già consegnati o archiviati manualmente appariranno qui, mantenendo pulita la lista principale.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "archive_search") {
                    SearchAndFilterHeader(
                        filter = filter,
                        availableCouriers = availableCouriers,
                        showStatusFilters = false,
                        onQueryChange = onQueryChange,
                        onCourierFilterToggle = onCourierFilterToggle,
                        onStatusFilterToggle = {}
                    )
                }

                items(parcels, key = { "arch_${it.id}" }) { parcel ->
                    ParcelCard(parcel = parcel, onClick = { onParcelClick(parcel.id) })
                }
            }
        }
    }
}

@Composable
private fun SearchAndFilterHeader(
    filter: ParcelFilterState,
    availableCouriers: List<Courier>,
    showStatusFilters: Boolean,
    onQueryChange: (String) -> Unit,
    onCourierFilterToggle: (Courier?) -> Unit,
    onStatusFilterToggle: (ShipmentStatus?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = filter.query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Cerca per nome, codice, nota o corriere...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Pulisci")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp)
        )

        if (showStatusFilters || availableCouriers.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showStatusFilters) {
                    val quickStatuses = listOf(
                        ShipmentStatus.OUT_FOR_DELIVERY,
                        ShipmentStatus.READY_FOR_PICKUP,
                        ShipmentStatus.IN_TRANSIT,
                        ShipmentStatus.EXCEPTION
                    )
                    quickStatuses.forEach { st ->
                        FilterChip(
                            selected = filter.selectedStatus == st,
                            onClick = { onStatusFilterToggle(st) },
                            label = { Text(st.shortLabelIt) }
                        )
                    }
                }

                availableCouriers.forEach { courier ->
                    FilterChip(
                        selected = filter.selectedCourier == courier,
                        onClick = { onCourierFilterToggle(courier) },
                        leadingIcon = {
                            com.paccotrack.app.ui.components.CourierBadge(
                                courier = courier,
                                width = 28.dp,
                                height = 18.dp
                            )
                        },
                        label = { Text(courier.shortCode) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyActiveState(
    onAddClick: () -> Unit,
    onImportAmazon: () -> Unit,
    onSeedDemo: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = Icons.Default.LocalShipping,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp)
            )
            Text(
                text = "Monitora tutti i tuoi pacchi",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Aggiungi un codice tracking (anche da appunti o codice a barre) oppure importa i tuoi ordini direttamente da Amazon.it.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onAddClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text("Aggiungi il primo pacco")
            }
            OutlinedButton(
                onClick = onImportAmazon,
                modifier = Modifier.fillMaxWidth()
            ) {
                com.paccotrack.app.ui.components.CourierBadge(
                    courier = Courier.AMAZON,
                    width = 28.dp,
                    height = 20.dp
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text("Importa ordini da Amazon.it")
            }
            OutlinedButton(
                onClick = onSeedDemo,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Inventory2, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text("Carica spedizioni di esempio (Demo)")
            }
        }
    }
}
