package com.er605.monitor.data.model

import com.er605.monitor.data.api.Er605BoolSerializer
import com.er605.monitor.data.api.Er605DoubleSerializer
import com.er605.monitor.data.api.Er605IntSerializer
import com.er605.monitor.data.api.Er605LongSerializer
import com.er605.monitor.data.api.Er605StringSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class Er605Envelope(
    val id: Int? = null,
    val result: JsonElement? = null,
    val others: JsonElement? = null,
    @SerialName("error_code")
    @Serializable(with = Er605StringSerializer::class)
    val errorCode: String = "404",
)

@Serializable
data class LocaleResult(
    @Serializable(with = Er605StringSerializer::class)
    val uptime: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val model: String = "",
)

@Serializable
data class FirmwareInfo(
    @SerialName("hardware_version")
    @Serializable(with = Er605StringSerializer::class)
    val hardwareVersion: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val model: String = "ER605",
    @Serializable(with = Er605StringSerializer::class)
    val sn: String = "",
    @Serializable(with = Er605IntSerializer::class)
    val totalTime: Int = 0,
    @Serializable(with = Er605IntSerializer::class)
    val rebootTime: Int = 60,
    @SerialName("firmware_version")
    @Serializable(with = Er605StringSerializer::class)
    val firmwareVersion: String = "",
)

@Serializable
data class TimeSettings(
    @Serializable(with = Er605StringSerializer::class)
    val date: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val time: String = "",
    @Serializable(with = Er605LongSerializer::class)
    val run: Long = 0L,
    @Serializable(with = Er605StringSerializer::class)
    val timezone: String = "",
)

data class SystemUsage(
    val coreUsage: Map<String, Double> = emptyMap(),
    val coreHistory: Map<String, List<Double>> = emptyMap(),
    val memUsagePercent: Double = 0.0,
) {
    val averageCpuPercent: Double
        get() = if (coreUsage.isEmpty()) 0.0 else coreUsage.values.average()
}

@Serializable
data class InterfaceStatusItem(
    @SerialName("t_name")
    @Serializable(with = Er605StringSerializer::class)
    val name: String = "",
    @SerialName("t_label")
    @Serializable(with = Er605StringSerializer::class)
    val label: String = "",
    @SerialName("t_type")
    @Serializable(with = Er605StringSerializer::class)
    val type: String = "",
    @SerialName("t_proto")
    @Serializable(with = Er605StringSerializer::class)
    val proto: String = "",
    @SerialName("t_isup")
    @Serializable(with = Er605BoolSerializer::class)
    val isUp: Boolean = false,
    @Serializable(with = Er605StringSerializer::class)
    val ipaddr: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val netmask: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val gateway: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val dns1: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val dns2: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val macaddr: String = "",
)

@Serializable
data class WanNameEntry(
    @Serializable(with = Er605StringSerializer::class)
    val index: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val name: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val type: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val logical: String = "",
)

@Serializable
data class OnlineDetectionEntry(
    @SerialName("t_label")
    @Serializable(with = Er605StringSerializer::class)
    val label: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val interfaceName: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val state: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val mode: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val gateway: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val dns: String = "",
    @Serializable(with = Er605IntSerializer::class)
    val index: Int = 0,
)

@Serializable
data class SwitchPortState(
    @Serializable(with = Er605StringSerializer::class)
    val port: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val state: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val speed: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val duplex: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val flowcontrol: String = "off",
    @SerialName("phy_type")
    @Serializable(with = Er605StringSerializer::class)
    val phyType: String = "",
) {
    val isLinkUp: Boolean
        get() = state.lowercase() in setOf("up", "on", "connected", "link up", "1")
}

@Serializable
data class IfStatEntry(
    @SerialName("interface")
    @Serializable(with = Er605StringSerializer::class)
    val interfaceName: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val zone: String = "",
    @SerialName("rx_bps")
    @Serializable(with = Er605LongSerializer::class)
    val rxBps: Long = 0L,
    @SerialName("tx_bps")
    @Serializable(with = Er605LongSerializer::class)
    val txBps: Long = 0L,
    @SerialName("rx_pps")
    @Serializable(with = Er605LongSerializer::class)
    val rxPps: Long = 0L,
    @SerialName("tx_pps")
    @Serializable(with = Er605LongSerializer::class)
    val txPps: Long = 0L,
    @SerialName("rx_bytes")
    @Serializable(with = Er605LongSerializer::class)
    val rxBytes: Long = 0L,
    @SerialName("tx_bytes")
    @Serializable(with = Er605LongSerializer::class)
    val txBytes: Long = 0L,
    @SerialName("rx_pkts")
    @Serializable(with = Er605LongSerializer::class)
    val rxPkts: Long = 0L,
    @SerialName("tx_pkts")
    @Serializable(with = Er605LongSerializer::class)
    val txPkts: Long = 0L,
)

