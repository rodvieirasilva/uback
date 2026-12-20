package uback.rodvieirasilva.github.io.backup

import org.junit.Assert.assertEquals
import org.junit.Test
import uback.rodvieirasilva.github.io.discovery.CustomFolderSpec
import uback.rodvieirasilva.github.io.settings.RetentionSettings

class SnapshotRetentionTest {

    private val retention = mapOf(
        RetentionSettings.SERVICES to 3,
        RetentionSettings.WHATSAPP to 4,
        RetentionSettings.CONTACTS to 5,
        RetentionSettings.SMS to 6,
        RetentionSettings.CALL_LOGS to 7,
        RetentionSettings.OTHER to 8,
    )

    @Test
    fun `each source family uses its own quota`() {
        assertEquals(3, SnapshotRetention.keep("services", retention))
        assertEquals(3, SnapshotRetention.keep("services/mihomo", retention))
        assertEquals(4, SnapshotRetention.keep("whatsapp/databases", retention))
        assertEquals(5, SnapshotRetention.keep("snapshots/contacts", retention))
        assertEquals(6, SnapshotRetention.keep("snapshots/sms", retention))
        assertEquals(7, SnapshotRetention.keep("snapshots/call-logs", retention))
        assertEquals(8, SnapshotRetention.keep("custom/dji-drone", retention))
    }

    @Test
    fun `missing keys fall back to other, then to the defaults`() {
        assertEquals(8, SnapshotRetention.keep("services", mapOf(RetentionSettings.OTHER to 8)))
        assertEquals(
            RetentionSettings.defaults[RetentionSettings.SERVICES],
            SnapshotRetention.keep("services", emptyMap()),
        )
    }

    @Test
    fun `a source override wins over its type`() {
        val overrides = mapOf("custom/dji" to 2)
        assertEquals(2, SnapshotRetention.keep("custom/dji", retention, overrides))
        assertEquals(2, SnapshotRetention.keep("custom/dji/sub", retention, overrides))
        assertEquals(8, SnapshotRetention.keep("custom/other", retention, overrides))
        // The longest matching source path wins.
        assertEquals(
            3,
            SnapshotRetention.keep(
                "custom/dji/raw",
                retention,
                mapOf("custom/dji" to 2, "custom/dji/raw" to 3),
            ),
        )
    }

    @Test
    fun `overrides come from folder options`() {
        val folders = listOf(
            CustomFolderSpec(
                id = "custom.dji",
                relativePath = "DJI",
                remoteSubpath = "custom/dji",
                retention = 2,
            ),
            CustomFolderSpec(id = "custom.x", relativePath = "X", remoteSubpath = "custom/x"),
        )
        assertEquals(mapOf("custom/dji" to 2), SnapshotRetention.overrides(folders))
    }
}
