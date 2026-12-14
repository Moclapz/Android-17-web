package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.DownloadListener
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.ReleaseCatalog
import com.example.data.AppSettings
import com.example.data.DeviceTelemetry
import com.example.data.RamHeadroomStatus
import com.example.data.StageMode
import com.example.service.RuntimeEngineState
import com.example.service.WasmdroidRuntime
import com.example.ui.components.StatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WasmdroidColors
import com.example.viewmodel.StorageUiState

private const val JSPI_FLAG_URL = "chrome://flags/#enable-experimental-webassembly-jspi"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun StageScreen(
    settings: AppSettings,
    telemetry: DeviceTelemetry,
    runtimeState: RuntimeEngineState,
    storageState: StorageUiState,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onSelectStageMode: (StageMode) -> Unit,
    onStartLocalServer: () -> Unit,
    onToggleRelay: () -> Unit,
    onNavigateToImages: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var embeddedActive by rememberSaveable { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var webViewGeneration by remember { mutableIntStateOf(0) }
    var rendererCrashed by remember { mutableStateOf(false) }
    var rendererCrashReason by remember { mutableStateOf<String?>(null) }
    var jspiSupportedInWebView by remember { mutableStateOf<Boolean?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var dismissedHintBanner by remember { mutableStateOf(false) }

    // Zero-permission Storage Access Framework file picker for Install APK & Add files inside wasmdroid
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileCallback = null
    }

    val targetUrl = remember(settings.stageMode, settings.localServerPort) {
        when (settings.stageMode) {
            StageMode.CLOUD -> ReleaseCatalog.CLOUD_URL
            StageMode.LOCAL -> "http://127.0.0.1:${settings.localServerPort}/"
        }
    }

    val canLoadStage = settings.stageMode == StageMode.CLOUD ||
        (storageState.localHostReady && runtimeState.localServerRunning)

    fun destroyWebViewSafely(view: WebView?) {
        if (view == null) return
        try {
            view.stopLoading()
            view.onPause()
            view.clearHistory()
            view.loadUrl("about:blank")
            (view.parent as? ViewGroup)?.removeView(view)
            view.removeAllViews()
            view.destroy()
        } catch (_: Throwable) {
        }
    }

    fun closeEmbeddedStage() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        destroyWebViewSafely(webViewRef)
        webViewRef = null
        embeddedActive = false
        rendererCrashed = false
        rendererCrashReason = null
        jspiSupportedInWebView = null
        loadProgress = 0
        if (isFullscreen) onToggleFullscreen()
    }

    // Back button exits fullscreen, navigates WebView back, or closes embedded stage
    BackHandler(enabled = isFullscreen || embeddedActive) {
        when {
            isFullscreen -> onToggleFullscreen()
            webViewRef?.canGoBack() == true -> webViewRef?.goBack()
            else -> closeEmbeddedStage()
        }
    }

    LaunchedEffect(targetUrl, canLoadStage, embeddedActive, rendererCrashed) {
        if (embeddedActive && canLoadStage && !rendererCrashed) {
            val wv = webViewRef
            if (wv != null && wv.url != targetUrl) {
                jspiSupportedInWebView = null
                wv.loadUrl(targetUrl)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            destroyWebViewSafely(webViewRef)
            webViewRef = null
        }
    }

    fun openInStandaloneChrome(url: String) {
        // Free embedded WebView memory first on 4 GB RAM devices before launching Chrome
        if (embeddedActive) {
            closeEmbeddedStage()
        }
        val chromePkg = telemetry.browserEngine.chromePackage
        if (chromePkg != null) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    setPackage(chromePkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            } catch (_: Throwable) {
            }
        }
        try {
            val customTabs = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabs.launchUrl(context, Uri.parse(url))
        } catch (_: Throwable) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Throwable) {
                Toast.makeText(context, "No browser found to open $url", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Copied $text", Toast.LENGTH_SHORT).show()
    }

    fun startOrRetryEmbedded() {
        destroyWebViewSafely(webViewRef)
        webViewRef = null
        rendererCrashed = false
        rendererCrashReason = null
        jspiSupportedInWebView = null
        embeddedActive = true
        webViewGeneration++
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top mode selector & Chrome launch bar (compact labels so zero text clips on 360dp phones)
        AnimatedVisibility(visible = !isFullscreen) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                        SegmentedButton(
                            selected = settings.stageMode == StageMode.CLOUD,
                            onClick = { onSelectStageMode(StageMode.CLOUD) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            modifier = Modifier.testTag("stage_mode_cloud_button"),
                            icon = {}
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.stage_mode_cloud),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        SegmentedButton(
                            selected = settings.stageMode == StageMode.LOCAL,
                            onClick = { onSelectStageMode(StageMode.LOCAL) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            modifier = Modifier.testTag("stage_mode_local_button"),
                            icon = {}
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.stage_mode_local),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            if (settings.stageMode == StageMode.LOCAL && storageState.localHostReady && !runtimeState.localServerRunning) {
                                onStartLocalServer()
                            }
                            openInStandaloneChrome(targetUrl)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.testTag("open_chrome_eco_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.cd_chrome),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = stringResource(R.string.stage_open_chrome),
                            maxLines = 1,
                            softWrap = false,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                // Contextual JSPI / Low-RAM advisory banner when embedded stage is open
                val showJspiWarning = embeddedActive && jspiSupportedInWebView == false
                val showRamWarning = !showJspiWarning && telemetry.ramStatus != RamHeadroomStatus.OPTIMAL
                if (!dismissedHintBanner && (showJspiWarning || showRamWarning)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WasmdroidColors.AmberWarning.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, WasmdroidColors.AmberWarning.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (showJspiWarning) Icons.Default.WarningAmber else Icons.Default.Memory,
                                    contentDescription = null,
                                    tint = WasmdroidColors.AmberWarning,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (showJspiWarning) {
                                        val wvVer = telemetry.browserEngine.webViewVersion
                                        val chVer = telemetry.browserEngine.chromeVersion ?: "not detected"
                                        "WebView $wvVer lacks WebAssembly JSPI (needs Chromium 137+). Open in Chrome ($chVer) or update Chrome/WebView."
                                    } else {
                                        "${telemetry.availableRamMb} MB free RAM (${telemetry.availableRamPercent}%). Tap Chrome for isolated renderer memory."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (showJspiWarning) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = { openInStandaloneChrome(targetUrl) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Open in Chrome", style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = { copyToClipboard("Chrome JSPI Flag", JSPI_FLAG_URL) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Copy JSPI Flag", style = MaterialTheme.typography.labelMedium)
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    OutlinedButton(
                                        onClick = { dismissedHintBanner = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text("Hide", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    OutlinedButton(
                                        onClick = { dismissedHintBanner = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("OK", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Main Stage Viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = if (isFullscreen) 0.dp else 10.dp)
                .clip(RoundedCornerShape(if (isFullscreen) 0.dp else 16.dp))
                .background(WasmdroidColors.DeepForest)
        ) {
            when {
                !canLoadStage -> {
                    LocalHostSetupCard(
                        localFilesReady = storageState.localHostReady,
                        localServerRunning = runtimeState.localServerRunning,
                        localPort = settings.localServerPort,
                        onStartLocalServer = onStartLocalServer,
                        onGoToImages = onNavigateToImages,
                        onSwitchToCloud = { onSelectStageMode(StageMode.CLOUD) }
                    )
                }

                !embeddedActive -> {
                    // On-demand native Launchpad: zero WebView renderer RAM overhead or crashes on cold start!
                    StageLaunchpadCard(
                        targetUrl = targetUrl,
                        settings = settings,
                        telemetry = telemetry,
                        runtimeState = runtimeState,
                        onLaunchChrome = { openInStandaloneChrome(targetUrl) },
                        onLaunchEmbedded = ::startOrRetryEmbedded,
                        onCopyUrl = { copyToClipboard("wasmdroid URL", targetUrl) },
                        onCopyJspiFlag = { copyToClipboard("Chrome JSPI Flag", JSPI_FLAG_URL) }
                    )
                }

                rendererCrashed -> {
                    RendererRecoveryCard(
                        targetUrl = targetUrl,
                        reason = rendererCrashReason,
                        onRetry = ::startOrRetryEmbedded,
                        onOpenChrome = { openInStandaloneChrome(targetUrl) },
                        onCopyUrl = { copyToClipboard("wasmdroid URL", targetUrl) }
                    )
                }

                else -> {
                    key(webViewGeneration) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    // Use default LAYER_TYPE_NONE so Android's hardware-accelerated window
                                    // drives Chromium's GPU compositor directly without double offscreen FBO copies
                                    setLayerType(View.LAYER_TYPE_NONE, null)
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                                    setBackgroundColor(android.graphics.Color.parseColor("#0B1F19"))

                                    this.settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        mediaPlaybackRequiresUserGesture = false
                                        useWideViewPort = true
                                        loadWithOverviewMode = true
                                        builtInZoomControls = false
                                        displayZoomControls = false
                                        allowFileAccess = false
                                        allowContentAccess = true
                                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                        cacheMode = WebSettings.LOAD_DEFAULT

                                        // Strip Android WebView "; wv)" token so wasmdroid performs real
                                        // WebAssembly JSPI + WebGL2 checks instead of UA rejection
                                        val cleanUa = userAgentString
                                            .replace("; wv)", ")")
                                            .replace("Version/4.0 ", "")
                                        userAgentString = cleanUa
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val uri = request?.url ?: return false
                                            val host = uri.host ?: return false
                                            return if (host == "wasmdroid.dev" || host == "127.0.0.1" || host == "localhost") {
                                                false
                                            } else {
                                                try {
                                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                                } catch (_: Throwable) {
                                                }
                                                true
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            view?.evaluateJavascript(
                                                "(function(){return typeof WebAssembly==='object' && typeof WebAssembly.Suspending==='function' && typeof WebAssembly.promising==='function';})()"
                                            ) { result ->
                                                jspiSupportedInWebView = result?.trim() == "true"
                                            }
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: RenderProcessGoneDetail?
                                        ): Boolean {
                                            val crashed = detail?.didCrash() == true
                                            val reason = if (crashed) {
                                                "WebView renderer stopped (GPU/WASM memory pressure). Use standalone Chrome for full isolated RAM."
                                            } else {
                                                "Android reclaimed WebView renderer memory (4 GB RAM LMKD)."
                                            }
                                            WasmdroidRuntime.onLog("STAGE: $reason", isRefused = true)
                                            destroyWebViewSafely(view)
                                            webViewRef = null
                                            rendererCrashReason = reason
                                            rendererCrashed = true
                                            return true
                                        }
                                    }

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            loadProgress = newProgress
                                        }

                                        override fun onShowFileChooser(
                                            webView: WebView?,
                                            filePathCallback: ValueCallback<Array<Uri>>?,
                                            fileChooserParams: FileChooserParams?
                                        ): Boolean {
                                            pendingFileCallback?.onReceiveValue(null)
                                            pendingFileCallback = filePathCallback
                                            filePickerLauncher.launch(arrayOf("*/*"))
                                            return true
                                        }
                                    }

                                    setDownloadListener(DownloadListener { url, _, _, _, _ ->
                                        try {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        } catch (_: Throwable) {
                                        }
                                    })

                                    loadUrl(targetUrl)
                                    webViewRef = this
                                }
                            },
                            onRelease = { view ->
                                destroyWebViewSafely(view)
                                if (webViewRef === view) webViewRef = null
                            }
                        )
                    }

                    if (loadProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { loadProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .align(Alignment.TopCenter),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (isFullscreen) {
                        FilledTonalButton(
                            onClick = onToggleFullscreen,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .testTag("exit_fullscreen_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FullscreenExit,
                                contentDescription = stringResource(R.string.cd_fullscreen),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.stage_exit_fullscreen))
                        }
                    }
                }
            }
        }

        // Ergonomic bottom quick controls (hidden in fullscreen)
        AnimatedVisibility(visible = !isFullscreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (embeddedActive) {
                    OutlinedButton(
                        onClick = {
                            if (webViewRef?.canGoBack() == true) webViewRef?.goBack() else closeEmbeddedStage()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stage_back_button"),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = if (webViewRef?.canGoBack() == true) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Close,
                            contentDescription = stringResource(R.string.cd_back),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (webViewRef?.canGoBack() == true) "Back" else "Close", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = {
                            if (rendererCrashed) startOrRetryEmbedded() else webViewRef?.reload()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stage_reload_button"),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.cd_reload),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reload", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stage_fullscreen_button"),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fullscreen,
                            contentDescription = stringResource(R.string.cd_fullscreen),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Full", maxLines = 1, softWrap = false)
                    }
                } else {
                    OutlinedButton(
                        onClick = { copyToClipboard("wasmdroid URL", targetUrl) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stage_copy_url_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy URL", maxLines = 1, softWrap = false)
                    }
                }

                FilledTonalButton(
                    onClick = onToggleRelay,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("stage_relay_toggle_button"),
                    colors = if (runtimeState.privateRelayRunning) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Hub,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (runtimeState.privateRelayRunning) "Relay On" else "Relay", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun StageLaunchpadCard(
    targetUrl: String,
    settings: AppSettings,
    telemetry: DeviceTelemetry,
    runtimeState: RuntimeEngineState,
    onLaunchChrome: () -> Unit,
    onLaunchEmbedded: () -> Unit,
    onCopyUrl: () -> Unit,
    onCopyJspiFlag: () -> Unit
) {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            WasmdroidColors.DeepForest,
            MaterialTheme.colorScheme.background,
            WasmdroidColors.DeepForest
        )
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.wasmdroid_launcher_fg_1797277712918),
                    contentDescription = stringResource(R.string.cd_mascot),
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                )

                Text(
                    text = if (settings.stageMode == StageMode.LOCAL) {
                        "Local Android 17 Ready"
                    } else {
                        "wasmdroid Stage Ready"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = targetUrl,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = "${settings.targetResolution} · ${settings.targetCpus} vCPU",
                        dotColor = MaterialTheme.colorScheme.primary
                    )
                    StatusBadge(
                        label = if (telemetry.browserEngine.chromeHasJspiByVersion) {
                            "Chrome JSPI OK"
                        } else {
                            "WebView ${telemetry.browserEngine.webViewMajor}"
                        },
                        dotColor = if (telemetry.browserEngine.chromeHasJspiByVersion || telemetry.browserEngine.webViewHasJspiByVersion) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            WasmdroidColors.AmberWarning
                        }
                    )
                }

                Text(
                    text = if (settings.lowRamEcoMode) {
                        "On 4 GB RAM devices (Helio G81 / Mali-G52 MC2), launching in standalone Chrome gives the Android 17 WebAssembly VM maximum isolated RAM while this app keeps your 127.0.0.1 host & Wisp relay alive."
                    } else {
                        "Launch in standalone Chrome for full JSPI performance, or open the embedded WebView stage directly inside this screen."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = onLaunchChrome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("launchpad_open_chrome_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Launch in Chrome (Recommended)")
                }

                OutlinedButton(
                    onClick = onLaunchEmbedded,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("launchpad_open_embedded_button")
                ) {
                    Icon(Icons.Default.Smartphone, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open Embedded Stage Here")
                }

                if (!telemetry.browserEngine.chromeHasJspiByVersion && !telemetry.browserEngine.webViewHasJspiByVersion) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WasmdroidColors.AmberWarning.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, WasmdroidColors.AmberWarning.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "JSPI Note: Detected Chrome ${telemetry.browserEngine.chromeVersion ?: "none"} / WebView ${telemetry.browserEngine.webViewVersion}. Update Chrome to 137+ on Play Store, or enable the JSPI flag in Chrome:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedButton(
                                onClick = onCopyJspiFlag,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("launchpad_copy_jspi_flag_button")
                            ) {
                                Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy chrome://flags JSPI URL", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                if (runtimeState.privateRelayRunning) {
                    Text(
                        text = "Private Wisp v1 relay active on ws://127.0.0.1:${runtimeState.privateRelayPort}/",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun RendererRecoveryCard(
    targetUrl: String,
    reason: String?,
    onRetry: () -> Unit,
    onOpenChrome: () -> Unit,
    onCopyUrl: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, WasmdroidColors.AmberWarning.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = WasmdroidColors.AmberWarning,
                    modifier = Modifier.size(42.dp)
                )
                Text(
                    text = "WebView Renderer Recovered",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = reason ?: "Android stopped the embedded WebView renderer to protect memory.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = targetUrl,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )
                Button(
                    onClick = onOpenChrome,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recovery_open_chrome_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Launch in Standalone Chrome")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onRetry,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("recovery_retry_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry Here")
                    }
                    OutlinedButton(
                        onClick = onCopyUrl,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("recovery_copy_url_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy URL")
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalHostSetupCard(
    localFilesReady: Boolean,
    localServerRunning: Boolean,
    localPort: Int,
    onStartLocalServer: () -> Unit,
    onGoToImages: () -> Unit,
    onSwitchToCloud: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = if (localFilesReady) Icons.Default.PlayArrow else Icons.Default.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = if (localFilesReady) {
                        "Local Host Ready on :$localPort"
                    } else {
                        stringResource(R.string.stage_local_not_ready_title)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (localFilesReady) {
                        "Verified Android 17 EROFS image and snapshot are on-device. Start the local COOP/COEP server to boot with zero internet cap."
                    } else {
                        stringResource(R.string.stage_local_not_ready_body)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (localFilesReady && !localServerRunning) {
                    Button(
                        onClick = onStartLocalServer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_local_server_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.stage_start_local_server))
                    }
                } else if (!localFilesReady) {
                    Button(
                        onClick = onGoToImages,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("go_to_images_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.stage_download_now))
                    }
                }

                OutlinedButton(
                    onClick = onSwitchToCloud,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("switch_to_cloud_button")
                ) {
                    Icon(Icons.Default.Cloud, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.stage_launch_cloud))
                }
            }
        }
    }
}
