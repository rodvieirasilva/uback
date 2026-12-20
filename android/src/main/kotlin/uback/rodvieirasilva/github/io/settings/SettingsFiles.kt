package uback.rodvieirasilva.github.io.settings

import android.content.Context
import java.io.File

/**
 * One JSON file in the app's external files dir (reachable over USB/file
 * managers). Export is atomic; import validates through [SettingsTransfer].
 */
class SettingsFiles(context: Context) {
    private val root: File = context.getExternalFilesDir(null) ?: context.filesDir
    private val file: File get() = File(root, FILE_NAME)

    fun path(): String = file.absolutePath

    fun export(state: AppState): String {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "$FILE_NAME.tmp")
        temp.writeText(SettingsTransfer.encode(state))
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
        return file.absolutePath
    }

    fun import(current: AppState): Result<AppState> {
        if (!file.exists()) {
            return Result.failure(IllegalStateException("No file at ${file.absolutePath}"))
        }
        return SettingsTransfer.decode(file.readText(), current)
    }

    companion object {
        const val FILE_NAME = "uback-config.json"
    }
}
