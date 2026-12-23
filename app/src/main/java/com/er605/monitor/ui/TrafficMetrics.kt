package com.er605.monitor.ui

import com.er605.monitor.data.model.IfStatEntry
import java.util.Locale
import kotlin.math.ceil

data class SpeedSample(
    val rxBps: Long,
    val txBps: Long,
)

object TrafficMetrics {

    const val ALL_WAN_KEY = "ALL_WAN"
    const val DEFAULT_AUTO_REFRESH_SEC = 3
    const val MAX_SPEED_SAMPLES = 30

    fun interfaceKey(stat: IfStatEntry): String =
        stat.zone.trim().ifBlank { stat.interfaceName.trim() }.uppercase(Locale.US)

    fun isWanInterface(stat: IfStatEntry): Boolean =
        stat.zone.startsWith("WAN", ignoreCase = true) ||
            stat.interfaceName.startsWith("WAN", ignoreCase = true)

    /**
     * ER605 `ifstat?form=list` frequently returns `rx_bps = 0` / `tx_bps = 0` on single polls
     * even while cumulative `rx_bytes` / `tx_bytes` are advancing. When router-reported rates are
     * zero and byte counters increased between two nearby samples, derive instantaneous bps/pps
     * from `deltaBytes / deltaTime`.
     */
    fun enrichWithDeltaFallback(
        current: List<IfStatEntry>,
        previousByKey: Map<String, IfStatEntry>,
        deltaMs: Long,
    ): List<IfStatEntry> {
        if (previousByKey.isEmpty() || deltaMs !in 500L..60_000L) return current
        return current.map { stat ->
            val prev = previousByKey[interfaceKey(stat)] ?: return@map stat
            val rxBps = if (stat.rxBps > 0L) stat.rxBps else computeDeltaBps(prev.rxBytes, stat.rxBytes, deltaMs)
            val txBps = if (stat.txBps > 0L) stat.txBps else computeDeltaBps(prev.txBytes, stat.txBytes, deltaMs)
            val rxPps = if (stat.rxPps > 0L) stat.rxPps else computeDeltaPps(prev.rxPkts, stat.rxPkts, deltaMs)
            val txPps = if (stat.txPps > 0L) stat.txPps else computeDeltaPps(prev.txPkts, stat.txPkts, deltaMs)
            stat.copy(
                rxBps = rxBps,
                txBps = txBps,
                rxPps = rxPps,
                txPps = txPps,
            )
        }
    }

    internal fun computeDeltaBps(prevBytes: Long, currBytes: Long, deltaMs: Long): Long {
        if (currBytes <= prevBytes || deltaMs <= 0L) return 0L
        val deltaBytes = (currBytes - prevBytes).toDouble()
        return ((deltaBytes * 8.0 * 1000.0) / deltaMs.toDouble()).toLong().coerceAtLeast(0L)
    }

    internal fun computeDeltaPps(prevPkts: Long, currPkts: Long, deltaMs: Long): Long {
        if (currPkts <= prevPkts || deltaMs <= 0L) return 0L
        val deltaPkts = (currPkts - prevPkts).toDouble()
        return ((deltaPkts * 1000.0) / deltaMs.toDouble()).toLong().coerceAtLeast(0L)
    }

    fun appendSpeedHistory(
        existing: Map<String, List<SpeedSample>>,
        interfaces: List<IfStatEntry>,
        maxSamples: Int = MAX_SPEED_SAMPLES,
    ): Map<String, List<SpeedSample>> {
        if (interfaces.isEmpty()) return existing
        val updated = existing.toMutableMap()
        val keep = (maxSamples - 1).coerceAtLeast(1)

        for (stat in interfaces) {
            val key = interfaceKey(stat)
            if (key.isBlank()) continue
            val sample = SpeedSample(
                rxBps = stat.rxBps.coerceAtLeast(0L),
                txBps = stat.txBps.coerceAtLeast(0L),
            )
            updated[key] = updated[key].orEmpty().takeLast(keep) + sample
        }

        val wanSource = interfaces.filter(::isWanInterface).ifEmpty { interfaces }
        val wanSample = SpeedSample(
            rxBps = wanSource.sumOf { it.rxBps.coerceAtLeast(0L) },
            txBps = wanSource.sumOf { it.txBps.coerceAtLeast(0L) },
        )
        updated[ALL_WAN_KEY] = updated[ALL_WAN_KEY].orEmpty().takeLast(keep) + wanSample

        return updated
    }

    /**
     * Picks a clean Y-axis ceiling so chart labels stay readable and stable.
     */
    fun niceAxisMaxBps(peakBps: Long): Long {
        val safePeak = peakBps.coerceAtLeast(0L)
        if (safePeak <= 100_000L) return 100_000L
        val steps = longArrayOf(
            250_000L,
            500_000L,
            1_000_000L,
            2_000_000L,
            5_000_000L,
            10_000_000L,
            20_000_000L,
            50_000_000L,
            100_000_000L,
            200_000_000L,
            500_000_000L,
            1_000_000_000L,
            2_000_000_000L,
            5_000_000_000L,
            10_000_000_000L,
        )
        for (step in steps) {
            if (safePeak <= step) return step
        }
        val gbSteps = ceil(safePeak.toDouble() / 1_000_000_000.0).toLong()
        return gbSteps * 1_000_000_000L
    }

    fun formatCompactAxisBps(bps: Long): String {
        val value = bps.coerceAtLeast(0L)
        return when {
            value == 0L -> "0"
            value >= 1_000_000_000L -> {
                val g = value / 1_000_000_000.0
                if (g % 1.0 == 0.0) "${g.toLong()}G" else String.format(Locale.US, "%.1fG", g)
            }
            value >= 1_000_000L -> {
                val m = value / 1_000_000.0
                if (m % 1.0 == 0.0) "${m.toLong()}M" else String.format(Locale.US, "%.1fM", m)
            }
            value >= 1_000L -> "${value / 1_000L}K"
            else -> "${value}b"
        }
    }
}
