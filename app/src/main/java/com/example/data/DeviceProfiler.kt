package com.example.data

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.webkit.WebView
import java.io.File

enum class RamHeadroomStatus {
    OPTIMAL,
    TIGHT_RECOMMEND_CHROME_ECO,
    CRITICAL_LOW_MEMORY
}

data class BrowserEngineInfo(
    val webViewVersion: String,
    val webViewMajor: Int,
    val chromePackage: String?,
    val chromeVersion: String?,
    val chromeMajor: Int
) {
    val webViewHasJspiByVersion: Boolean get() = webViewMajor >= 137
    val chromeHasJspiByVersion: Boolean get() = chromeMajor >= 137
}

data class DeviceTelemetry(
    val model: String,
    val manufacturer: String,
    val hardware: String,
    val socLabel: String,
    val cpuCores: Int,
    val abi: String,
    val androidVersion: String,
    val apiLevel: Int,
    val glEsVersion: String,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val densityDpi: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isSystemLowMemory: Boolean,
    val totalStorageGb: Float,
    val availableStorageGb: Float,
    val isHelioG81Or4GbClass: Boolean,
    val recommendedCpus: Int,
    val recommendedResolution: String,
    val ramStatus: RamHeadroomStatus,
    val optimizationSummary: String,
    val browserEngine: BrowserEngineInfo
) {
    val ramUsedPercent: Float
        get() = if (totalRamMb > 0L) ((totalRamMb - availableRamMb).toFloat() / totalRamMb.toFloat()).coerceIn(0f, 1f) else 0f

    val availableRamPercent: Int
        get() = if (totalRamMb > 0L) ((availableRamMb * 100L) / totalRamMb).toInt().coerceIn(0, 100) else 0

    val storageUsedPercent: Float
        get() = if (totalStorageGb > 0f) ((totalStorageGb - availableStorageGb) / totalStorageGb).coerceIn(0f, 1f) else 0f
}

/**
 * Live Android Hardware Profiler & Optimization Advisor.
 * Explicitly recognizes TECNO KL5 (KL5-OP), MediaTek Helio G81 (MT6769S / mt6768),
 * ARM Mali-G52 MC2, 4 GB RAM class (~3714 MB total / ~857 MB available), and 720x1600 HD+ displays.
 */
object DeviceProfiler {

    fun collect(context: Context): DeviceTelemetry {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val totalStorageGb = (statFs.blockCountLong * statFs.blockSizeLong) / (1024f * 1024f * 1024f)
        val availStorageGb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024f * 1024f * 1024f)

        val dm = context.resources.displayMetrics
        val configInfo = am.deviceConfigurationInfo
        val glEsVersion = configInfo.glEsVersion ?: "3.2"

        val cores = Runtime.getRuntime().availableProcessors()
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val hardware = Build.HARDWARE.ifBlank { "unknown" }
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } ?: hardware
        } else {
            hardware
        }

        val isMediatekG81Family = hardware.contains("mt6768", ignoreCase = true) ||
            hardware.contains("mt6769", ignoreCase = true) ||
            socModel.contains("MT6769", ignoreCase = true) ||
            socModel.contains("MT6768", ignoreCase = true) ||
            Build.MODEL.contains("KL5", ignoreCase = true)

        val socLabel = when {
            isMediatekG81Family -> "MediaTek Helio G81 ($socModel) · 2×A75 + 6×A55"
            else -> "$socModel ($cores cores · $abi)"
        }

        val is4GbClass = totalRamMb <= 4600L || isMediatekG81Family
        val recCpus = if (is4GbClass || cores <= 8) 4 else 8
        val recRes = if (is4GbClass || minOf(dm.widthPixels, dm.heightPixels) <= 800) "1080p" else "1440p"

        val ramStatus = when {
            memInfo.lowMemory || availRamMb < 650L -> RamHeadroomStatus.CRITICAL_LOW_MEMORY
            availRamMb < 1400L -> RamHeadroomStatus.TIGHT_RECOMMEND_CHROME_ECO
            else -> RamHeadroomStatus.OPTIMAL
        }

        val summary = when {
            isMediatekG81Family -> "TECNO KL5 / Helio G81 profile active: locked to 4 vCPUs for 2×A75 headroom, 1080p for Mali-G52 MC2 fill-rate, and 64 KB streaming buffers for 4 GB RAM."
            is4GbClass -> "4 GB RAM Eco profile: 4 vCPUs, 1080p virglrenderer target, 64-packet Wisp credit window, and Chrome Eco handoff recommended."
            else -> "Standard ARM64 profile: ${recCpus} vCPUs and $recRes target ready."
        }

        return DeviceTelemetry(
            model = Build.MODEL.ifBlank { "Android Device" },
            manufacturer = Build.MANUFACTURER.ifBlank { "Unknown" },
            hardware = hardware,
            socLabel = socLabel,
            cpuCores = cores,
            abi = abi,
            androidVersion = Build.VERSION.RELEASE ?: "14",
            apiLevel = Build.VERSION.SDK_INT,
            glEsVersion = glEsVersion,
            screenWidthPx = dm.widthPixels,
            screenHeightPx = dm.heightPixels,
            densityDpi = dm.densityDpi,
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            isSystemLowMemory = memInfo.lowMemory,
            totalStorageGb = totalStorageGb,
            availableStorageGb = availStorageGb,
            isHelioG81Or4GbClass = is4GbClass,
            recommendedCpus = recCpus,
            recommendedResolution = recRes,
            ramStatus = ramStatus,
            optimizationSummary = summary,
            browserEngine = collectBrowserEngineInfo(context)
        )
    }

    private fun collectBrowserEngineInfo(context: Context): BrowserEngineInfo {
        val pm = context.packageManager
        val wvPkg = WebView.getCurrentWebViewPackage()
        val wvVer = wvPkg?.versionName ?: "unknown"
        val wvMajor = wvVer.substringBefore('.').toIntOrNull() ?: 0

        val candidates = listOf("com.android.chrome", "com.chrome.beta", "com.chrome.canary")
        var foundPkg: String? = null
        var foundVer: String? = null
        var foundMajor = 0
        for (pkg in candidates) {
            try {
                val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                val ver = info.versionName
                val major = ver?.substringBefore('.')?.toIntOrNull() ?: 0
                if (foundPkg == null || major > foundMajor) {
                    foundPkg = pkg
                    foundVer = ver
                    foundMajor = major
                }
            } catch (_: Throwable) {
            }
        }

        return BrowserEngineInfo(
            webViewVersion = wvVer,
            webViewMajor = wvMajor,
            chromePackage = foundPkg,
            chromeVersion = foundVer,
            chromeMajor = foundMajor
        )
    }

    /**
     * Best-effort read of live CPU cluster frequencies when permitted by SELinux.
     */
    fun readLiveCoreFrequenciesMhz(coreCount: Int): List<Int?> {
        return (0 until coreCount.coerceAtMost(8)).map { idx ->
            try {
                val f = File("/sys/devices/system/cpu/cpu$idx/cpufreq/scaling_cur_freq")
                if (f.canRead()) {
                    f.readText().trim().toLongOrNull()?.div(1000L)?.toInt()
                } else null
            } catch (_: Throwable) {
                null
            }
        }
    }
}
