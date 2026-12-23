package com.er605.monitor.data.repository

import com.er605.monitor.data.api.Er605ApiClient
import com.er605.monitor.data.model.ArpEntry
import com.er605.monitor.data.model.ClientsSnapshot
import com.er605.monitor.data.model.DashboardSnapshot
import com.er605.monitor.data.model.DeviceIdentity
import com.er605.monitor.data.model.DhcpClient
import com.er605.monitor.data.model.DhcpReservation
import com.er605.monitor.data.model.DiagnosticPollResult
import com.er605.monitor.data.model.DiagnosticType
import com.er605.monitor.data.model.LogPage
import com.er605.monitor.data.model.MultiWanStatus
import com.er605.monitor.data.model.TrafficSnapshot
import com.er605.monitor.data.model.VpnSnapshot

/**
 * Merges DHCP reservations, DHCP active leases, and ARP table into a fast IP -> DeviceIdentity map
 * so Traffic per-IP cards display human-friendly device names alongside IP and MAC.
 */
fun buildDeviceIdentityMap(
    dhcpClients: List<DhcpClient>,
    reservations: List<DhcpReservation>,
    arpEntries: List<ArpEntry>,
): Map<String, DeviceIdentity> {
    val result = linkedMapOf<String, DeviceIdentity>()

    fun cleanName(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.isBlank() || trimmed == "--" || trimmed == "*" || trimmed.equals("unknown", ignoreCase = true)) {
            ""
        } else {
            trimmed
        }
    }

    // 1. Lowest priority: ARP entries (gives MAC even for static IPs without DHCP)
    for (arp in arpEntries) {
        val ip = arp.ipaddr.trim()
        if (ip.isBlank()) continue
        result[ip] = DeviceIdentity(displayName = "", mac = arp.mac.trim(), source = "ARP")
    }

    // 2. Active DHCP leases (gives hostname + MAC)
    for (client in dhcpClients) {
        val ip = client.ipaddr.trim()
        if (ip.isBlank()) continue
        val prev = result[ip]
        val name = cleanName(client.name).ifBlank { prev?.displayName.orEmpty() }
        val mac = client.macaddr.trim().ifBlank { prev?.mac.orEmpty() }
        result[ip] = DeviceIdentity(displayName = name, mac = mac, source = "DHCP")
    }

    // 3. Highest priority: DHCP static reservation notes (user-defined friendly labels)
    for (res in reservations) {
        val ip = res.ip.trim()
        if (ip.isBlank()) continue
        val prev = result[ip]
        val note = cleanName(res.note).ifBlank { prev?.displayName.orEmpty() }
        val mac = res.mac.trim().ifBlank { prev?.mac.orEmpty() }
        result[ip] = DeviceIdentity(displayName = note, mac = mac, source = "Reservation")
    }

    return result
}

interface RouterRepository {
    val routerLabel: String

    suspend fun fetchDashboard(): DashboardSnapshot
    suspend fun fetchTraffic(): TrafficSnapshot
    suspend fun fetchClients(): ClientsSnapshot
    suspend fun fetchVpn(): VpnSnapshot
    suspend fun fetchLogs(pageNum: Int, pageSize: Int = 50): LogPage

    suspend fun startDiagnostic(
        type: DiagnosticType,
        target: String,
        iface: String,
        count: Int = 4,
        pktSize: Int = 64,
        maxTtl: Int = 20,
    ): DiagnosticPollResult

    suspend fun pollDiagnostic(
        type: DiagnosticType,
        target: String,
        iface: String,
    ): DiagnosticPollResult

    suspend fun stopDiagnostic()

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
    override val routerLabel: String
        get() = api.currentBaseUrl.removePrefix("https://").removePrefix("http://")

    override suspend fun fetchDashboard(): DashboardSnapshot {
        // Sequential/throttled fetches to respect ER605 single-threaded Lua CGI (§6 #9)
        val usage = api.getSystemUsage()
        val firmware = api.getFirmwareInfo()
        val time = api.getTimeSettings()
        val wans = api.getWanSummaries()
        val ports = api.getSwitchState()
        val multiWan = runCatching { api.getMultiWanStatus() }.getOrDefault(MultiWanStatus())
        return DashboardSnapshot(
            firmware = firmware,
            uptimeSeconds = time.run,
            routerTime = "${time.date} ${time.time}".trim(),
            usage = usage,
            wans = wans,
            ports = ports,
            multiWan = multiWan,
        )
    }

    override suspend fun fetchTraffic(): TrafficSnapshot {
        val ifEnabled = runCatching { api.getIfStatSwitch() }.getOrDefault(true)
        val ifStats = api.getIfStatList()
        val ipEnabled = runCatching { api.getIpStatsSetting() }.getOrDefault(true)
        val ipStats = api.getIpStatsList()
        val deviceNames = if (ipStats.isNotEmpty()) {
            val dhcp = runCatching { api.getDhcpClients() }.getOrDefault(emptyList())
            val reservations = runCatching { api.getDhcpReservations() }.getOrDefault(emptyList())
            val arp = runCatching { api.getArpList() }.getOrDefault(emptyList())
            buildDeviceIdentityMap(dhcp, reservations, arp)
        } else {
            emptyMap()
        }
        return TrafficSnapshot(
            ifStatEnabled = ifEnabled,
            interfaces = ifStats,
            ipStatEnabled = ipEnabled,
            ipStats = ipStats,
            deviceNamesByIp = deviceNames,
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

    override suspend fun startDiagnostic(
        type: DiagnosticType,
        target: String,
        iface: String,
        count: Int,
        pktSize: Int,
        maxTtl: Int,
    ): DiagnosticPollResult = api.startDiagnostic(type, target, iface, count, pktSize, maxTtl)

    override suspend fun pollDiagnostic(
        type: DiagnosticType,
        target: String,
        iface: String,
    ): DiagnosticPollResult = api.pollDiagnostic(type, target, iface)

    override suspend fun stopDiagnostic() = api.stopDiagnostic()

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
