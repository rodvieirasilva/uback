package uback.rodvieirasilva.github.io.schedule

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists the sealed `uback.schedule.v1` payload in SharedPreferences.
 *
 * The AES-256-GCM key lives in AndroidKeyStore (alias [KEY_ALIAS]) and is never exported;
 * each write uses a fresh IV and binds the ciphertext to this app package through AAD.
 */
object ScheduleConfigStore {
    private const val PREFS = "uback_schedule_config"
    private const val KEY_SEALED = "sealed"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "uback_schedule_config_v1"
    private const val AAD_PREFIX = "uback.schedule.v1:"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    fun save(context: Context, config: ScheduleConfig): Boolean = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(aad(context))
        val ciphertext = cipher.doFinal(config.toJson().toString().toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val payload = iv + ciphertext
        prefs(context).edit()
            .putString(KEY_SEALED, Base64.encodeToString(payload, Base64.NO_WRAP))
            .commit()
    }.getOrDefault(false)

    fun load(context: Context): ScheduleConfig? = runCatching {
        val sealed = prefs(context).getString(KEY_SEALED, null) ?: return null
        val payload = Base64.decode(sealed, Base64.NO_WRAP)
        if (payload.size <= IV_BYTES) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(),
            GCMParameterSpec(GCM_TAG_BITS, payload.copyOfRange(0, IV_BYTES)),
        )
        cipher.updateAAD(aad(context))
        val plain = cipher.doFinal(payload.copyOfRange(IV_BYTES, payload.size))
        ScheduleConfig.fromJson(String(plain, Charsets.UTF_8))
    }.getOrNull()

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_SEALED).apply()
    }

    fun hasConfig(context: Context): Boolean =
        prefs(context).getString(KEY_SEALED, null) != null

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun aad(context: Context) =
        (AAD_PREFIX + context.packageName).toByteArray(Charsets.UTF_8)

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }
}
