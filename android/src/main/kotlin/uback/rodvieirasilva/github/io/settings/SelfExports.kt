package uback.rodvieirasilva.github.io.settings

import android.content.Context
import java.io.File
import uback.rodvieirasilva.github.io.discovery.CustomFolderSpec

/**
 * UBack's own data as backup sources: the redacted settings JSON and the run
 * logs. Both are ordinary custom folders, so the existing discovery, tree,
 * stats and deletion gate apply unchanged.
 */
object SelfExports {
    const val CONFIG_ID = "uback.config"
    const val LOGS_ID = "uback.logs"
    const val CONFIG_FILE = "uback-config.json"

    fun exportDir(context: Context): File = File(base(context), "exports")

    fun logDir(context: Context): File = File(base(context), "logs")

    fun specs(context: Context): List<CustomFolderSpec> = listOf(
        CustomFolderSpec(
            id = CONFIG_ID,
            relativePath = exportDir(context).absolutePath,
            remoteSubpath = ".uback/config",
            includePatterns = listOf(CONFIG_FILE),
            // Stable path: no YYYY/MM under the config folder.
            formatter = "template",
            template = "{destination}/{name}",
        ),
        CustomFolderSpec(
            id = LOGS_ID,
            relativePath = logDir(context).absolutePath,
            remoteSubpath = ".uback/logs",
            includePatterns = listOf("*.log"),
            formatter = "mirror",
        ),
    )

    /** Writes the redacted settings export (same file as Settings -> Export). */
    fun writeConfig(context: Context, state: AppState): File? = runCatching {
        File(SettingsFiles(context).export(state))
    }.getOrNull()

    private fun base(context: Context): File =
        context.getExternalFilesDir(null) ?: context.filesDir
}
