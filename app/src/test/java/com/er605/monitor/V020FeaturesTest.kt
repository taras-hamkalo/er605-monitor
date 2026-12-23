package com.er605.monitor

import com.er605.monitor.data.api.Er605Json
import com.er605.monitor.data.api.sanitizeJsonControlChars
import com.er605.monitor.data.api.tryExtractDiagnosticEnvelope
import com.er605.monitor.data.model.ArpEntry
import com.er605.monitor.data.model.DhcpClient
import com.er605.monitor.data.model.DhcpReservation
import com.er605.monitor.data.model.Er605Envelope
import com.er605.monitor.data.monitor.FailoverDetector
import com.er605.monitor.data.monitor.ProviderBaseline
import com.er605.monitor.data.network.PublicIpInfo
import com.er605.monitor.data.repository.buildDeviceIdentityMap
import com.er605.monitor.ui.MainViewModel
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V020FeaturesTest {

    @Test
    fun sanitizeJsonControlCharsDecodesRawNewlinesInDiagnosticOutput() {
        val rawLuaJson = "{ \"id\":1, \"result\":{ \"type\":\"1\", \"ipaddr\":\"yahoo.com\", \"iface\":\"WAN2\", \"my_result\":\"traceroute to yahoo.com (98.137.11.163), 20 hops max\n 1\t100.76.255.255  1.8 ms\r\n 2\t185.209.40.1  4.2 ms\\\n\", \"finish\":\"1\", }, \"error_code\":\"0\" }"
        val sanitized = sanitizeJsonControlChars(rawLuaJson)
        val env = Er605Json.decodeFromString(Er605Envelope.serializer(), sanitized)

        assertEquals("0", env.errorCode)
        val myResult = env.result?.jsonObject?.get("my_result")?.jsonPrimitive?.contentOrNull.orEmpty()
        assertTrue(myResult.contains("traceroute to yahoo.com"))
        assertTrue(myResult.contains("100.76.255.255"))
        assertTrue(myResult.contains("\n"))
    }

    @Test
    fun tryExtractDiagnosticEnvelopeHandlesSeverelyMalformedDiagnosticJson() {
        val broken = """{ "id":1, "result":{ "type":"1", "ipaddr":"yahoo.com", "iface":"WAN1", "my_result":"traceroute to yahoo.com (98.137.11.164), 20 hops max\u000a 1  "gw" 100.65.0.1 1.2 ms\u000a 2  * * *", "finish":"0" }, "error_code":"0" }"""
        val env = tryExtractDiagnosticEnvelope(broken)
        assertNotNull(env)
        assertEquals("0", env?.errorCode)
        val output = env?.result?.jsonObject?.get("my_result")?.jsonPrimitive?.contentOrNull.orEmpty()
        assertTrue(output.contains("traceroute to yahoo.com"))
        assertTrue(output.contains("100.65.0.1"))
        assertTrue(output.contains("\n 1"))
        assertTrue(!output.contains("\\u000a"))
        assertEquals("0", env?.result?.jsonObject?.get("finish")?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun mergeDiagnosticOutputHandlesCumulativeAndIncrementalChunks() {
        // Incremental chunks get appended
        val first = MainViewModel.mergeDiagnosticOutput("", "PING 8.8.8.8: 64 data bytes\n")
        assertEquals("PING 8.8.8.8: 64 data bytes", first)

        val second = MainViewModel.mergeDiagnosticOutput(first, "64 bytes from 8.8.8.8: seq=0 time=11.4 ms")
        assertEquals("PING 8.8.8.8: 64 data bytes\n64 bytes from 8.8.8.8: seq=0 time=11.4 ms", second)

        // Cumulative buffer replaces cleanly without duplication
        val fullBuffer = "PING 8.8.8.8: 64 data bytes\n64 bytes from 8.8.8.8: seq=0 time=11.4 ms\n64 bytes from 8.8.8.8: seq=1 time=10.8 ms"
        val merged = MainViewModel.mergeDiagnosticOutput(second, fullBuffer)
        assertEquals(fullBuffer, merged)

        // Duplicate trailing poll is ignored
        assertEquals(merged, MainViewModel.mergeDiagnosticOutput(merged, "64 bytes from 8.8.8.8: seq=1 time=10.8 ms"))
    }

    @Test
    fun failoverDetectorIgnoresFirstObservationAndSameProviderIpRenewal() {
        val current = PublicIpInfo(
            ip = "185.209.42.200",
            isp = "Kyivstar PJSC",
            asn = "AS15895",
            countryCode = "UA",
            city = "Lviv",
        )
        // First observation (no baseline) must not trigger alert
        assertNull(FailoverDetector.detectProviderChange(null, current))

        // DHCP IP change within same ASN must not trigger alert
        val sameAsnBaseline = ProviderBaseline(
            isp = "Kyivstar PJSC",
            asn = "AS15895",
            ip = "185.209.42.118",
        )
        assertNull(FailoverDetector.detectProviderChange(sameAsnBaseline, current))
    }

    @Test
    fun failoverDetectorFiresWhenAsnOrIspChanges() {
        val prev = ProviderBaseline(
            isp = "Kyivstar PJSC",
            asn = "AS15895",
            ip = "185.209.42.118",
        )
        val starlink = PublicIpInfo(
            ip = "98.97.144.61",
            isp = "SpaceX Starlink",
            asn = "AS14593",
            countryCode = "PL",
            city = "Warsaw",
        )

        val event = FailoverDetector.detectProviderChange(prev, starlink)
        assertNotNull(event)
        assertEquals("Kyivstar PJSC · AS15895", event?.previousProvider)
        assertEquals("SpaceX Starlink · AS14593", event?.currentProvider)
        assertEquals("98.97.144.61", event?.currentIp)
        assertEquals("PL · Warsaw", event?.location)
    }

    @Test
    fun deviceIdentityMapPrioritizesReservationNotesThenDhcpThenArp() {
        val arp = listOf(
            ArpEntry("192.168.68.10", "3C-22-FB-11-4A-90", "LAN", "1"),
            ArpEntry("192.168.68.99", "B4-E6-2D-77-01-CC", "LAN", "1"),
        )
        val dhcp = listOf(
            DhcpClient("Pixel-8a", "192.168.68.10", "3C-22-FB-11-4A-90", "01:20:00", "LAN"),
            DhcpClient("--", "192.168.68.20", "D8-3A-DD-45-9C-01", "01:00:00", "LAN"),
            DhcpClient("MacBook-Pro", "192.168.68.42", "F0-18-98-61-2B-7E", "00:45:00", "LAN"),
        )
        val reservations = listOf(
            DhcpReservation("1", "192.168.68.10", "3C-22-FB-11-4A-90", "LAN", "My Pixel", enable = true),
            DhcpReservation("2", "192.168.68.20", "D8-3A-DD-45-9C-01", "LAN", "Home NAS", enable = true),
        )

        val map = buildDeviceIdentityMap(dhcp, reservations, arp)

        // Reservation note wins over DHCP hostname
        assertEquals("My Pixel", map["192.168.68.10"]?.displayName)
        assertEquals("Reservation", map["192.168.68.10"]?.source)

        // Reservation note replaces "--" placeholder from DHCP
        assertEquals("Home NAS", map["192.168.68.20"]?.displayName)
        assertEquals("D8-3A-DD-45-9C-01", map["192.168.68.20"]?.mac)

        // DHCP hostname used when no reservation exists
        assertEquals("MacBook-Pro", map["192.168.68.42"]?.displayName)
        assertEquals("DHCP", map["192.168.68.42"]?.source)

        // ARP-only device keeps empty displayName and valid MAC
        assertEquals("", map["192.168.68.99"]?.displayName)
        assertEquals("B4-E6-2D-77-01-CC", map["192.168.68.99"]?.mac)
    }
}
