package com.er605.monitor.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.er605.monitor.data.api.Er605ApiClient
import com.er605.monitor.data.api.Er605Exception
import com.er605.monitor.data.model.ClientsSnapshot
import com.er605.monitor.data.model.DashboardSnapshot
import com.er605.monitor.data.model.LogPage
import com.er605.monitor.data.model.TrafficSnapshot
import com.er605.monitor.data.model.VpnSnapshot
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

    // App version & self-upgrade dialog
    val showAboutDialog: Boolean = false,
    val updateRepo: String = BuildConfig.GITHUB_REPO,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Float = 0f,
    val latestRelease: AppReleaseInfo? = null,
    val downloadedApkPath: String? = null,
    val updateStatusMessage: String? = null,
    val updateError: Boolean = false,

    // Shared UI feedback
    val isLoading: Boolean = false,
    val isActionRunning: Boolean = false,
    val errorBanner: String? = null,
    val snackbarMessage: String? = null,

    // Screen snapshots
    val dashboard: DashboardSnapshot? = null,
    val traffic: TrafficSnapshot? = null,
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
    private val appPrefs = application.getSharedPreferences("er605_app_settings", Application.MODE_PRIVATE)

    private var repository: RouterRepository = LiveRouterRepository(apiClient)
    private var autoRefreshJob: Job? = null

    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        val saved = credStore.load()
        val savedRepo = appPrefs.getString("update_repo", BuildConfig.GITHUB_REPO) ?: BuildConfig.GITHUB_REPO
        _uiState.update {
            it.copy(
                routerUrl = saved.routerUrl,
                username = saved.username,
                password = saved.password,
                rememberCredentials = saved.rememberCredentials,
                updateRepo = savedRepo,
            )
        }
    }

    // ---- Login form setters ----

    fun onRouterUrlChange(value: String) = _uiState.update { it.copy(routerUrl = value, loginError = null) }
    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value, loginError = null) }
    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value, loginError = null, isLockedOut = false) }
    fun onRememberChange(value: Boolean) = _uiState.update { it.copy(rememberCredentials = value) }
    fun dismissTofuPrompt() = _uiState.update { it.copy(tofuPrompt = null) }
    fun consumeSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }
    fun dismissErrorBanner() = _uiState.update { it.copy(errorBanner = null) }
    fun dismissDiagnostics() = _uiState.update { it.copy(diagnosticsOutput = null) }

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
        viewModelScope.launch {
            runCatching { repository.logout() }
            _uiState.update {
                it.copy(
                    isLoggedIn = false,
                    isDemoMode = false,
                    dashboard = null,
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

    fun refreshCurrentTab() {
        when (_uiState.value.selectedTab) {
            MainTab.DASHBOARD -> loadDashboard()
            MainTab.TRAFFIC -> loadTraffic()
            MainTab.CLIENTS -> loadClients()
            MainTab.VPN -> loadVpn()
            MainTab.LOGS -> loadLogs(_uiState.value.logsPage)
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

    private fun loadDashboard() = runRead {
        val data = repository.fetchDashboard()
        _uiState.update { it.copy(dashboard = data) }
    }

    private fun loadTraffic(silent: Boolean = false) = runRead(silent = silent) {
        val data = repository.fetchTraffic()
        _uiState.update { it.copy(traffic = data) }
    }

    private fun loadClients() = runRead {
        val data = repository.fetchClients()
        _uiState.update { it.copy(clients = data) }
    }

    private fun loadVpn() = runRead {
        val data = repository.fetchVpn()
        _uiState.update { it.copy(vpn = data) }
    }

    fun loadLogs(pageNum: Int) = runRead {
        val safePage = pageNum.coerceAtLeast(1)
        val page = repository.fetchLogs(pageNum = safePage, pageSize = 50)
        _uiState.update { it.copy(logs = page, logsPage = safePage) }
    }

    private fun runRead(silent: Boolean = false, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(isLoading = true, errorBanner = null) }
            try {
                block()
                _uiState.update { it.copy(isLoading = false) }
            } catch (e: Exception) {
                handleRuntimeError(e)
            }
        }
    }

    // ---- Write actions ----

    fun connectWan(wanId: Int) = runWrite("Команду підключення WAN$wanId відправлено") {
        repository.connectWan(wanId)
        val data = repository.fetchDashboard()
        _uiState.update { it.copy(dashboard = data) }
    }

    fun disconnectWan(wanId: Int) = runWrite("Команду відключення WAN$wanId відправлено") {
        repository.disconnectWan(wanId)
        val data = repository.fetchDashboard()
        _uiState.update { it.copy(dashboard = data) }
    }

    fun toggleWireGuardPeer(peerId: String, enabled: Boolean) = runWrite(
        if (enabled) "WireGuard peer увімкнено" else "WireGuard peer вимкнено"
    ) {
        repository.setWireGuardPeerEnabled(peerId, enabled)
        val data = repository.fetchVpn()
        _uiState.update { it.copy(vpn = data) }
    }

    fun toggleWireGuardInterface(interfaceId: String, enabled: Boolean) = runWrite(
        if (enabled) "WireGuard інтерфейс увімкнено" else "WireGuard інтерфейс вимкнено"
    ) {
        repository.setWireGuardInterfaceEnabled(interfaceId, enabled)
        val data = repository.fetchVpn()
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
        super.onCleared()
    }
}
