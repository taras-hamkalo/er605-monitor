package com.er605.monitor.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.DashboardSnapshot
import com.er605.monitor.data.model.SwitchPortState
import com.er605.monitor.data.model.WanSummary
import com.er605.monitor.ui.Formatters
import com.er605.monitor.ui.theme.StatusAmber
import com.er605.monitor.ui.theme.StatusBlue
import com.er605.monitor.ui.theme.StatusGreen
import com.er605.monitor.ui.theme.StatusRed

@Composable
fun DashboardScreen(
    snapshot: DashboardSnapshot?,
    isLoading: Boolean,
    isActionRunning: Boolean,
    onConnectWan: (Int) -> Unit,
    onDisconnectWan: (Int) -> Unit,
    onReboot: () -> Unit,
) {
    var pendingWanAction by remember { mutableStateOf<Pair<WanSummary, Boolean>?>(null) }
    var rebootStep by remember { mutableStateOf(0) } // 0=hidden, 1=first confirm, 2=type REBOOT
    var rebootConfirmText by remember { mutableStateOf("") }

    if (snapshot == null && isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (snapshot == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Натисніть «Оновити» для завантаження стану роутера")
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Router identity & uptime card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Router,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column {
                                Text(
                                    text = snapshot.firmware.hardwareVersion.ifBlank { snapshot.firmware.model },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "FW: ${snapshot.firmware.firmwareVersion.ifBlank { "—" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { rebootStep = 1 },
                            enabled = !isActionRunning,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusRed),
                        ) {
                            Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Reboot")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MetricPill("Uptime", Formatters.formatUptime(snapshot.uptimeSeconds))
                        MetricPill("Час роутера", snapshot.routerTime.ifBlank { "—" })
                    }
                }
            }
        }

        // CPU & RAM card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("CPU та Пам'ять", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = "Avg ${snapshot.usage.averageCpuPercent.toInt()}% · RAM ${snapshot.usage.memUsagePercent.toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                        )
                    }

                    // RAM progress
                    UsageBarRow("RAM", snapshot.usage.memUsagePercent, StatusBlue)

                    // Per-core CPU bars
                    snapshot.usage.coreUsage.forEach { (core, pct) ->
                        val barColor = when {
                            pct >= 80 -> StatusRed
                            pct >= 55 -> StatusAmber
                            else -> StatusGreen
                        }
                        UsageBarRow(core.uppercase(), pct, barColor)
                    }

                    // Sparkline from cpu_log if available
                    val avgSeries = computeAverageSeries(snapshot.usage.coreHistory)
                    if (avgSeries.size >= 2) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Історія CPU (середнє по ядрах)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CpuSparkline(
                            values = avgSeries,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                        )
                    }
                }
            }
        }

        // WAN Interfaces section
        item {
            Text(
                text = "WAN-інтерфейси (${snapshot.wans.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (snapshot.wans.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "WAN-інтерфейси не знайдено",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(snapshot.wans.size) { index ->
                val wan = snapshot.wans[index]
                WanCard(
                    wan = wan,
                    enabled = !isActionRunning,
                    onConnect = { pendingWanAction = wan to true },
                    onDisconnect = { pendingWanAction = wan to false },
                )
            }
        }

        // Switch physical ports section
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.SettingsEthernet, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Фізичні порти", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        snapshot.ports.forEach { port ->
                            PortBadge(port = port, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    // WAN Connect / Disconnect confirmation
    pendingWanAction?.let { (wan, connect) ->
        AlertDialog(
            onDismissRequest = { pendingWanAction = null },
            title = { Text(if (connect) "Підключити ${wan.label}?" else "Відключити ${wan.label}?") },
            text = {
                Text(
                    if (connect) "Буде надіслано команду connect для WAN ID ${wan.wanId}."
                    else "Буде надіслано команду disconnect для WAN ID ${wan.wanId}. Інтернет на цьому каналі тимчасово зникне."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingWanAction = null
                        if (connect) onConnectWan(wan.wanId) else onDisconnectWan(wan.wanId)
                    }
                ) {
                    Text(if (connect) "Підключити" else "Відключити")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingWanAction = null }) { Text("Скасувати") }
            },
        )
    }

    // Double confirmation for Reboot (NEVER exposes factory reset)
    if (rebootStep == 1) {
        AlertDialog(
            onDismissRequest = { rebootStep = 0 },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = StatusRed) },
            title = { Text("Перезавантажити ER605?") },
            text = {
                Text(
                    "Мережа та VPN будуть недоступні приблизно ${snapshot.firmware.rebootTime} секунд. " +
                        "Незбережені зміни можуть бути втрачені."
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                    onClick = {
                        rebootConfirmText = ""
                        rebootStep = 2
                    },
                ) {
                    Text("Продовжити")
                }
            },
            dismissButton = {
                TextButton(onClick = { rebootStep = 0 }) { Text("Скасувати") }
            },
        )
    } else if (rebootStep == 2) {
        AlertDialog(
            onDismissRequest = { rebootStep = 0 },
            icon = { Icon(Icons.Default.PowerSettingsNew, contentDescription = null, tint = StatusRed) },
            title = { Text("Підтвердження перезавантаження") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Введіть REBOOT, щоб підтвердити перезавантаження роутера:")
                    OutlinedTextField(
                        value = rebootConfirmText,
                        onValueChange = { rebootConfirmText = it },
                        singleLine = true,
                        placeholder = { Text("REBOOT") },
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = rebootConfirmText.trim().equals("REBOOT", ignoreCase = true),
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                    onClick = {
                        rebootStep = 0
                        onReboot()
                    },
                ) {
                    Text("Перезавантажити")
                }
            },
            dismissButton = {
                TextButton(onClick = { rebootStep = 0 }) { Text("Скасувати") }
            },
        )
    }
}

