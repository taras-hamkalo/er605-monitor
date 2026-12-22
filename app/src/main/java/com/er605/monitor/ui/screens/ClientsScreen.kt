package com.er605.monitor.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.api.Er605ApiClient
import com.er605.monitor.data.model.ClientsSnapshot
import com.er605.monitor.ui.Formatters
import com.er605.monitor.ui.components.Er605Card
import com.er605.monitor.ui.components.SegmentedBar
import com.er605.monitor.ui.components.StatusChip
import com.er605.monitor.ui.theme.StatusAmber
import com.er605.monitor.ui.theme.StatusGreen
import com.er605.monitor.ui.theme.StatusRed

private enum class ClientsSubTab {
    ACTIVE,
    RESERVATIONS,
    BLOCKED,
}

private data class MergedClient(
    val name: String,
    val ip: String,
    val mac: String,
    val iface: String,
    val leaseTime: String,
    val inArp: Boolean,
    val isReserved: Boolean,
    val isBlocked: Boolean,
)

@Composable
fun ClientsScreen(
    snapshot: ClientsSnapshot?,
    isLoading: Boolean,
    isActionRunning: Boolean,
    onAddReservation: (ip: String, mac: String, iface: String, note: String) -> Unit,
    onToggleReservation: (mac: String, enabled: Boolean) -> Unit,
    onDeleteReservation: (mac: String) -> Unit,
    onSetMacFilterEnabled: (Boolean) -> Unit,
    onBlockMac: (mac: String, name: String) -> Unit,
    onUnblockMac: (mac: String) -> Unit,
) {
    var subTab by remember { mutableStateOf(ClientsSubTab.ACTIVE) }
    var query by remember { mutableStateOf("") }
    var reserveDialogInitial by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var pendingBlock by remember { mutableStateOf<Pair<String, String>?>(null) }
    val clipboard = LocalClipboardManager.current

    if (snapshot == null && isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val mergedClients = remember(snapshot) {
        if (snapshot == null) return@remember emptyList()
        val reservedMacs = snapshot.reservations.map { Er605ApiClient.normalizeMac(it.mac) }.toSet()
        val blockedMacs = snapshot.blockedMacs.map { Er605ApiClient.normalizeMac(it.mac) }.toSet()
        val arpByMac = snapshot.arpEntries.associateBy { Er605ApiClient.normalizeMac(it.mac) }
        val result = linkedMapOf<String, MergedClient>()

        snapshot.dhcpClients.forEach { dhcp ->
            val normMac = Er605ApiClient.normalizeMac(dhcp.macaddr)
            result[normMac] = MergedClient(
                name = Formatters.formatClientName(dhcp.name),
                ip = dhcp.ipaddr,
                mac = normMac,
                iface = dhcp.interfaceName.ifBlank { "LAN" }.uppercase(),
                leaseTime = Formatters.formatLeaseTime(dhcp.leasetime),
                inArp = arpByMac.containsKey(normMac),
                isReserved = reservedMacs.contains(normMac),
                isBlocked = blockedMacs.contains(normMac),
            )
        }
        snapshot.arpEntries.forEach { arp ->
            val normMac = Er605ApiClient.normalizeMac(arp.mac)
            if (!result.containsKey(normMac)) {
                result[normMac] = MergedClient(
                    name = "Статичний пристрій (ARP)",
                    ip = arp.ipaddr,
                    mac = normMac,
                    iface = arp.interfaceName.ifBlank { "LAN" }.uppercase(),
                    leaseTime = "—",
                    inArp = true,
                    isReserved = reservedMacs.contains(normMac),
                    isBlocked = blockedMacs.contains(normMac),
                )
            }
        }
        result.values.toList()
    }

    val normalizedQuery = query.trim().lowercase()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Пошук за ім'ям, IP або MAC", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Очистити")
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))

        SegmentedBar(
            labels = listOf(
                "Активні · ${mergedClients.size}",
                "Статичні · ${snapshot?.reservations?.size ?: 0}",
                "Блок · ${snapshot?.blockedMacs?.size ?: 0}",
            ),
            selectedIndex = subTab.ordinal,
            onSelect = { subTab = ClientsSubTab.entries[it] },
        )

        Spacer(Modifier.height(10.dp))

        when (subTab) {
            ClientsSubTab.ACTIVE -> {
                val filtered = mergedClients.filter {
                    normalizedQuery.isEmpty() ||
                        it.name.lowercase().contains(normalizedQuery) ||
                        it.ip.lowercase().contains(normalizedQuery) ||
                        it.mac.lowercase().contains(normalizedQuery)
                }
                if (filtered.isEmpty()) {
                    Er605Card {
                        Text(
                            text = "Клієнтів за запитом не знайдено",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(filtered, key = { idx, it -> "client_${idx}_${it.mac}" }) { _, client ->
                            ActiveClientCard(
                                client = client,
                                actionsEnabled = !isActionRunning,
                                onCopyIp = { clipboard.setText(AnnotatedString(client.ip)) },
                                onCopyMac = { clipboard.setText(AnnotatedString(client.mac)) },
                                onReserve = {
                                    val defaultNote = if (client.name.startsWith("Пристрій") || client.name.startsWith("Статичний")) "" else client.name
                                    reserveDialogInitial = Triple(client.ip, client.mac, defaultNote)
                                },
                                onBlock = { pendingBlock = client.mac to client.name },
                            )
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }

            ClientsSubTab.RESERVATIONS -> {
                val list = snapshot?.reservations.orEmpty().filter {
                    normalizedQuery.isEmpty() ||
                        it.note.lowercase().contains(normalizedQuery) ||
                        it.ip.lowercase().contains(normalizedQuery) ||
                        it.mac.lowercase().contains(normalizedQuery)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Button(
                            onClick = { reserveDialogInitial = Triple("192.168.68.", "", "") },
                            enabled = !isActionRunning,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Додати DHCP-резервацію", maxLines = 1)
                        }
                    }
                    if (list.isEmpty()) {
                        item {
                            Er605Card {
                                Text(
                                    text = "Статичних резервацій поки немає",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(list, key = { idx, it -> "res_${idx}_${it.id}_${it.mac}" }) { _, res ->
                            Er605Card {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = res.note.ifBlank { res.ip },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = res.ip,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                        Text(
                                            text = res.mac,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = res.enable,
                                        enabled = !isActionRunning,
                                        onCheckedChange = { onToggleReservation(res.mac, it) },
                                    )
                                    IconButton(
                                        onClick = { onDeleteReservation(res.mac) },
                                        enabled = !isActionRunning,
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Видалити", tint = StatusRed)
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }

            ClientsSubTab.BLOCKED -> {
                val mode = snapshot?.macFilterMode
                val blocked = snapshot?.blockedMacs.orEmpty().filter {
                    normalizedQuery.isEmpty() ||
                        it.name.lowercase().contains(normalizedQuery) ||
                        it.mac.lowercase().contains(normalizedQuery)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Er605Card {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        "MAC-фільтрація",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = if (mode?.enable == true) {
                                            "Увімкнено (режим: ${mode.filterMode})"
                                        } else {
                                            "Вимкнено — чорний список не блокує пристрої"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (mode?.enable == true) StatusGreen else StatusAmber,
                                    )
                                }
                                Switch(
                                    checked = mode?.enable == true,
                                    enabled = !isActionRunning,
                                    onCheckedChange = onSetMacFilterEnabled,
                                )
                            }
                        }
                    }

                    if (blocked.isEmpty()) {
                        item {
                            Er605Card {
                                Text(
                                    "Заблокованих MAC-адрес немає",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(blocked, key = { idx, it -> "blk_${idx}_${it.mac}" }) { _, entry ->
                            Er605Card {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = entry.name.ifBlank { "Заблокований пристрій" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = entry.mac,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onUnblockMac(entry.mac) },
                                        enabled = !isActionRunning,
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Text("Зняти", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }

    // Add DHCP reservation modal
    reserveDialogInitial?.let { (initIp, initMac, initNote) ->
        var ip by remember(initIp) { mutableStateOf(initIp) }
        var mac by remember(initMac) { mutableStateOf(initMac) }
        var note by remember(initNote) { mutableStateOf(initNote) }
        AlertDialog(
            onDismissRequest = { reserveDialogInitial = null },
            title = { Text("Нова DHCP-резервація") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("IP-адреса") }, singleLine = true)
                    OutlinedTextField(value = mac, onValueChange = { mac = it }, label = { Text("MAC (AA-BB-CC-DD-EE-FF)") }, singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Опис / Назва") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    enabled = ip.isNotBlank() && mac.isNotBlank(),
                    onClick = {
                        reserveDialogInitial = null
                        onAddReservation(ip, mac, "LAN", note)
                    },
                ) { Text("Зберегти") }
            },
            dismissButton = {
                TextButton(onClick = { reserveDialogInitial = null }) { Text("Скасувати") }
            },
        )
    }

    // Confirm block MAC modal
    pendingBlock?.let { (mac, name) ->
        val filterOff = snapshot?.macFilterMode?.enable != true
        AlertDialog(
            onDismissRequest = { pendingBlock = null },
            title = { Text("Заблокувати пристрій?") },
            text = {
                Text(
                    "Додати $name ($mac) до чорного списку MAC-фільтра?" +
                        if (filterOff) "\n\nЗверніть увагу: глобальний MAC-фільтр зараз вимкнено — увімкніть його на вкладці «Блок», щоб правило запрацювало."
                        else ""
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                    onClick = {
                        pendingBlock = null
                        onBlockMac(mac, name)
                    },
                ) { Text("Заблокувати") }
            },
            dismissButton = {
                TextButton(onClick = { pendingBlock = null }) { Text("Скасувати") }
            },
        )
    }
}

@Composable
private fun ActiveClientCard(
    client: MergedClient,
    actionsEnabled: Boolean,
    onCopyIp: () -> Unit,
    onCopyMac: () -> Unit,
    onReserve: () -> Unit,
    onBlock: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Er605Card(contentPadding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    client.isBlocked -> StatusRed
                                    client.inArp -> StatusGreen
                                    else -> MaterialTheme.colorScheme.outline
                                }
                            )
                    )
                    Text(
                        text = client.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val chipText = buildString {
                        append(if (client.inArp) "ARP" else "DHCP")
                        if (client.isReserved) append(" · ★")
                        if (client.isBlocked) append(" · Блок")
                    }
                    val chipColor = when {
                        client.isBlocked -> StatusRed
                        client.inArp -> StatusGreen
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    StatusChip(text = chipText, color = chipColor)

                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = actionsEnabled,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Дії",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Копіювати IP") },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuExpanded = false
                                    onCopyIp()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Копіювати MAC") },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuExpanded = false
                                    onCopyMac()
                                },
                            )
                            if (!client.isReserved || !client.isBlocked) {
                                HorizontalDivider()
                            }
                            if (!client.isReserved) {
                                DropdownMenuItem(
                                    text = { Text("Зарезервувати IP") },
                                    leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuExpanded = false
                                        onReserve()
                                    },
                                )
                            }
                            if (!client.isBlocked) {
                                DropdownMenuItem(
                                    text = { Text("Заблокувати MAC", color = StatusRed) },
                                    leadingIcon = { Icon(Icons.Default.Block, contentDescription = null, tint = StatusRed, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuExpanded = false
                                        onBlock()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = client.ip,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Text(
                    text = client.mac,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = client.iface,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Оренда: ${client.leaseTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
