package com.paccotrack.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.paccotrack.app.data.amazon.AmazonOrderParser
import com.paccotrack.app.notifications.NotificationHelper
import com.paccotrack.app.ui.MainViewModel
import com.paccotrack.app.ui.screens.ActiveParcelsScreen
import com.paccotrack.app.ui.screens.AddParcelScreen
import com.paccotrack.app.ui.screens.AmazonImportScreen
import com.paccotrack.app.ui.screens.ArchivedParcelsScreen
import com.paccotrack.app.ui.screens.BarcodeScannerScreen
import com.paccotrack.app.ui.screens.ParcelDetailScreen
import com.paccotrack.app.ui.screens.SettingsScreen
import com.paccotrack.app.ui.theme.PaccoTrackTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val deepLinkParcelId = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        val app = application as PaccoTrackApplication

        setContent {
            PaccoTrackTheme {
                val vm: MainViewModel = viewModel(
                    factory = MainViewModel.Factory(applicationContext, app.container)
                )
                PaccoTrackRoot(
                    viewModel = vm,
                    deepLinkParcelId = deepLinkParcelId.value,
                    onConsumeDeepLink = { deepLinkParcelId.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val parcelId = intent?.getLongExtra(NotificationHelper.EXTRA_PARCEL_ID, -1L) ?: -1L
        if (parcelId > 0L) {
            deepLinkParcelId.value = parcelId
        }
    }
}

private object Routes {
    const val ACTIVE = "active"
    const val ARCHIVE = "archive"
    const val SETTINGS = "settings"
    const val ADD = "add"
    const val SCANNER = "scanner"
    const val AMAZON_IMPORT = "amazon_import"
    const val DETAIL = "detail/{parcelId}"
    fun detail(parcelId: Long) = "detail/$parcelId"
}

@Composable
private fun PaccoTrackRoot(
    viewModel: MainViewModel,
    deepLinkParcelId: Long?,
    onConsumeDeepLink: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val activeParcels by viewModel.filteredActiveParcels.collectAsState()
    val allActive by viewModel.allActiveParcels.collectAsState()
    val archivedParcels by viewModel.filteredArchivedParcels.collectAsState()
    val allArchived by viewModel.allArchivedParcels.collectAsState()
    val activeFilter by viewModel.activeFilter.collectAsState()
    val archiveFilter by viewModel.archiveFilter.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val settings by viewModel.settings.collectAsState()

    var pendingScannedCode by remember { mutableStateOf<String?>(null) }
    var amazonTargetUrl by remember { mutableStateOf(AmazonOrderParser.ORDERS_URL) }

    fun openAmazonImporter(url: String = AmazonOrderParser.ORDERS_URL) {
        amazonTargetUrl = url
        navController.navigate(Routes.AMAZON_IMPORT)
    }

    // Request notification permission politely on Android 13+
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                viewModel.refreshOnAppOpen()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(deepLinkParcelId) {
        if (deepLinkParcelId != null && deepLinkParcelId > 0L) {
            navController.navigate(Routes.detail(deepLinkParcelId))
            onConsumeDeepLink()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in setOf(Routes.ACTIVE, Routes.ARCHIVE, Routes.SETTINGS)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentRoute == Routes.ACTIVE,
                        onClick = {
                            navController.navigate(Routes.ACTIVE) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (allActive.isNotEmpty()) {
                                        Badge { Text(allActive.size.toString()) }
                                    }
                                }
                            ) {
                                Icon(Icons.Default.LocalShipping, contentDescription = null)
                            }
                        },
                        label = { Text("In arrivo") }
                    )

                    NavigationBarItem(
                        selected = currentRoute == Routes.ARCHIVE,
                        onClick = {
                            navController.navigate(Routes.ARCHIVE) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Default.Archive, contentDescription = null) },
                        label = { Text("Archivio") }
                    )

                    NavigationBarItem(
                        selected = currentRoute == Routes.SETTINGS,
                        onClick = {
                            navController.navigate(Routes.SETTINGS) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Impostazioni") }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.ACTIVE,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            composable(Routes.ACTIVE) {
                ActiveParcelsScreen(
                    parcels = activeParcels,
                    allActiveCount = allActive.size,
                    filter = activeFilter,
                    isRefreshing = isRefreshing,
                    onQueryChange = viewModel::updateActiveQuery,
                    onCourierFilterToggle = viewModel::updateActiveCourierFilter,
                    onStatusFilterToggle = viewModel::updateActiveStatusFilter,
                    onClearFilters = viewModel::clearActiveFilters,
                    onRefreshAll = { viewModel.refreshAllActive(advanceDemo = false) },
                    onSimulateDemoStep = { viewModel.refreshAllActive(advanceDemo = true) },
                    onSeedDemo = viewModel::seedDemoParcels,
                    onImportAmazon = { openAmazonImporter() },
                    onAddClick = { navController.navigate(Routes.ADD) },
                    onParcelClick = { id -> navController.navigate(Routes.detail(id)) }
                )
            }

            composable(Routes.ARCHIVE) {
                ArchivedParcelsScreen(
                    parcels = archivedParcels,
                    allArchivedCount = allArchived.size,
                    filter = archiveFilter,
                    onQueryChange = viewModel::updateArchiveQuery,
                    onCourierFilterToggle = viewModel::updateArchiveCourierFilter,
                    onParcelClick = { id -> navController.navigate(Routes.detail(id)) }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    settings = settings,
                    onProviderModeChange = viewModel::setProviderMode,
                    onAggregatorTypeChange = viewModel::setAggregatorType,
                    onSaveSeventeenTrackKey = viewModel::setSeventeenTrackApiKey,
                    onSaveShip24Key = viewModel::setShip24ApiKey,
                    onDemoFallbackChange = viewModel::setDemoFallbackEnabled,
                    onNotificationsEnabledChange = viewModel::setNotificationsEnabled,
                    onSyncIntervalChange = viewModel::setSyncIntervalMinutes,
                    onAutoArchiveChange = viewModel::setAutoArchiveDelivered,
                    onAutoRefreshOnOpenChange = viewModel::setAutoRefreshOnOpen,
                    onOpenAmazonImport = { openAmazonImporter() },
                    onSeedDemo = viewModel::seedDemoParcels,
                    onSimulateDemoAdvance = { viewModel.refreshAllActive(advanceDemo = true) }
                )
            }

            composable(Routes.ADD) {
                AddParcelScreen(
                    scannedCode = pendingScannedCode,
                    onConsumeScannedCode = { pendingScannedCode = null },
                    onOpenScanner = { navController.navigate(Routes.SCANNER) },
                    onOpenAmazonImport = { openAmazonImporter() },
                    onSave = { code, courier, title, notes, manualEta, customUrl ->
                        viewModel.addParcel(
                            trackingNumber = code,
                            courier = courier,
                            title = title,
                            notes = notes,
                            manualEtaEpochMs = manualEta,
                            customTrackingUrl = customUrl
                        ) { parcelId ->
                            navController.popBackStack()
                            navController.navigate(Routes.detail(parcelId))
                        }
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.SCANNER) {
                BarcodeScannerScreen(
                    onCodeScanned = { code ->
                        pendingScannedCode = code
                        navController.popBackStack()
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.AMAZON_IMPORT) {
                AmazonImportScreen(
                    initialUrl = amazonTargetUrl,
                    onImportOrders = { orders ->
                        viewModel.importAmazonOrders(orders) {
                            navController.navigate(Routes.ACTIVE) {
                                popUpTo(Routes.ACTIVE) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    },
                    onShowMessage = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.DETAIL,
                arguments = listOf(navArgument("parcelId") { type = NavType.LongType })
            ) { backStackEntry ->
                val parcelId = backStackEntry.arguments?.getLong("parcelId") ?: -1L
                val parcelFlow = remember(parcelId) { viewModel.observeParcel(parcelId) }
                val parcel by parcelFlow.collectAsState()

                ParcelDetailScreen(
                    parcel = parcel,
                    onBack = { navController.popBackStack() },
                    onRefresh = { advanceDemo -> viewModel.refreshSingleParcel(parcelId, advanceDemo) },
                    onOpenAmazonSync = { url -> openAmazonImporter(url) },
                    onToggleMute = { muted -> viewModel.setNotificationsMuted(parcelId, muted) },
                    onToggleArchive = { archived -> viewModel.setArchived(parcelId, archived) },
                    onUpdateMetadata = { title, notes, courier, etaMs, customUrl ->
                        viewModel.updateParcelMetadata(parcelId, title, notes, courier, etaMs, customUrl)
                    },
                    onDelete = {
                        viewModel.deleteParcel(parcelId) {
                            navController.popBackStack()
                        }
                    },
                    onShowMessage = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            }
        }
    }
}
