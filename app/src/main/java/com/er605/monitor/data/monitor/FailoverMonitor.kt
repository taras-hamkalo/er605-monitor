package com.er605.monitor.data.monitor

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.er605.monitor.MainActivity
import com.er605.monitor.R
import com.er605.monitor.data.network.PublicIpInfo
import com.er605.monitor.data.network.PublicIpLookupService
import java.util.concurrent.TimeUnit

data class ProviderBaseline(
    val isp: String,
    val asn: String,
    val ip: String,
)

data class FailoverEvent(
    val previousProvider: String,
    val currentProvider: String,
    val currentIp: String,
    val location: String,
)

object FailoverDetector {
    /**
     * Returns a [FailoverEvent] when the active internet provider (ASN or ISP name) changed
     * compared to [previous]. Pure DHCP IP renewals within the same provider do not trigger alerts.
     */
    fun detectProviderChange(
        previous: ProviderBaseline?,
        current: PublicIpInfo,
    ): FailoverEvent? {
        if (previous == null) return null
        val prevAsn = previous.asn.trim().uppercase()
        val currAsn = current.asn.trim().uppercase()
        val prevIsp = previous.isp.trim().lowercase()
        val currIsp = current.isp.trim().lowercase()

        val providerChanged = when {
            prevAsn.isNotBlank() && currAsn.isNotBlank() -> prevAsn != currAsn
            prevIsp.isNotBlank() && currIsp.isNotBlank() -> prevIsp != currIsp
            else -> false
        }
        if (!providerChanged) return null

        val prevLabel = listOf(previous.isp, previous.asn).filter { it.isNotBlank() }.joinToString(" · ")
            .ifBlank { previous.ip }
        val currLabel = current.displayProviderWithAsn.ifBlank { current.ip }
        return FailoverEvent(
            previousProvider = prevLabel,
            currentProvider = currLabel,
            currentIp = current.ip,
            location = current.displayLocation,
        )
    }
}

object FailoverNotificationHelper {
    const val CHANNEL_ID = "er605_failover"
    private const val NOTIFICATION_ID_FAILOVER = 6051
    private const val NOTIFICATION_ID_TEST = 6052

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Сповіщення про Failover WAN",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Повідомляє, коли ER605 перемикає активного інтернет-провайдера (WAN failover)"
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showFailoverNotification(context: Context, event: FailoverEvent): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val locationSuffix = if (event.location.isNotBlank()) " · ${event.location}" else ""
        val text = "Було: ${event.previousProvider}\nЗараз: ${event.currentProvider}\nIP: ${event.currentIp}$locationSuffix"

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("ER605: Зміна провайдера (Failover)")
            .setContentText("${event.previousProvider} → ${event.currentProvider}")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_FAILOVER, notification)
            true
        }.getOrDefault(false)
    }

    fun showTestNotification(context: Context): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannel(context)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("ER605 Monitor · Тест сповіщень")
            .setContentText("Сповіщення про зміну провайдера (Failover) активні на цьому пристрої.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_TEST, notification)
            true
        }.getOrDefault(false)
    }
}

object FailoverMonitorScheduler {
    private const val WORK_NAME = "er605_failover_monitor"
    private const val PREFS_NAME = "er605_failover_state"
    private const val KEY_LAST_ISP = "last_wifi_isp"
    private const val KEY_LAST_ASN = "last_wifi_asn"
    private const val KEY_LAST_IP = "last_wifi_ip"

    fun schedule(context: Context) {
        FailoverNotificationHelper.ensureChannel(context)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .build()

        val request = PeriodicWorkRequestBuilder<FailoverMonitorWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * Updates the persisted Wi-Fi provider baseline and optionally fires a notification if the ISP/ASN changed.
     * Skips silently when not on Wi-Fi to avoid false alerts on cellular data.
     */
    fun recordObservedWifiProvider(
        context: Context,
        current: PublicIpInfo,
        allowNotify: Boolean,
    ): FailoverEvent? {
        if (!isOnWifi(context)) return null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prevIsp = prefs.getString(KEY_LAST_ISP, "").orEmpty()
        val prevAsn = prefs.getString(KEY_LAST_ASN, "").orEmpty()
        val prevIp = prefs.getString(KEY_LAST_IP, "").orEmpty()

        val previous = if (prevIsp.isNotBlank() || prevAsn.isNotBlank()) {
            ProviderBaseline(isp = prevIsp, asn = prevAsn, ip = prevIp)
        } else {
            null
        }

        val event = FailoverDetector.detectProviderChange(previous, current)

        prefs.edit()
            .putString(KEY_LAST_ISP, current.isp)
            .putString(KEY_LAST_ASN, current.asn)
            .putString(KEY_LAST_IP, current.ip)
            .apply()

        if (event != null && allowNotify) {
            FailoverNotificationHelper.showFailoverNotification(context, event)
        }
        return event
    }
}

class FailoverMonitorWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!FailoverMonitorScheduler.isOnWifi(applicationContext)) {
            return Result.success()
        }
        return try {
            val info = PublicIpLookupService().fetchCurrentExitIp()
            FailoverMonitorScheduler.recordObservedWifiProvider(
                context = applicationContext,
                current = info,
                allowNotify = true,
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