@Composable
private fun MetricPill(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun UsageBarRow(label: String, percent: Double, color: androidx.compose.ui.graphics.Color) {
    val fraction = (percent / 100.0).toFloat().coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.size(width = 52.dp, height = 18.dp),
        )
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = color,
        )
        Text(
            text = "${percent.toInt()}%",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun CpuSparkline(values: List<Double>, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawLine(gridColor, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1f)
        drawLine(gridColor, Offset(0f, h), Offset(w, h), strokeWidth = 1f)

        val stepX = w / (values.size - 1).coerceAtLeast(1)
        val path = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = h - ((v.coerceIn(0.0, 100.0) / 100.0).toFloat() * h)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path = path, color = lineColor, style = Stroke(width = 4f, cap = StrokeCap.Round))
    }
}

@Composable
private fun WanCard(
    wan: WanSummary,
    enabled: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (wan.isUp) StatusGreen else StatusRed)
                    )
                    Text(
                        text = "${wan.label} (${wan.proto.uppercase()})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = if (wan.isUp) "UP" else "DOWN",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (wan.isUp) StatusGreen else StatusRed,
                    fontWeight = FontWeight.Bold,
                )
            }

            Text(
                text = "IP: ${wan.ipaddr.ifBlank { "—" }}   GW: ${wan.gateway.ifBlank { "—" }}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
            val dnsText = listOf(wan.dns1, wan.dns2).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "—" }
            Text(
                text = "DNS: $dnsText" + (wan.onlineState?.let { " · Online: $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (wan.isUp) {
                    OutlinedButton(onClick = onDisconnect, enabled = enabled) {
                        Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Відключити")
                    }
                } else {
                    Button(onClick = onConnect, enabled = enabled) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Підключити")
                    }
                }
            }
        }
    }
}

@Composable
private fun PortBadge(port: SwitchPortState, modifier: Modifier = Modifier) {
    val up = port.isLinkUp
    val bg = if (up) StatusGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (up) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "P${port.port}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
        Text(
            text = if (up) port.speed.ifBlank { "UP" } else "Down",
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

private fun computeAverageSeries(coreHistory: Map<String, List<Double>>): List<Double> {
    if (coreHistory.isEmpty()) return emptyList()
    val maxLen = coreHistory.values.maxOfOrNull { it.size } ?: 0
    if (maxLen == 0) return emptyList()
    return (0 until maxLen).map { i ->
        val vals = coreHistory.values.mapNotNull { it.getOrNull(i) }
        if (vals.isEmpty()) 0.0 else vals.average()
    }
}
