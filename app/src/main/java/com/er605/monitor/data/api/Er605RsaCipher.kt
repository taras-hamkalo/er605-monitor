package com.er605.monitor.data.api

import java.math.BigInteger

/**
 * Implements TP-Link ER605's custom RSA password encryption (see API map §3):
 *
 * 1. Concatenate `password + "_" + uptime` as UTF-8 bytes.
 * 2. Right-pad with 0x00 bytes (NOT PKCS#1) to the RSA key byte length.
 * 3. Compute raw textbook RSA: `c = m^e mod n`.
 * 4. Format as lowercase hex, left-padded with '0' to at least 256 characters.
 */
object Er605RsaCipher {

    fun encryptPassword(
        password: String,
        uptime: String,
        modulusHex: String,
        exponentHex: String,
    ): String {
        val cleanN = modulusHex.trim()
        val cleanE = exponentHex.trim()
        require(cleanN.isNotEmpty() && cleanE.isNotEmpty()) {
            "RSA modulus and exponent must not be empty"
        }

        val keyBytes = (cleanN.length + 1) / 2
        val plainBytes = "${password}_${uptime}".toByteArray(Charsets.UTF_8)
        require(plainBytes.size <= keyBytes) {
            "Plaintext (${plainBytes.size} bytes) exceeds RSA key length ($keyBytes bytes)"
        }

        val padded = ByteArray(keyBytes)
        plainBytes.copyInto(padded, destinationOffset = 0)

        val message = BigInteger(1, padded)
        val modulus = BigInteger(cleanN, 16)
        val exponent = BigInteger(cleanE, 16)

        require(message < modulus) {
            "Padded message must be strictly less than RSA modulus"
        }

        val cipher = message.modPow(exponent, modulus)
        val targetHexLen = maxOf(256, cleanN.length)
        return cipher.toString(16).lowercase().padStart(targetHexLen, '0')
    }
}
