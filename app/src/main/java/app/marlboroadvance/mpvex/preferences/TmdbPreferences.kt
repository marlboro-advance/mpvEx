package app.marlboroadvance.mpvex.preferences

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.marlboroadvance.mpvex.preferences.preference.PreferenceStore
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores the user's TMDB credential encrypted with an Android Keystore AES key. */
class TmdbPreferences(preferenceStore: PreferenceStore) {
  private val encryptedApiKey = preferenceStore.getString("tmdb_api_key_encrypted")

  fun getApiKey(): String = runCatching { decrypt(encryptedApiKey.get()) }.getOrDefault("")

  fun setApiKey(value: String): Result<Unit> = runCatching {
    val key = value.trim()
    if (key.isEmpty()) encryptedApiKey.delete() else encryptedApiKey.set(encrypt(key))
  }

  private fun encrypt(value: String): String {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, secretKey())
    val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
    return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
  }

  private fun decrypt(value: String): String {
    if (value.isBlank()) return ""
    val payload = Base64.decode(value, Base64.NO_WRAP)
    require(payload.size > IV_LENGTH) { "Stored TMDB key is invalid" }
    val iv = payload.copyOfRange(0, IV_LENGTH)
    val encrypted = payload.copyOfRange(IV_LENGTH, payload.size)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
    return cipher.doFinal(encrypted).toString(Charsets.UTF_8)
  }

  private fun secretKey(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
      init(
        KeyGenParameterSpec.Builder(
          KEY_ALIAS,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setRandomizedEncryptionRequired(true)
          .build(),
      )
      generateKey()
    }
  }

  private companion object {
    const val KEY_ALIAS = "mpvex_tmdb_api_key"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val IV_LENGTH = 12
    const val TAG_LENGTH_BITS = 128
  }
}
