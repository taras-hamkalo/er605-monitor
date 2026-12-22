package com.er605.monitor.data.repository

import com.er605.monitor.data.api.Er605ApiClient
import com.er605.monitor.data.model.ArpEntry
import com.er605.monitor.data.model.ClientsSnapshot
import com.er605.monitor.data.model.DashboardSnapshot
import com.er605.monitor.data.model.DhcpClient
import com.er605.monitor.data.model.DhcpReservation
import com.er605.monitor.data.model.FirmwareInfo
import com.er605.monitor.data.model.IfStatEntry
import com.er605.monitor.data.model.IpStatEntry
import com.er605.monitor.data.model.IpsecSaEntry
import com.er605.monitor.data.model.LogEntry
import com.er605.monitor.data.model.LogPage
import com.er605.monitor.data.model.MacFilterEntry
import com.er605.monitor.data.model.MacFilterMode
import com.er605.monitor.data.model.OpenVpnTunnelEntry
import com.er605.monitor.data.model.SwitchPortState
import com.er605.monitor.data.model.SystemUsage
import com.er605.monitor.data.model.TrafficSnapshot
import com.er605.monitor.data.model.VpnSnapshot
import com.er605.monitor.data.model.WanSummary
import com.er605.monitor.data.model.WireGuardInterface
import com.er605.monitor.data.model.WireGuardPeer
import kotlinx.coroutines.delay
import kotlin.random.Random

interface RouterRepository {
    val isDemoMode: Boolean
    val routerLabel: String

    suspend fun fetchDashboard(): DashboardSnapshot
    suspend fun fetchTraffic(): TrafficSnapshot
    suspend fun fetchClients(): ClientsSnapshot
    suspend fun fetchVpn(): VpnSnapshot
    suspend fun fetchLogs(pageNum: Int, pageSize: Int = 50): LogPage

    suspend fun connectWan(wanId: Int)
    suspend fun disconnectWan(wanId: Int)
    suspend fun setWireGuardPeerEnabled(peerId: String, enabled: Boolean)
    suspend fun setWireGuardInterfaceEnabled(interfaceId: String, enabled: Boolean)
    suspend fun addDhcpReservation(ip: String, mac: String, interfaceName: String, note: String)
    suspend fun setDhcpReservationEnabled(mac: String, enabled: Boolean)
    suspend fun deleteDhcpReservation(mac: String)
    suspend fun setMacFilterEnabled(enabled: Boolean, filterMode: String, interfaces: List<String>)
    suspend fun blockMacAddress(mac: String, deviceName: String)
    suspend fun unblockMacAddress(mac: String)
    suspend fun clearInterfaceStats()
    suspend fun clearIpStats()
    suspend fun rebootRouter()
    suspend fun logout()
}

