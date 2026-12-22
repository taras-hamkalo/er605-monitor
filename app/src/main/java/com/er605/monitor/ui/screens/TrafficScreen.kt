package com.er605.monitor.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
    wanSpeedHistory: List<Pair<Long, Long>>,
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

        if (wanSpeedHistory.size >= 2) {
            item(key = "wan_speed_sparkline") {
                val latest = wanSpeedHistory.last()
                Er605Card(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Динаміка WAN (RX / TX)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "↓ ${Formatters.formatBps(latest.first)}  ↑ ${Formatters.formatBps(latest.second)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    DualSpeedSparkline(
                        samples = wanSpeedHistory,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                    )
                }
            }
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
                title = "Трафік по пристроях (${snapshot?.ipStats?.size ?: 0})",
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
        val deviceMap = snapshot?.deviceNamesByIp.orEmpty()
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
                val identity = deviceMap[item.addr.trim()]
                val deviceName = identity?.displayName.orEmpty()
                val mac = identity?.mac.orEmpty()
                Er605Card(contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = deviceName.ifBlank { item.addr },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = if (deviceName.isBlank()) FontFamily.Monospace else FontFamily.Default,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                val sub = buildList {
                                    if (deviceName.isNotBlank()) add(item.addr)
                                    if (mac.isNotBlank()) add(mac)
                                }.joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (identity?.source == "Reservation") {
                                StatusChip(text = "STATIC", color = MaterialTheme.colorScheme.primary)
                            }
                        }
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

@Composable
private fun DualSpeedSparkline(
    samples: List<Pair<Long, Long>>,
    modifier: Modifier = Modifier,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier) {
        if (samples.size < 2) return@Canvas
        val maxVal = samples.maxOf { maxOf(it.first, it.second) }.coerceAtLeast(1_000L).toFloat()
        drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1f)

        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
        val rxPath = Path()
        val txPath = Path()
        samples.forEachIndexed { idx, (rx, tx) ->
            val x = idx * stepX
            val rxY = size.height - ((rx.toFloat() / maxVal).coerceIn(0f, 1f) * size.height)
            val txY = size.height - ((tx.toFloat() / maxVal).coerceIn(0f, 1f) * size.height)
            if (idx == 0) {
                rxPath.moveTo(x, rxY)
                txPath.moveTo(x, txY)
            } else {
                rxPath.lineTo(x, rxY)
                txPath.lineTo(x, txY)
            }
        }
        drawPath(rxPath, color = StatusGreen, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
        drawPath(txPath, color = StatusBlue, style = Stroke(width = 3.0f, cap = StrokeCap.Round))
    }
}
