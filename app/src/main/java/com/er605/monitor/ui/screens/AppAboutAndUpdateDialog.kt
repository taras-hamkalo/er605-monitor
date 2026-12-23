package com.er605.monitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.er605.monitor.BuildConfig
import com.er605.monitor.ui.AppUiState
import com.er605.monitor.ui.Formatters
import com.er605.monitor.ui.theme.StatusGreen

@Composable
fun AppAboutAndUpdateDialog(
    state: AppUiState,
    biometricAvailable: Boolean,
    onBiometricLoginChange: (Boolean) -> Unit,
    onBiometricCriticalChange: (Boolean) -> Unit,
    onFailoverAlertsChange: (Boolean) -> Unit,
    onTestFailoverNotification: () -> Unit,
    onShowConnectionDiagnosticsChange: (Boolean) -> Unit,
    onUpdateRepoChange: (String) -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onInstallDownloadedApk: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isDownloadingUpdate) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("Налаштування та версія") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Section 1: Biometrics (Pixel fingerprint / device lock)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Біометрія (відбиток пальця)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        if (!biometricAvailable) {
                            Text(
                                text = "Біометрія або блокування екрана не налаштовані на цьому пристрої.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            SettingSwitchRow(
                                title = "Вхід за відбитком",
                                subtitle = "Швидкий вхід зі збереженими даними",
                                checked = state.biometricOnLogin,
                                onCheckedChange = onBiometricLoginChange,
                            )
                            SettingSwitchRow(
                                title = "Критичні дії",
                                subtitle = "Reboot роутера та відключення WAN",
                                checked = state.biometricOnCriticalActions,
                                onCheckedChange = onBiometricCriticalChange,
                            )
                        }
                    }
                }

                // Section 2: Background WAN Failover Notifications
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Сповіщення та інтерфейс",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        SettingSwitchRow(
                            title = "Зміна провайдера на Wi-Fi",
                            subtitle = "Фонова перевірка кожні 15 хв (лише Wi-Fi)",
                            checked = state.failoverAlertsEnabled,
                            onCheckedChange = onFailoverAlertsChange,
                        )
                        if (state.failoverAlertsEnabled) {
                            OutlinedButton(
                                onClick = onTestFailoverNotification,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Надіслати тестове сповіщення")
                            }
                        }
                        SettingSwitchRow(
                            title = "Діагностика підключення",
                            subtitle = "Показувати кнопку перевірки API на екрані входу",
                            checked = state.showConnectionDiagnostics,
                            onCheckedChange = onShowConnectionDiagnosticsChange,
                        )
                    }
                }

                HorizontalDivider()

                // Section 3: App Version & Updates
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "ER605 Monitor v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "ID: ${BuildConfig.APPLICATION_ID}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                OutlinedTextField(
                    value = state.updateRepo,
                    onValueChange = onUpdateRepoChange,
                    label = { Text("GitHub-репозиторій релізів") },
                    placeholder = { Text("owner/repo") },
                    singleLine = true,
                    enabled = !state.isCheckingUpdate && !state.isDownloadingUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (state.isCheckingUpdate) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Перевіряємо GitHub Releases...", style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (!state.updateStatusMessage.isNullOrBlank()) {
                    Text(
                        text = state.updateStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.updateError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                state.latestRelease?.let { release ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (release.isNewer) Icons.Default.CloudDownload else Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = if (release.isNewer) MaterialTheme.colorScheme.primary else StatusGreen,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (release.isNewer) {
                                        "Доступна версія v${release.versionName}"
                                    } else {
                                        "Актуальна версія (v${release.versionName})"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            if (release.apkSizeBytes > 0) {
                                Text(
                                    text = "APK: ${release.apkFileName ?: "app.apk"} (${Formatters.formatBytes(release.apkSizeBytes)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            if (release.releaseNotes.isNotBlank()) {
                                Text(
                                    text = release.releaseNotes.take(400),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            if (state.isDownloadingUpdate) {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { state.updateDownloadProgress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "Завантаження: ${(state.updateDownloadProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            } else if (state.downloadedApkPath != null) {
                                Button(
                                    onClick = onInstallDownloadedApk,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Встановити завантажений APK")
                                }
                            } else if (release.isNewer && release.apkDownloadUrl != null) {
                                Button(
                                    onClick = onDownloadAndInstall,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Завантажити і оновити")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onCheckUpdate,
                enabled = !state.isCheckingUpdate && !state.isDownloadingUpdate,
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Перевірити")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isDownloadingUpdate,
            ) {
                Text("Закрити")
            }
        },
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
