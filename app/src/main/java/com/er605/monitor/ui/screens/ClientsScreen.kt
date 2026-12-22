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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.api.Er605ApiClient
import com.er605.monitor.data.model.ClientsSnapshot
import com.er605.monitor.ui.theme.StatusAmber
import com.er605.monitor.ui.theme.StatusGreen
import com.er605.monitor.ui.theme.StatusRed

private enum class ClientsSubTab(val label: String) {
    ACTIVE("Активні"),
    RESERVATIONS("Резервації"),
    BLOCKED("Блокування"),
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

    var reserveDialogInitial by remember { mutableStateOf<Triple<String, String, String>?>(null) } // ip, mac, note
    var pendingBlock by remember { mutableStateOf<Pair<String, String>?>(null) } // mac, name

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
                name = dhcp.name.ifBlank { "Невідомий пристрій" },
                ip = dhcp.ipaddr,
                mac = normMac,
                iface = dhcp.interfaceName.ifBlank { "LAN" },
                leaseTime = dhcp.leasetime,
                inArp = arpByMac.containsKey(normMac),
                isReserved = reservedMacs.contains(normMac),
                isBlocked = blockedMacs.contains(normMac),
            )
        }
        snapshot.arpEntries.forEach { arp ->
            val normMac = Er605ApiClient.normalizeMac(arp.mac)
            if (!result.containsKey(normMac)) {
                result[normMac] = MergedClient(
                    name = "ARP-клієнт (статичний IP)",
                    ip = arp.ipaddr,
                    mac = normMac,
                    iface = arp.interfaceName.ifBlank { "LAN" },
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
            placeholder = { Text("Пошук за ім'ям, IP або MAC") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ClientsSubTab.entries.forEach { tab ->
                val count = when (tab) {
                    ClientsSubTab.ACTIVE -> mergedClients.size
                    ClientsSubTab.RESERVATIONS -> snapshot?.reservations?.size ?: 0
                    ClientsSubTab.BLOCKED -> snapshot?.blockedMacs?.size ?: 0
                }
                FilterChip(
                    selected = subTab == tab,
                    onClick = { subTab = tab },
                    label = { Text("${tab.label} ($count)") },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        when (subTab) {
            ClientsSubTab.ACTIVE -> {
                val filtered = mergedClients.filter {
                    normalizedQuery.isEmpty() ||
                        it.name.lowercase().contains(normalizedQuery) ||
                        it.ip.lowercase().contains(normalizedQuery) ||
                        it.mac.lowercase().contains(normalizedQuery)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(filtered, key = { idx, it -> "client_${idx}_${it.mac}" }) { _, client ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(client.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = buildString {
                                            append(if (client.inArp) "ARP OK" else "DHCP")
                                            if (client.isReserved) append(" · Static")
                                            if (client.isBlocked) append(" · Blocked")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            client.isBlocked -> StatusRed
                                            client.inArp -> StatusGreen
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                Text(
                                    text = "${client.ip}   ·   ${client.mac}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    text = "Інтерфейс: ${client.iface} · Оренда: ${client.leaseTime}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                ) {
                                    if (!client.isReserved) {
                                        OutlinedButton(
                                            onClick = { reserveDialogInitial = Triple(client.ip, client.mac, client.name) },
                                            enabled = !isActionRunning,
                                        ) {
                                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("Резервувати")
                                        }
                                    }
                                    if (!client.isBlocked) {
                                        OutlinedButton(
                                            onClick = { pendingBlock = client.mac to client.name },
                                            enabled = !isActionRunning,
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusRed),
                                        ) {
                                            Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("Блокувати")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }

            ClientsSubTab.RESERVATIONS -> {
                val list = snapshot?.reservations.orEmpty().filter {
                    normalizedQuery.isEmpty() ||
                        it.note.lowercase().contains(normalizedQuery) ||
                        it.ip.lowercase().contains(normalizedQuery) ||
                        it.mac.lowercase().contains(normalizedQuery)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Button(
                            onClick = { reserveDialogInitial = Triple("192.168.0.", "", "") },
                            enabled = !isActionRunning,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Додати DHCP-резервацію")
                        }
                    }
                    itemsIndexed(list, key = { idx, it -> "res_${idx}_${it.id}_${it.mac}" }) { _, res ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = res.note.ifBlank { res.ip },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "${res.ip} · ${res.mac}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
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
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("MAC-фільтрація", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = if (mode?.enable == true) {
                                            "Увімкнено (режим: ${mode.filterMode})"
                                        } else {
                                            "Вимкнено — правила чорного списку не застосовуються"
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
                            Card(Modifier.fillMaxWidth()) {
                                Text(
                                    "Заблокованих MAC-адрес немає",
                                    modifier = Modifier.padding(16.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(blocked, key = { idx, it -> "blk_${idx}_${it.mac}" }) { _, entry ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column {
                                        Text(entry.name.ifBlank { "Заблокований пристрій" }, fontWeight = FontWeight.Bold)
                                        Text(entry.mac, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                    }
                                    OutlinedButton(
                                        onClick = { onUnblockMac(entry.mac) },
                                        enabled = !isActionRunning,
                                    ) {
                                        Text("Розблокувати")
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
                        if (filterOff) "\n\nЗверніть увагу: глобальний MAC-фільтр зараз вимкнено — увімкніть його на вкладці «Блокування», щоб правило запрацювало."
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