class LiveRouterRepository(
    private val api: Er605ApiClient,
) : RouterRepository {
    override val isDemoMode: Boolean = false
    override val routerLabel: String
        get() = api.currentBaseUrl.removePrefix("https://").removePrefix("http://")

    override suspend fun fetchDashboard(): DashboardSnapshot {
        // Sequential/throttled fetches to respect ER605 single-threaded Lua CGI (§6 #9)
        val usage = api.getSystemUsage()
        val firmware = api.getFirmwareInfo()
        val time = api.getTimeSettings()
        val wans = api.getWanSummaries()
        val ports = api.getSwitchState()
        return DashboardSnapshot(
            firmware = firmware,
            uptimeSeconds = time.run,
            routerTime = "${time.date} ${time.time}".trim(),
            usage = usage,
            wans = wans,
            ports = ports,
        )
    }

    override suspend fun fetchTraffic(): TrafficSnapshot {
        val ifEnabled = runCatching { api.getIfStatSwitch() }.getOrDefault(true)
        val ifStats = api.getIfStatList()
        val ipEnabled = runCatching { api.getIpStatsSetting() }.getOrDefault(true)
        val ipStats = api.getIpStatsList()
        return TrafficSnapshot(
            ifStatEnabled = ifEnabled,
            interfaces = ifStats,
            ipStatEnabled = ipEnabled,
            ipStats = ipStats,
        )
    }

    override suspend fun fetchClients(): ClientsSnapshot {
        val dhcp = api.getDhcpClients()
        val arp = api.getArpList()
        val reservations = api.getDhcpReservations()
        val macMode = api.getMacFilterMode()
        val blocked = api.getMacFilterBlackList()
        return ClientsSnapshot(
            dhcpClients = dhcp,
            arpEntries = arp,
            reservations = reservations,
            macFilterMode = macMode,
            blockedMacs = blocked,
        )
    }

    override suspend fun fetchVpn(): VpnSnapshot {
        val wgIfaces = api.getWireGuardInterfaces()
        val wgPeers = api.getWireGuardPeers()
        val ipsec = api.getIpsecSa()
        val ovpn = api.getOpenVpnTunnels()
        return VpnSnapshot(
            wireGuardInterfaces = wgIfaces,
            wireGuardPeers = wgPeers,
            ipsecSas = ipsec,
            openVpnTunnels = ovpn,
        )
    }

    override suspend fun fetchLogs(pageNum: Int, pageSize: Int): LogPage =
        api.getLogs(pageNum = pageNum, pageSize = pageSize)

    override suspend fun connectWan(wanId: Int) = api.connectWan(wanId)
    override suspend fun disconnectWan(wanId: Int) = api.disconnectWan(wanId)
    override suspend fun setWireGuardPeerEnabled(peerId: String, enabled: Boolean) =
        api.setWireGuardPeerEnabled(peerId, enabled)
    override suspend fun setWireGuardInterfaceEnabled(interfaceId: String, enabled: Boolean) =
        api.setWireGuardInterfaceEnabled(interfaceId, enabled)
    override suspend fun addDhcpReservation(ip: String, mac: String, interfaceName: String, note: String) =
        api.addDhcpReservation(ip, mac, interfaceName, note)
    override suspend fun setDhcpReservationEnabled(mac: String, enabled: Boolean) =
        api.setDhcpReservationEnabled(mac, enabled)
    override suspend fun deleteDhcpReservation(mac: String) = api.deleteDhcpReservation(mac)
    override suspend fun setMacFilterEnabled(enabled: Boolean, filterMode: String, interfaces: List<String>) =
        api.setMacFilterEnabled(enabled, filterMode, interfaces)
    override suspend fun blockMacAddress(mac: String, deviceName: String) =
        api.blockMacAddress(mac, deviceName)
    override suspend fun unblockMacAddress(mac: String) = api.unblockMacAddress(mac)
    override suspend fun clearInterfaceStats() = api.clearInterfaceStats()
    override suspend fun clearIpStats() = api.clearIpStats()
    override suspend fun rebootRouter() = api.rebootRouter()
    override suspend fun logout() = api.logout()
}

/**
 * Stateful offline demo repository modeled on ER605 v2.20 (fw 2.3.1) so the user can test
 * all monitoring and control screens on Pixel 8a even away from the LAN.
 */
class DemoRouterRepository : RouterRepository {
    override val isDemoMode: Boolean = true
    override val routerLabel: String = "Demo ER605 v2.20"

    private var wan1Up = true
    private var wan2Up = true
    private var wgIfaceUp = true
    private var wgPeer1Up = true
    private var wgPeer2Up = false
    private var macFilterEnabled = false
    private var uptimeSec = 412_845L

    private val reservations = mutableListOf(
        DhcpReservation("1", "192.168.0.10", "3C-22-FB-11-4A-90", "LAN", "Pixel 8a", enable = true),
        DhcpReservation("2", "192.168.0.20", "D8-3A-DD-45-9C-01", "LAN", "Home NAS", enable = true),
    )

    private val blockedMacs = mutableListOf(
        MacFilterEntry("Old Tablet", "AA-BB-CC-11-22-33"),
    )

