package com.er605.monitor.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.DiagnosticType
import com.er605.monitor.data.model.WanSummary
import com.er605.monitor.ui.components.SegmentedBar
import com.er605.monitor.ui.theme.StatusRed

@Composable
fun DiagnosticDialog(
    wans: List<WanSummary>,
    isRunning: Boolean,
    output: String,
    errorMessage: String?,
    onStart: (type: DiagnosticType, target: String, iface: String) -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ifaceOptions = remember(wans) {
        buildList {
            wans.forEach { wan ->
                val value = wan.interfaceName.ifBlank { "WAN${wan.wanId}" }
                val label = if (wan.isUp) wan.label.ifBlank { value } else "${wan.label.ifBlank { value }} (DOWN)"
                add(value to label)
            }
            if (isEmpty()) {
                add("WAN1" to "WAN1")
            }
            add("LAN" to "LAN")
        }
    }

    val defaultIface = remember(wans, ifaceOptions) {
        wans.firstOrNull { it.isUp }?.let { it.interfaceName.ifBlank { "WAN${it.wanId}" } }
            ?: ifaceOptions.first().first
    }

    var selectedType by remember { mutableStateOf(DiagnosticType.PING) }
    var target by remember { mutableStateOf("1.1.1.1") }
    var selectedIface by remember(defaultIface) { mutableStateOf(defaultIface) }

    AlertDialog(
        onDismissRequest = {
            if (isRunning) onStop()
            onDismiss()
        },
        icon = {
            Icon(
                imageVector = Icons.Default.NetworkCheck,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Діагностика з ER605") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SegmentedBar(
                    labels = listOf("Ping", "Traceroute"),
                    selectedIndex = if (selectedType == DiagnosticType.PING) 0 else 1,
                    onSelect = { idx ->
                        if (!isRunning) {
                            selectedType = if (idx == 0) DiagnosticType.PING else DiagnosticType.TRACEROUTE
                        }
                    },
                )

                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("Хост або IP") },
                    placeholder = { Text("1.1.1.1 або google.com") },
                    singleLine = true,
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Quick target presets
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("1.1.1.1", "8.8.8.8", "google.com").forEach { preset ->
                        FilterChip(
                            selected = target.trim().equals(preset, ignoreCase = true),
                            enabled = !isRunning,
                            onClick = { target = preset },
                            label = { Text(preset, maxLines = 1) },
                        )
                    }
                }

                // Source WAN selector
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Інтерфейс виходу",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ifaceOptions.forEach { (value, label) ->
                            FilterChip(
                                selected = selectedIface == value,
                                enabled = !isRunning,
                                onClick = { selectedIface = value },
                                label = { Text(label, maxLines = 1) },
                            )
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // Monospace terminal output container
                val shape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 110.dp, max = 220.dp)
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    when {
                        output.isNotBlank() -> {
                            Text(
                                text = output,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        isRunning -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "Виконується ${selectedType.label} на ER605…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = "Оберіть хост та інтерфейс і натисніть «Запустити».",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isRunning) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRed),
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Зупинити")
                }
            } else {
                Button(
                    onClick = { onStart(selectedType, target.trim(), selectedIface) },
                    enabled = target.isNotBlank(),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Запустити")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (isRunning) onStop()
                    onDismiss()
                },
            ) {
                Text("Закрити")
            }
        },
    )
}
