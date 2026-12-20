package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class RetentionSettingsTest {

    @Test
    fun `normalize fills defaults and clamps negatives`() {
        val values = RetentionSettings.normalize(
            mapOf(
                RetentionSettings.SMS to -3,
                RetentionSettings.CONTACTS to 20,
            ),
        )
        assertEquals(0, values[RetentionSettings.SMS])
        assertEquals(20, values[RetentionSettings.CONTACTS])
        assertEquals(
            RetentionSettings.defaults[RetentionSettings.SERVICES],
            values[RetentionSettings.SERVICES],
        )
    }

    @Test
    fun `encode and decode round-trip every key`() {
        val values = RetentionSettings.defaults + (RetentionSettings.OTHER to 3)
        assertEquals(RetentionSettings.normalize(values), RetentionSettings.decode(RetentionSettings.encode(values)))
    }

    @Test
    fun `decode falls back to defaults for missing or broken data`() {
        assertEquals(RetentionSettings.defaults, RetentionSettings.decode(null))
        assertEquals(RetentionSettings.defaults, RetentionSettings.decode(""))
        assertEquals(RetentionSettings.defaults, RetentionSettings.decode("not json"))
    }
}