    private var ifStats = mutableListOf(
        IfStatEntry("WAN1", "WAN", 24_850_000, 4_120_000, 2140, 620, 48_201_445_920, 9_441_220_100),
        IfStatEntry("WAN2", "WAN", 128_000, 64_000, 18, 11, 1_120_550_200, 405_112_900),
        IfStatEntry("LAN", "LAN", 4_310_000, 24_620_000, 640, 2115, 9_801_120_400, 47_910_002_300),
    )

    private var ipStats = mutableListOf(
        IpStatEntry("192.168.0.10", 14_200_000, 1_850_000, 1180, 240, 18_420_110_000, 3_102_000_000),
        IpStatEntry("192.168.0.20", 8_900_000, 2_100_000, 810, 310, 22_910_550_000, 5_640_220_000),
        IpStatEntry("192.168.0.42", 1_450_000, 160_000, 140, 42, 4_110_000_000, 520_100_000),
    )

    private val demoLogs = (1..75).map { idx ->
        val level = when {
            idx % 13 == 0 -> "ERROR"
            idx % 5 == 0 -> "WARNING"
            else -> "INFO"
        }
        val module = listOf("DHCP", "WAN", "WireGuard", "SYSTEM", "ARP")[idx % 5]
        LogEntry(
            key = idx,
            time = "2026-12-22 11:${(59 - (idx % 59)).toString().padStart(2, '0')}:12",
            type = module,
            level = level,
            content = when (module) {
                "DHCP" -> "DHCPACK on 192.168.0.${10 + (idx % 40)} to 3C-22-FB-11-4A-90 via LAN"
                "WAN" -> "WAN1 online detection succeeded via 1.1.1.1"
                "WireGuard" -> "Handshake completed with peer wg0-mobile (185.203.11.42:51820)"
                "ARP" -> "ARP entry refreshed for 192.168.0.20"
                else -> "System status check OK (load 0.24)"
            },
        )
    }

    override suspend fun fetchDashboard(): DashboardSnapshot {
        delay(220)
        uptimeSec += 5
        val jitter = Random.nextInt(-3, 5)
        val c1 = (14 + jitter).coerceIn(2, 95).toDouble()
        val c2 = (11 + jitter).coerceIn(2, 95).toDouble()
        val c3 = (18 + jitter).coerceIn(2, 95).toDouble()
        val c4 = (9 + jitter).coerceIn(2, 95).toDouble()
        return DashboardSnapshot(
            firmware = FirmwareInfo(
                model = "ER605",
                hardwareVersion = "ER605 v2.20",
                firmwareVersion = "2.3.1 Build 20251015 Rel.78291",
                sn = "2245DEMO0605",
                rebootTime = 60,
            ),
            uptimeSeconds = uptimeSec,
            routerTime = "2026-12-22 11:35:00",
            usage = SystemUsage(
                coreUsage = linkedMapOf("core1" to c1, "core2" to c2, "core3" to c3, "core4" to c4),
                coreHistory = linkedMapOf(
                    "core1" to listOf(12.0, 15.0, 18.0, 14.0, 11.0, c1),
                    "core2" to listOf(9.0, 10.0, 13.0, 12.0, 10.0, c2),
                    "core3" to listOf(16.0, 21.0, 19.0, 17.0, 15.0, c3),
                    "core4" to listOf(7.0, 8.0, 11.0, 9.0, 8.0, c4),
                ),
                memUsagePercent = 37.0,
            ),
            wans = listOf(
                WanSummary(1, "WAN1", "dhcp", wan1Up, if (wan1Up) "93.170.42.18" else "0.0.0.0", "255.255.255.0", "93.170.42.1", "1.1.1.1", "8.8.8.8", "AC-84-C6-10-20-01", if (wan1Up) "up" else "down"),
                WanSummary(2, "WAN2 (Backup)", "dhcp", wan2Up, if (wan2Up) "10.144.8.12" else "0.0.0.0", "255.255.255.0", "10.144.8.1", "9.9.9.9", "", "AC-84-C6-10-20-02", if (wan2Up) "up" else "down"),
            ),
            ports = listOf(
                SwitchPortState("1", if (wan1Up) "up" else "down", "1000M", "Full", "off", "WAN"),
                SwitchPortState("2", if (wan2Up) "up" else "down", "1000M", "Full", "off", "WAN/LAN"),
                SwitchPortState("3", "up", "1000M", "Full", "off", "LAN"),
                SwitchPortState("4", "up", "1000M", "Full", "off", "LAN"),
                SwitchPortState("5", "down", "--", "--", "off", "LAN"),
            ),
        )
    }

