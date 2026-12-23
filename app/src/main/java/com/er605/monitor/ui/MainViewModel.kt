package com.er605.monitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.er605.monitor.data.api.Er605ApiClient
import com.er605.monitor.data.api.Er605Exception
import com.er605.monitor.data.model.ClientsSnapshot
import com.er605.monitor.data.model.DashboardSnapshot
import com.er605.monitor.data.model.DiagnosticType
import com.er605.monitor.data.model.LogPage
import com.er605.monitor.data.model.TrafficSnapshot
import com.er605.monitor.data.model.VpnSnapshot
import com.er605.monitor.data.model.WanSummary
import com.er605.monitor.data.monitor.FailoverMonitorScheduler
import com.er605.monitor.data.monitor.FailoverNotificationHelper
import com.er605.monitor.data.network.PublicIpInfo
import com.er605.monitor.data.network.PublicIpLookupService
import com.er605.monitor.data.repository.DemoRouterRepository
import com.er605.monitor.data.repository.LiveRouterRepository
import com.er605.monitor.data.repository.RouterRepository
import com.er605.monitor.data.security.CertificateInfo
import com.er605.monitor.data.security.SavedRouterProfile
import com.er605.monitor.data.security.SecureCredentialStore
import com.er605.monitor.data.security.SharedPrefsCertificatePinStore
import com.er605.monitor.BuildConfig
import com.er605.monitor.data.update.AppReleaseInfo
import com.er605.monitor.data.update.AppUpdateManager
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class MainTab(val title: String) {
    DASHBOARD("Огляд"),
    TRAFFIC("Трафік"),
    CLIENTS("Клієнти"),
    VPN("VPN"),
    LOGS("Журнал"),
}

sealed interface TofuPrompt {
    val certInfo: CertificateInfo

    data class FirstUse(override val certInfo: CertificateInfo) : TofuPrompt
    data class Mismatch(val expectedSha256: String, override val certInfo: CertificateInfo) : TofuPrompt
}

