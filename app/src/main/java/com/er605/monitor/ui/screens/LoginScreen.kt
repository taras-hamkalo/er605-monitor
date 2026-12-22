package com.er605.monitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.er605.monitor.BuildConfig
import com.er605.monitor.ui.AppUiState
import com.er605.monitor.ui.TofuPrompt

@Composable
fun LoginScreen(
    state: AppUiState,
    biometricAvailable: Boolean,
    onRouterUrlChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onRememberChange: (Boolean) -> Unit,
    onLogin: () -> Unit,
    onBiometricLogin: () -> Unit,
    onEnterDemo: () -> Unit,
    onTrustCert: () -> Unit,
    onDismissTofu: () -> Unit,
    onOpenAbout: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onDismissDiagnostics: () -> Unit,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.Router,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "ER605 Monitor",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "TP-Link Omada ER605 · Standalone API",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(28.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = state.routerUrl,
                        onValueChange = onRouterUrlChange,
                        label = { Text("Адреса роутера") },
                        placeholder = { Text("https://192.168.0.1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                        ),
                    )

                    OutlinedTextField(
                        value = state.username,
                        onValueChange = onUsernameChange,
                        label = { Text("Логін") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )

                    OutlinedTextField(
                        value = state.password,
                        onValueChange = onPasswordChange,
                        label = { Text("Пароль") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = "Показати пароль",
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onLogin() }),
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(
                            checked = state.rememberCredentials,
                            onCheckedChange = onRememberChange,
                        )
                        Text(
                            text = "Зберегти в Android Keystore",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    if (!state.loginError.isNullOrBlank()) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = state.loginError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onLogin,
                        enabled = !state.isAuthenticating && !state.isLockedOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        if (state.isAuthenticating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("Авторизація...")
                        } else {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Увійти")
                        }
                    }

                    if (state.biometricOnLogin &&
                        biometricAvailable &&
                        state.routerUrl.isNotBlank() &&
                        state.username.isNotBlank() &&
                        state.password.isNotEmpty()
                    ) {
                        OutlinedButton(
                            onClick = onBiometricLogin,
                            enabled = !state.isAuthenticating && !state.isLockedOut,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("Увійти за відбитком")
                        }
                    }

                    OutlinedButton(
                        onClick = onEnterDemo,
                        enabled = !state.isAuthenticating,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Відкрити Демо-режим (без роутера)")
                    }

                    TextButton(
                        onClick = onRunDiagnostics,
                        enabled = !state.isAuthenticating && !state.isRunningDiagnostics,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.isRunningDiagnostics) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(6.dp))
                            Text("Перевірка ендпоінтів...")
                        } else {
                            Icon(Icons.Default.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Діагностика підключення")
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "HTTPS використовує TOFU certificate pinning (SHA-256). " +
                    "Пароль шифрується локально через Android Keystore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onOpenAbout) {
                Text(
                    text = "Версія v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}) · Перевірити оновлення",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }

    state.diagnosticsOutput?.let { report ->
        AlertDialog(
            onDismissRequest = onDismissDiagnostics,
            title = { Text("Діагностика підключення") },
            text = {
                Text(
                    text = report,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(report))
                        onDismissDiagnostics()
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Копіювати")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDiagnostics) { Text("Закрити") }
            },
        )
    }

    state.tofuPrompt?.let { prompt ->
        TofuCertificateDialog(
            prompt = prompt,
            onTrust = onTrustCert,
            onDismiss = onDismissTofu,
        )
    }
}

@Composable
private fun TofuCertificateDialog(
    prompt: TofuPrompt,
    onTrust: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isMismatch = prompt is TofuPrompt.Mismatch
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = if (isMismatch) Icons.Default.Warning else Icons.Default.Security,
                contentDescription = null,
                tint = if (isMismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                if (isMismatch) "Сертифікат роутера змінився!"
                else "Підтвердити сертифікат (TOFU)"
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isMismatch) {
                        "УВАГА: SHA-256 відбиток сертифіката для ${prompt.certInfo.host} не збігається зі збереженим. " +
                            "Це може бути після скидання/оновлення роутера або атаки MITM."
                    } else {
                        "ER605 використовує самопідписаний HTTPS-сертифікат. " +
                            "Перевірте відбиток і підтвердіть довіру для ${prompt.certInfo.host}:"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )

                if (prompt is TofuPrompt.Mismatch) {
                    Text(
                        text = "Очікуваний SHA-256:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = prompt.expectedSha256,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                Text(
                    text = "Новий SHA-256:",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = prompt.certInfo.sha256Fingerprint,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "Subject: ${prompt.certInfo.subject}\nДійсний: ${prompt.certInfo.validFrom} — ${prompt.certInfo.validUntil}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = onTrust) {
                Text(if (isMismatch) "Оновити і довіряти" else "Довіряти і увійти")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Скасувати")
            }
        },
    )
}
