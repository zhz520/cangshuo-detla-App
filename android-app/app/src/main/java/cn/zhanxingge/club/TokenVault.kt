package cn.zhanxingge.club

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class TokenVault(context: Context) {
    private val alias = "club.session"
    private val prefs = context.getSharedPreferences(alias, Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun load(): String = runCatching {
        val raw = prefs.getString("session", null) ?: return ""
        val bytes = Base64.decode(raw,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes,0,12))
        cipher.doFinal(bytes,12,bytes.size-12).decodeToString()
    }.getOrDefault("")

    // The session cannot be resurrected by process death between local exit and remote revocation.
    fun save(token: String): Boolean {
        if (token.isEmpty()) {
            if (runCatching { prefs.edit().remove("session").commit() }.getOrDefault(false)) return true
            // If preferences cannot be written, invalidate only this app's session-encryption alias.
            return runCatching {
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (store.containsAlias(alias)) store.deleteEntry(alias)
                !store.containsAlias(alias)
            }.getOrDefault(false)
        }
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE,key())
            val bytes = cipher.iv + cipher.doFinal(token.encodeToByteArray())
            prefs.edit().putString("session",Base64.encodeToString(bytes,Base64.NO_WRAP)).commit()
        }.getOrDefault(false)
    }
}