@Serializable
data class IpStatEntry(
    @Serializable(with = Er605StringSerializer::class)
    val addr: String = "",
    @SerialName("rx_bps")
    @Serializable(with = Er605LongSerializer::class)
    val rxBps: Long = 0L,
    @SerialName("tx_bps")
    @Serializable(with = Er605LongSerializer::class)
    val txBps: Long = 0L,
    @SerialName("rx_pps")
    @Serializable(with = Er605LongSerializer::class)
    val rxPps: Long = 0L,
    @SerialName("tx_pps")
    @Serializable(with = Er605LongSerializer::class)
    val txPps: Long = 0L,
    @SerialName("rx_bytes")
    @Serializable(with = Er605LongSerializer::class)
    val rxBytes: Long = 0L,
    @SerialName("tx_bytes")
    @Serializable(with = Er605LongSerializer::class)
    val txBytes: Long = 0L,
)

@Serializable
data class DhcpClient(
    @Serializable(with = Er605StringSerializer::class)
    val name: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val ipaddr: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val macaddr: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val leasetime: String = "",
    @SerialName("interface")
    @Serializable(with = Er605StringSerializer::class)
    val interfaceName: String = "",
)

@Serializable
data class ArpEntry(
    @Serializable(with = Er605StringSerializer::class)
    val ipaddr: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val mac: String = "",
    @SerialName("interface")
    @Serializable(with = Er605StringSerializer::class)
    val interfaceName: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val status: String = "",
)

@Serializable
data class DhcpReservation(
    @Serializable(with = Er605StringSerializer::class)
    val id: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val ip: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val mac: String = "",
    @SerialName("interface")
    @Serializable(with = Er605StringSerializer::class)
    val interfaceName: String = "LAN",
    @Serializable(with = Er605StringSerializer::class)
    val note: String = "",
    @Serializable(with = Er605BoolSerializer::class)
    val enable: Boolean = true,
    @SerialName("ip_bind")
    @Serializable(with = Er605BoolSerializer::class)
    val ipBind: Boolean = true,
)

@Serializable
data class MacFilterMode(
    @Serializable(with = Er605BoolSerializer::class)
    val enable: Boolean = false,
    @SerialName("filter_mode")
    @Serializable(with = Er605StringSerializer::class)
    val filterMode: String = "black",
    val interfaces: List<String> = emptyList(),
    @SerialName("host_mac")
    @Serializable(with = Er605StringSerializer::class)
    val hostMac: String = "",
)

@Serializable
data class MacFilterEntry(
    @Serializable(with = Er605StringSerializer::class)
    val name: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val mac: String = "",
)

/**
 * WireGuard interface info for UI display.
 * Intentionally excludes `private_key` from the UI model so secrets cannot leak into UI state/logs.
 */
@Serializable
data class WireGuardInterface(
    @SerialName(".name")
    @Serializable(with = Er605StringSerializer::class)
    val uciName: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val id: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val name: String = "",
    @Serializable(with = Er605BoolSerializer::class)
    val status: Boolean = false,
    @Serializable(with = Er605StringSerializer::class)
    val mtu: String = "1420",
    @SerialName("listen_port")
    @Serializable(with = Er605StringSerializer::class)
    val listenPort: String = "",
    @SerialName("local_ipaddr")
    @Serializable(with = Er605StringSerializer::class)
    val localIpaddr: String = "",
    @SerialName("public_key")
    @Serializable(with = Er605StringSerializer::class)
    val publicKey: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val rx: String = "0",
    @Serializable(with = Er605StringSerializer::class)
    val tx: String = "0",
    @SerialName("rx_packet")
    @Serializable(with = Er605StringSerializer::class)
    val rxPacket: String = "0",
    @SerialName("tx_packet")
    @Serializable(with = Er605StringSerializer::class)
    val txPacket: String = "0",
)

