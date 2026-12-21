package uback.rodvieirasilva.github.io.e2e

import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.settings.SelfExports

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uback.rodvieirasilva.github.io.backup.BackupForegroundService
import uback.rodvieirasilva.github.io.model.BackupItemPayload
import uback.rodvieirasilva.github.io.model.BackupJobRequest
import uback.rodvieirasilva.github.io.backup.BackupSessionBus
import uback.rodvieirasilva.github.io.model.CustomFolderSpec
import uback.rodvieirasilva.github.io.discovery.MediaDiscovery
import uback.rodvieirasilva.github.io.discovery.MediaSourceClassifier
import uback.rodvieirasilva.github.io.transfer.MediaCleaner
import uback.rodvieirasilva.github.io.transfer.S3BackupClient
import uback.rodvieirasilva.github.io.transfer.SmbConnectionConfig
import uback.rodvieirasilva.github.io.transfer.SmbTransferClient
import uback.rodvieirasilva.github.io.transfer.TransferOutcome
import uback.rodvieirasilva.github.io.SourceCatalog
import uback.rodvieirasilva.github.io.UbackLog

/**
 * Instrumented E2E of the backup engine on a device with the seeded media and
 * the local SMB2 server (scripts/e2e_emulator.sh).
 *
 * Covers the invariants the old Flutter E2E proved: classification into the
 * pinned source ids, global oldest-first ordering and per-source caps, a real
 * verified SMB transfer with SHA-256 read-back, and the deletion gate.
 */
