package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.AssetProgress
import com.example.core.PhoneSnapshotProfile
import com.example.core.ReleaseAsset
import com.example.core.ReleaseCatalog
import com.example.core.ReleaseDownloader
import com.example.core.WispProtocol
import com.example.data.AppSettings
import com.example.data.AppThemeMode
import com.example.data.DeviceProfiler
import com.example.data.DeviceTelemetry
import com.example.data.SettingsRepository
import com.example.data.StageMode
import com.example.service.RuntimeEngineState
import com.example.service.WasmdroidRelayService
import com.example.service.WasmdroidRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class StorageUiState(
    val assets: Map<String, AssetProgress> = emptyMap(),
    val isDownloading: Boolean = false,
    val activeTaskLabel: String? = null,
    val localHostReady: Boolean = false,
    val usedBytes: Long = 0L,
    val statusBanner: String? = null
)

class WasmdroidViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val dataDir = File(application.filesDir, "local-data")
    private val downloader = ReleaseDownloader(dataDir)

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val runtimeState: StateFlow<RuntimeEngineState> = WasmdroidRuntime.state

    private val _telemetry = MutableStateFlow(DeviceProfiler.collect(application))
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private val _storageState = MutableStateFlow(StorageUiState())
    val storageState: StateFlow<StorageUiState> = _storageState.asStateFlow()

    private var downloadJob: Job? = null

    init {
        refreshStorageState()
        // Sync optimization settings into WispProtocol runtime config
        viewModelScope.launch {
            settings.collect { s ->
                WasmdroidRuntime.wispConfig = WispProtocol.Config(
                    allowUdp = s.allowUdpRelay,
                    creditWindow = s.wispCreditWindow,
                    readBufferBytes = s.wispBufferBytes,
                    maxConcurrentIo = s.maxIoThreads
                )
            }
        }
        // Lightweight live RAM / storage telemetry poll (2.5s interval)
        viewModelScope.launch {
            while (isActive) {
                _telemetry.value = DeviceProfiler.collect(getApplication())
                delay(2500L)
            }
        }
    }

    fun refreshTelemetryNow() {
        _telemetry.value = DeviceProfiler.collect(getApplication())
    }

    fun refreshStorageState() {
        val inspected = downloader.inspectAll()
        val ready = downloader.isLocalHostReady()
        val used = downloader.totalUsedBytes()
        _storageState.update {
            it.copy(
                assets = inspected,
                localHostReady = ready,
                usedBytes = used
            )
        }
    }

    fun togglePrivateRelay() {
        val ctx = getApplication<Application>()
        val s = settings.value
        if (runtimeState.value.privateRelayRunning) {
            WasmdroidRelayService.stopRelay(ctx)
        } else {
            WasmdroidRelayService.startRelay(ctx, s.relayPort, s.localServerPort)
        }
    }

    fun startLocalServer() {
        val ctx = getApplication<Application>()
        WasmdroidRelayService.startLocalServer(ctx, settings.value.localServerPort)
    }

    fun stopLocalServer() {
        WasmdroidRelayService.stopLocalServer(getApplication())
    }

    fun clearRelayLogs() {
        WasmdroidRuntime.clearLogs()
    }

    fun downloadRecommendedPack() {
        startDownloadBatch(
            label = "Recommended Pack (1080p · 4 CPUs)",
            assets = ReleaseCatalog.recommendedPackAssets()
        )
    }

    fun downloadProfile(profile: PhoneSnapshotProfile) {
        val needed = listOf(ReleaseCatalog.pageAsset, ReleaseCatalog.imageAsset) + profile.files
        startDownloadBatch(label = "Snapshot ${profile.label}", assets = needed)
    }

    fun downloadSingleAsset(asset: ReleaseAsset) {
        startDownloadBatch(label = asset.name, assets = listOf(asset))
    }

    private fun startDownloadBatch(label: String, assets: List<ReleaseAsset>) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            _storageState.update {
                it.copy(isDownloading = true, activeTaskLabel = label, statusBanner = null)
            }
            var failedMsg: String? = null
            try {
                for (asset in assets) {
                    val res = downloader.downloadAndVerify(asset) { progress ->
                        _storageState.update { current ->
                            current.copy(
                                assets = current.assets + (asset.name to progress),
                                usedBytes = downloader.totalUsedBytes()
                            )
                        }
                    }
                    if (res.isFailure) {
                        failedMsg = res.exceptionOrNull()?.message ?: "Download failed"
                        break
                    }
                }
            } catch (_: CancellationException) {
                failedMsg = "Download paused — partial .part files kept for HTTP Range resume."
            } finally {
                val ready = downloader.isLocalHostReady()
                _storageState.update {
                    it.copy(
                        assets = downloader.inspectAll(),
                        isDownloading = false,
                        activeTaskLabel = null,
                        localHostReady = ready,
                        usedBytes = downloader.totalUsedBytes(),
                        statusBanner = failedMsg ?: if (ready) "All files verified via SHA-256 and ready for 127.0.0.1!" else "Download finished."
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun verifyAllIntegrity() {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            _storageState.update {
                it.copy(isDownloading = true, activeTaskLabel = "Verifying SHA-256 checksums…", statusBanner = null)
            }
            downloader.verifyExistingFiles { progress ->
                _storageState.update { current ->
                    current.copy(assets = current.assets + (progress.asset.name to progress))
                }
            }
            _storageState.update {
                it.copy(
                    assets = downloader.inspectAll(),
                    isDownloading = false,
                    activeTaskLabel = null,
                    localHostReady = downloader.isLocalHostReady(),
                    usedBytes = downloader.totalUsedBytes(),
                    statusBanner = "SHA-256 verification complete."
                )
            }
        }
    }

    fun deleteAsset(asset: ReleaseAsset) {
        viewModelScope.launch {
            downloader.deleteAsset(asset)
            refreshStorageState()
            _storageState.update { it.copy(statusBanner = "Deleted ${asset.name}") }
        }
    }

    fun deleteAllDownloads() {
        cancelDownload()
        stopLocalServer()
        viewModelScope.launch {
            downloader.deleteAll()
            refreshStorageState()
            _storageState.update { it.copy(statusBanner = "All local release files removed.") }
        }
    }

    fun setLowRamEcoMode(enabled: Boolean) = viewModelScope.launch { settingsRepo.setLowRamEcoMode(enabled) }
    fun setTargetCpus(cpus: Int) = viewModelScope.launch { settingsRepo.setTargetCpus(cpus) }
    fun setTargetResolution(res: String) = viewModelScope.launch { settingsRepo.setTargetResolution(res) }
    fun setAllowUdpRelay(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAllowUdpRelay(enabled) }
    fun setKeepScreenAwake(enabled: Boolean) = viewModelScope.launch { settingsRepo.setKeepScreenAwake(enabled) }
    fun setStageMode(mode: StageMode) = viewModelScope.launch { settingsRepo.setStageMode(mode) }
    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    fun applyHelioG81Preset() = viewModelScope.launch {
        settingsRepo.applyHelioG81Preset()
        _storageState.update { it.copy(statusBanner = "TECNO KL5 / Helio G81 preset applied.") }
    }
}
