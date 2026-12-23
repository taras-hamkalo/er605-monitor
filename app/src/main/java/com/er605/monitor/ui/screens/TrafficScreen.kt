package com.er605.monitor.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.IfStatEntry
import com.er605.monitor.data.model.TrafficSnapshot
import com.er605.monitor.ui.Formatters
import com.er605.monitor.ui.SpeedSample
import com.er605.monitor.ui.TrafficMetrics
import com.er605.monitor.ui.components.Er605Card
import com.er605.monitor.ui.components.SectionHeader
import com.er605.monitor.ui.components.SegmentedBar
import com.er605.monitor.ui.components.StatusChip
import com.er605.monitor.ui.theme.StatusAmber
import com.er605.monitor.ui.theme.StatusBlue
import com.er605.monitor.ui.theme.StatusGreen
import kotlin.math.roundToInt

private val InterfacePalette = listOf(
    StatusGreen,
    StatusAmber,
    StatusBlue,
    Color(0xFFA78BFA), // soft indigo for 4th+ interface
)

private data class ScopeChipOption(
    val key: String,
    val label: String,
)

@Composable
fun TrafficScreen(
    snapshot: TrafficSnapshot?,
    interfaceSpeedHistory: Map<String, List<SpeedSample>>,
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

    val refreshOptions = listOf(3, 5, 10, 0)
    val selectedRefreshIdx = refreshOptions.indexOf(autoRefreshSec).coerceAtLeast(0)

    // Order interfaces with WANs first and highest volume first within same group
    val orderedInterfaces = remember(snapshot?.interfaces) {
        snapshot?.interfaces.orEmpty().sortedWith(
            compareByDescending<IfStatEntry> { TrafficMetrics.isWanInterface(it) }
                .thenByDescending { it.rxBytes + it.txBytes }
                .thenBy { it.interfaceName }
        )
    }

    val wanCount = remember(orderedInterfaces) {
        orderedInterfaces.count { TrafficMetrics.isWanInterface(it) }
    }

    val scopeOptions = remember(orderedInterfaces, wanCount) {
        buildList {
            if (wanCount >= 2) {
                add(ScopeChipOption(TrafficMetrics.ALL_WAN_KEY, "Усі WAN"))
            }
            orderedInterfaces.forEach { stat ->
                val key = TrafficMetrics.interfaceKey(stat)
                if (key.isNotBlank()) {
                    val label = stat.interfaceName.ifBlank { stat.zone.ifBlank { key } }
                    add(ScopeChipOption(key, label))
                }
            }
        }
    }

    val defaultScope = scopeOptions.firstOrNull()?.key ?: TrafficMetrics.ALL_WAN_KEY
    var selectedScope by rememberSaveable { mutableStateOf(defaultScope) }
    val activeScope = if (scopeOptions.any { it.key == selectedScope }) selectedScope else defaultScope

    val activeSamples = interfaceSpeedHistory[activeScope].orEmpty()
    val latestSample = activeSamples.lastOrNull() ?: SpeedSample(0L, 0L)
    val peakRx = activeSamples.maxOfOrNull { it.rxBps } ?: 0L
    val peakTx = activeSamples.maxOfOrNull { it.txBps } ?: 0L

    val totalVolumeBytes = remember(orderedInterfaces) {
        orderedInterfaces.sumOf { (it.rxBytes + it.txBytes).coerceAtLeast(0L) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Live refresh cadence selector
        item(key = "refresh_bar") {
            Spacer(Modifier.height(4.dp))
            SegmentedBar(
                labels = listOf("Live 3с", "5с", "10с", "Пауза"),
                selectedIndex = selectedRefreshIdx,
                onSelect = { onAutoRefreshChange(refreshOptions[it]) },
            )
        }

        // 2. Hero Live Area Chart Card
        item(key = "hero_live_chart") {
            Er605Card(contentPadding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Top header: scope filter chips + Live badge
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            scopeOptions.forEach { option ->
                                val isSelected = option.key == activeScope
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    },
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { selectedScope = option.key },
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        LiveStatusBadge(autoRefreshSec = autoRefreshSec)
                    }

                    // Dual RX / TX KPI boxes
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SpeedKpiTile(
                            modifier = Modifier.weight(1f),
                            label = "Завантаження",
                            isDownload = true,
                            currentBps = latestSample.rxBps,
                            peakBps = peakRx,
                        )
                        SpeedKpiTile(
                            modifier = Modifier.weight(1f),
                            label = "Віддача",
                            isDownload = false,
                            currentBps = latestSample.txBps,
                            peakBps = peakTx,
                        )
                    }

                    // Smooth Gradient Area Chart with Y-axis labels
                    LiveAreaChart(
                        samples = activeSamples,
                        autoRefreshSec = autoRefreshSec,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp),
                    )
                }
            }
        }

        // 3. Volume Breakdown section header
        item(key = "volume_header") {
            SectionHeader(
                title = "Обсяг за інтерфейсами (${orderedInterfaces.size})",
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (totalVolumeBytes > 0L) {
                            Text(
                                text = Formatters.formatBytes(totalVolumeBytes),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { confirmClearTarget = "ifstat" },
                            enabled = !isActionRunning,
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Очистити", maxLines = 1)
                        }
                    }
                },
            )
        }

        if (orderedInterfaces.isEmpty()) {
            item(key = "if_empty") {
                Er605Card {
                    Text(
                        "Немає даних статистики інтерфейсів",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            // Stacked overview proportion bar
            if (totalVolumeBytes > 0L) {
                item(key = "volume_stacked_bar") {
                    Er605Card(contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                orderedInterfaces.forEachIndexed { idx, stat ->
                                    val vol = (stat.rxBytes + stat.txBytes).coerceAtLeast(0L)
                                    if (vol > 0L) {
                                        val weight = (vol.toFloat() / totalVolumeBytes.toFloat()).coerceAtLeast(0.02f)
                                        val color = InterfacePalette[idx % InterfacePalette.size]
                                        Box(
                                            modifier = Modifier
                                                .weight(weight)
                                                .fillMaxHeight()
                                                .background(color),
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                orderedInterfaces.forEachIndexed { idx, stat ->
                                    val vol = (stat.rxBytes + stat.txBytes).coerceAtLeast(0L)
                                    val pct = ((vol.toDouble() / totalVolumeBytes.toDouble()) * 100.0).roundToInt()
                                    val color = InterfacePalette[idx % InterfacePalette.size]
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(color),
                                        )
                                        Text(
                                            text = "${stat.interfaceName.ifBlank { stat.zone }} $pct%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Per-interface volume & RX/TX proportion cards (tap to select on chart)
            itemsIndexed(
                items = orderedInterfaces,
                key = { idx, it -> "if_${idx}_${it.zone}_${it.interfaceName}" },
            ) { idx, stat ->
                val ifKey = TrafficMetrics.interfaceKey(stat)
                val isSelectedOnChart = activeScope == ifKey
                val accentColor = InterfacePalette[idx % InterfacePalette.size]
                val totalIfBytes = (stat.rxBytes + stat.txBytes).coerceAtLeast(0L)
                val sharePct = if (totalVolumeBytes > 0L) {
                    ((totalIfBytes.toDouble() / totalVolumeBytes.toDouble()) * 100.0).roundToInt()
                } else {
                    0
                }
                val rxRatio = if (totalIfBytes > 0L) {
                    (stat.rxBytes.toFloat() / totalIfBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    0.5f
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (ifKey.isNotBlank()) {
                                selectedScope = ifKey
                            }
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (isSelectedOnChart) 1.5.dp else 1.dp,
                        color = if (isSelectedOnChart) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(accentColor),
                                )
                                Text(
                                    text = stat.interfaceName.ifBlank { stat.zone },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (totalVolumeBytes > 0L) {
                                    Text(
                                        text = "$sharePct%",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (stat.rxBps > 0L || stat.txBps > 0L) {
                                    Text(
                                        text = "↓${Formatters.formatBps(stat.rxBps)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = StatusGreen,
                                        maxLines = 1,
                                    )
                                }
                                if (stat.zone.isNotBlank()) {
                                    StatusChip(text = stat.zone.uppercase(), color = accentColor)
                                }
                            }
                        }

                        // RX vs TX proportion bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            if (totalIfBytes > 0L) {
                                if (rxRatio > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(rxRatio.coerceAtLeast(0.01f))
                                            .fillMaxHeight()
                                            .background(StatusGreen),
                                    )
                                }
                                val txRatio = (1f - rxRatio).coerceAtLeast(0f)
                                if (txRatio > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(txRatio.coerceAtLeast(0.01f))
                                            .fillMaxHeight()
                                            .background(StatusBlue),
                                    )
                                }
                            }
                        }

                        // Cumulative volume + live speed/pps row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SpeedMetric(
                                isDownload = true,
                                primary = Formatters.formatBytes(stat.rxBytes),
                                secondary = "${Formatters.formatBps(stat.rxBps)} · ${stat.rxPps} pps",
                            )
                            SpeedMetric(
                                isDownload = false,
                                primary = Formatters.formatBytes(stat.txBytes),
                                secondary = "${Formatters.formatBps(stat.txBps)} · ${stat.txPps} pps",
                                alignEnd = true,
                            )
                        }
                    }
                }
            }
        }

        // 4. Per-IP Devices section
        val ipList = snapshot?.ipStats.orEmpty().sortedWith(
            compareByDescending<com.er605.monitor.data.model.IpStatEntry> { it.rxBps + it.txBps }
                .thenByDescending { it.rxBytes + it.txBytes }
        )
        val deviceMap = snapshot?.deviceNamesByIp.orEmpty()

        if (ipList.isEmpty()) {
            item(key = "ip_compact_empty") {
                Spacer(Modifier.height(2.dp))
                Er605Card(contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Трафік по пристроях",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (snapshot?.ipStatEnabled == false) {
                                "Вимкнено на роутері"
                            } else {
                                "IP-статистика порожня"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            item(key = "ip_header") {
                SectionHeader(
                    title = "Трафік по пристроях (${ipList.size})",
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

            val maxDeviceVolume = ipList.maxOfOrNull { (it.rxBytes + it.txBytes).coerceAtLeast(1L) } ?: 1L
            itemsIndexed(ipList, key = { idx, it -> "ip_${idx}_${it.addr}" }) { _, item ->
                val identity = deviceMap[item.addr.trim()]
                val deviceName = identity?.displayName.orEmpty()
                val mac = identity?.mac.orEmpty()
                val devTotal = (item.rxBytes + item.txBytes).coerceAtLeast(0L)
                val relBar = (devTotal.toFloat() / maxDeviceVolume.toFloat()).coerceIn(0.03f, 1f)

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
                                    overflow = TextOverflow.Ellipsis,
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
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (identity?.source == "Reservation") {
                                StatusChip(text = "STATIC", color = MaterialTheme.colorScheme.primary)
                            }
                        }

                        // Relative device usage bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(relBar)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SpeedMetric(
                                isDownload = true,
                                primary = Formatters.formatBps(item.rxBps),
                                secondary = Formatters.formatBytes(item.rxBytes),
                            )
                            SpeedMetric(
                                isDownload = false,
                                primary = Formatters.formatBps(item.txBps),
                                secondary = Formatters.formatBytes(item.txBytes),
                                alignEnd = true,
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
private fun LiveStatusBadge(autoRefreshSec: Int) {
    val isLive = autoRefreshSec > 0
    val dotColor = if (isLive) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = dotColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = if (isLive) "LIVE" else "ПАУЗА",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = dotColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SpeedKpiTile(
    label: String,
    isDownload: Boolean,
    currentBps: Long,
    peakBps: Long,
    modifier: Modifier = Modifier,
) {
    val accent = if (isDownload) StatusGreen else StatusBlue
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (isDownload) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                text = Formatters.formatBps(currentBps),
                style = MaterialTheme.typography.titleSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
            )
            Text(
                text = "пік ${Formatters.formatBps(peakBps)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LiveAreaChart(
    samples: List<SpeedSample>,
    autoRefreshSec: Int,
    modifier: Modifier = Modifier,
) {
    val peakBps = samples.maxOfOrNull { maxOf(it.rxBps, it.txBps) } ?: 0L
    val axisMax = TrafficMetrics.niceAxisMaxBps(peakBps)
    val axisMid = axisMax / 2L
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Y-axis labels column
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(42.dp)
                .padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = TrafficMetrics.formatCompactAxisBps(axisMax),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = labelColor,
                maxLines = 1,
            )
            Text(
                text = TrafficMetrics.formatCompactAxisBps(axisMid),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = labelColor,
                maxLines = 1,
            )
            Text(
                text = "0",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = labelColor,
                maxLines = 1,
            )
        }

        // Chart canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 6.dp),
            ) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                // Top, mid, bottom horizontal gridlines
                drawLine(
                    color = gridColor.copy(alpha = 0.55f),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash,
                )
                drawLine(
                    color = gridColor.copy(alpha = 0.55f),
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash,
                )
                drawLine(
                    color = gridColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx(),
                )

                if (samples.size < 2) return@Canvas

                val maxFloat = axisMax.coerceAtLeast(1_000L).toFloat()
                val stepX = size.width / (samples.size - 1).coerceAtLeast(1)

                fun drawSmoothSeries(values: List<Long>, color: Color, fillAlpha: Float) {
                    val points = values.mapIndexed { idx, v ->
                        val x = idx * stepX
                        val norm = (v.toFloat() / maxFloat).coerceIn(0f, 1f)
                        val y = size.height - (norm * size.height)
                        Offset(x, y)
                    }
                    val linePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 0 until points.lastIndex) {
                            val curr = points[i]
                            val next = points[i + 1]
                            val midX = (curr.x + next.x) / 2f
                            val midY = (curr.y + next.y) / 2f
                            quadraticTo(curr.x, curr.y, midX, midY)
                        }
                        lineTo(points.last().x, points.last().y)
                    }
                    val areaPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().x, size.height)
                        lineTo(points.first().x, size.height)
                        close()
                    }
                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(color.copy(alpha = fillAlpha), color.copy(alpha = 0.01f)),
                            startY = 0f,
                            endY = size.height,
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = color,
                        style = Stroke(
                            width = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                    val last = points.last()
                    drawCircle(color = color.copy(alpha = 0.25f), radius = 6.dp.toPx(), center = last)
                    drawCircle(color = color, radius = 3.2.dp.toPx(), center = last)
                }

                drawSmoothSeries(samples.map { it.rxBps }, StatusGreen, fillAlpha = 0.26f)
                drawSmoothSeries(samples.map { it.txBps }, StatusBlue, fillAlpha = 0.18f)
            }

            if (samples.size < 2) {
                Text(
                    text = if (autoRefreshSec > 0) {
                        "Збір даних… оновлення кожні ${autoRefreshSec}с"
                    } else {
                        "Увімкніть Live для побудови графіка"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }
        }
    }
}

@Composable
private fun SpeedMetric(
    isDownload: Boolean,
    primary: String,
    secondary: String,
    alignEnd: Boolean = false,
) {
    val tint = if (isDownload) StatusGreen else StatusBlue
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (isDownload) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
            Text(
                text = primary,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = secondary,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
