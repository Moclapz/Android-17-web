package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppSettings
import com.example.data.AppThemeMode
import com.example.data.DeviceTelemetry
import com.example.data.RamHeadroomStatus
import com.example.ui.components.HeroBannerSurface
import com.example.ui.components.StatusBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WasmdroidColors
import java.util.Locale

@Composable
fun OptimizeScreen(
    telemetry: DeviceTelemetry,
    settings: AppSettings,
    onApplyHelioG81Preset: () -> Unit,
    onSetLowRamEco: (Boolean) -> Unit,
    onSetTargetCpus: (Int) -> Unit,
    onSetTargetResolution: (String) -> Unit,
    onSetAllowUdp: (Boolean) -> Unit,
    onSetKeepAwake: (Boolean) -> Unit,
    onSetThemeMode: (AppThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val ramTint = when (telemetry.ramStatus) {
        RamHeadroomStatus.OPTIMAL -> MaterialTheme.colorScheme.primary
        RamHeadroomStatus.TIGHT_RECOMMEND_CHROME_ECO -> WasmdroidColors.AmberWarning
        RamHeadroomStatus.CRITICAL_LOW_MEMORY -> WasmdroidColors.CoralDanger
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hardware Hero Card
        item {
            HeroBannerSurface {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.optimize_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "${telemetry.manufacturer} ${telemetry.model} · Android ${telemetry.androidVersion} (API ${telemetry.apiLevel})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.PhoneAndroid,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Text(
                        text = telemetry.optimizationSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = onApplyHelioG81Preset,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("apply_kl5_preset_button")
                    ) {
                        Icon(Icons.Default.Bolt, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.optimize_apply_kl5))
                    }
                }
            }
        }

        // Live SoC / RAM / Display Telemetry Card
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Live Hardware Profile", style = MaterialTheme.typography.titleMedium)
                        }
                        StatusBadge(
                            label = "${telemetry.availableRamPercent}% FREE RAM",
                            dotColor = ramTint
                        )
                    }

                    SpecRow("SoC / Board", telemetry.socLabel)
                    SpecRow("ABI / OpenGL ES", "${telemetry.abi} · GLES ${telemetry.glEsVersion}")
                    SpecRow("Display", "${telemetry.screenWidthPx} × ${telemetry.screenHeightPx} px @ ${telemetry.densityDpi} dpi")
                    SpecRow(
                        "WebView / JSPI",
                        "${telemetry.browserEngine.webViewVersion} (${if (telemetry.browserEngine.webViewHasJspiByVersion) "JSPI OK" else "Needs 137+"})"
                    )
                    SpecRow(
                        "Chrome Engine",
                        telemetry.browserEngine.chromeVersion?.let { ver ->
                            "$ver (${if (telemetry.browserEngine.chromeHasJspiByVersion) "JSPI OK" else "Update / Flag"})"
                        } ?: "Not installed"
                    )
                    SpecRow(
                        "Memory",
                        "${telemetry.availableRamMb} MB free / ${telemetry.totalRamMb} MB total"
                    )
                    LinearProgressIndicator(
                        progress = { telemetry.ramUsedPercent },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = ramTint
                    )
                    SpecRow(
                        "Internal Storage",
                        String.format(Locale.US, "%.2f GB free / %.1f GB total", telemetry.availableStorageGb, telemetry.totalStorageGb)
                    )
                    LinearProgressIndicator(
                        progress = { telemetry.storageUsedPercent },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        // Virtual Phone & Runtime Engine Tuning
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "Runtime & Relay Tuning", style = MaterialTheme.typography.titleMedium)
                    }

                    // Target vCPUs
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Target Virtual CPUs (Optimal: 4 for 2×A75 + 6×A55)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = settings.targetCpus == 4,
                                onClick = { onSetTargetCpus(4) },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                modifier = Modifier.testTag("cpu_4_button")
                            ) {
                                Text("4 CPUs (Optimal)")
                            }
                            SegmentedButton(
                                selected = settings.targetCpus == 8,
                                onClick = { onSetTargetCpus(8) },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                modifier = Modifier.testTag("cpu_8_button")
                            ) {
                                Text("8 CPUs")
                            }
                        }
                    }

                    // Target Virtual Screen
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Virtual Display (Optimal: 1080p for Mali-G52 MC2)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = settings.targetResolution == "1080p",
                                onClick = { onSetTargetResolution("1080p") },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                modifier = Modifier.testTag("res_1080_button")
                            ) {
                                Text("1080p (Optimal)")
                            }
                            SegmentedButton(
                                selected = settings.targetResolution == "1440p",
                                onClick = { onSetTargetResolution("1440p") },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                modifier = Modifier.testTag("res_1440_button")
                            ) {
                                Text("1440p")
                            }
                        }
                    }

                    SettingToggleRow(
                        title = "4 GB RAM Eco Guard",
                        subtitle = "Bounds server/relay I/O to 4 threads, uses 32 KB socket buffers & 64-pkt Wisp credit window to avoid Android LMKD kills.",
                        checked = settings.lowRamEcoMode,
                        onCheckedChange = onSetLowRamEco,
                        testTag = "low_ram_eco_switch"
                    )

                    SettingToggleRow(
                        title = "Allow UDP over Private Relay",
                        subtitle = "Enables full TCP + UDP multiplexing on ws://127.0.0.1:${settings.relayPort}/ (DNS, QUIC, games).",
                        checked = settings.allowUdpRelay,
                        onCheckedChange = onSetAllowUdp,
                        testTag = "allow_udp_switch"
                    )

                    SettingToggleRow(
                        title = "Keep Screen Awake",
                        subtitle = "Prevents display sleep during Android 17 VM boot, terminal sessions, or large EROFS downloads.",
                        checked = settings.keepScreenAwake,
                        onCheckedChange = onSetKeepAwake,
                        testTag = "keep_awake_switch"
                    )

                    // App Theme Mode (matching Auto / Dark / Light in wasmdroid)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Interface Theme",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        val modes = listOf(AppThemeMode.AUTO to "Auto", AppThemeMode.DARK to "Dark", AppThemeMode.LIGHT to "Light")
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            modes.forEachIndexed { idx, (mode, label) ->
                                SegmentedButton(
                                    selected = settings.themeMode == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                                    modifier = Modifier.testTag("theme_${mode.name.lowercase()}_button")
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Optimization Checklist specifically mapped to the TECNO KL5 target profile
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "TECNO KL5 / Helio G81 Optimization Checklist",
                        style = MaterialTheme.typography.titleMedium
                    )
                    ChecklistItem("64 KB streaming EROFS Range reads & SHA-256 hashing (zero multi-MB heap spikes)")
                    ChecklistItem("Capped 4-thread I/O pool preserves 2× Cortex-A75 cores for WASM JIT & UI")
                    ChecklistItem("Hardware-accelerated WebView layer for ARM Mali-G52 MC2 OpenGL ES 3.2")
                    ChecklistItem("Chrome Eco Mode handoff for isolated renderer memory on 4 GB RAM devices")
                    ChecklistItem("Android 14 dataSync Foreground Service keeps 127.0.0.1 relay & host alive")
                }
            }
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun ChecklistItem(text: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
