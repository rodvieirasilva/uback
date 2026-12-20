package uback.rodvieirasilva.github.io.transfer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uback.rodvieirasilva.github.io.settings.DestinationSettings

/** Connectivity check used by the "Test" action of a destination. */
object DestinationTester {
    suspend fun test(dest: DestinationSettings): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val type = destinationType(dest.type)
            val s3 = type.s3Config(dest)
            if (s3 != null) {
                val (ok, message) = S3BackupClient.testConnection(s3)
                if (!ok) error(message)
                message
            } else {
                SmbTransferClient(type.smbConfig(dest)).use { it.testConnection() }
            }
        }
    }
}
