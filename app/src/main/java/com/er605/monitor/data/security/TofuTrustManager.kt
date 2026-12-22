package com.er605.monitor.data.security

import android.content.Context
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

data class CertificateInfo(
    val host: String,
    val sha256Fingerprint: String,
    val subject: String,
    val issuer: String,
    val validFrom: String,
    val validUntil: String,
)

class UntrustedCertificateException(val certInfo: CertificateInfo) :
    CertificateException("Untrusted self-signed certificate for ${certInfo.host}")

class CertificateMismatchException(
    val expectedSha256: String,
    val certInfo: CertificateInfo,
) : CertificateException("Pinned certificate mismatch for ${certInfo.host}")

interface CertificatePinStore {
    fun getPinnedFingerprint(host: String): String?
    fun pinFingerprint(host: String, sha256Fingerprint: String)
    fun clearPin(host: String)
}

class InMemoryCertificatePinStore : CertificatePinStore {
    private val pins = mutableMapOf<String, String>()
    override fun getPinnedFingerprint(host: String): String? = pins[host.lowercase()]
    override fun pinFingerprint(host: String, sha256Fingerprint: String) {
        pins[host.lowercase()] = sha256Fingerprint
    }
    override fun clearPin(host: String) {
        pins.remove(host.lowercase())
    }
}

class SharedPrefsCertificatePinStore(context: Context) : CertificatePinStore {
    private val prefs = context.getSharedPreferences("er605_cert_pins", Context.MODE_PRIVATE)

    override fun getPinnedFingerprint(host: String): String? =
        prefs.getString("pin_${host.lowercase()}", null)

    override fun pinFingerprint(host: String, sha256Fingerprint: String) {
        prefs.edit().putString("pin_${host.lowercase()}", sha256Fingerprint).apply()
    }

    override fun clearPin(host: String) {
        prefs.edit().remove("pin_${host.lowercase()}").apply()
    }
}

/**
 * Trust-On-First-Use (TOFU) X509TrustManager tailored for ER605's self-signed HTTPS cert.
 *
 * - If a certificate's SHA-256 fingerprint matches the user-pinned fingerprint for [targetHost],
 *   the connection is trusted.
 * - If no fingerprint is pinned yet, throws [UntrustedCertificateException] so the UI can
 *   prompt the user to inspect and confirm the fingerprint.
 * - If the fingerprint differs from the previously pinned one, throws [CertificateMismatchException]
 *   to alert the user about a possible MITM or router reset.
 */
class TofuTrustManager(
    private val targetHostProvider: () -> String,
    private val pinStore: CertificatePinStore,
) : X509TrustManager {

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        // Not used on client side
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull()
            ?: throw CertificateException("Empty server certificate chain")

        val host = targetHostProvider().lowercase()
        val sha256 = computeSha256Fingerprint(leaf)
        val info = leaf.toCertificateInfo(host, sha256)

        val pinned = pinStore.getPinnedFingerprint(host)
        when {
            pinned == null -> throw UntrustedCertificateException(info)
            !pinned.equals(sha256, ignoreCase = true) ->
                throw CertificateMismatchException(pinned, info)
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    fun createSslSocketFactory(): SSLSocketFactory {
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(this), null)
        return context.socketFactory
    }

    /**
     * ER605 self-signed certs typically have CN=tplink or lack LAN IP SANs.
     * Trust is enforced cryptographically by exact leaf SHA-256 pinning in [checkServerTrusted],
     * while hostname verification checks that the peer matches the configured router host.
     */
    fun createHostnameVerifier(): HostnameVerifier = HostnameVerifier { hostname, _ ->
        hostname.equals(targetHostProvider(), ignoreCase = true)
    }

    companion object {
        fun computeSha256Fingerprint(cert: X509Certificate): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            return digest.joinToString(":") { "%02X".format(it) }
        }

        private fun X509Certificate.toCertificateInfo(
            host: String,
            sha256: String,
        ): CertificateInfo {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            return CertificateInfo(
                host = host,
                sha256Fingerprint = sha256,
                subject = subjectX500Principal.name,
                issuer = issuerX500Principal.name,
                validFrom = fmt.format(notBefore),
                validUntil = fmt.format(notAfter),
            )
        }
    }
}
