package com.er605.monitor

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.er605.monitor.data.monitor.FailoverNotificationHelper
import com.er605.monitor.data.security.BiometricAuthHelper
import com.er605.monitor.ui.MainTab
import com.er605.monitor.ui.MainViewModel
import com.er605.monitor.ui.screens.AppAboutAndUpdateDialog
import com.er605.monitor.ui.screens.ClientsScreen
import com.er605.monitor.ui.screens.DashboardScreen
import com.er605.monitor.ui.screens.DiagnosticDialog
import com.er605.monitor.ui.screens.LoginScreen
import com.er605.monitor.ui.screens.LogsScreen
import com.er605.monitor.ui.screens.TrafficScreen
import com.er605.monitor.ui.screens.VpnScreen
import com.er605.monitor.ui.theme.Er605Theme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Er605Theme {
                Er605MonitorApp(activity = this)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Er605MonitorApp(
    activity: FragmentActivity,
    viewModel: MainViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val biometricAvailable = remember(activity) { BiometricAuthHelper.isAvailable(activity) }
    var didAutoPromptBiometric by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.setFailoverAlertsEnabled(true)
            viewModel.showSnackbar("Сповіщення про Failover увімкнено")
        } else {
            viewModel.setFailoverAlertsEnabled(false)
            viewModel.showSnackbar("Дозвіл на сповіщення не надано")
        }
    }

    val handleFailoverToggle: (Boolean) -> Unit = { enabled ->
        if (!enabled) {
            viewModel.setFailoverAlertsEnabled(false)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !FailoverNotificationHelper.hasNotificationPermission(activity)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setFailoverAlertsEnabled(true)
            viewModel.showSnackbar("Сповіщення про Failover увімкнено")
        }
    }

    val runBiometricAction: (title: String, subtitle: String, onConfirmed: () -> Unit) -> Unit =
        { title, subtitle, onConfirmed ->
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = title,
                subtitle = subtitle,
                onSuccess = onConfirmed,
                onError = { err -> viewModel.showSnackbar("Біометрія: $err") },
            )
        }

    // One-time biometric prompt on cold launch when saved credentials + biometric login are enabled
    LaunchedEffect(state.isLoggedIn, state.biometricOnLogin, biometricAvailable) {
        if (!state.isLoggedIn &&
            !didAutoPromptBiometric &&
            state.biometricOnLogin &&
            biometricAvailable &&
            state.routerUrl.isNotBlank() &&
            state.username.isNotBlank() &&
            state.password.isNotEmpty()
        ) {
            didAutoPromptBiometric = true
            runBiometricAction(
                "Вхід в ER605 Monitor",
                "Підтвердьте відбитком пальця для входу в роутер",
            ) { viewModel.login() }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onAppResumed()
                Lifecycle.Event.ON_STOP -> viewModel.onAppPaused()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    if (state.showAboutDialog) {
        AppAboutAndUpdateDialog(
            state = state,
            biometricAvailable = biometricAvailable,
            onBiometricLoginChange = viewModel::setBiometricOnLogin,
            onBiometricCriticalChange = viewModel::setBiometricOnCriticalActions,
            onFailoverAlertsChange = handleFailoverToggle,
            onTestFailoverNotification = viewModel::sendTestFailoverNotification,
            onShowConnectionDiagnosticsChange = viewModel::setShowConnectionDiagnostics,
            onUpdateRepoChange = viewModel::onUpdateRepoChange,
            onCheckUpdate = viewModel::checkForUpdates,
            onDownloadAndInstall = viewModel::downloadAndInstallUpdate,
            onInstallDownloadedApk = viewModel::installDownloadedApk,
            onDismiss = viewModel::closeAboutDialog,
        )
    }

    if (state.showDiagnosticDialog && state.isLoggedIn) {
        DiagnosticDialog(
            wans = state.dashboard?.wans.orEmpty(),
            isRunning = state.isRouterDiagRunning,
            output = state.routerDiagOutput,
            errorMessage = state.routerDiagError,
            onStart = viewModel::runRouterDiagnostic,
            onStop = viewModel::stopRouterDiagnostic,
            onDismiss = viewModel::closeDiagnosticDialog,
        )
    }

    if (!state.isLoggedIn) {
        LoginScreen(
            state = state,
            biometricAvailable = biometricAvailable,
            onRouterUrlChange = viewModel::onRouterUrlChange,
            onUsernameChange = viewModel::onUsernameChange,
            onPasswordChange = viewModel::onPasswordChange,
            onRememberChange = viewModel::onRememberChange,
            onLogin = viewModel::login,
            onBiometricLogin = {
                runBiometricAction(
                    "Вхід в ER605 Monitor",
                    "Підтвердьте відбитком пальця для входу в роутер",
                ) { viewModel.login() }
            },
            onTrustCert = viewModel::trustCertificateAndRetryLogin,
            onDismissTofu = viewModel::dismissTofuPrompt,
            onOpenAbout = viewModel::openAboutDialog,
            onRunDiagnostics = viewModel::runDiagnostics,
            onDismissDiagnostics = viewModel::dismissDiagnostics,
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = state.selectedTab.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${state.routerLabel} · v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.refreshCurrentTab() },
                            enabled = !state.isLoading && !state.isActionRunning,
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Оновити")
                        }
                        IconButton(onClick = viewModel::openDiagnosticDialog) {
                            Icon(Icons.Default.NetworkCheck, contentDescription = "Ping / Traceroute")
                        }
                        IconButton(onClick = viewModel::openAboutDialog) {
                            Icon(Icons.Default.Settings, contentDescription = "Налаштування та версія")
                        }
                        IconButton(onClick = viewModel::logout) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Вийти")
                        }
                    },
                )
                if (state.isLoading || state.isActionRunning) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { tab ->
                    val icon = when (tab) {
                        MainTab.DASHBOARD -> Icons.Default.Dashboard
                        MainTab.TRAFFIC -> Icons.Default.Speed
                        MainTab.CLIENTS -> Icons.Default.Devices
                        MainTab.VPN -> Icons.Default.VpnKey
                        MainTab.LOGS -> Icons.AutoMirrored.Filled.ListAlt
                    }
                    NavigationBarItem(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        icon = { Icon(icon, contentDescription = tab.title) },
                        label = { Text(tab.title) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!state.errorBanner.isNullOrBlank()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.errorBanner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = viewModel::dismissErrorBanner) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Закрити",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            when (state.selectedTab) {
                MainTab.DASHBOARD -> DashboardScreen(
                    snapshot = state.dashboard,
                    pendingWanIds = state.pendingWanIds,
                    activePublicIp = state.activePublicIp,
                    wanIspMap = state.wanIspMap,
                    isLoadingPublicIp = state.isLoadingPublicIp,
                    publicIpError = state.publicIpError,
                    biometricForCriticalActions = state.biometricOnCriticalActions && biometricAvailable,
                    isLoading = state.isLoading,
                    isActionRunning = state.isActionRunning,
                    onRefreshPublicIp = { viewModel.refreshPublicIpInfo() },
                    onOpenDiagnostics = viewModel::openDiagnosticDialog,
                    onConfirmCriticalAction = runBiometricAction,
                    onConnectWan = viewModel::connectWan,
                    onDisconnectWan = viewModel::disconnectWan,
                    onReboot = viewModel::rebootRouter,
                )
                MainTab.TRAFFIC -> TrafficScreen(
                    snapshot = state.traffic,
                    interfaceSpeedHistory = state.interfaceSpeedHistory,
                    isLoading = state.isLoading,
                    isActionRunning = state.isActionRunning,
                    autoRefreshSec = state.trafficAutoRefreshSec,
                    onAutoRefreshChange = viewModel::setTrafficAutoRefresh,
                    onClearIfStats = viewModel::clearInterfaceStats,
                    onClearIpStats = viewModel::clearIpStats,
                )
                MainTab.CLIENTS -> ClientsScreen(
                    snapshot = state.clients,
                    isLoading = state.isLoading,
                    isActionRunning = state.isActionRunning,
                    onAddReservation = viewModel::addDhcpReservation,
                    onToggleReservation = viewModel::toggleDhcpReservation,
                    onDeleteReservation = viewModel::deleteDhcpReservation,
                    onSetMacFilterEnabled = viewModel::setMacFilterEnabled,
                    onBlockMac = viewModel::blockMac,
                    onUnblockMac = viewModel::unblockMac,
                )
                MainTab.VPN -> VpnScreen(
                    snapshot = state.vpn,
                    isLoading = state.isLoading,
                    isActionRunning = state.isActionRunning,
                    onToggleWireGuardInterface = viewModel::toggleWireGuardInterface,
                    onToggleWireGuardPeer = viewModel::toggleWireGuardPeer,
                )
                MainTab.LOGS -> LogsScreen(
                    logPage = state.logs,
                    isLoading = state.isLoading,
                    onLoadPage = viewModel::loadLogs,
                )
            }
        }
    }
}
