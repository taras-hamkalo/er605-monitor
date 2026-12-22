package com.er605.monitor.ui

import java.util.Locale

object Formatters {

    fun formatUptime(seconds: Long): String {
        if (seconds <= 0L) return "—"
        val days = seconds / 86_400
        val hours = (seconds % 86_400) / 3_600
        val mins = (seconds % 3_600) / 60
        return buildString {
            if (days > 0) append("${days}д ")
            if (hours > 0 || days > 0) append("${hours}г ")
            append("${mins}хв")
        }.trim()
    }

    fun formatBps(bps: Long): String {
        val value = bps.coerceAtLeast(0L).toDouble()
        return when {
            value >= 1_000_000_000.0 -> String.format(Locale.US, "%.2f Gbps", value / 1_000_000_000.0)
            value >= 1_000_000.0 -> String.format(Locale.US, "%.2f Mbps", value / 1_000_000.0)
            value >= 1_000.0 -> String.format(Locale.US, "%.1f Kbps", value / 1_000.0)
            else -> "$bps bps"
        }
    }

    fun formatBytes(bytes: Long): String {
        val value = bytes.coerceAtLeast(0L).toDouble()
        return when {
            value >= 1_099_511_627_776.0 -> String.format(Locale.US, "%.2f TB", value / 1_099_511_627_776.0)
            value >= 1_073_741_824.0 -> String.format(Locale.US, "%.2f GB", value / 1_073_741_824.0)
            value >= 1_048_576.0 -> String.format(Locale.US, "%.1f MB", value / 1_048_576.0)
            value >= 1_024.0 -> String.format(Locale.US, "%.1f KB", value / 1_024.0)
            else -> "$bytes B"
        }
    }

    fun shortKey(key: String): String {
        if (key.length <= 16) return key
        return "${key.take(8)}…${key.takeLast(6)}"
    }

    fun formatClientName(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.isEmpty() || trimmed == "--" || trimmed == "-" || trimmed == "*") {
            "Пристрій без імені"
        } else {
            trimmed
        }
    }

    fun formatLeaseTime(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "--" || trimmed == "-") return "—"
        if (trimmed.equals("Permanent", ignoreCase = true)) return "Статичний"
        val parts = trimmed.split(':')
        if (parts.size == 3 && parts.all { it.toIntOrNull() != null }) {
            return parts.joinToString(":") { it.padStart(2, '0') }
        }
        return trimmed
    }
}
