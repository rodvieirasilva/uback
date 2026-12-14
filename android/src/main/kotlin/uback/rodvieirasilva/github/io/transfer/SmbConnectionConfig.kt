package uback.rodvieirasilva.github.io.transfer

import com.hierynomus.mserref.NtStatus
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import android.os.SystemClock
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class SmbConnectionConfig(
    val host: String,
    val port: Int,
    val share: String,
    val basePath: String,
    val username: String,
    val password: String,
    val domain: String,
) {
    companion object {
        fun fromMap(map: Map<*, *>): SmbConnectionConfig = SmbConnectionConfig(
            host = (map["host"] as? String ?: "").trim(),
            port = (map["port"] as? Number)?.toInt() ?: 445,
            share = (map["share"] as? String ?: "").trim().trim('/', '\\'),
            basePath = (map["basePath"] as? String ?: "").trim().trim('/', '\\'),
            username = (map["username"] as? String ?: "").trim(),
            password = map["password"] as? String ?: "",
            domain = (map["domain"] as? String ?: "").trim(),
        )
    }
}
