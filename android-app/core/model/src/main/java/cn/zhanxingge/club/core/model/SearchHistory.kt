package cn.zhanxingge.club.core.model

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import cn.zhanxingge.club.core.network.SearchTerms
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// One instance per app session. Guests share nothing on disk, even in the public demo.
class SearchHistory internal constructor(private val context: Context, private val signedIn: Boolean) {
    private companion object {
        const val ALIAS = "club.local.search"
        val lock = Mutex()
    }
    private var guest = emptyList<String>()
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    suspend fun read(scope: String) = edit(scope) { it }
    suspend fun add(scope: String, value: String) = edit(scope) { SearchTerms.recent(it, value) }
    suspend fun remove(scope: String, value: String) = edit(scope) { it - value }
    suspend fun clear(scope: String) = edit(scope, erase = true) { emptyList() }

    private suspend fun edit(
        scope: String, erase: Boolean = false, action: (List<String>) -> List<String>
    ): List<String> = withContext(Dispatchers.IO) {
        lock.withLock {
            currentCoroutineContext().ensureActive()
            require(scope.isNotEmpty() == signedIn)
            if (!signedIn) return@withLock action(guest).also { guest = it }
            val prefs = context.getSharedPreferences(ALIAS, Context.MODE_PRIVATE)
            val previous = if (erase) emptyList() else prefs.getString(scope, null)?.let {
                SearchTerms.open(key(), scope, it)
            }.orEmpty()
            val next = action(previous)
            if (erase || previous != next) {
                val editor = prefs.edit()
                if (next.isEmpty()) editor.remove(scope)
                else editor.putString(scope, SearchTerms.seal(key(), scope, next))
                currentCoroutineContext().ensureActive()
                check(editor.commit())
            }
            next
        }
    }
}
