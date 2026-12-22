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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.VpnSnapshot
import com.er605.monitor.ui.Formatters
import com.er605.monitor.ui.components.Er605Card
import com.er605.monitor.ui.components.SectionHeader
import com.er605.monitor.ui.theme.StatusGreen

@Composable
fun VpnScreen(
    snapshot: VpnSnapshot?,
    isLoading: Boolean,
    isActionRunning: Boolean,
    onToggleWireGuardInterface: (interfaceId: String, enabled: Boolean) -> Unit,
    onToggleWireGuardPeer: (peerId: String, enabled: Boolean) -> Unit,
) {
    if (snapshot == null && isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Spacer(Modifier.height(2.dp)) }

        // WireGuard Interfaces
        item {
            SectionHeader("WireGuard інтерфейси (${snapshot?.wireGuardInterfaces?.size ?: 0})")
        }

        val wgIfaces = snapshot?.wireGuardInterfaces.orEmpty()
        if (wgIfaces.isEmpty()) {
            item { EmptyVpnCard("WireGuard інтерфейсів не налаштовано") }
        } else {
            itemsIndexed(wgIfaces, key = { idx, it -> "wg_iface_${idx}_${it.id}_${it.uciName}" }) { _, iface ->
                Er605Card(contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = iface.name.ifBlank { "WireGuard #${iface.id}" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${iface.localIpaddr} · :${iface.listenPort} · MTU ${iface.mtu}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = iface.status,
                                enabled = !isActionRunning,
                                onCheckedChange = { enabled ->
                                    onToggleWireGuardInterface(iface.id.ifBlank { iface.uciName }, enabled)
                                },
                            )
                        }
                        if (iface.publicKey.isNotBlank()) {
                            Text(
                                text = "Key: ${Formatters.shortKey(iface.publicKey)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "↓ ${iface.rx} (${iface.rxPacket} pkt)   ↑ ${iface.tx} (${iface.txPacket} pkt)",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (iface.status) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // WireGuard Peers
        item {
            SectionHeader("WireGuard піри (${snapshot?.wireGuardPeers?.size ?: 0})")
        }

        val wgPeers = snapshot?.wireGuardPeers.orEmpty()
        if (wgPeers.isEmpty()) {
            item { EmptyVpnCard("WireGuard пірів не знайдено") }
        } else {
            itemsIndexed(wgPeers, key = { idx, it -> "wg_peer_${idx}_${it.id}_${it.uciName}" }) { _, peer ->
                Er605Card(contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = peer.comment.ifBlank { "Peer #${peer.id}" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = peer.allowedAddress.ifBlank { "—" },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = peer.status,
                                enabled = !isActionRunning,
                                onCheckedChange = { enabled ->
                                    onToggleWireGuardPeer(peer.id.ifBlank { peer.uciName }, enabled)
                                },
                            )
                        }

                        if (peer.endpoint.isNotBlank()) {
                            Text(
                                text = "Endpoint: ${peer.endpoint}:${peer.endpointPort}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (peer.publicKey.isNotBlank()) {
                            Text(
                                text = "Key: ${Formatters.shortKey(peer.publicKey)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "↓ ${Formatters.formatBytes(peer.rx)}   ↑ ${Formatters.formatBytes(peer.tx)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (peer.status) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "KA: ${peer.aliveTime.ifBlank { "0" }}s",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        val ipsecList = snapshot?.ipsecSas.orEmpty()
        val ovpnList = snapshot?.openVpnTunnels.orEmpty()

        if (ipsecList.isEmpty() && ovpnList.isEmpty()) {
            item {
                SectionHeader("Інші тунелі")
            }
            item {
                EmptyVpnCard("IPsec SA: 0 · OpenVPN тунелі: 0")
            }
        } else {
            item { SectionHeader("IPsec SA (${ipsecList.size})") }
            if (ipsecList.isEmpty()) {
                item { EmptyVpnCard("Активних IPsec SA немає") }
            } else {
                itemsIndexed(ipsecList, key = { idx, it -> "ipsec_${idx}_${it.name}_${it.spi}" }) { _, sa ->
                    Er605Card(contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(sa.name.ifBlank { sa.tunnel }, fontWeight = FontWeight.SemiBold)
                            Text("SPI: ${sa.spi} · ${sa.direction} · ${sa.encapsuleAlg}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            if (sa.flows.isNotBlank()) {
                                Text("Flows: ${sa.flows}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            item { SectionHeader("OpenVPN тунелі (${ovpnList.size})") }
            if (ovpnList.isEmpty()) {
                item { EmptyVpnCard("Активних OpenVPN тунелів немає") }
            } else {
                itemsIndexed(ovpnList, key = { idx, it -> "ovpn_${idx}_${it.name}_${it.remoteIp}" }) { _, tunnel ->
                    Er605Card(contentPadding = 12.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tunnel.name.ifBlank { tunnel.bindif }, fontWeight = FontWeight.SemiBold)
                            Text("${tunnel.localIp} ↔ ${tunnel.remoteIp}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            Text(
                                "↓ ${Formatters.formatBytes(tunnel.downbytes)}  ↑ ${Formatters.formatBytes(tunnel.upbytes)}  ·  ${tunnel.uptime}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun EmptyVpnCard(text: String) {
    Er605Card(contentPadding = 12.dp) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