@Serializable
data class WireGuardPeer(
    @SerialName(".name")
    @Serializable(with = Er605StringSerializer::class)
    val uciName: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val id: String = "",
    @SerialName("interface")
    @Serializable(with = Er605StringSerializer::class)
    val interfaceId: String = "",
    @Serializable(with = Er605BoolSerializer::class)
    val status: Boolean = false,
    @SerialName("public_key")
    @Serializable(with = Er605StringSerializer::class)
    val publicKey: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val endpoint: String = "",
    @SerialName("endpoint_port")
    @Serializable(with = Er605StringSerializer::class)
    val endpointPort: String = "",
    @SerialName("allowed_address")
    @Serializable(with = Er605StringSerializer::class)
    val allowedAddress: String = "",
    @SerialName("alive_time")
    @Serializable(with = Er605StringSerializer::class)
    val aliveTime: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val comment: String = "",
    @Serializable(with = Er605LongSerializer::class)
    val rx: Long = 0L,
    @Serializable(with = Er605LongSerializer::class)
    val tx: Long = 0L,
    @SerialName("rx_packet")
    @Serializable(with = Er605LongSerializer::class)
    val rxPacket: Long = 0L,
    @SerialName("tx_packet")
    @Serializable(with = Er605LongSerializer::class)
    val txPacket: Long = 0L,
)

@Serializable
data class IpsecSaEntry(
    @Serializable(with = Er605StringSerializer::class)
    val name: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val spi: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val direction: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val tunnel: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val flows: String = "",
    @SerialName("encapsule_alg")
    @Serializable(with = Er605StringSerializer::class)
    val encapsuleAlg: String = "",
)

@Serializable
data class OpenVpnTunnelEntry(
    @Serializable(with = Er605StringSerializer::class)
    val name: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val bindif: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val localIp: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val remoteIp: String = "",
    @Serializable(with = Er605LongSerializer::class)
    val upbytes: Long = 0L,
    @Serializable(with = Er605LongSerializer::class)
    val downbytes: Long = 0L,
    @Serializable(with = Er605StringSerializer::class)
    val uptime: String = "",
)

@Serializable
data class LogEntry(
    @Serializable(with = Er605IntSerializer::class)
    val key: Int = 0,
    @Serializable(with = Er605StringSerializer::class)
    val time: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val type: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val level: String = "",
    @Serializable(with = Er605StringSerializer::class)
    val content: String = "",
)

data class LogPage(
    val entries: List<LogEntry>,
    val pageNum: Int,
    val pageSize: Int,
    val totalLogs: Int,
)

data class LineBackupRule(
    val masterLabels: List<String> = emptyList(),
    val slaveLabel: String = "",
    val mode: String = "",
    val submode: String = "",
    val enabled: Boolean = false,
)

data class MultiWanStatus(
    val loadBalanceGlobal: Boolean = false,
    val applicationOptimized: Boolean = false,
    val bandwidthBased: Boolean = false,
    val lineBackups: List<LineBackupRule> = emptyList(),
)

data class DeviceIdentity(
    val displayName: String,
    val mac: String = "",
    val source: String = "",
)

enum class DiagnosticType(val apiCode: String, val label: String) {
    PING("0", "Ping"),
    TRACEROUTE("1", "Traceroute"),
}

data class DiagnosticPollResult(
    val output: String,
    val finished: Boolean,
)

data class WanSummary(
    val wanId: Int,
    val label: String,
    val proto: String,
    val isUp: Boolean,
    val ipaddr: String,
    val netmask: String,
    val gateway: String,
    val dns1: String,
    val dns2: String,
    val macaddr: String,
    val onlineState: String?,
    val interfaceName: String = "",
    val onlineMode: String = "",
    val onlineTarget: String = "",
)

data class DashboardSnapshot(
    val firmware: FirmwareInfo,
    val uptimeSeconds: Long,
    val routerTime: String,
    val usage: SystemUsage,
    val wans: List<WanSummary>,
    val ports: List<SwitchPortState>,
    val multiWan: MultiWanStatus = MultiWanStatus(),
)

data class TrafficSnapshot(
    val ifStatEnabled: Boolean,
    val interfaces: List<IfStatEntry>,
    val ipStatEnabled: Boolean,
    val ipStats: List<IpStatEntry>,
    val deviceNamesByIp: Map<String, DeviceIdentity> = emptyMap(),
)

data class ClientsSnapshot(
    val dhcpClients: List<DhcpClient>,
    val arpEntries: List<ArpEntry>,
    val reservations: List<DhcpReservation>,
    val macFilterMode: MacFilterMode,
    val blockedMacs: List<MacFilterEntry>,
)

data class VpnSnapshot(
    val wireGuardInterfaces: List<WireGuardInterface>,
    val wireGuardPeers: List<WireGuardPeer>,
    val ipsecSas: List<IpsecSaEntry>,
    val openVpnTunnels: List<OpenVpnTunnelEntry>,
)
