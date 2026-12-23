package com.er605.monitor.ui

import com.er605.monitor.data.model.IfStatEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficMetricsTest {

    @Test
    fun `enrichWithDeltaFallback computes bps and pps when router reports zero`() {
        val prev = mapOf(
            "WAN1" to IfStatEntry(
                interfaceName = "WAN1",
                zone = "WAN1",
                rxBps = 0L,
                txBps = 0L,
                rxBytes = 1_000_000L,
                txBytes = 500_000L,
                rxPkts = 1_000L,
                txPkts = 500L,
            ),
        )
        // +500_000 bytes RX and +100_000 bytes TX over 4000ms => 1_000_000 bps RX, 200_000 bps TX
        val curr = listOf(
            IfStatEntry(
                interfaceName = "WAN1",
                zone = "WAN1",
                rxBps = 0L,
                txBps = 0L,
                rxBytes = 1_500_000L,
                txBytes = 600_000L,
                rxPkts = 1_400L,
                txPkts = 600L,
            ),
        )

        val enriched = TrafficMetrics.enrichWithDeltaFallback(curr, prev, deltaMs = 4_000L)
        assertEquals(1_000_000L, enriched.first().rxBps)
        assertEquals(200_000L, enriched.first().txBps)
        assertEquals(100L, enriched.first().rxPps)
        assertEquals(25L, enriched.first().txPps)
    }

    @Test
    fun `enrichWithDeltaFallback preserves non-zero router rates and ignores counter resets`() {
        val prev = mapOf(
            "WAN1" to IfStatEntry(
                interfaceName = "WAN1",
                zone = "WAN1",
                rxBytes = 5_000_000L,
                txBytes = 2_000_000L,
            ),
        )
        // Router reports real rxBps=4_500_000, while txBytes dropped (counter cleared)
        val curr = listOf(
            IfStatEntry(
                interfaceName = "WAN1",
                zone = "WAN1",
                rxBps = 4_500_000L,
                txBps = 0L,
                rxBytes = 5_100_000L,
                txBytes = 10_000L,
            ),
        )

        val enriched = TrafficMetrics.enrichWithDeltaFallback(curr, prev, deltaMs = 3_000L)
        assertEquals(4_500_000L, enriched.first().rxBps)
        assertEquals(0L, enriched.first().txBps)
    }

    @Test
    fun `enrichWithDeltaFallback skips stale deltas over 60 seconds`() {
        val prev = mapOf(
            "WAN1" to IfStatEntry(interfaceName = "WAN1", zone = "WAN1", rxBytes = 1_000L),
        )
        val curr = listOf(
            IfStatEntry(interfaceName = "WAN1", zone = "WAN1", rxBps = 0L, rxBytes = 10_000_000L),
        )

        val enriched = TrafficMetrics.enrichWithDeltaFallback(curr, prev, deltaMs = 120_000L)
        assertEquals(0L, enriched.first().rxBps)
    }

    @Test
    fun `appendSpeedHistory aggregates ALL_WAN and respects maxSamples`() {
        var history = emptyMap<String, List<SpeedSample>>()
        repeat(5) { step ->
            val ifaces = listOf(
                IfStatEntry(interfaceName = "WAN1", zone = "WAN1", rxBps = 1_000L * (step + 1), txBps = 500L),
                IfStatEntry(interfaceName = "WAN/LAN2", zone = "WAN2", rxBps = 200L, txBps = 100L),
                IfStatEntry(interfaceName = "LAN", zone = "LAN1", rxBps = 9_999L, txBps = 8_888L),
            )
            history = TrafficMetrics.appendSpeedHistory(history, ifaces, maxSamples = 3)
        }

        assertEquals(3, history["WAN1"]?.size)
        assertEquals(3, history["WAN2"]?.size)
        assertEquals(3, history["LAN1"]?.size)
        assertEquals(3, history[TrafficMetrics.ALL_WAN_KEY]?.size)
        // Last sample for ALL_WAN should sum WAN1 (5000/500) + WAN2 (200/100) = 5200/600 (excluding LAN)
        assertEquals(SpeedSample(5_200L, 600L), history[TrafficMetrics.ALL_WAN_KEY]?.last())
    }

    @Test
    fun `niceAxisMaxBps and formatCompactAxisBps produce clean chart labels`() {
        assertEquals(100_000L, TrafficMetrics.niceAxisMaxBps(0L))
        assertEquals(1_000_000L, TrafficMetrics.niceAxisMaxBps(850_000L))
        assertEquals(50_000_000L, TrafficMetrics.niceAxisMaxBps(37_400_000L))
        assertTrue(TrafficMetrics.niceAxisMaxBps(1_500_000_000L) >= 1_500_000_000L)

        assertEquals("0", TrafficMetrics.formatCompactAxisBps(0L))
        assertEquals("500K", TrafficMetrics.formatCompactAxisBps(500_000L))
        assertEquals("50M", TrafficMetrics.formatCompactAxisBps(50_000_000L))
        assertEquals("1.5G", TrafficMetrics.formatCompactAxisBps(1_500_000_000L))
    }
}