    override suspend fun fetchTraffic(): TrafficSnapshot {
        delay(180)
        return TrafficSnapshot(
            ifStatEnabled = true,
            interfaces = ifStats.toList(),
            ipStatEnabled = true,
            ipStats = ipStats.toList(),
        )
    }

    override suspend fun fetchClients(): ClientsSnapshot {
        delay(180)
        return ClientsSnapshot(
            dhcpClients = listOf(
                DhcpClient("Pixel-8a", "192.168.0.10", "3C-22-FB-11-4A-90", "01:42:15", "LAN"),
                DhcpClient("home-nas", "192.168.0.20", "D8-3A-DD-45-9C-01", "Permanent", "LAN"),
                DhcpClient("MacBook-Pro", "192.168.0.42", "F0-18-98-61-2B-7E", "01:18:04", "LAN"),
                DhcpClient("LivingRoom-TV", "192.168.0.55", "74-AC-B9-33-19-88", "00:54:21", "LAN"),
            ),
            arpEntries = listOf(
                ArpEntry("192.168.0.10", "3C-22-FB-11-4A-90", "LAN", "1"),
                ArpEntry("192.168.0.20", "D8-3A-DD-45-9C-01", "LAN", "1"),
                ArpEntry("192.168.0.42", "F0-18-98-61-2B-7E", "LAN", "1"),
                ArpEntry("192.168.0.99", "B4-E6-2D-77-01-CC", "LAN", "0"),
            ),
            reservations = reservations.toList(),
            macFilterMode = MacFilterMode(
                enable = macFilterEnabled,
                filterMode = "black",
                interfaces = listOf("LAN"),
                hostMac = "3C-22-FB-11-4A-90",
            ),
            blockedMacs = blockedMacs.toList(),
        )
    }

    override suspend fun fetchVpn(): VpnSnapshot {
        delay(180)
        return VpnSnapshot(
            wireGuardInterfaces = listOf(
                WireGuardInterface(
                    uciName = "wg0",
                    id = "1",
                    name = "wg-home",
                    status = wgIfaceUp,
                    mtu = "1420",
                    listenPort = "51820",
                    localIpaddr = "10.66.66.1/24",
                    publicKey = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=",
                    rx = "1.42 GB",
                    tx = "482 MB",
                    rxPacket = "1420881",
                    txPacket = "691204",
                ),
            ),
            wireGuardPeers = listOf(
                WireGuardPeer(
                    uciName = "peer1",
                    id = "1",
                    interfaceId = "1",
                    status = wgPeer1Up,
                    publicKey = "HIgo9xNzJMWLKAShlf8/8f2bS7k2n3mN1pQ8vR4w0TY=",
                    endpoint = "185.203.11.42",
                    endpointPort = "51820",
                    allowedAddress = "10.66.66.2/32",
                    aliveTime = "25",
                    comment = "Pixel 8a Mobile",
                    rx = 612_450_000,
                    tx = 194_120_000,
                    rxPacket = 540_221,
                    txPacket = 231_900,
                ),
                WireGuardPeer(
                    uciName = "peer2",
                    id = "2",
                    interfaceId = "1",
                    status = wgPeer2Up,
                    publicKey = "mN92kLpQ8vR4w0TYxTIBA5rboUvnH4htodjb6e697Qj=",
                    endpoint = "91.200.14.9",
                    endpointPort = "51820",
                    allowedAddress = "10.66.66.3/32",
                    aliveTime = "25",
                    comment = "Office Backup",
                    rx = 42_100_000,
                    tx = 18_400_000,
                    rxPacket = 31_200,
                    txPacket = 14_880,
                ),
            ),
            ipsecSas = emptyList(),
            openVpnTunnels = emptyList(),
        )
    }

