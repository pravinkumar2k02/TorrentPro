package com.torrentpro.app.data.engine

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Signs the file paths in stream links, so the stream server only hands out files that
 * this app asked for. A link cannot be edited to point at another file.
 */
class UrlSigner(private val key: ByteArray) {

    fun sign(value: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(key, ALGORITHM))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).toHex()
    }

    fun verify(value: String, signature: String): Boolean =
        MessageDigest.isEqual(sign(value).toByteArray(), signature.toByteArray())

    companion object {
        private const val ALGORITHM = "HmacSHA256"
        private const val PREFS = "stream_key"
        private const val KEY = "key"

        /** The key is kept, so links stay valid when Android restarts the app. */
        fun forApp(context: Context): UrlSigner {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val hex = prefs.getString(KEY, null) ?: ByteArray(32)
                .also { SecureRandom().nextBytes(it) }
                .toHex()
                .also { prefs.edit().putString(KEY, it).apply() }
            return UrlSigner(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        }

        private fun ByteArray.toHex() = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
