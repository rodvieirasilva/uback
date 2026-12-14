package uback.rodvieirasilva.github.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uback.rodvieirasilva.github.io.schedule.ScheduleConfig
import uback.rodvieirasilva.github.io.schedule.ScheduleConfigStore

/** AndroidKeyStore needs a real device/emulator, so sealing is covered here, not on the JVM. */
@RunWith(AndroidJUnit4::class)
class ScheduleConfigStoreTest {
    @Test
    fun sealAndUnsealRoundTrip() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ScheduleConfigStore.clear(context)
        val config = ScheduleConfig(
            enabled = true,
            host = "nas",
            share = "backup",
            username = "user",
            password = "secret",
            enabledSourceIds = setOf("camera.images", "whatsapp.deltas"),
            deviceFolder = "pixel",
        )

        assertTrue(ScheduleConfigStore.save(context, config))
        assertTrue(ScheduleConfigStore.hasConfig(context))
        val loaded = ScheduleConfigStore.load(context)
        assertNotNull(loaded)
        assertEquals("nas", loaded!!.host)
        assertEquals("secret", loaded.password)
        assertEquals(setOf("camera.images", "whatsapp.deltas"), loaded.enabledSourceIds)
        assertEquals("pixel", loaded.deviceFolder)

        ScheduleConfigStore.clear(context)
        assertNull(ScheduleConfigStore.load(context))
    }
}
