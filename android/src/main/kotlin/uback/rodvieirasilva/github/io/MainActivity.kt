package uback.rodvieirasilva.github.io

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import uback.rodvieirasilva.github.io.backup.BackupRunner
import uback.rodvieirasilva.github.io.backup.BackupSessionBus
import uback.rodvieirasilva.github.io.platform.FolderPickOutcome
import uback.rodvieirasilva.github.io.platform.FolderPickerHelper
import uback.rodvieirasilva.github.io.settings.AppPreferences
import uback.rodvieirasilva.github.io.ui.UBackApp
import uback.rodvieirasilva.github.io.ui.UBackTheme

/**
 * The single native entry point. It only does Android plumbing (permissions,
 * activity results); the screens live in `ui/` and the work in `backup/`.
 */
class MainActivity : ComponentActivity() {
    private lateinit var prefs: AppPreferences
    private lateinit var runner: BackupRunner
    private lateinit var requestPermissions: ActivityResultLauncher<Array<String>>
    private lateinit var pickFolder: ActivityResultLauncher<android.net.Uri?>
    private var folderCallback: ((String?) -> Unit)? = null
    private val permissionState = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)
        runner = BackupRunner(applicationContext, prefs)
        requestPermissions =
            registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                permissionState.value = currentPermissionState()
            }
        pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val callback = folderCallback
            folderCallback = null
            if (uri == null) {
                callback?.invoke(null)
            } else {
                when (val outcome = FolderPickerHelper.resolveTreeUri(uri)) {
                    is FolderPickOutcome.Selected -> callback?.invoke(outcome.relativePath)
                    is FolderPickOutcome.Error -> {
                        callback?.invoke(null)
                        android.widget.Toast.makeText(this, outcome.message, android.widget.Toast.LENGTH_LONG)
                            .show()
                    }
                }
            }
        }
        permissionState.value = currentPermissionState()
        setContent {
            UBackTheme {
                val stateHolder = remember { mutableStateOf(prefs.load()) }
                val permissions by permissionState.collectAsState()
                UBackApp(
                    state = stateHolder.value,
                    onStateChange = { updated ->
                        stateHolder.value = updated
                        prefs.save(updated)
                    },
                    runner = runner,
                    permissions = permissions,
                    onRequestPermissions = ::requestRuntimePermissions,
                    onOpenAllFiles = ::openAllFilesSettings,
                    onPickFolder = { callback ->
                        folderCallback = callback
                        pickFolder.launch(null)
                    },
                    versionLabel = prefs.versionLabel,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        permissionState.value = currentPermissionState()
        BackupSessionBus.reEmitLatest()
    }

    override fun onDestroy() {
        runner.dispose()
        super.onDestroy()
    }

    private fun requestRuntimePermissions() {
        val needed = requiredRuntimePermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) {
            permissionState.value = currentPermissionState()
            return
        }
        requestPermissions.launch(needed.toTypedArray())
    }

    private fun openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { startActivity(intent) }.onFailure {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    private fun currentPermissionState(): Map<String, Boolean> {
        val hasMedia = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
        val hasAllFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
        val hasSnapshots =
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) ==
                PackageManager.PERMISSION_GRANTED
        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return mapOf(
            "hasMedia" to (hasMedia || hasAllFiles),
            "hasAllFiles" to hasAllFiles,
            "hasNotifications" to hasNotifications,
            "hasSnapshots" to hasSnapshots,
        )
    }

    private fun requiredRuntimePermissions(): List<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.READ_MEDIA_IMAGES
            perms += Manifest.permission.READ_MEDIA_VIDEO
            perms += Manifest.permission.READ_MEDIA_AUDIO
            perms += Manifest.permission.POST_NOTIFICATIONS
        } else {
            perms += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        // Device snapshots (Contacts / SMS / Call logs) are optional sources.
        perms += Manifest.permission.READ_CONTACTS
        perms += Manifest.permission.READ_SMS
        perms += Manifest.permission.READ_CALL_LOG
        return perms
    }
}
