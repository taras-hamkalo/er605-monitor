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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.VpnSnapshot
import com.er605.monitor.ui.Formatters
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // WireGuard Interfaces
        item {
            Text(
                text = "WireGuard інтерфейси (${snapshot?.wireGuardInterfaces?.size ?: 0})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        val wgIfaces = snapshot?.wireGuardInterfaces.orEmpty()
        if (wgIfaces.isEmpty()) {
            item { EmptyVpnCard("WireGuard інтерфейсів не налаштовано") }
        } else {
            itemsIndexed(wgIfaces, key = { idx, it -> "wg_iface_${idx}_${it.id}_${it.uciName}" }) { _, iface ->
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = iface.name.ifBlank { "WireGuard #${iface.id}" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${iface.localIpaddr} · UDP :${iface.listenPort} · MTU ${iface.mtu}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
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
                                text = "Public Key: ${Formatters.shortKey(iface.publicKey)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "RX: ${iface.rx} (${iface.rxPacket} pkt) · TX: ${iface.tx} (${iface.txPacket} pkt)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // WireGuard Peers
        item {
            Text(
                text = "WireGuard піри (${snapshot?.wireGuardPeers?.size ?: 0})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        val wgPeers = snapshot?.wireGuardPeers.orEmpty()
        if (wgPeers.isEmpty()) {
            item { EmptyVpnCard("WireGuard пірів не знайдено") }
        } else {
            itemsIndexed(wgPeers, key = { idx, it -> "wg_peer_${idx}_${it.id}_${it.uciName}" }) { _, peer ->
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.comment.ifBlank { "Peer #${peer.id}" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Allowed: ${peer.allowedAddress.ifBlank { "—" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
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
                            )
                        }
                        Text(
                            text = "Key: ${Formatters.shortKey(peer.publicKey)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "↓ ${Formatters.formatBytes(peer.rx)}  ↑ ${Formatters.formatBytes(peer.tx)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (peer.status) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Keepalive: ${peer.aliveTime.ifBlank { "0" }}s",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // IPsec SA
        item {
            Text(
                text = "IPsec SA (${snapshot?.ipsecSas?.size ?: 0})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        val ipsecList = snapshot?.ipsecSas.orEmpty()
        if (ipsecList.isEmpty()) {
            item { EmptyVpnCard("Активних IPsec SA тунелів немає") }
        } else {
            itemsIndexed(ipsecList, key = { idx, it -> "ipsec_${idx}_${it.name}_${it.spi}" }) { _, sa ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(sa.name.ifBlank { sa.tunnel }, fontWeight = FontWeight.Bold)
                        Text("SPI: ${sa.spi} · ${sa.direction} · ${sa.encapsuleAlg}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        if (sa.flows.isNotBlank()) {
                            Text("Flows: ${sa.flows}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // OpenVPN Tunnels
        item {
            Text(
                text = "OpenVPN тунелі (${snapshot?.openVpnTunnels?.size ?: 0})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        val ovpnList = snapshot?.openVpnTunnels.orEmpty()
        if (ovpnList.isEmpty()) {
            item { EmptyVpnCard("Активних OpenVPN тунелів немає") }
        } else {
            itemsIndexed(ovpnList, key = { idx, it -> "ovpn_${idx}_${it.name}_${it.remoteIp}" }) { _, tunnel ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tunnel.name.ifBlank { tunnel.bindif }, fontWeight = FontWeight.Bold)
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

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun EmptyVpnCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
