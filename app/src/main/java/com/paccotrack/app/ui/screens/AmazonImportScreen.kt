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
    var detectedOrders by remember { mutableStateOf<List<ImportedAmazonOrder>?>(null) }
    val selectedOrderKeys = remember { mutableStateMapOf<String, Boolean>() }

    val isLoginPage = currentUrl.contains("/ap/signin", ignoreCase = true) ||
        currentUrl.contains("/ap/mfa", ignoreCase = true) ||
        currentUrl.contains("/ap/cvf", ignoreCase = true)

    fun runScanOnCurrentPage() {
        val wv = webViewRef ?: return
        wv.evaluateJavascript(AmazonOrderParser.EXTRACTION_JS) { rawResult ->
            val parsed = AmazonOrderParser.parseExtractedJson(rawResult)
            if (parsed.isEmpty()) {
                onShowMessage(
                    "Nessun ordine rilevato in questa schermata. Accedi ad Amazon.it e apri 'I miei ordini' o 'Traccia pacco', poi riprova."
                )
            } else {
                selectedOrderKeys.clear()
                parsed.forEach { order ->
                    // Pre-select incoming / non-delivered orders by default
                    selectedOrderKeys[order.orderId] = !order.isDelivered
                }
                if (selectedOrderKeys.values.none { it }) {
                    parsed.forEach { selectedOrderKeys[it.orderId] = true }
                }
                detectedOrders = parsed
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
                            text = if (isLoginPage) "Accedi su Amazon.it" else "Apri 'I miei ordini' e premi Importa",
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
                    if (isLoginPage) {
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
                                text = "Il login avviene direttamente su amazon.it: PaccoTrack non legge né salva la tua password.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { runScanOnCurrentPage() },
                            enabled = !isLoading && !isLoginPage,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Leggi e importa ordini", fontWeight = FontWeight.SemiBold)
                        }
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

    val ordersToReview = detectedOrders
    if (ordersToReview != null) {
        val selectedList = ordersToReview.filter { selectedOrderKeys[it.orderId] == true }

        AlertDialog(
            onDismissRequest = { detectedOrders = null },
            title = {
                Text(
                    text = "Ordini trovati (${ordersToReview.size})",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Seleziona gli ordini da importare o aggiornare in PaccoTrack:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(ordersToReview, key = { it.orderId }) { order ->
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
            },
            confirmButton = {
                Button(
                    onClick = {
                        detectedOrders = null
                        onImportOrders(selectedList)
                    },
                    enabled = selectedList.isNotEmpty()
                ) {
                    Text("Importa (${selectedList.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { detectedOrders = null }) {
                    Text("Annulla")
                }
            }
        )
    }
}
