package com.example

import android.Manifest
import android.content.ComponentCallbacks2
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.StageMode
import com.example.service.WasmdroidRuntime
import com.example.ui.components.WasmdroidTopHeader
import com.example.ui.screens.ImagesScreen
import com.example.ui.screens.OptimizeScreen
import com.example.ui.screens.RelayScreen
import com.example.ui.screens.StageScreen
import com.example.ui.theme.WasmdroidTheme
import com.example.viewmodel.WasmdroidViewModel
import kotlinx.serialization.Serializable

@Serializable
data object StageRoute

@Serializable
data object RelayRoute

@Serializable
data object ImagesRoute

@Serializable
data object OptimizeRoute

private data class NavTab(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: WasmdroidViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()

            // Respect user's Keep Screen Awake setting for long VM/download sessions
            LaunchedEffect(settings.keepScreenAwake) {
                if (settings.keepScreenAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            WasmdroidTheme(themeMode = settings.themeMode) {
                WasmdroidAppShell(viewModel = vm)
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            WasmdroidRuntime.onLog("Android memory trim signal (level=$level) — preserving minimal host footprint")
        }
    }
}

@Composable
private fun WasmdroidAppShell(viewModel: WasmdroidViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val runtimeState by viewModel.runtimeState.collectAsStateWithLifecycle()
    val storageState by viewModel.storageState.collectAsStateWithLifecycle()

    var isFullscreen by rememberSaveable { mutableStateOf(false) }

    // Android 13+ runtime POST_NOTIFICATIONS launcher for the foreground relay/host service
    var pendingServiceAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Start service whether granted or denied (FGS still runs on Android 14; notification shows if granted)
        pendingServiceAction?.invoke()
        pendingServiceAction = null
    }

    fun runWithNotificationPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingServiceAction = action
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val tabs = remember {
        listOf(
            NavTab(StageRoute, R.string.nav_stage, Icons.Filled.Smartphone, Icons.Outlined.Smartphone, "nav_stage"),
            NavTab(RelayRoute, R.string.nav_relay, Icons.Filled.Hub, Icons.Outlined.Hub, "nav_relay"),
            NavTab(ImagesRoute, R.string.nav_images, Icons.Filled.CloudDownload, Icons.Outlined.CloudDownload, "nav_images"),
            NavTab(OptimizeRoute, R.string.nav_optimize, Icons.Filled.Tune, Icons.Outlined.Tune, "nav_optimize")
        )
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    fun navigateToTab(route: Any) {
        isFullscreen = false
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useNavRail && !isFullscreen) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isFullscreen) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDest?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (!isFullscreen) {
                        WasmdroidTopHeader(
                            telemetry = telemetry,
                            relayActive = runtimeState.privateRelayRunning,
                            localServerActive = runtimeState.localServerRunning
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        NavHost(
                            navController = navController,
                            startDestination = StageRoute
                        ) {
                            composable<StageRoute> {
                                StageScreen(
                                    settings = settings,
                                    telemetry = telemetry,
                                    runtimeState = runtimeState,
                                    storageState = storageState,
                                    isFullscreen = isFullscreen,
                                    onToggleFullscreen = { isFullscreen = !isFullscreen },
                                    onSelectStageMode = { mode ->
                                        viewModel.setStageMode(mode)
                                        if (mode == StageMode.LOCAL && storageState.localHostReady && !runtimeState.localServerRunning) {
                                            runWithNotificationPermission { viewModel.startLocalServer() }
                                        }
                                    },
                                    onStartLocalServer = {
                                        runWithNotificationPermission { viewModel.startLocalServer() }
                                    },
                                    onToggleRelay = {
                                        if (runtimeState.privateRelayRunning) {
                                            viewModel.togglePrivateRelay()
                                        } else {
                                            runWithNotificationPermission { viewModel.togglePrivateRelay() }
                                        }
                                    },
                                    onNavigateToImages = { navigateToTab(ImagesRoute) }
                                )
                            }

                            composable<RelayRoute> {
                                RelayScreen(
                                    settings = settings,
                                    runtimeState = runtimeState,
                                    onTogglePrivateRelay = {
                                        if (runtimeState.privateRelayRunning) {
                                            viewModel.togglePrivateRelay()
                                        } else {
                                            runWithNotificationPermission { viewModel.togglePrivateRelay() }
                                        }
                                    },
                                    onToggleLocalServer = {
                                        if (runtimeState.localServerRunning) {
                                            viewModel.stopLocalServer()
                                        } else {
                                            runWithNotificationPermission { viewModel.startLocalServer() }
                                        }
                                    },
                                    localHostReady = storageState.localHostReady,
                                    onClearLogs = viewModel::clearRelayLogs
                                )
                            }

                            composable<ImagesRoute> {
                                ImagesScreen(
                                    telemetry = telemetry,
                                    storageState = storageState,
                                    onDownloadRecommended = viewModel::downloadRecommendedPack,
                                    onDownloadProfile = viewModel::downloadProfile,
                                    onDownloadAsset = viewModel::downloadSingleAsset,
                                    onCancelDownload = viewModel::cancelDownload,
                                    onVerifyAll = viewModel::verifyAllIntegrity,
                                    onDeleteAsset = viewModel::deleteAsset,
                                    onDeleteAll = viewModel::deleteAllDownloads,
                                    onLaunchLocalStage = {
                                        viewModel.setStageMode(StageMode.LOCAL)
                                        runWithNotificationPermission { viewModel.startLocalServer() }
                                        navigateToTab(StageRoute)
                                    }
                                )
                            }

                            composable<OptimizeRoute> {
                                OptimizeScreen(
                                    telemetry = telemetry,
                                    settings = settings,
                                    onApplyHelioG81Preset = viewModel::applyHelioG81Preset,
                                    onSetLowRamEco = viewModel::setLowRamEcoMode,
                                    onSetTargetCpus = viewModel::setTargetCpus,
                                    onSetTargetResolution = viewModel::setTargetResolution,
                                    onSetAllowUdp = viewModel::setAllowUdpRelay,
                                    onSetKeepAwake = viewModel::setKeepScreenAwake,
                                    onSetThemeMode = viewModel::setThemeMode
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
