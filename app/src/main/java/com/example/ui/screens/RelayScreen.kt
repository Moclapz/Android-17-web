package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppSettings
import com.example.service.RuntimeEngineState
import com.example.ui.components.HeroBannerSurface
import com.example.ui.components.MetricCard
import com.example.ui.components.StatusBadge
import com.example.ui.components.formatBytes
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.WasmdroidColors

@Composable
fun RelayScreen(
    settings: AppSettings,
    runtimeState: RuntimeEngineState,
    onTogglePrivateRelay: () -> Unit,
    onToggleLocalServer: () -> Unit,
    localHostReady: Boolean,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val relayUrl = "ws://127.0.0.1:${settings.relayPort}/"

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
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
                                text = stringResource(R.string.relay_title),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = stringResource(R.string.relay_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusBadge(
                            label = if (runtimeState.privateRelayRunning) "LIVE" else "OFF",
                            dotColor = if (runtimeState.privateRelayRunning) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    // Address pill + copy
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = relayUrl,
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Wisp Relay URL", relayUrl))
                                    Toast.makeText(context, "Copied $relayUrl", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.testTag("copy_relay_url_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.cd_copy),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onTogglePrivateRelay,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toggle_relay_button"),
                            colors = if (runtimeState.privateRelayRunning) {
                                ButtonDefaults.buttonColors(
                                    containerColor = WasmdroidColors.CoralDanger,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            }
                        ) {
                            Icon(
                                imageVector = if (runtimeState.privateRelayRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (runtimeState.privateRelayRunning) {
                                    stringResource(R.string.relay_stop)
                                } else {
                                    stringResource(R.string.relay_start)
                                }
                            )
                        }

                        OutlinedButton(
                            onClick = onToggleLocalServer,
                            enabled = localHostReady || runtimeState.localServerRunning,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toggle_local_server_button")
                        ) {
                            Text(
                                text = if (runtimeState.localServerRunning) {
                                    "Stop Host :${settings.localServerPort}"
                                } else {
                                    "Host :${settings.localServerPort}"
                                }
                            )
                        }
                    }

                    runtimeState.lastError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = WasmdroidColors.CoralDanger
                        )
                    }
                }
            }
        }

        // 2x2 Live Telemetry Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricCard(
                        label = "ACTIVE STREAMS",
                        value = "${runtimeState.activeTcpStreams}T · ${runtimeState.activeUdpStreams}U",
                        subtitle = if (settings.allowUdpRelay) "TCP + UDP enabled" else "TCP only",
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        label = "TOTAL / BLOCKED",
                        value = "${runtimeState.totalConnections} / ${runtimeState.refusedConnections}",
                        accent = if (runtimeState.refusedConnections > 0) WasmdroidColors.AmberWarning else MaterialTheme.colorScheme.primary,
                        subtitle = "Policy enforced",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricCard(
                        label = "TRAFFIC RX / TX",
                        value = "${formatBytes(runtimeState.bytesRx)} / ${formatBytes(runtimeState.bytesTx)}",
                        accent = MaterialTheme.colorScheme.tertiary,
                        subtitle = "Zero speed cap",
                        modifier = Modifier.weight(1f)
                    )
                    MetricCard(
                        label = "WISP CREDIT WINDOW",
                        value = "${settings.wispCreditWindow} pkts",
                        accent = MaterialTheme.colorScheme.secondary,
                        subtitle = if (settings.lowRamEcoMode) "Helio G81 32KB buf" else "Standard 64KB buf",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Firewall Security Policy Card
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.relay_policy_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.relay_policy_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Live Terminal Connection Log
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live Connection Log",
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedButton(
                            onClick = onClearLogs,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("clear_relay_log_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.cd_clear),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.relay_clear_log))
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (runtimeState.logs.isEmpty()) {
                        Text(
                            text = "Start the relay and select Private relay (ws://127.0.0.1:${settings.relayPort}/) inside wasmdroid to inspect live Wisp v1 streams.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp)
                                .background(
                                    MaterialTheme.colorScheme.background,
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            runtimeState.logs.takeLast(40).reversed().forEach { entry ->
                                Text(
                                    text = "${entry.timestamp}  ${entry.message}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.isRefused) {
                                        WasmdroidColors.CoralDanger
                                    } else {
                                        MaterialTheme.colorScheme.onBackground
                                    },
                                    fontWeight = if (entry.isRefused) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
