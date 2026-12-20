package uback.rodvieirasilva.github.io.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import uback.rodvieirasilva.github.io.chat.telegram.TelegramAuthStep
import uback.rodvieirasilva.github.io.chat.telegram.TelegramConnectController

/** Telegram login card: credentials -> phone -> code -> 2FA -> ready. */
@Composable
internal fun TelegramCard(controller: TelegramConnectController, scope: CoroutineScope) {
    val state by controller.authState.collectAsState()
    val message by controller.message.collectAsState()
    val apiId by controller.apiId.collectAsState()
    val step = TelegramAuthStep.from(state)

    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("TELEGRAM")
            Text("State: $state", style = MaterialTheme.typography.bodySmall)
            when (step) {
                TelegramAuthStep.CREDENTIALS -> {
                    Field("API id", apiId, onChange = { controller.apiId.value = it })
                    var hash by remember { mutableStateOf("") }
                    Field("API hash", hash, secret = true, onChange = { hash = it })
                    OutlinedButton(onClick = { scope.launch { controller.connect(hash) } }) {
                        Text("Connect")
                    }
                }

                TelegramAuthStep.PHONE -> {
                    var phone by remember { mutableStateOf("") }
                    Field("Phone (+country code)", phone, onChange = { phone = it })
                    OutlinedButton(onClick = { scope.launch { controller.sendPhone(phone) } }) {
                        Text("Send phone")
                    }
                }

                TelegramAuthStep.CODE -> {
                    var code by remember { mutableStateOf("") }
                    Field("Login code", code, onChange = { code = it })
                    OutlinedButton(onClick = { scope.launch { controller.sendCode(code) } }) {
                        Text("Send code")
                    }
                }

                TelegramAuthStep.PASSWORD -> {
                    var password by remember { mutableStateOf("") }
                    Field("2FA password", password, secret = true, onChange = { password = it })
                    OutlinedButton(onClick = { scope.launch { controller.sendPassword(password) } }) {
                        Text("Send password")
                    }
                }

                TelegramAuthStep.READY -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Connected", modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { scope.launch { controller.logout() } }) {
                        Text("Log out")
                    }
                }

                TelegramAuthStep.OTHER -> OutlinedButton(
                    onClick = { scope.launch { controller.refresh() } },
                ) { Text("Refresh") }
            }
            message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
