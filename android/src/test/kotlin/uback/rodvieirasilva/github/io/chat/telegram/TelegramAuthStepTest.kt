package uback.rodvieirasilva.github.io.chat.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class TelegramAuthStepTest {

    @Test
    fun `maps TDLib authorization states to card steps`() {
        for (state in listOf("unconfigured", "uninitialized", "closed", "closing")) {
            assertEquals(state, TelegramAuthStep.CREDENTIALS, TelegramAuthStep.from(state))
        }
        assertEquals(TelegramAuthStep.PHONE, TelegramAuthStep.from("waitPhoneNumber"))
        assertEquals(TelegramAuthStep.CODE, TelegramAuthStep.from("waitCode"))
        assertEquals(TelegramAuthStep.PASSWORD, TelegramAuthStep.from("waitPassword"))
        assertEquals(TelegramAuthStep.READY, TelegramAuthStep.from("ready"))
        assertEquals(TelegramAuthStep.OTHER, TelegramAuthStep.from("initializing"))
        assertEquals(TelegramAuthStep.OTHER, TelegramAuthStep.from("unknown"))
    }
}
