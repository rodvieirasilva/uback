package uback.rodvieirasilva.github.io.ui

import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineScope
import uback.rodvieirasilva.github.io.chat.telegram.TelegramConnectController
import uback.rodvieirasilva.github.io.ui.components.SectionCard
import uback.rodvieirasilva.github.io.ui.components.Field

/**
 * Chat integrations. The whole group is hidden when the configuration declares
 * neither WhatsApp nor Telegram; each integration stays conditional on its own.
 */
@Composable
internal fun ChatsCard(
    hasWhatsapp: Boolean,
    hasTelegram: Boolean,
    whatsappKey: String,
    onWhatsappKeyChange: (String) -> Unit,
    telegramController: TelegramConnectController,
    scope: CoroutineScope,
) {
    if (hasWhatsapp) {
        SectionCard(title = "CHATS") {
            Field(
                label = "WhatsApp 64-digit backup key",
                value = whatsappKey,
                secret = true,
                onChange = onWhatsappKeyChange,
            )
        }
    }
    if (hasTelegram) TelegramCard(telegramController, scope)
}