    override suspend fun fetchLogs(pageNum: Int, pageSize: Int): LogPage {
        delay(150)
        val from = ((pageNum - 1) * pageSize).coerceAtLeast(0)
        val to = (from + pageSize).coerceAtMost(demoLogs.size)
        val slice = if (from < demoLogs.size) demoLogs.subList(from, to) else emptyList()
        return LogPage(slice, pageNum, pageSize, demoLogs.size)
    }

    override suspend fun connectWan(wanId: Int) {
        delay(250)
        if (wanId == 1) wan1Up = true else wan2Up = true
    }

    override suspend fun disconnectWan(wanId: Int) {
        delay(250)
        if (wanId == 1) wan1Up = false else wan2Up = false
    }

    override suspend fun setWireGuardPeerEnabled(peerId: String, enabled: Boolean) {
        delay(220)
        if (peerId == "1") wgPeer1Up = enabled else wgPeer2Up = enabled
    }

    override suspend fun setWireGuardInterfaceEnabled(interfaceId: String, enabled: Boolean) {
        delay(220)
        wgIfaceUp = enabled
    }

    override suspend fun addDhcpReservation(ip: String, mac: String, interfaceName: String, note: String) {
        delay(220)
        val norm = Er605ApiClient.normalizeMac(mac)
        reservations.removeAll { Er605ApiClient.normalizeMac(it.mac) == norm }
        reservations.add(
            DhcpReservation(
                id = (reservations.size + 1).toString(),
                ip = ip,
                mac = norm,
                interfaceName = interfaceName,
                note = note,
                enable = true,
            )
        )
    }

    override suspend fun setDhcpReservationEnabled(mac: String, enabled: Boolean) {
        delay(200)
        val norm = Er605ApiClient.normalizeMac(mac)
        val idx = reservations.indexOfFirst { Er605ApiClient.normalizeMac(it.mac) == norm }
        if (idx >= 0) reservations[idx] = reservations[idx].copy(enable = enabled)
    }

    override suspend fun deleteDhcpReservation(mac: String) {
        delay(200)
        val norm = Er605ApiClient.normalizeMac(mac)
        reservations.removeAll { Er605ApiClient.normalizeMac(it.mac) == norm }
    }

    override suspend fun setMacFilterEnabled(enabled: Boolean, filterMode: String, interfaces: List<String>) {
        delay(200)
        macFilterEnabled = enabled
    }

    override suspend fun blockMacAddress(mac: String, deviceName: String) {
        delay(200)
        val norm = Er605ApiClient.normalizeMac(mac)
        if (blockedMacs.none { Er605ApiClient.normalizeMac(it.mac) == norm }) {
            blockedMacs.add(MacFilterEntry(deviceName.ifBlank { norm }, norm))
        }
    }

    override suspend fun unblockMacAddress(mac: String) {
        delay(200)
        val norm = Er605ApiClient.normalizeMac(mac)
        blockedMacs.removeAll { Er605ApiClient.normalizeMac(it.mac) == norm }
    }

    override suspend fun clearInterfaceStats() {
        delay(200)
        ifStats = ifStats.map { it.copy(rxBytes = 0, txBytes = 0, rxPkts = 0, txPkts = 0) }.toMutableList()
    }

    override suspend fun clearIpStats() {
        delay(200)
        ipStats = ipStats.map { it.copy(rxBytes = 0, txBytes = 0) }.toMutableList()
    }

    override suspend fun rebootRouter() {
        delay(400)
        uptimeSec = 0L
    }

    override suspend fun logout() {
        delay(100)
    }
}
