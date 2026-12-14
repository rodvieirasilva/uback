package uback.rodvieirasilva.github.io.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceFolderTest {

    @Test
    fun `sanitize keeps a path-safe name`() {
        assertEquals("my-phone", DeviceFolder.sanitize(" My Phone "))
        assertEquals("pixel-8a", DeviceFolder.sanitize("Pixel 8a!"))
        assertEquals("android", DeviceFolder.sanitize("   "))
        assertEquals("android", DeviceFolder.sanitize("!!!"))
    }

    @Test
    fun `resolve prefers the saved folder over the detected name`() {
        assertEquals("saved", DeviceFolder.resolve(AppState(deviceFolder = "saved"), "detected"))
        assertEquals(
            "detected-device",
            DeviceFolder.resolve(AppState(deviceFolder = ""), "Detected Device"),
        )
    }
}
