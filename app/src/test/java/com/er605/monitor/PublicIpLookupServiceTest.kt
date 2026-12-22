package com.er605.monitor

import com.er605.monitor.data.network.PublicIpLookupService
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicIpLookupServiceTest {

    @Test
    fun primaryIpWhoIsParsesIspAsnAndLocation() = runBlocking {
        val primary = MockWebServer()
        val fallback = MockWebServer()
        primary.start()
        fallback.start()
        try {
            primary.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "ip": "185.209.42.118",
                          "success": true,
                          "country_code": "UA",
                          "city": "Lviv",
                          "connection": {
                            "asn": 15895,
                            "org": "Kyivstar PJSC",
                            "isp": "Kyivstar PJSC"
                          }
                        }
                        """.trimIndent()
                    )
            )

            val service = PublicIpLookupService(
                ipWhoIsBaseUrl = primary.url("/").toString(),
                ipInfoBaseUrl = fallback.url("/").toString(),
            )
            val info = service.fetchCurrentExitIp()

            assertEquals("185.209.42.118", info.ip)
            assertEquals("Kyivstar PJSC", info.isp)
            assertEquals("AS15895", info.asn)
            assertEquals("UA · Lviv", info.displayLocation)
            assertEquals("Kyivstar PJSC · AS15895", info.displayProviderWithAsn)
            assertEquals(1, primary.requestCount)
            assertEquals(0, fallback.requestCount)
        } finally {
            primary.shutdown()
            fallback.shutdown()
        }
    }

    @Test
    fun fallsBackToIpInfoWhenPrimaryFails() = runBlocking {
        val primary = MockWebServer()
        val fallback = MockWebServer()
        primary.start()
        fallback.start()
        try {
            primary.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
            fallback.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "ip": "98.97.144.61",
                          "city": "Warsaw",
                          "country": "PL",
                          "org": "AS14593 Space Exploration Technologies Corporation"
                        }
                        """.trimIndent()
                    )
            )

            val service = PublicIpLookupService(
                ipWhoIsBaseUrl = primary.url("/").toString(),
                ipInfoBaseUrl = fallback.url("/").toString(),
            )
            val info = service.fetchCurrentExitIp()

            assertEquals("98.97.144.61", info.ip)
            assertEquals("Space Exploration Technologies Corporation", info.isp)
            assertEquals("AS14593", info.asn)
            assertEquals("PL · Warsaw", info.displayLocation)
            assertEquals("ipinfo.io", info.source)
            assertEquals(1, primary.requestCount)
            assertEquals(1, fallback.requestCount)
        } finally {
            primary.shutdown()
            fallback.shutdown()
        }
    }

    @Test
    fun cachesPublicWanIpLookupsAndSkipsPrivateOrCgnatIps() = runBlocking {
        val primary = MockWebServer()
        val fallback = MockWebServer()
        primary.start()
        fallback.start()
        try {
            primary.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "ip": "91.202.128.10",
                          "success": true,
                          "country_code": "UA",
                          "city": "Kyiv",
                          "connection": { "asn": 15895, "isp": "Kyivstar" }
                        }
                        """.trimIndent()
                    )
            )

            val service = PublicIpLookupService(
                ipWhoIsBaseUrl = primary.url("/").toString(),
                ipInfoBaseUrl = fallback.url("/").toString(),
            )

            // Private & CGNAT IPs must return null with 0 network calls
            assertNull(service.lookupPublicIpCached("192.168.68.1"))
            assertNull(service.lookupPublicIpCached("10.0.0.5"))
            assertNull(service.lookupPublicIpCached("100.64.18.42"))
            assertEquals(0, primary.requestCount)

            // Public IP is fetched once, then served from cache
            val first = service.lookupPublicIpCached("91.202.128.10")
            val second = service.lookupPublicIpCached("91.202.128.10")
            assertNotNull(first)
            assertEquals("Kyivstar", first?.isp)
            assertEquals(first, second)
            assertEquals(1, primary.requestCount)
        } finally {
            primary.shutdown()
            fallback.shutdown()
        }
    }

    @Test
    fun ipv4ClassificationIdentifiesPublicAndCgnatCorrectly() {
        assertTrue(PublicIpLookupService.isPublicIpv4("185.209.42.118"))
        assertTrue(PublicIpLookupService.isPublicIpv4("1.1.1.1"))
        assertFalse(PublicIpLookupService.isPublicIpv4("192.168.68.1"))
        assertFalse(PublicIpLookupService.isPublicIpv4("10.20.30.40"))
        assertFalse(PublicIpLookupService.isPublicIpv4("172.16.0.1"))
        assertFalse(PublicIpLookupService.isPublicIpv4("100.64.18.42"))
        assertFalse(PublicIpLookupService.isPublicIpv4("127.0.0.1"))
        assertFalse(PublicIpLookupService.isPublicIpv4("not-an-ip"))

        assertTrue(PublicIpLookupService.isCgnatIpv4("100.64.0.1"))
        assertTrue(PublicIpLookupService.isCgnatIpv4("100.127.255.254"))
        assertFalse(PublicIpLookupService.isCgnatIpv4("100.128.0.1"))
        assertFalse(PublicIpLookupService.isCgnatIpv4("185.209.42.118"))
    }
}
