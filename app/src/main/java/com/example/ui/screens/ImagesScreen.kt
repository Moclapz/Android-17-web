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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AssetProgress
import com.example.core.AssetStatus
import com.example.core.HardwareSuitability
import com.example.core.PhoneSnapshotProfile
import com.example.core.ReleaseAsset
import com.example.core.ReleaseCatalog
import com.example.data.DeviceTelemetry
import com.example.ui.components.HeroBannerSurface
import com.example.ui.components.StatusBadge
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WasmdroidColors
import com.example.viewmodel.StorageUiState
import java.util.Locale

@Composable
fun ImagesScreen(
    telemetry: DeviceTelemetry,
    storageState: StorageUiState,
    onDownloadRecommended: () -> Unit,
    onDownloadProfile: (PhoneSnapshotProfile) -> Unit,
    onDownloadAsset: (ReleaseAsset) -> Unit,
    onCancelDownload: () -> Unit,
    onVerifyAll: () -> Unit,
    onDeleteAsset: (ReleaseAsset) -> Unit,
    onDeleteAll: () -> Unit,
    onLaunchLocalStage: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Storage & Primary CTA Hero Card
        item {
            HeroBannerSurface {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.images_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = stringResource(R.string.images_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusBadge(
                            label = if (storageState.localHostReady) "READY" else ReleaseCatalog.TAG,
                            dotColor = if (storageState.localHostReady) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }

                    // Storage usage summary
                    val availText = String.format(Locale.US, "%.2f GB free", telemetry.availableStorageGb)
                    val totalText = String.format(Locale.US, "%.1f GB total", telemetry.totalStorageGb)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "wasmdroid cache: ${formatBytes(storageState.usedBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "$availText / $totalText",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LinearProgressIndicator(
                        progress = { telemetry.storageUsedPercent },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (storageState.isDownloading) {
                        Text(
                            text = storageState.activeTaskLabel ?: "Working…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Button(
                            onClick = onCancelDownload,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cancel_download_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = WasmdroidColors.CoralDanger,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.images_cancel_download))
                        }
                    } else if (storageState.localHostReady) {
                        Button(
                            onClick = onLaunchLocalStage,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("launch_local_stage_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Boot Local Android 17 on 127.0.0.1")
                        }
                    } else {
                        Button(
                            onClick = onDownloadRecommended,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_recommended_pack_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.images_download_core))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onVerifyAll,
                            enabled = !storageState.isDownloading && storageState.usedBytes > 0L,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("verify_all_button")
                        ) {
                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.images_verify_all))
                        }
                        OutlinedButton(
                            onClick = onDeleteAll,
                            enabled = storageState.usedBytes > 0L,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("delete_all_button")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.images_delete_all))
                        }
                    }

                    storageState.statusBanner?.let { banner ->
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Core System Assets
        item {
            Text(
                text = "CORE RUNTIME FILES",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(listOf(ReleaseCatalog.pageAsset, ReleaseCatalog.imageAsset), key = { it.name }) { asset ->
            val progress = storageState.assets[asset.name]
                ?: AssetProgress(asset, AssetStatus.MISSING)
            AssetCard(
                title = if (asset.name.endsWith(".zip")) "wasmdroid WebAssembly Page" else "LineageOS Android 17 EROFS Image",
                progress = progress,
                busy = storageState.isDownloading,
                onDownload = { onDownloadAsset(asset) },
                onDelete = { onDeleteAsset(asset) }
            )
        }

        // Phone Snapshots with Helio G81 Hardware Ratings
        item {
            Text(
                text = "PRE-BOOTED PHONE SNAPSHOTS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        items(ReleaseCatalog.phoneProfiles, key = { it.id }) { profile ->
            SnapshotProfileCard(
                profile = profile,
                assetsMap = storageState.assets,
                busy = storageState.isDownloading,
                onDownload = { onDownloadProfile(profile) },
                onDelete = {
                    profile.files.forEach { onDeleteAsset(it) }
                }
            )
        }
    }
}

@Composable
private fun AssetCard(
    title: String,
    progress: AssetProgress,
    busy: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${progress.asset.name} · ${formatBytes(progress.asset.size)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "sha256: ${progress.asset.sha256.take(16)}…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when (progress.status) {
                    AssetStatus.VERIFIED -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Verified",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            IconButton(onClick = onDelete, enabled = !busy) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_delete)
                                )
                            }
                        }
                    }
                    else -> {
                        IconButton(onClick = onDownload, enabled = !busy) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = stringResource(R.string.cd_download),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (progress.status == AssetStatus.DOWNLOADING || progress.status == AssetStatus.PARTIAL || progress.status == AssetStatus.VERIFYING) {
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp),
                    color = if (progress.status == AssetStatus.VERIFYING) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
                Text(
                    text = when (progress.status) {
                        AssetStatus.VERIFYING -> "Verifying SHA-256…"
                        AssetStatus.PARTIAL -> "Paused at ${formatBytes(progress.downloadedBytes)} (HTTP Range resumable)"
                        else -> "${formatBytes(progress.downloadedBytes)} / ${formatBytes(progress.asset.size)} (${(progress.fraction * 100).toInt()}%)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            progress.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = WasmdroidColors.CoralDanger
                )
            }
        }
    }
}

@Composable
private fun SnapshotProfileCard(
    profile: PhoneSnapshotProfile,
    assetsMap: Map<String, AssetProgress>,
    busy: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    val statuses = profile.files.map { assetsMap[it.name] ?: AssetProgress(it, AssetStatus.MISSING) }
    val allVerified = statuses.all { it.status == AssetStatus.VERIFIED }
    val anyActive = statuses.any { it.status == AssetStatus.DOWNLOADING || it.status == AssetStatus.VERIFYING }
    val downloadedSum = statuses.sumOf { it.downloadedBytes }
    val totalSum = profile.totalBytes

    val badgeColor = when (profile.suitability) {
        HardwareSuitability.OPTIMAL_G81 -> MaterialTheme.colorScheme.primary
        HardwareSuitability.HEAVY_CPU, HardwareSuitability.HEAVY_GPU -> WasmdroidColors.AmberWarning
        HardwareSuitability.NOT_RECOMMENDED_4GB -> WasmdroidColors.CoralDanger
    }
    val badgeText = when (profile.suitability) {
        HardwareSuitability.OPTIMAL_G81 -> "HELIO G81 OPTIMAL"
        HardwareSuitability.HEAVY_CPU -> "HEAVY CPU"
        HardwareSuitability.HEAVY_GPU -> "HEAVY GPU"
        HardwareSuitability.NOT_RECOMMENDED_4GB -> "8GB+ RAM"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (profile.suitability == HardwareSuitability.OPTIMAL_G81) 1.5.dp else 1.dp,
            color = if (profile.suitability == HardwareSuitability.OPTIMAL_G81) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outline
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = profile.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    StatusBadge(label = badgeText, dotColor = badgeColor)
                }
                Text(
                    text = formatBytes(totalSum),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = profile.advisory,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (anyActive || (downloadedSum > 0 && !allVerified)) {
                val frac = if (totalSum > 0L) (downloadedSum.toFloat() / totalSum.toFloat()).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(
                    progress = { frac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (allVerified) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Verified",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "SHA-256 Verified",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onDelete,
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove")
                    }
                } else {
                    OutlinedButton(
                        onClick = onDownload,
                        enabled = !busy,
                        modifier = Modifier.testTag("download_profile_${profile.id}"),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (downloadedSum > 0) "Resume" else "Download")
                    }
                }
            }
        }
    }
}
