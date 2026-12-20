package uback.rodvieirasilva.github.io.chat.telegram

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.settings.AppPreferences

/** Which controls the Connect card shows for the current TDLib auth state. */
enum class TelegramAuthStep {
    CREDENTIALS,
    PHONE,
    CODE,
    PASSWORD,
    READY,
    OTHER,
    ;

    companion object {
        fun from(state: String): TelegramAuthStep = when (state) {
            "unconfigured", "uninitialized", "closed", "closing" -> CREDENTIALS
            "waitPhoneNumber" -> PHONE
            "waitCode" -> CODE
            "waitPassword" -> PASSWORD
            "ready" -> READY
            else -> OTHER
        }
    }
}

/**
 * Drives the TDLib authorization flow from the Settings card. Credentials are
 * persisted (the hash through [AppPreferences]' keystore-backed store), the
 * blocking TDLib calls run on IO.
 */
class TelegramConnectController(context: Context, private val prefs: AppPreferences) {
    private val appContext = context.applicationContext

    val authState = MutableStateFlow("uninitialized")
    val message = MutableStateFlow<String?>(null)
    val apiId = MutableStateFlow(prefs.telegramApiId())

    suspend fun refresh() = io {
        apply(TelegramClientManager.getAuthState())
    }

    suspend fun connect(apiHash: String) = io {
        val id = apiId.value.trim().toIntOrNull()
        if (id == null || id <= 0) {
            message.value = "Enter a numeric API id"
            return@io
        }
        val hash = apiHash.trim().ifEmpty { prefs.telegramApiHash() }
        if (hash.isBlank()) {
            message.value = "Enter the API hash"
            return@io
        }
        prefs.saveTelegramCredentials(apiId.value, hash)
        apply(TelegramClientManager.ensureInitialized(appContext, id, hash))
    }

    suspend fun sendPhone(phone: String) = io {
        apply(TelegramClientManager.sendPhoneNumber(phone.trim()))
    }

    suspend fun sendCode(code: String) = io {
        apply(TelegramClientManager.sendCode(code.trim()))
    }

    suspend fun sendPassword(password: String) = io {
        apply(TelegramClientManager.sendPassword(password))
    }

    suspend fun logout() = io {
        apply(TelegramClientManager.logout(appContext))
    }

    private fun apply(state: Map<String, Any?>) {
        authState.value = (state["state"] as? String) ?: "unknown"
        (state["error"] as? String)?.takeIf { it.isNotBlank() }?.let { message.value = it }
    }

    private suspend fun io(block: () -> Unit) {
        withContext(Dispatchers.IO) {
            runCatching(block).onFailure { message.value = it.message ?: "Telegram failed" }
        }
    }
}
