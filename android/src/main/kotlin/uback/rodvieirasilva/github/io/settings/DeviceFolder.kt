package uback.rodvieirasilva.github.io.settings

/** One place for the device folder name used in remote paths. */
object DeviceFolder {
    fun sanitize(raw: String): String = raw.trim().lowercase()
        .replace(Regex("[^a-z0-9._-]+"), "-")
        .trim('-')
        .ifEmpty { "android" }

    fun resolve(state: AppState, detectedDeviceName: String): String =
        sanitize(state.deviceFolder.ifBlank { detectedDeviceName })
}