data class AppUiState(
    val isLoggedIn: Boolean = false,
    val isDemoMode: Boolean = false,
    val routerLabel: String = "",
    val selectedTab: MainTab = MainTab.DASHBOARD,

    // Login form
    val routerUrl: String = "https://192.168.0.1",
    val username: String = "admin",
    val password: String = "",
    val rememberCredentials: Boolean = true,
    val isAuthenticating: Boolean = false,
    val loginError: String? = null,
    val isLockedOut: Boolean = false,
    val tofuPrompt: TofuPrompt? = null,
    val isRunningDiagnostics: Boolean = false,
    val diagnosticsOutput: String? = null,

    // App settings, security & self-upgrade dialog
    val showAboutDialog: Boolean = false,
    val biometricOnLogin: Boolean = false,
    val biometricOnCriticalActions: Boolean = false,
    val failoverAlertsEnabled: Boolean = false,
    val updateRepo: String = BuildConfig.GITHUB_REPO,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Float = 0f,
    val latestRelease: AppReleaseInfo? = null,
    val downloadedApkPath: String? = null,
    val updateStatusMessage: String? = null,
    val updateError: Boolean = false,

    // Router Ping & Traceroute diagnostic dialog
    val showDiagnosticDialog: Boolean = false,
    val isRouterDiagRunning: Boolean = false,
    val routerDiagOutput: String = "",
    val routerDiagError: String? = null,

    // Shared UI feedback
    val isLoading: Boolean = false,
    val isActionRunning: Boolean = false,
    val errorBanner: String? = null,
    val snackbarMessage: String? = null,

    // Screen snapshots
    val dashboard: DashboardSnapshot? = null,
    val pendingWanIds: Set<Int> = emptySet(),
    val activePublicIp: PublicIpInfo? = null,
    val wanIspMap: Map<Int, PublicIpInfo> = emptyMap(),
    val isLoadingPublicIp: Boolean = false,
    val publicIpError: String? = null,
    val traffic: TrafficSnapshot? = null,
    val wanSpeedHistory: List<Pair<Long, Long>> = emptyList(),
    val trafficAutoRefreshSec: Int = 0,
    val clients: ClientsSnapshot? = null,
    val vpn: VpnSnapshot? = null,
    val logs: LogPage? = null,
    val logsPage: Int = 1,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val pinStore = SharedPrefsCertificatePinStore(application)
    private val credStore = SecureCredentialStore(application)
    private val apiClient = Er605ApiClient(pinStore = pinStore)
    private val updateManager = AppUpdateManager()
    private val ipLookupService = PublicIpLookupService()
    private val appPrefs = application.getSharedPreferences("er605_app_settings", Application.MODE_PRIVATE)

    private var repository: RouterRepository = LiveRouterRepository(apiClient)
    private var autoRefreshJob: Job? = null
    private var publicIpJob: Job? = null
    private var routerDiagJob: Job? = null
    private var lastRefreshMs: Long = 0L

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        val saved = credStore.load()
        val savedRepo = appPrefs.getString("update_repo", BuildConfig.GITHUB_REPO) ?: BuildConfig.GITHUB_REPO
        val bioLogin = appPrefs.getBoolean("biometric_on_login", false)
        val bioCritical = appPrefs.getBoolean("biometric_on_critical", false)
        val failoverEnabled = appPrefs.getBoolean("failover_alerts_enabled", false)
        if (failoverEnabled) {
            FailoverMonitorScheduler.schedule(application)
        }
        _uiState.update {
            it.copy(
                routerUrl = saved.routerUrl,
                username = saved.username,
                password = saved.password,
                rememberCredentials = saved.rememberCredentials,
                updateRepo = savedRepo,
                biometricOnLogin = bioLogin,
                biometricOnCriticalActions = bioCritical,
                failoverAlertsEnabled = failoverEnabled,
            )
        }
    }

    // ---- Login form setters & settings ----

    fun onRouterUrlChange(value: String) = _uiState.update { it.copy(routerUrl = value, loginError = null) }
    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value, loginError = null) }
    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value, loginError = null, isLockedOut = false) }
    fun onRememberChange(value: Boolean) = _uiState.update { it.copy(rememberCredentials = value) }
    fun dismissTofuPrompt() = _uiState.update { it.copy(tofuPrompt = null) }
    fun consumeSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }
    fun showSnackbar(message: String) = _uiState.update { it.copy(snackbarMessage = message) }
    fun dismissErrorBanner() = _uiState.update { it.copy(errorBanner = null) }
    fun dismissDiagnostics() = _uiState.update { it.copy(diagnosticsOutput = null) }

    fun setBiometricOnLogin(enabled: Boolean) {
        appPrefs.edit().putBoolean("biometric_on_login", enabled).apply()
        _uiState.update { it.copy(biometricOnLogin = enabled) }
    }

    fun setBiometricOnCriticalActions(enabled: Boolean) {
        appPrefs.edit().putBoolean("biometric_on_critical", enabled).apply()
        _uiState.update { it.copy(biometricOnCriticalActions = enabled) }
    }

    fun setFailoverAlertsEnabled(enabled: Boolean) {
        appPrefs.edit().putBoolean("failover_alerts_enabled", enabled).apply()
        val ctx = getApplication<Application>()
        if (enabled) {
            FailoverMonitorScheduler.schedule(ctx)
            _uiState.value.activePublicIp?.let { current ->
                if (!_uiState.value.isDemoMode) {
                    FailoverMonitorScheduler.recordObservedWifiProvider(ctx, current, allowNotify = false)
                }
            }
        } else {
            FailoverMonitorScheduler.cancel(ctx)
        }
        _uiState.update { it.copy(failoverAlertsEnabled = enabled) }
    }

    fun sendTestFailoverNotification() {
        val sent = FailoverNotificationHelper.showTestNotification(getApplication())
        showSnackbar(
            if (sent) "Тестове сповіщення надіслано"
            else "Увімкніть дозвіл на сповіщення для ER605 Monitor в налаштуваннях Android"
        )
    }

    // ---- Router Ping & Traceroute diagnostic ----

    fun openDiagnosticDialog() {
        _uiState.update {
            it.copy(
                showDiagnosticDialog = true,
                routerDiagError = null,
            )
        }
    }

    fun closeDiagnosticDialog() {
        stopRouterDiagnostic()
        _uiState.update { it.copy(showDiagnosticDialog = false) }
    }

    fun runRouterDiagnostic(type: DiagnosticType, target: String, iface: String) {
        if (target.isBlank() || _uiState.value.isRouterDiagRunning) return
        routerDiagJob?.cancel()
        routerDiagJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRouterDiagRunning = true,
                    routerDiagOutput = "",
                    routerDiagError = null,
                )
            }
            try {
                val initial = repository.startDiagnostic(type = type, target = target, iface = iface)
                _uiState.update { state ->
                    state.copy(routerDiagOutput = mergeDiagnosticOutput(state.routerDiagOutput, initial.output))
                }
                if (!initial.finished) {
                    var attempts = 0
                    while (isActive && attempts < 24) {
                        delay(850L)
                        attempts++
                        val polled = repository.pollDiagnostic(type = type, target = target, iface = iface)
                        if (polled.output.isNotBlank()) {
                            _uiState.update { state ->
                                state.copy(
                                    routerDiagOutput = mergeDiagnosticOutput(state.routerDiagOutput, polled.output),
                                )
                            }
                        }
                        if (polled.finished) break
                    }
                }
                _uiState.update { state ->
                    state.copy(
                        isRouterDiagRunning = false,
                        routerDiagOutput = state.routerDiagOutput.ifBlank { "Діагностику завершено без виводу." },
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRouterDiagRunning = false,
                        routerDiagError = e.message ?: "Помилка запуску діагностики",
                    )
                }
            }
        }
    }

    internal companion object {
        fun mergeDiagnosticOutput(existing: String, incoming: String): String {
            val inc = incoming.trimEnd('\r', '\n')
            if (inc.isBlank()) return existing
            if (existing.isBlank()) return inc
            val prefix = existing.take(40)
            if (prefix.isNotEmpty() && inc.startsWith(prefix)) return inc
            if (existing.endsWith(inc)) return existing
            return "$existing\n$inc"
        }
    }

    fun stopRouterDiagnostic() {
        routerDiagJob?.cancel()
        routerDiagJob = null
        if (_uiState.value.isRouterDiagRunning) {
            _uiState.update { it.copy(isRouterDiagRunning = false) }
            viewModelScope.launch {
                runCatching { repository.stopDiagnostic() }
            }
        }
    }

    fun runDiagnostics() {
        val url = _uiState.value.routerUrl
        if (_uiState.value.isRunningDiagnostics || url.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningDiagnostics = true, diagnosticsOutput = null) }
            try {
                val report = apiClient.runConnectionDiagnostics(url)
                _uiState.update { it.copy(isRunningDiagnostics = false, diagnosticsOutput = report) }
            } catch (e: Er605Exception.UntrustedCertificate) {
                _uiState.update {
                    it.copy(isRunningDiagnostics = false, tofuPrompt = TofuPrompt.FirstUse(e.certInfo))
                }
            } catch (e: Er605Exception.CertificateMismatch) {
                _uiState.update {
                    it.copy(
                        isRunningDiagnostics = false,
                        tofuPrompt = TofuPrompt.Mismatch(e.expectedSha256, e.certInfo),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRunningDiagnostics = false,
                        diagnosticsOutput = "Помилка діагностики: ${e.message}",
                    )
                }
            }
        }
    }

    // ---- App version & self-upgrade ----

    fun openAboutDialog() = _uiState.update { it.copy(showAboutDialog = true) }

    fun closeAboutDialog() {
        if (!_uiState.value.isDownloadingUpdate) {
            _uiState.update { it.copy(showAboutDialog = false) }
        }
    }

    fun onUpdateRepoChange(repo: String) {
        appPrefs.edit().putString("update_repo", repo.trim()).apply()
        _uiState.update {
            it.copy(
                updateRepo = repo,
                latestRelease = null,
                downloadedApkPath = null,
                updateStatusMessage = null,
                updateError = false,
            )
        }
    }

    fun checkForUpdates() {
        val repo = _uiState.value.updateRepo.trim()
        if (_uiState.value.isCheckingUpdate || _uiState.value.isDownloadingUpdate) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isCheckingUpdate = true,
                    updateStatusMessage = null,
                    updateError = false,
                    downloadedApkPath = null,
                )
            }
            try {
                val release = updateManager.checkLatestRelease(
                    githubRepo = repo,
                    currentVersion = BuildConfig.VERSION_NAME,
                )
                val statusMsg = when {
                    release.isNewer && release.apkDownloadUrl == null ->
                        "Знайдено v${release.versionName}, але в релізі немає .apk файлу."
                    release.isNewer -> null
                    else -> "У вас вже встановлена остання версія."
                }
                _uiState.update {
                    it.copy(
                        isCheckingUpdate = false,
                        latestRelease = release,
                        updateStatusMessage = statusMsg,
                        updateError = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCheckingUpdate = false,
                        latestRelease = null,
                        updateStatusMessage = e.message ?: "Не вдалося перевірити оновлення",
                        updateError = true,
                    )
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val release = _uiState.value.latestRelease ?: return
        val downloadUrl = release.apkDownloadUrl ?: return
        if (_uiState.value.isDownloadingUpdate) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloadingUpdate = true,
                    updateDownloadProgress = 0f,
                    updateStatusMessage = null,
                    updateError = false,
                )
            }
            try {
                val apkFile = updateManager.downloadApk(
                    context = getApplication(),
                    downloadUrl = downloadUrl,
                    fileName = release.apkFileName ?: "er605-v${release.versionName}.apk",
                    onProgress = { progress ->
                        _uiState.update { it.copy(updateDownloadProgress = progress) }
                    },
                )
                val launched = updateManager.launchApkInstall(getApplication(), apkFile)
                _uiState.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        downloadedApkPath = apkFile.absolutePath,
                        updateStatusMessage = if (launched) {
                            "Системний інсталятор Android запущено."
                        } else {
                            "Дозвольте встановлення з цього джерела у налаштуваннях Android, потім поверніться і натисніть «Встановити завантажений APK»."
                        },
                        updateError = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isDownloadingUpdate = false,
                        updateStatusMessage = e.message ?: "Помилка завантаження оновлення",
                        updateError = true,
                    )
                }
            }
        }
    }

    fun installDownloadedApk() {
        val path = _uiState.value.downloadedApkPath ?: return
        val file = File(path)
        if (!file.exists()) {
            _uiState.update {
                it.copy(
                    downloadedApkPath = null,
                    updateStatusMessage = "Файл оновлення не знайдено. Завантажте ще раз.",
                    updateError = true,
                )
            }
            return
        }
        val launched = updateManager.launchApkInstall(getApplication(), file)
        if (!launched) {
            _uiState.update {
                it.copy(
                    updateStatusMessage = "Увімкніть дозвіл «Встановлення невідомих додатків» для ER605 Monitor і спробуйте ще раз.",
                    updateError = false,
                )
            }
        }
    }

    fun trustCertificateAndRetryLogin() {
        val prompt = _uiState.value.tofuPrompt ?: return
        pinStore.pinFingerprint(prompt.certInfo.host, prompt.certInfo.sha256Fingerprint)
        _uiState.update { it.copy(tofuPrompt = null, loginError = null) }
        login()
    }

    fun login() {
        val state = _uiState.value
        if (state.isAuthenticating) return
        if (state.routerUrl.isBlank() || state.username.isBlank() || state.password.isEmpty()) {
            _uiState.update { it.copy(loginError = "Заповніть адресу роутера, логін і пароль") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isAuthenticating = true, loginError = null, isLockedOut = false) }
            try {
                apiClient.login(state.routerUrl, state.username, state.password)
                credStore.save(
                    SavedRouterProfile(
                        routerUrl = state.routerUrl,
                        username = state.username,
                        password = state.password,
                        rememberCredentials = state.rememberCredentials,
                    )
                )
                repository = LiveRouterRepository(apiClient)
                _uiState.update {
                    it.copy(
                        isAuthenticating = false,
                        isLoggedIn = true,
                        isDemoMode = false,
                        routerLabel = repository.routerLabel,
                        selectedTab = MainTab.DASHBOARD,
                        errorBanner = null,
                    )
                }
                refreshCurrentTab()
            } catch (e: Er605Exception.UntrustedCertificate) {
                _uiState.update {
                    it.copy(
                        isAuthenticating = false,
                        tofuPrompt = TofuPrompt.FirstUse(e.certInfo),
                    )
                }
            } catch (e: Er605Exception.CertificateMismatch) {
                _uiState.update {
                    it.copy(
                        isAuthenticating = false,
                        tofuPrompt = TofuPrompt.Mismatch(e.expectedSha256, e.certInfo),
                    )
                }
            } catch (e: Er605Exception.LoginLockedOut) {
                _uiState.update {
                    it.copy(
                        isAuthenticating = false,
                        isLockedOut = true,
                        loginError = e.message,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAuthenticating = false,
                        loginError = e.message ?: "Помилка підключення",
                    )
                }
            }
        }
    }

    fun enterDemoMode() {
        repository = DemoRouterRepository()
        _uiState.update {
            it.copy(
                isLoggedIn = true,
                isDemoMode = true,
                routerLabel = repository.routerLabel,
                selectedTab = MainTab.DASHBOARD,
                loginError = null,
                errorBanner = null,
                snackbarMessage = "Увімкнено демо-режим (дані ER605 v2.20 локальні)",
            )
        }
        refreshCurrentTab()
    }

    fun logout() {
        stopAutoRefresh()
        publicIpJob?.cancel()
        publicIpJob = null
        viewModelScope.launch {
            runCatching { repository.logout() }
            _uiState.update {
                it.copy(
                    isLoggedIn = false,
                    isDemoMode = false,
                    dashboard = null,
                    activePublicIp = null,
                    wanIspMap = emptyMap(),
                    isLoadingPublicIp = false,
                    publicIpError = null,
                    traffic = null,
                    clients = null,
                    vpn = null,
                    logs = null,
                    errorBanner = null,
                    trafficAutoRefreshSec = 0,
                )
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab, errorBanner = null) }
        if (tab != MainTab.TRAFFIC) {
            stopAutoRefresh()
        } else if (_uiState.value.trafficAutoRefreshSec > 0) {
            startTrafficAutoRefresh(_uiState.value.trafficAutoRefreshSec)
        }
        val needsInitialLoad = when (tab) {
            MainTab.DASHBOARD -> _uiState.value.dashboard == null
            MainTab.TRAFFIC -> _uiState.value.traffic == null
            MainTab.CLIENTS -> _uiState.value.clients == null
            MainTab.VPN -> _uiState.value.vpn == null
            MainTab.LOGS -> _uiState.value.logs == null
        }
        if (needsInitialLoad) refreshCurrentTab()
    }

    fun refreshCurrentTab(silent: Boolean = false) {
        when (_uiState.value.selectedTab) {
            MainTab.DASHBOARD -> loadDashboard(silent = silent)
            MainTab.TRAFFIC -> loadTraffic(silent = silent)
            MainTab.CLIENTS -> loadClients(silent = silent)
            MainTab.VPN -> loadVpn(silent = silent)
            MainTab.LOGS -> loadLogs(_uiState.value.logsPage, silent = silent)
        }
    }

    /**
     * Silently refreshes the active tab when returning from another app if >= 3s passed,
     * so async state transitions (like WAN connect/disconnect) are always up to date.
     */
    fun onAppResumed() {
        val state = _uiState.value
        if (!state.isLoggedIn || state.isLoading || state.isActionRunning) return
        if (System.currentTimeMillis() - lastRefreshMs >= 3_000L) {
            refreshCurrentTab(silent = true)
        }
    }

    fun setTrafficAutoRefresh(seconds: Int) {
        _uiState.update { it.copy(trafficAutoRefreshSec = seconds) }
        if (seconds > 0 && _uiState.value.selectedTab == MainTab.TRAFFIC) {
            startTrafficAutoRefresh(seconds)
        } else {
            stopAutoRefresh()
        }
    }

    private fun startTrafficAutoRefresh(seconds: Int) {
        stopAutoRefresh()
        autoRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(seconds * 1000L)
                if (_uiState.value.isLoggedIn && _uiState.value.selectedTab == MainTab.TRAFFIC && !_uiState.value.isLoading) {
                    loadTraffic(silent = true)
                }
            }
        }
    }

    private fun stopAutoRefresh() {
        autoRefreshJob?.cancel()
        autoRefreshJob = null
    }

    // ---- Read loaders ----

    private fun loadDashboard(silent: Boolean = false) = runRead(silent = silent) {
        val data = repository.fetchDashboard()
        _uiState.update { it.copy(dashboard = data) }
        refreshPublicIpInfo(wansOverride = data.wans)
    }

    /**
     * Fetches the active external IP & ISP (2IP-style) and cached ISP labels for public WAN IPs.
     * Runs independently so router monitoring stays responsive even when external internet is down.
     */
    fun refreshPublicIpInfo(wansOverride: List<WanSummary>? = null) {
        val wans = wansOverride ?: _uiState.value.dashboard?.wans.orEmpty()
        val isDemo = _uiState.value.isDemoMode
        publicIpJob?.cancel()
        publicIpJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPublicIp = true, publicIpError = null) }

            if (isDemo) {
                delay(250L)
                val upWans = wans.filter { it.isUp }
                val demoIspMap = buildMap {
                    wans.forEach { wan ->
                        if (wan.isUp) {
                            put(
                                wan.wanId,
                                if (wan.wanId == 1) {
                                    PublicIpInfo(
                                        ip = wan.ipaddr.ifBlank { "185.209.42.118" },
                                        isp = "Kyivstar PJSC",
                                        asn = "AS15895",
                                        countryCode = "UA",
                                        city = "Lviv",
                                        source = "demo",
                                    )
                                } else {
                                    PublicIpInfo(
                                        ip = "98.97.144.61",
                                        isp = "SpaceX Starlink",
                                        asn = "AS14593",
                                        countryCode = "PL",
                                        city = "Warsaw",
                                        source = "demo",
                                    )
                                },
                            )
                        }
                    }
                }
                val primaryUp = upWans.firstOrNull { it.wanId == 1 } ?: upWans.firstOrNull()
                val activeInfo = primaryUp?.let { demoIspMap[it.wanId] }
                _uiState.update {
                    it.copy(
                        isLoadingPublicIp = false,
                        activePublicIp = activeInfo,
                        wanIspMap = demoIspMap,
                        publicIpError = if (activeInfo == null) "Немає активного WAN-з'єднання" else null,
                    )
                }
                return@launch
            }

            var exitInfo: PublicIpInfo? = null
            var exitError: String? = null
            try {
                exitInfo = ipLookupService.fetchCurrentExitIp()
            } catch (e: Exception) {
                exitError = e.message ?: "Немає доступу до сервісу визначення IP"
            }

            val updatedWanMap = _uiState.value.wanIspMap.toMutableMap()
            val upWans = wans.filter { it.isUp }

            // Drop ISP labels for disconnected WANs
            val upWanIds = upWans.map { it.wanId }.toSet()
            updatedWanMap.keys.retainAll(upWanIds)

            for (wan in upWans) {
                val ip = wan.ipaddr.trim()
                if (ip.isBlank()) continue
                if (exitInfo != null && ip == exitInfo.ip) {
                    updatedWanMap[wan.wanId] = exitInfo
                } else if (PublicIpLookupService.isPublicIpv4(ip)) {
                    val lookedUp = ipLookupService.lookupPublicIpCached(ip)
                    if (lookedUp != null) {
                        updatedWanMap[wan.wanId] = lookedUp
                    }
                }
            }

            // If only one WAN is UP and behind CGNAT / private NAT, attribute the resolved exit ISP to it.
            if (exitInfo != null && upWans.size == 1) {
                val singleWan = upWans.first()
                if (singleWan.wanId !in updatedWanMap && !PublicIpLookupService.isPublicIpv4(singleWan.ipaddr)) {
                    updatedWanMap[singleWan.wanId] = exitInfo
                }
            }

            if (exitInfo != null) {
                FailoverMonitorScheduler.recordObservedWifiProvider(
                    context = getApplication(),
                    current = exitInfo,
                    allowNotify = _uiState.value.failoverAlertsEnabled,
                )
            }

            _uiState.update {
                it.copy(
                    isLoadingPublicIp = false,
                    activePublicIp = exitInfo ?: if (upWans.isEmpty()) null else it.activePublicIp,
                    wanIspMap = updatedWanMap,
                    publicIpError = exitError,
                )
            }
        }
    }

    private fun loadTraffic(silent: Boolean = false) = runRead(silent = silent) {
        val data = repository.fetchTraffic()
        val wanIfaces = data.interfaces.filter {
            it.zone.equals("WAN", ignoreCase = true) || it.interfaceName.startsWith("WAN", ignoreCase = true)
        }
        val sampleSource = wanIfaces.ifEmpty { data.interfaces }
        val totalRx = sampleSource.sumOf { it.rxBps }
        val totalTx = sampleSource.sumOf { it.txBps }
        _uiState.update { state ->
            val nextHistory = (state.wanSpeedHistory + (totalRx to totalTx)).takeLast(20)
            state.copy(traffic = data, wanSpeedHistory = nextHistory)
        }
    }

    private fun loadClients(silent: Boolean = false) = runRead(silent = silent) {
        val data = repository.fetchClients()
        _uiState.update { it.copy(clients = data) }
    }

    private fun loadVpn(silent: Boolean = false) = runRead(silent = silent) {
        val data = repository.fetchVpn()
        _uiState.update { it.copy(vpn = data) }
    }

    fun loadLogs(pageNum: Int, silent: Boolean = false) = runRead(silent = silent) {
        val safePage = pageNum.coerceAtLeast(1)
        val page = repository.fetchLogs(pageNum = safePage, pageSize = 50)
        _uiState.update { it.copy(logs = page, logsPage = safePage) }
    }

    private fun runRead(silent: Boolean = false, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(isLoading = true, errorBanner = null) }
            try {
                block()
                lastRefreshMs = System.currentTimeMillis()
                _uiState.update { it.copy(isLoading = false) }
            } catch (e: Exception) {
                handleRuntimeError(e)
            }
        }
    }

    // ---- Write actions ----

    fun connectWan(wanId: Int) = toggleWanWithPolling(wanId = wanId, targetUp = true)

    fun disconnectWan(wanId: Int) = toggleWanWithPolling(wanId = wanId, targetUp = false)

    private fun toggleWanWithPolling(wanId: Int, targetUp: Boolean) {
        if (_uiState.value.isActionRunning || wanId in _uiState.value.pendingWanIds) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isActionRunning = true,
                    pendingWanIds = it.pendingWanIds + wanId,
                    errorBanner = null,
                )
            }
            try {
                if (targetUp) repository.connectWan(wanId) else repository.disconnectWan(wanId)

                // ER605 applies WAN link changes asynchronously (typically 1.5-5s).
                // Poll gently with backoff until the target state is observed.
                var reachedTarget = false
                var latestSnapshot = _uiState.value.dashboard
                val pollDelays = listOf(1_500L, 2_000L, 2_500L, 3_000L, 4_000L)
                for (waitMs in pollDelays) {
                    delay(waitMs)
                    val snapshot = repository.fetchDashboard()
                    latestSnapshot = snapshot
                    lastRefreshMs = System.currentTimeMillis()
                    _uiState.update { it.copy(dashboard = snapshot) }
                    val currentWan = snapshot.wans.firstOrNull { it.wanId == wanId }
                    if (currentWan == null || currentWan.isUp == targetUp) {
                        reachedTarget = true
                        break
                    }
                }

                val msg = when {
                    reachedTarget && targetUp -> "WAN$wanId підключено"
                    reachedTarget && !targetUp -> "WAN$wanId відключено"
                    else -> "Команду для WAN$wanId надіслано; інтерфейс ще перемикається"
                }
                _uiState.update {
                    it.copy(
                        isActionRunning = false,
                        pendingWanIds = it.pendingWanIds - wanId,
                        snackbarMessage = msg,
                    )
                }
                refreshPublicIpInfo(wansOverride = latestSnapshot?.wans)
            } catch (e: Exception) {
                _uiState.update { it.copy(pendingWanIds = it.pendingWanIds - wanId) }
                handleRuntimeError(e)
            }
        }
    }

    fun toggleWireGuardPeer(peerId: String, enabled: Boolean) = runWrite(
        if (enabled) "WireGuard peer увімкнено" else "WireGuard peer вимкнено"
    ) {
        repository.setWireGuardPeerEnabled(peerId, enabled)
        delay(800L)
        val data = repository.fetchVpn()
        lastRefreshMs = System.currentTimeMillis()
        _uiState.update { it.copy(vpn = data) }
    }

    fun toggleWireGuardInterface(interfaceId: String, enabled: Boolean) = runWrite(
        if (enabled) "WireGuard інтерфейс увімкнено" else "WireGuard інтерфейс вимкнено"
    ) {
        repository.setWireGuardInterfaceEnabled(interfaceId, enabled)
        delay(800L)
        val data = repository.fetchVpn()
        lastRefreshMs = System.currentTimeMillis()
        _uiState.update { it.copy(vpn = data) }
    }

    fun addDhcpReservation(ip: String, mac: String, iface: String, note: String) =
        runWrite("DHCP-резервацію для $ip додано") {
            repository.addDhcpReservation(ip, mac, iface, note)
            val data = repository.fetchClients()
            _uiState.update { it.copy(clients = data) }
        }

    fun toggleDhcpReservation(mac: String, enabled: Boolean) = runWrite(
        if (enabled) "Резервацію увімкнено" else "Резервацію вимкнено"
    ) {
        repository.setDhcpReservationEnabled(mac, enabled)
        val data = repository.fetchClients()
        _uiState.update { it.copy(clients = data) }
    }

    fun deleteDhcpReservation(mac: String) = runWrite("DHCP-резервацію видалено") {
        repository.deleteDhcpReservation(mac)
        val data = repository.fetchClients()
        _uiState.update { it.copy(clients = data) }
    }

    fun setMacFilterEnabled(enabled: Boolean) {
        val current = _uiState.value.clients?.macFilterMode
        runWrite(if (enabled) "MAC-фільтр увімкнено" else "MAC-фільтр вимкнено") {
            repository.setMacFilterEnabled(
                enabled = enabled,
                filterMode = current?.filterMode?.ifBlank { "black" } ?: "black",
                interfaces = current?.interfaces?.ifEmpty { listOf("LAN") } ?: listOf("LAN"),
            )
            val data = repository.fetchClients()
            _uiState.update { it.copy(clients = data) }
        }
    }

    fun blockMac(mac: String, name: String) = runWrite("MAC $mac додано до чорного списку") {
        repository.blockMacAddress(mac, name)
        val data = repository.fetchClients()
        _uiState.update { it.copy(clients = data) }
    }

    fun unblockMac(mac: String) = runWrite("MAC $mac видалено з чорного списку") {
        repository.unblockMacAddress(mac)
        val data = repository.fetchClients()
        _uiState.update { it.copy(clients = data) }
    }

    fun clearInterfaceStats() = runWrite("Статистику інтерфейсів очищено") {
        repository.clearInterfaceStats()
        val data = repository.fetchTraffic()
        _uiState.update { it.copy(traffic = data) }
    }

    fun clearIpStats() = runWrite("Статистику по IP очищено") {
        repository.clearIpStats()
        val data = repository.fetchTraffic()
        _uiState.update { it.copy(traffic = data) }
    }

    fun rebootRouter() = runWrite("Перезавантаження ER605 запущено (зачекайте ~60с)") {
        repository.rebootRouter()
        if (!repository.isDemoMode) {
            apiClient.clearLocalSession()
            _uiState.update {
                it.copy(
                    isLoggedIn = false,
                    loginError = "Роутер перезавантажується. Увійдіть повторно через ~60 секунд.",
                )
            }
        } else {
            val data = repository.fetchDashboard()
            _uiState.update { it.copy(dashboard = data) }
        }
    }

    private fun runWrite(successMessage: String, block: suspend () -> Unit) {
        if (_uiState.value.isActionRunning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isActionRunning = true, errorBanner = null) }
            try {
                block()
                _uiState.update {
                    it.copy(
                        isActionRunning = false,
                        snackbarMessage = successMessage,
                    )
                }
            } catch (e: Exception) {
                handleRuntimeError(e)
            }
        }
    }

    private fun handleRuntimeError(e: Exception) {
        when (e) {
            is Er605Exception.KickedByAnotherUser,
            is Er605Exception.SessionConflict,
            is Er605Exception.LoginLockedOut -> {
                stopAutoRefresh()
                apiClient.clearLocalSession()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isActionRunning = false,
                        isLoggedIn = false,
                        isLockedOut = e is Er605Exception.LoginLockedOut,
                        loginError = e.message,
                    )
                }
            }
            else -> {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isActionRunning = false,
                        errorBanner = e.message ?: "Невідома помилка",
                    )
                }
            }
        }
    }

    override fun onCleared() {
        stopAutoRefresh()
        publicIpJob?.cancel()
        routerDiagJob?.cancel()
        super.onCleared()
    }
}
