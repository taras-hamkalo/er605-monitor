package com.er605.monitor.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.DashboardSnapshot
import com.er605.monitor.data.model.MultiWanStatus
import com.er605.monitor.data.model.SwitchPortState
import com.er605.monitor.data.model.WanSummary
import com.er605.monitor.data.network.PublicIpInfo
import com.er605.monitor.data.network.PublicIpLookupService
import com.er605.monitor.ui.Formatters
import com.er605.monitor.ui.components.Er605Card
import com.er605.monitor.ui.components.SectionHeader
import com.er605.monitor.ui.components.StatusChip
import com.er605.monitor.ui.theme.StatusAmber
import com.er605.monitor.ui.theme.StatusBlue
import com.er605.monitor.ui.theme.StatusGreen
import com.er605.monitor.ui.theme.StatusRed

@Composable
fun DashboardScreen(
    snapshot: DashboardSnapshot?,
    pendingWanIds: Set<Int>,
    activePublicIp: PublicIpInfo?,
    wanIspMap: Map<Int, PublicIpInfo>,
    isLoadingPublicIp: Boolean,
    publicIpError: String?,
    biometricForCriticalActions: Boolean,
    isLoading: Boolean,
    isActionRunning: Boolean,
    onRefreshPublicIp: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onConfirmCriticalAction: (title: String, subtitle: String, onConfirmed: () -> Unit) -> Unit,
    onConnectWan: (Int) -> Unit,
    onDisconnectWan: (Int) -> Unit,
    onReboot: () -> Unit,
) {
    var pendingWanAction by remember { mutableStateOf<Pair<WanSummary, Boolean>?>(null) }
    var rebootStep by remember { mutableStateOf(0) }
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Spacer(Modifier.height(2.dp)) }

        // Compact Router Header Card
        item {
            Er605Card {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Default.Router,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = snapshot.firmware.hardwareVersion.ifBlank { snapshot.firmware.model },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "FW ${snapshot.firmware.firmwareVersion.substringBefore(" Build").ifBlank { "—" }} · Uptime ${Formatters.formatUptime(snapshot.uptimeSeconds)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { rebootStep = 1 },
                        enabled = !isActionRunning,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusRed),
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Reboot", maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // 2-Column CPU & RAM Metrics Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // CPU Card
                Er605Card(modifier = Modifier.weight(1f)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "CPU (${snapshot.usage.coreUsage.size.coerceAtLeast(1)} ядра)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${snapshot.usage.averageCpuPercent.toInt()}%",
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            val cores = snapshot.usage.coreUsage.entries.toList()
                            if (cores.isEmpty()) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                )
                            } else {
                                cores.forEach { (_, pct) ->
                                    val barColor = when {
                                        pct >= 80 -> StatusRed
                                        pct >= 55 -> StatusAmber
                                        else -> StatusGreen
                                    }
                                    val frac = (pct / 100.0).toFloat().coerceIn(0.08f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                        contentAlignment = Alignment.BottomCenter,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .fillMaxHeight(frac)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(barColor)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // RAM Card
                Er605Card(modifier = Modifier.weight(1f)) {
                    val ramPct = snapshot.usage.memUsagePercent
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Пам'ять (RAM)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${ramPct.toInt()}%",
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (ramPct / 100.0).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (ramPct >= 85) StatusRed else StatusBlue,
                        )
                        Text(
                            text = snapshot.routerTime.substringAfter(' ').ifBlank { "—" },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Compact CPU History Sparkline
        val avgSeries = computeAverageSeries(snapshot.usage.coreHistory)
        if (avgSeries.size >= 2) {
            item {
                Er605Card(contentPadding = 12.dp) {
                    Text(
                        text = "Історія навантаження CPU",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    CpuSparkline(
                        values = avgSeries,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    )
                }
            }
        }

        // Active External Internet Provider (2IP-style)
        val exitMatch = resolveActiveExitMatch(
            publicIp = activePublicIp,
            wans = snapshot.wans,
            isLoading = isLoadingPublicIp,
        )
        item(key = "active_exit_provider") {
            ActiveExitProviderCard(
                publicIp = activePublicIp,
                exitMatch = exitMatch,
                isLoading = isLoadingPublicIp,
                errorMessage = publicIpError,
                onRefresh = onRefreshPublicIp,
            )
        }

        // WAN Interfaces section
        item {
            SectionHeader(
                title = "WAN-інтерфейси (${snapshot.wans.size})",
                trailing = {
                    TextButton(onClick = onOpenDiagnostics) {
                        Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Ping / Trace", maxLines = 1)
                    }
                },
            )
        }

        if (snapshot.wans.isEmpty()) {
            item {
                Er605Card {
                    Text(
                        "WAN-інтерфейси не знайдено",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(
                count = snapshot.wans.size,
                key = { idx -> "wan_${idx}_${snapshot.wans[idx].wanId}" },
            ) { index ->
                val wan = snapshot.wans[index]
                WanCard(
                    wan = wan,
                    ispInfo = wanIspMap[wan.wanId],
                    isActiveExit = exitMatch.matchedWanId == wan.wanId,
                    enabled = !isActionRunning,
                    isTransitioning = wan.wanId in pendingWanIds,
                    onConnect = { pendingWanAction = wan to true },
                    onDisconnect = { pendingWanAction = wan to false },
                )
            }
        }

        // Multi-WAN & Failover summary
        val showMultiWan = snapshot.wans.size > 1 ||
            snapshot.multiWan.loadBalanceGlobal ||
            snapshot.multiWan.lineBackups.isNotEmpty()
        if (showMultiWan) {
            item(key = "multi_wan_status") {
                MultiWanCard(multiWan = snapshot.multiWan)
            }
        }

        // Physical Switch Ports
        item {
            SectionHeader("Фізичні порти (${snapshot.ports.size})")
        }

        item {
            Er605Card(contentPadding = 12.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    snapshot.ports.forEach { port ->
                        PortTile(port = port, modifier = Modifier.weight(1f))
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
                        if (connect) {
                            onConnectWan(wan.wanId)
                        } else if (biometricForCriticalActions) {
                            onConfirmCriticalAction(
                                "Відключити ${wan.label}",
                                "Підтвердьте відбитком пальця відключення WAN",
                            ) { onDisconnectWan(wan.wanId) }
                        } else {
                            onDisconnectWan(wan.wanId)
                        }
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

    // Double confirmation (or Biometric confirmation) for Reboot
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
                        if (biometricForCriticalActions) {
                            rebootStep = 0
                            onConfirmCriticalAction(
                                "Перезавантажити ER605",
                                "Підтвердьте відбитком пальця перезавантаження роутера",
                            ) { onReboot() }
                        } else {
                            rebootConfirmText = ""
                            rebootStep = 2
                        }
                    },
                ) { Text(if (biometricForCriticalActions) "Підтвердити відбитком" else "Продовжити") }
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
                ) { Text("Перезавантажити") }
            },
            dismissButton = {
                TextButton(onClick = { rebootStep = 0 }) { Text("Скасувати") }
            },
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

private data class ActiveExitMatch(
    val matchedWanId: Int?,
    val badgeText: String,
    val badgeColor: androidx.compose.ui.graphics.Color,
)

private fun resolveActiveExitMatch(
    publicIp: PublicIpInfo?,
    wans: List<WanSummary>,
    isLoading: Boolean,
): ActiveExitMatch {
    if (publicIp == null) {
        return if (isLoading) {
            ActiveExitMatch(null, "ПЕРЕВІРКА...", StatusAmber)
        } else {
            ActiveExitMatch(null, "НЕДОСТУПНО", StatusRed)
        }
    }
    val upWans = wans.filter { it.isUp }
    val exactWan = upWans.firstOrNull { it.ipaddr.trim() == publicIp.ip.trim() }
    if (exactWan != null) {
        val color = if (exactWan.wanId == 1) StatusGreen else StatusAmber
        return ActiveExitMatch(exactWan.wanId, "Через ${exactWan.label}", color)
    }
    if (upWans.size == 1) {
        val singleWan = upWans.first()
        if (!PublicIpLookupService.isPublicIpv4(singleWan.ipaddr)) {
            val color = if (singleWan.wanId == 1) StatusGreen else StatusAmber
            return ActiveExitMatch(singleWan.wanId, "Через ${singleWan.label} (NAT)", color)
        }
    }
    return ActiveExitMatch(null, "Зовнішній / VPN", StatusBlue)
}

@Composable
private fun ActiveExitProviderCard(
    publicIp: PublicIpInfo?,
    exitMatch: ActiveExitMatch,
    isLoading: Boolean,
    errorMessage: String?,
    onRefresh: () -> Unit,
) {
    Er605Card {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(exitMatch.badgeColor)
                    )
                    Text(
                        text = "Вихід в інтернет",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusChip(
                        text = exitMatch.badgeText,
                        color = exitMatch.badgeColor,
                    )
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isLoading,
                        modifier = Modifier.size(32.dp),
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Оновити провайдера",
                                modifier = Modifier.size(17.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (publicIp != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = publicIp.displayProvider,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    if (publicIp.asn.isNotBlank()) {
                        Text(
                            text = publicIp.asn,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = publicIp.ip,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                    )
                    if (publicIp.displayLocation.isNotBlank()) {
                        Text(
                            text = publicIp.displayLocation,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else if (isLoading) {
                Text(
                    text = "Визначаємо зовнішній IP та провайдера…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = errorMessage ?: "Не вдалося визначити зовнішній IP",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WanCard(
    wan: WanSummary,
    ispInfo: PublicIpInfo?,
    isActiveExit: Boolean,
    enabled: Boolean,
    isTransitioning: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val statusColor = when {
        isTransitioning -> StatusAmber
        wan.isUp -> StatusGreen
        else -> StatusRed
    }

    Er605Card {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    val isCgnat = wan.isUp && PublicIpLookupService.isCgnatIpv4(wan.ipaddr)
                    val wanHeader = buildList {
                        add(wan.label)
                        if (wan.proto.isNotBlank()) add(wan.proto.uppercase())
                        if (isCgnat) add("CGNAT")
                    }.joinToString(" · ")
                    Text(
                        text = wanHeader,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isActiveExit && wan.isUp) {
                        StatusChip(
                            text = "АКТИВНИЙ",
                            color = StatusBlue,
                        )
                    }
                }

                StatusChip(
                    text = when {
                        isTransitioning -> "ОНОВЛЕННЯ..."
                        wan.isUp -> "UP"
                        else -> "DOWN"
                    },
                    color = statusColor,
                )
            }

            if (wan.isUp && ispInfo != null) {
                Text(
                    text = "Провайдер: ${ispInfo.displayProviderWithAsn}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!wan.onlineState.isNullOrBlank() || wan.onlineMode.isNotBlank()) {
                val onlineUp = wan.onlineState.orEmpty().lowercase() in setOf("up", "on", "online", "ok", "1")
                val onlineColor = when {
                    wan.onlineState.isNullOrBlank() -> MaterialTheme.colorScheme.onSurfaceVariant
                    onlineUp -> StatusGreen
                    else -> StatusAmber
                }
                val modeText = wan.onlineMode.ifBlank { "auto" }.uppercase()
                val targetText = if (wan.onlineTarget.isNotBlank()) " (${wan.onlineTarget})" else ""
                val stateLabel = when {
                    wan.onlineState.isNullOrBlank() -> "—"
                    onlineUp -> "ONLINE"
                    else -> wan.onlineState.uppercase()
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(onlineColor)
                    )
                    Text(
                        text = "Online Detection: $stateLabel · $modeText$targetText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "IP: ${wan.ipaddr.ifBlank { "—" }}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                Text(
                    text = "GW: ${wan.gateway.ifBlank { "—" }}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dnsText = listOf(wan.dns1, wan.dns2).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "—" }
                Text(
                    text = "DNS: $dnsText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )

                if (isTransitioning) {
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(6.dp))
                        Text("Очікуємо...", maxLines = 1, softWrap = false)
                    }
                } else if (wan.isUp) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        enabled = enabled,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(5.dp))
                        Text("Відключити", maxLines = 1, softWrap = false)
                    }
                } else {
                    Button(
                        onClick = onConnect,
                        enabled = enabled,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(5.dp))
                        Text("Підключити", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiWanCard(multiWan: MultiWanStatus) {
    Er605Card(contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Multi-WAN та Failover",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                StatusChip(
                    text = if (multiWan.loadBalanceGlobal) "LOAD BALANCE ON" else "BALANCE OFF",
                    color = if (multiWan.loadBalanceGlobal) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (multiWan.loadBalanceGlobal) {
                val modes = buildList {
                    if (multiWan.applicationOptimized) add("App-Optimized")
                    if (multiWan.bandwidthBased) add("Bandwidth-Based")
                }.ifEmpty { listOf("Standard") }.joinToString(" · ")
                Text(
                    text = "Режим балансування: $modes",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (multiWan.lineBackups.isEmpty()) {
                Text(
                    text = "Правил Link Backup / Failover не налаштовано",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                multiWan.lineBackups.forEach { rule ->
                    val masters = rule.masterLabels.joinToString("+").ifBlank { "WAN1" }
                    val slave = rule.slaveLabel.ifBlank { "WAN2" }
                    val modeDesc = listOf(rule.mode, rule.submode)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .ifBlank { "Failover" }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "$masters → $slave",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Link Backup ($modeDesc)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        StatusChip(
                            text = if (rule.enabled) "ON" else "OFF",
                            color = if (rule.enabled) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortTile(port: SwitchPortState, modifier: Modifier = Modifier) {
    val up = port.isLinkUp
    val color = if (up) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(10.dp)
    val shortSpeed = when {
        !up -> "—"
        port.speed.contains("1000") -> "1G"
        port.speed.contains("100") -> "100M"
        port.speed.isNotBlank() -> port.speed
        else -> "UP"
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (up) StatusGreen.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .border(1.dp, if (up) StatusGreen.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "P${port.port}",
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
        )
        Text(
            text = shortSpeed,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = color,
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
