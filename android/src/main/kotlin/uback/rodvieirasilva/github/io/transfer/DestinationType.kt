package uback.rodvieirasilva.github.io.transfer

import uback.rodvieirasilva.github.io.settings.DestinationSettings

/**
 * A destination kind: it owns its labels, which fields apply, and how a
 * [DestinationSettings] becomes an engine config.
 *
 * This is a sealed interface plus a registry instead of reflection-based DI:
 * the set is closed (two kinds), the compiler checks exhaustiveness, and R8
 * does not need keep rules for annotated classes. Adding a kind = one object
 * plus one entry in [destinationTypes].
 */
sealed interface DestinationType {
    val id: String
    val label: String
    val defaultPort: Int

    val hostLabel: String get() = "Host / IP"
    val shareLabel: String get() = "Share"
    val basePathLabel: String get() = "Base path"
    val userLabel: String get() = "Username"
    val secretLabel: String get() = "Password"
    val domainLabel: String get() = "Domain"
    val showsPort: Boolean get() = true
    val showsParallel: Boolean get() = true

    /** Engine config used by the foreground service for this destination. */
    fun smbConfig(dest: DestinationSettings): SmbConnectionConfig = SmbConnectionConfig(
        host = dest.host,
        port = dest.port,
        share = dest.share,
        basePath = dest.basePath,
        username = dest.username,
        password = dest.password,
        domain = dest.domain,
    )

    /** Non-null only for object-storage destinations. */
    fun s3Config(dest: DestinationSettings): S3BackupClient.S3Config? = null
}

object SmbNasDestination : DestinationType {
    override val id = "smb_nas"
    override val label = "SMB / NAS"
    override val defaultPort = 445
}

object S3Destination : DestinationType {
    override val id = "s3"
    override val label = "S3"
    override val defaultPort = 443
    override val hostLabel = "Endpoint (https://...)"
    override val shareLabel = "Bucket"
    override val basePathLabel = "Prefix"
    override val userLabel = "Access key"
    override val secretLabel = "Secret key"
    override val domainLabel = "Region"
    override val showsPort = false
    override val showsParallel = false

    override fun s3Config(dest: DestinationSettings) = S3BackupClient.S3Config(
        endpoint = dest.host,
        region = dest.domain.ifBlank { "us-east-1" },
        bucket = dest.share,
        prefix = dest.basePath,
        accessKey = dest.username,
        secretKey = dest.password,
    )
}

val destinationTypes: List<DestinationType> = listOf(SmbNasDestination, S3Destination)

fun destinationType(id: String): DestinationType =
    destinationTypes.firstOrNull { it.id == id } ?: SmbNasDestination
