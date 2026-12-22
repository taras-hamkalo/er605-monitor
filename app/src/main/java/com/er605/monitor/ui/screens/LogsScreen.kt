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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.er605.monitor.data.model.LogPage
import com.er605.monitor.ui.components.Er605Card
import com.er605.monitor.ui.components.SegmentedBar
import com.er605.monitor.ui.components.StatusChip
import com.er605.monitor.ui.theme.StatusAmber
import com.er605.monitor.ui.theme.StatusBlue
import com.er605.monitor.ui.theme.StatusRed
import kotlin.math.ceil

@Composable
fun LogsScreen(
    logPage: LogPage?,
    isLoading: Boolean,
    onLoadPage: (Int) -> Unit,
) {
    val levelCodes = listOf("ALL", "ERROR", "WARNING", "INFO")
    var levelIdx by remember { mutableStateOf(0) }
    var search by remember { mutableStateOf("") }

    if (logPage == null && isLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val levelFilter = levelCodes[levelIdx]
    val entries = logPage?.entries.orEmpty()
    val filtered = entries.filter { entry ->
        val matchesLevel = levelFilter == "ALL" || entry.level.equals(levelFilter, ignoreCase = true)
        val q = search.trim().lowercase()
        val matchesQuery = q.isEmpty() ||
            entry.content.lowercase().contains(q) ||
            entry.type.lowercase().contains(q) ||
            entry.time.lowercase().contains(q)
        matchesLevel && matchesQuery
    }

    val currentPage = logPage?.pageNum ?: 1
    val pageSize = (logPage?.pageSize ?: 50).coerceAtLeast(1)
    val totalLogs = logPage?.totalLogs ?: entries.size
    val totalPages = ceil(totalLogs.toDouble() / pageSize.toDouble()).toInt().coerceAtLeast(1)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Фільтр записів на сторінці", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (search.isNotEmpty()) {
                    IconButton(onClick = { search = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Очистити")
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))

        SegmentedBar(
            labels = listOf("Усі", "Error", "Warn", "Info"),
            selectedIndex = levelIdx,
            onSelect = { levelIdx = it },
        )

        // Pagination bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Записів: $totalLogs · Стор. $currentPage / $totalPages",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { onLoadPage(currentPage - 1) },
                    enabled = currentPage > 1 && !isLoading,
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Попередня")
                }
                IconButton(
                    onClick = { onLoadPage(currentPage + 1) },
                    enabled = currentPage < totalPages && !isLoading,
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Наступна")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(filtered, key = { idx, it -> "log_${idx}_${it.key}_${it.time}" }) { _, log ->
                val levelColor = when (log.level.uppercase()) {
                    "ERROR", "ERR", "CRIT", "ALERT", "EMERG" -> StatusRed
                    "WARNING", "WARN" -> StatusAmber
                    else -> StatusBlue
                }
                Er605Card(contentPadding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusChip(
                                text = "${log.level.uppercase()} · ${log.type}",
                                color = levelColor,
                            )
                            Text(
                                text = log.time,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = log.content,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
