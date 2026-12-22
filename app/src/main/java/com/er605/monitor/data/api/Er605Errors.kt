package com.er605.monitor.data.api

import com.er605.monitor.data.security.CertificateInfo

sealed class Er605Exception(override val message: String, cause: Throwable? = null) :
    Exception(message, cause) {

    class InvalidCredentials(
        val errorCode: String,
        val failureCount: Int? = null,
        val attemptsAllowed: Int? = null,
    ) : Er605Exception(
        buildString {
            append("Невірний логін або пароль (код $errorCode)")
            if (failureCount != null && attemptsAllowed != null) {
                val left = (attemptsAllowed - failureCount).coerceAtLeast(0)
                append(". Залишилось спроб: $left із $attemptsAllowed")
            }
        }
    )

    class SessionExpired(val errorCode: String) :
        Er605Exception("Сесія закінчилась (код $errorCode). Потрібен повторний вхід.")

    /** Code 709: MUST NEVER trigger auto-retry to avoid extending router lockout. */
    class LoginLockedOut :
        Er605Exception("Перевищено ліміт спроб входу (код 709). Зачекайте перед наступною спробою.")

    /** Code 710: Another session is already active on the router. */
    class SessionConflict(
        val loggedInUser: String?,
        val loggedInIp: String?,
        val loggedInMac: String?,
    ) : Er605Exception(
        "Конфлікт сесії (код 710): активний користувач ${loggedInUser ?: "unknown"}" +
            (loggedInIp?.let { " з IP $it" } ?: "") +
            (loggedInMac?.let { " ($it)" } ?: "")
    )

    /** Code 711: Current session was evicted because someone else logged in. */
    class KickedByAnotherUser :
        Er605Exception("Хтось інший увійшов у роутер (код 711). Увійдіть повторно.")

    class EntryError(val errorCode: String, detail: String) :
        Er605Exception("$detail (код $errorCode)")

    class InvalidOperation(val detail: String = "Недопустима операція або непідтримуваний endpoint") :
        Er605Exception("$detail (код 1014)")

    class GenericApiError(val errorCode: String, val detail: String = "Операція не вдалась") :
        Er605Exception("$detail (код $errorCode)")

    class ServerLuaError(
        val httpCode: Int,
        val bodySnippet: String,
        val endpointPath: String = "",
    ) : Er605Exception(
        buildString {
            append("Помилка сервера роутера HTTP $httpCode")
            if (endpointPath.isNotBlank()) append(" [$endpointPath]")
            append(": ${bodySnippet.take(160)}")
        }
    )

    class UntrustedCertificate(val certInfo: CertificateInfo) :
        Er605Exception("Невідомий самопідписаний сертифікат для ${certInfo.host}")

    class CertificateMismatch(val expectedSha256: String, val certInfo: CertificateInfo) :
        Er605Exception("УВАГА: Сертифікат роутера ${certInfo.host} змінився!")

    class NetworkError(detail: String, cause: Throwable? = null) :
        Er605Exception("Помилка мережі: $detail", cause)
}
