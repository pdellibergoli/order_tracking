package com.paccotrack.app.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.paccotrack.app.data.amazon.AmazonOrderParser
import com.paccotrack.app.data.amazon.AmazonScanResult
import com.paccotrack.app.data.amazon.ImportedAmazonOrder
import com.paccotrack.app.ui.components.CourierBadge
import com.paccotrack.app.ui.components.StatusPill
import com.paccotrack.app.ui.util.DateFormatters

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmazonImportScreen(
    initialUrl: String = AmazonOrderParser.ORDERS_URL,
    onImportOrders: (List<ImportedAmazonOrder>) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var isLoading by remember { mutableStateOf(true) }
    var scanResult by remember { mutableStateOf<AmazonScanResult?>(null) }
    var includeDelivered by remember { mutableStateOf(false) }
    val selectedOrderKeys = remember { mutableStateMapOf<String, Boolean>() }

    val isLoginPage = currentUrl.contains("/ap/signin", ignoreCase = true) ||
        currentUrl.contains("/ap/mfa", ignoreCase = true) ||
        currentUrl.contains("/ap/cvf", ignoreCase = true)

    fun runScanOnCurrentPage() {
        val wv = webViewRef ?: return
        wv.evaluateJavascript(AmazonOrderParser.EXTRACTION_JS) { rawResult ->
            val result = AmazonOrderParser.scanExtractedJson(rawResult)
            if (result.incomingOrders.isEmpty() && result.deliveredOrders.isEmpty()) {
                val hint = if (result.skippedCancelledCount > 0) {
                    "Nessun ordine in arrivo trovato in questa pagina (${result.skippedCancelledCount} annullati/resi esclusi automaticamente)."
                } else {
                    "Nessun ordine rilevato in questa schermata. Apri 'I miei ordini' o 'Traccia pacco' su Amazon.it e riprova."
                }
                onShowMessage(hint)
            } else {
                selectedOrderKeys.clear()
                // Only pre-select incoming active orders; delivered orders are opt-in
                result.incomingOrders.forEach { selectedOrderKeys[it.orderId] = true }
                result.deliveredOrders.forEach { selectedOrderKeys[it.orderId] = false }
                includeDelivered = result.incomingOrders.isEmpty()
                scanResult = result
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Importa da Amazon.it", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (isLoginPage) {
                                "Accedi al tuo account Amazon.it"
                            } else {
                                "Legge gli ordini visibili in questa pagina"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Ricarica pagina")
                    }
                    IconButton(
                        onClick = {
                            val cm = CookieManager.getInstance()
                            cm.removeAllCookies {
                                cm.flush()
                                webViewRef?.loadUrl(AmazonOrderParser.ORDERS_URL)
                                onShowMessage("Sessione Amazon.it disconnessa dal dispositivo.")
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Disconnetti Amazon")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isLoginPage) {
                                "Il login avviene direttamente su amazon.it: PaccoTrack non legge né salva la tua password."
                            } else {
                                "Scansiona gli ordini in arrivo visibili in questa schermata (esclude automaticamente annullati e resi)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = { runScanOnCurrentPage() },
                        enabled = !isLoading && !isLoginPage,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Leggi ordini in arrivo", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = false

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                                if (!url.isNullOrBlank()) currentUrl = url
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                if (!url.isNullOrBlank()) currentUrl = url
                                CookieManager.getInstance().flush()
                            }
                        }
                        loadUrl(initialUrl)
                        webViewRef = this
                    }
                }
            )

            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                )
            }
        }
    }

    val currentScan = scanResult
    if (currentScan != null) {
        val visibleOrders = if (includeDelivered) {
            currentScan.incomingOrders + currentScan.deliveredOrders
        } else {
            currentScan.incomingOrders
        }
        val selectedList = visibleOrders.filter { selectedOrderKeys[it.orderId] == true }

        AlertDialog(
            onDismissRequest = { scanResult = null },
            title = {
                Text(
                    text = if (currentScan.incomingOrders.isNotEmpty()) {
                        "Ordini in arrivo (${currentScan.incomingOrders.size})"
                    } else {
                        "Nessun ordine in arrivo"
                    },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (currentScan.skippedCancelledCount > 0 || currentScan.deliveredOrders.isNotEmpty()) {
                        val infoParts = buildList {
                            if (currentScan.skippedCancelledCount > 0) {
                                add("${currentScan.skippedCancelledCount} annullati/resi esclusi")
                            }
                            if (currentScan.deliveredOrders.isNotEmpty()) {
                                add("${currentScan.deliveredOrders.size} già consegnati")
                            }
                        }
                        Text(
                            text = "Filtrati dalla pagina: ${infoParts.joinToString(" • ")}.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (currentScan.deliveredOrders.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Mostra anche consegnati (${currentScan.deliveredOrders.size})",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Switch(
                                checked = includeDelivered,
                                onCheckedChange = { includeDelivered = it }
                            )
                        }
                    }

                    if (visibleOrders.isEmpty()) {
                        Text(
                            text = "Tutti gli ordini visibili in questa schermata risultano già consegnati o annullati.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(visibleOrders, key = { it.orderId }) { order ->
                                val checked = selectedOrderKeys[order.orderId] == true
                                val etaLabel = DateFormatters.formatEtaBadge(order.estimatedDeliveryEpochMs)

                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { selectedOrderKeys[order.orderId] = it }
                                        )
                                        CourierBadge(courier = order.courier, width = 38.dp, height = 24.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = order.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = order.statusText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(top = 2.dp)
                                            ) {
                                                StatusPill(status = order.status)
                                                if (etaLabel != null) {
                                                    Text(
                                                        text = etaLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scanResult = null
                        onImportOrders(selectedList)
                    },
                    enabled = selectedList.isNotEmpty()
                ) {
                    Text("Importa (${selectedList.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { scanResult = null }) {
                    Text("Chiudi")
                }
            }
        )
    }
}
