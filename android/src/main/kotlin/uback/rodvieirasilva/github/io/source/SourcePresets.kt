package uback.rodvieirasilva.github.io.source

/** One-tap source presets (the Flutter app's gallery presets, restored). */
object SourcePresets {
    const val GALLERY = "gallery"
    const val GALLERY_CHATS = "galleryChats"
    const val CURRENT = "current"

    val galleryIds = setOf("camera.images", "camera.videos", "camera.raw", "screenshots")

    fun isChatSource(id: String): Boolean =
        id.startsWith("whatsapp.") || id.startsWith("whatsapp_business.") || id.startsWith("telegram.")

    /** Resolves [preset] against the sources this device actually has. */
    fun resolve(preset: String, available: Set<String>, current: Set<String>): Set<String> =
        when (preset) {
            GALLERY -> available intersect galleryIds
            GALLERY_CHATS -> available intersect (galleryIds + available.filter(::isChatSource))
            else -> current intersect available
        }
}
