package uback.rodvieirasilva.github.io.settings

import org.json.JSONObject

/**
 * One backup destination. Credentials never leave the keystore: [password] is
 * only in memory, and [DestinationStore] persists everything else.
 */
data class DestinationSettings(
    val id: String = "primary",
    val name: String = "NAS",
    val enabled: Boolean = true,
    val type: String = "smb_nas",
    val host: String = "",
    val port: Int = 445,
    val share: String = "",
    val basePath: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val parallel: Boolean = false,
) {
    fun isConfigured(): Boolean = host.isNotBlank() && share.isNotBlank()

    /** Public JSON: every field except the password. */
    fun toPublicJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("enabled", enabled)
        .put("type", type)
        .put("host", host)
        .put("port", port)
        .put("share", share)
        .put("base_path", basePath)
        .put("username", username)
        .put("domain", domain)
        .put("parallel", parallel)

    companion object {
        fun fromPublicJson(obj: JSONObject, password: String = ""): DestinationSettings =
            DestinationSettings(
                id = obj.optString("id").takeIf { it.isNotBlank() } ?: "primary",
                name = obj.optString("name"),
                enabled = obj.optBoolean("enabled", true),
                type = obj.optString("type", "smb_nas"),
                host = obj.optString("host"),
                port = obj.optInt("port", 445),
                share = obj.optString("share"),
                basePath = obj.optString("base_path"),
                username = obj.optString("username"),
                password = password,
                domain = obj.optString("domain"),
                parallel = obj.optBoolean("parallel", false),
            )
    }
}
