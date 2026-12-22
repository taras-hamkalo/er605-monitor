package com.er605.monitor.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.TrafficSnapshot
import com.er605.monitor.ui.Formatters
import com.er605.monitor.ui.components.Er605Card
import com.er605.monitor.ui.components.SectionHeader
import com.er605.monitor.ui.components.SegmentedBar
import com.er605.monitor.ui.components.StatusChip
import com.er605.monitor.ui.theme.StatusBlue
import com.er605.monitor.ui.theme.StatusGreen

@Composable
fun TrafficScreen(
    snapshot: TrafficSnapshot?,
    isLoading: Boolean,
    isActionRunning: Boolean,
    autoRefreshSec: Int,
    onAutoRefreshChange: (Int) -> Unit,
    onClearIfStats: () -> Unit,
    onClearIpStats: () -> Unit,
) {
    var confirmClearTarget by remember { mutableStateOf<String?>(null) }

    if (snapshot == null && isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val refreshOptions = listOf(0, 5, 10)
    val selectedIdx = refreshOptions.indexOf(autoRefreshSec).coerceAtLeast(0)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            SegmentedBar(
                labels = listOf("Авто: Вимк", "Авто: 5с", "Авто: 10с"),
                selectedIndex = selectedIdx,
                onSelect = { onAutoRefreshChange(refreshOptions[it]) },
            )
        }

        // Interfaces section
        item {
            SectionHeader(
                title = "Інтерфейси (${snapshot?.interfaces?.size ?: 0})",
                trailing = {
                    TextButton(
                        onClick = { confirmClearTarget = "ifstat" },
                        enabled = !isActionRunning,
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Очистити", maxLines = 1)
                    }
                },
            )
        }

        val ifList = snapshot?.interfaces.orEmpty()
        if (ifList.isEmpty()) {
            item {
                Er605Card {
                    Text(
                        "Немає даних статистики інтерфейсів",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            itemsIndexed(ifList, key = { idx, it -> "if_${idx}_${it.zone}_${it.interfaceName}" }) { _, stat ->
                Er605Card(contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stat.interfaceName.ifBlank { stat.zone },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (stat.zone.isNotBlank()) {
                                StatusChip(text = stat.zone.uppercase(), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SpeedMetric(
                                isDownload = true,
                                speed = Formatters.formatBps(stat.rxBps),
                                total = "${Formatters.formatBytes(stat.rxBytes)} · ${stat.rxPps} pps",
                            )
                            SpeedMetric(
                                isDownload = false,
                                speed = Formatters.formatBps(stat.txBps),
                                total = "${Formatters.formatBytes(stat.txBytes)} · ${stat.txPps} pps",
                            )
                        }
                    }
                }
            }
        }

        // Per-IP section
        item {
            SectionHeader(
                title = "Трафік по IP (${snapshot?.ipStats?.size ?: 0})",
                trailing = {
                    TextButton(
                        onClick = { confirmClearTarget = "ipstats" },
                        enabled = !isActionRunning,
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Очистити", maxLines = 1)
                    }
                },
            )
        }

        val ipList = snapshot?.ipStats.orEmpty().sortedByDescending { it.rxBps + it.txBps }
        if (ipList.isEmpty()) {
            item {
                Er605Card {
                    Text(
                        text = if (snapshot?.ipStatEnabled == false) {
                            "IP-статистика вимкнена на роутері"
                        } else {
                            "Список IP-статистики порожній"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            itemsIndexed(ipList, key = { idx, it -> "ip_${idx}_${it.addr}" }) { _, item ->
                Er605Card(contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = item.addr,
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SpeedMetric(
                                isDownload = true,
                                speed = Formatters.formatBps(item.rxBps),
                                total = Formatters.formatBytes(item.rxBytes),
                            )
                            SpeedMetric(
                                isDownload = false,
                                speed = Formatters.formatBps(item.txBps),
                                total = Formatters.formatBytes(item.txBytes),
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    confirmClearTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmClearTarget = null },
            title = { Text("Очистити лічильники?") },
            text = {
                Text(
                    if (target == "ifstat") "Скинути статистику трафіку по інтерфейсах?"
                    else "Скинути статистику трафіку по IP-адресах?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClearTarget = null
                        if (target == "ifstat") onClearIfStats() else onClearIpStats()
                    }
                ) { Text("Очистити") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearTarget = null }) { Text("Скасувати") }
            },
        )
    }
}

@Composable
private fun SpeedMetric(isDownload: Boolean, speed: String, total: String) {
    val tint = if (isDownload) StatusGreen else StatusBlue
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (isDownload) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(15.dp),
        )
        Column {
            Text(
                text = speed,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = total,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