@RunWith(AndroidJUnit4::class)
class BackupEngineE2eTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val args: Bundle get() = InstrumentationRegistry.getArguments()
    private val whatsappKey: String get() = args.getString("whatsappKey") ?: ""

    private fun count(stats: Map<String, Map<String, Any>>, id: String): Long =
        (stats[id]?.get("count") as? Number)?.toLong() ?: 0L

    @Test
    fun seededMediaClassifiesIntoThePinnedSources() {
        val stats = MediaDiscovery.getSourceStats(context, emptyList(), whatsappKey)

        assertEquals(2L, count(stats, "camera.images"))
        assertEquals(1L, count(stats, "camera.videos"))
        assertEquals(1L, count(stats, "screenshots"))
        assertEquals(1L, count(stats, "screen_recordings"))
        assertEquals(1L, count(stats, "whatsapp.received.audios"))
        assertEquals(1L, count(stats, "whatsapp.received.documents"))
        assertEquals(1L, count(stats, "whatsapp.sent.videos"))
        // Databases are read-only user files; the delta is a generated file.
        assertEquals(2L, count(stats, "whatsapp.databases"))
        assertEquals(1L, count(stats, "recordings"))
        assertEquals(1L, count(stats, "documents"))
    }

    @Test
    fun discoverOrdersOldestFirstAndCapsPerSource() {
        val all = MediaDiscovery.discover(
            context,
            enabledSources = MediaSourceClassifier.ALL_BUILTIN_SOURCE_IDS,
            whatsappKey = whatsappKey,
        )
        assertTrue("expected discovered items", all.isNotEmpty())

        val capped = MediaDiscovery.discover(
            context,
            enabledSources = MediaSourceClassifier.ALL_BUILTIN_SOURCE_IDS,
            perSourceLimit = 1,
            whatsappKey = whatsappKey,
        )
        assertTrue("cap must reduce the list", capped.size < all.size)
        assertEquals(capped.size, capped.map { it.sourceId }.toSet().size)
        capped.zipWithNext().forEach { (a, b) ->
            assertTrue("oldest-first", a.createdAtMs <= b.createdAtMs)
        }
    }

    @Test
    fun customFolderIsDiscoveredAndClassified() {
        val spec = CustomFolderSpec(
            id = "custom.dji-media",
            relativePath = "DJI/Media",
            remoteSubpath = "custom/dji-media",
        )
        val stats = MediaDiscovery.getSourceStats(context, listOf(spec), whatsappKey)
        assertEquals(1L, count(stats, "custom.dji-media"))

        val items = MediaDiscovery.discover(
            context,
            enabledSources = setOf("custom.dji-media"),
            customFolders = listOf(spec),
            whatsappKey = whatsappKey,
        )
        assertTrue(items.isNotEmpty())
        assertEquals("custom.dji-media", items.first().sourceId)
        assertEquals("custom/dji-media", items.first().sourceFolder)
    }

    @Test
    fun fullServiceCopyRunTransfersTheSelection() {
        val items = MediaDiscovery.discover(
            context,
            enabledSources = setOf("camera.images"),
            whatsappKey = whatsappKey,
        )
        assertTrue("expected camera images", items.isNotEmpty())
        val config = SmbConnectionConfig(
            host = "10.0.2.2",
            port = 4455,
            share = "safe",
            basePath = "local/phone",
            username = "testuser",
            password = "testpass",
            domain = "",
        )
        BackupSessionBus.pendingRequest = BackupJobRequest(
            smbConfig = config,
            mode = "copy",
            deviceFolder = "rodrigo",
            items = items.map { item ->
                BackupItemPayload(
                    id = item.id,
                    contentUri = item.contentUri,
                    fileName = item.fileName,
                    localPath = item.localPath,
                    sourceFolder = item.sourceFolder,
                    sizeBytes = item.sizeBytes,
                    createdAtMs = item.createdAtMs,
                    isSnapshot = item.isSnapshot,
                    isReadOnly = item.isReadOnly,
                    deltaScope = item.deltaScope,
                    deltaMaxRowId = item.deltaMaxRowId,
                    remoteDirRel = item.remoteDirRel,
                )
            },
            destinationType = "smb_nas",
            trigger = "manual",
        )
        androidx.core.content.ContextCompat.startForegroundService(
            context,
            android.content.Intent(context, BackupForegroundService::class.java).apply {
                action = BackupForegroundService.ACTION_START
            },
        )

        val deadline = android.os.SystemClock.elapsedRealtime() + 180_000
        var event: Map<String, Any?> = emptyMap()
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(500)
            event = BackupSessionBus.latestEvent
            if (event["state"] in setOf("completed", "error", "cancelled")) break
        }
        // This is the regression guard for "it stops after the list completes".
        assertEquals("completed", event["state"])
        assertTrue(((event["transferred"] as? Number)?.toInt() ?: 0) > 0)

        SmbTransferClient(config).use { client ->
            client.reconnect()
            // Share-relative path: base path + device folder + source dir.
            val remote = client.readSmallFileBytes(
                "local/phone/rodrigo/camera/2023/01/IMG_20230110_090000.jpg",
            )
            assertTrue("uploaded file missing on the NAS", remote != null)
        }
    }

    /**
     * Chaos mode (UBACK_E2E_CHAOS=1): the local SMB server sits behind a proxy
     * that throttles traffic and drops the connection once mid-transfer, so a
     * successful verified transfer proves retry + reconnect.
     */
    @Test
    fun transferSurvivesSlowLinkAndMidTransferDisconnect() {
        org.junit.Assume.assumeTrue(
            "chaos mode only (UBACK_E2E_CHAOS=1)",
            args.getString("chaos") == "1",
        )
        val local = File("/sdcard/DCIM/Camera/VID_20240315_120000.mp4")
        assertTrue("chaos seed missing: ${local.path}", local.isFile)
        assertTrue("chaos seed should be big enough to be torn", local.length() > 512 * 1024)

        val config = SmbConnectionConfig(
            host = "10.0.2.2",
            port = 4455,
            share = "safe",
            basePath = "local/phone",
            username = "testuser",
            password = "testpass",
            domain = "",
        )
        SmbTransferClient(config).use { client ->
            client.reconnect()
            val result = client.backupFileWithVerification(
                localFile = local,
                remoteDirRel = "chaos/${System.currentTimeMillis()}",
                fileName = local.name,
                createdAtMs = System.currentTimeMillis(),
                onStage = {},
                onBytesProgress = {},
                isCancelled = { false },
            )
            assertEquals(TransferOutcome.TRANSFERRED_VERIFIED, result.outcome)
        }
    }

    @Test
    fun verifiedTransferUploadsAndReadsBackTheSameSha256() {
        val local = File("/sdcard/DCIM/Camera/IMG_20230110_090000.jpg")
        assertTrue("seeded camera image missing: ${local.path}", local.isFile)

        val config = SmbConnectionConfig(
            host = "10.0.2.2",
            port = 4455,
            share = "safe",
            basePath = "local/phone",
            username = "testuser",
            password = "testpass",
            domain = "",
        )
        val remoteDir = "e2e/${System.currentTimeMillis()}"

        SmbTransferClient(config).use { client ->
            client.reconnect()
            val result = client.backupFileWithVerification(
                localFile = local,
                remoteDirRel = remoteDir,
                fileName = local.name,
                createdAtMs = System.currentTimeMillis(),
                onStage = {},
                onBytesProgress = {},
                isCancelled = { false },
            )
            assertEquals(TransferOutcome.TRANSFERRED_VERIFIED, result.outcome)

            val remote = client.readSmallFileBytes("$remoteDir/${local.name}")
            assertTrue("remote read-back failed", remote != null)
            assertEquals(sha256(local), sha256(remote!!))
        }
    }

    @Test
    fun s3TransferUploadsAndVerifies() {
        val config = S3BackupClient.S3Config(
            endpoint = "http://10.0.2.2:9009",
            region = "us-east-1",
            bucket = "uback-e2e",
            prefix = "e2e",
            accessKey = "e2ekey",
            secretKey = "e2esecret",
        )
        val (connected, message) = S3BackupClient.testConnection(config)
        assertTrue("S3 connection: $message", connected)

        val local = File("/sdcard/DCIM/Camera/IMG_20230110_090000.jpg")
        assertTrue("seeded camera image missing", local.isFile)
        val outcome = S3BackupClient.uploadAndVerify(
            config,
            local,
            "camera/${System.currentTimeMillis()}/${local.name}",
        )
        assertTrue("expected a real upload", !outcome.skipped)
        assertTrue("expected bytes transferred", outcome.bytesTransferred > 0)
        assertTrue("expected a sha256", outcome.sha256.isNotEmpty())
    }

    @Test
    fun selfExportsAreDiscoverable() {
        UbackLog.attachFileSink(SelfExports.logDir(context))
        UbackLog.w("UBackE2E", "self export marker")
        assertTrue(
            "config export not written",
            SelfExports.writeConfig(context, AppPreferences(context).load()) != null,
        )

        val stats = MediaDiscovery.getSourceStats(context, SelfExports.specs(context), whatsappKey)
        assertEquals(1L, count(stats, SelfExports.CONFIG_ID))
        assertTrue("no run log discovered", count(stats, SelfExports.LOGS_ID) >= 1L)
    }

    @Test
    fun identicalSnapshotIsSkippedAndRetentionKeepsDistinct() {
        val config = SmbConnectionConfig(
            host = "10.0.2.2",
            port = 4455,
            share = "safe",
            basePath = "local/phone",
            username = "testuser",
            password = "testpass",
            domain = "",
        )
        val device = "rodrigo"
        // Unique per run: the share is reused between test runs.
        val source = "e2e-snapshots-${System.currentTimeMillis()}"
        // The service prefixes basePath + device; the client path is share-relative.
        val root = "${config.basePath}/$device/$source"
        val oldStamp = "20260101_010101"
        val dupStamp = "20260102_020202"
        val sameStamp = "20260103_030303"
        val changedStamp = "20260104_040404"
        val local = File(context.cacheDir, "e2e-snapshot.txt").apply {
            writeText("same snapshot payload")
        }

        SmbTransferClient(config).use { client ->
            client.reconnect()
            client.writeSmallFileVerified("$root/$oldStamp", "data.txt", local.readBytes())
            client.writeSmallFileVerified("$root/$dupStamp", "data.txt", local.readBytes())

            // The newest snapshot already holds this file: skip the copy and
            // do not leave an empty timestamp folder behind.
            val skippedRun = runService(
                snapshotRequest(config, local, device, source, sameStamp),
            )
            assertEquals("completed", skippedRun["state"])
            assertEquals(1, (skippedRun["skipped"] as? Number)?.toInt())
            assertEquals(0, (skippedRun["transferred"] as? Number)?.toInt())
            assertTrue(client.readSmallFileBytes("$root/$sameStamp/data.txt") == null)

            // Distinct retention: the older duplicate is removed, the newest kept.
            assertEquals(1, client.pruneSnapshots(root, 1))
            assertTrue(client.readSmallFileBytes("$root/$oldStamp/data.txt") == null)
            assertTrue(client.readSmallFileBytes("$root/$dupStamp/data.txt") != null)

            // A changed payload is copied normally.
            local.writeText("changed snapshot payload")
            val changedRun = runService(
                snapshotRequest(config, local, device, source, changedStamp),
            )
            assertEquals("completed", changedRun["state"])
            assertEquals(1, (changedRun["transferred"] as? Number)?.toInt())
            assertTrue(client.readSmallFileBytes("$root/$changedStamp/data.txt") != null)
            // Two distinct snapshots now: nothing else is pruned.
            assertEquals(0, client.pruneSnapshots(root, 2))
        }
    }

    private fun snapshotRequest(
        config: SmbConnectionConfig,
        local: File,
        device: String,
        source: String,
        stamp: String,
    ): BackupJobRequest = BackupJobRequest(
        smbConfig = config,
        mode = "copy",
        deviceFolder = device,
        items = listOf(
            BackupItemPayload(
                id = "e2e_snapshot_$stamp",
                contentUri = null,
                fileName = "data.txt",
                localPath = local.absolutePath,
                sourceFolder = source,
                sizeBytes = local.length(),
                createdAtMs = System.currentTimeMillis(),
                isSnapshot = true,
                remoteDirRel = "$source/$stamp",
            ),
        ),
        destinationType = "smb_nas",
    )

    /** Starts the foreground service and waits until the run reaches a terminal state. */
    private fun runService(request: BackupJobRequest): Map<String, Any?> {
        BackupSessionBus.pendingRequest = request
        androidx.core.content.ContextCompat.startForegroundService(
            context,
            android.content.Intent(context, BackupForegroundService::class.java).apply {
                action = BackupForegroundService.ACTION_START
            },
        )
        val startDeadline = android.os.SystemClock.elapsedRealtime() + 15_000
        while (!BackupSessionBus.isRunning.get() &&
            android.os.SystemClock.elapsedRealtime() < startDeadline
        ) {
            Thread.sleep(50)
        }
        val deadline = android.os.SystemClock.elapsedRealtime() + 120_000
        var event = BackupSessionBus.latestEvent
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            event = BackupSessionBus.latestEvent
            if (!BackupSessionBus.isRunning.get() &&
                event["state"] in setOf("completed", "error", "cancelled")
            ) {
                break
            }
            Thread.sleep(200)
        }
        return event
    }

    @Test
    fun deletionGateDeletesOnlyVerifiedFiles() {
        // Read-only sources are data, not a special case in the cleaner.
        assertEquals(
            SourceCatalog.DeletePolicy.NEVER,
            SourceCatalog.deletePolicy("whatsapp.databases"),
        )
        assertEquals(
            SourceCatalog.DeletePolicy.NEVER,
            SourceCatalog.deletePolicy("whatsapp_business.databases"),
        )
        assertEquals(
            SourceCatalog.DeletePolicy.VERIFIED,
            SourceCatalog.deletePolicy("camera.images"),
        )

        val temp = File.createTempFile("uback-e2e", ".txt", context.cacheDir)
        temp.writeText("verified")
        assertTrue(MediaCleaner.deleteVerifiedFile(context, temp.absolutePath, null))
        assertFalse(temp.exists())
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String = sha256(file.readBytes())
}
