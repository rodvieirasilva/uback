package uback.rodvieirasilva.github.io

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FlutterActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var pendingPermissionResult: MethodChannel.Result? = null
    private var pendingFolderPickResult: MethodChannel.Result? = null
    private var pendingConfigPickResult: MethodChannel.Result? = null
    private var pendingConfigSaveResult: MethodChannel.Result? = null
    private var pendingConfigSaveContent: String? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        // Purge any oversized legacy checkpoint queue from SharedPreferences on IO thread
        // so MainLooper and SharedPreferencesImpl never stall on large libraries.
        scope.launch(Dispatchers.IO) {
            runCatching {
                val prefs = applicationContext.getSharedPreferences("FlutterSharedPreferences", MODE_PRIVATE)
                if (prefs.contains("flutter.uback_checkpoint_queue")) {
                    prefs.edit().remove("flutter.uback_checkpoint_queue").apply()
                }
            }
        }

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, METHOD_CHANNEL)
            .setMethodCallHandler { call, result ->
                handleMethodCall(call, result)
            }

        EventChannel(flutterEngine.dartExecutor.binaryMessenger, EVENT_CHANNEL)
            .setStreamHandler(object : EventChannel.StreamHandler {
                private var registeredCallback: ((Map<String, Any?>) -> Unit)? = null

                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    val cb: (Map<String, Any?>) -> Unit = { payload ->
                        events?.success(payload)
                    }
                    registeredCallback = cb
                    BackupSessionBus.setListener(cb)
                }

                override fun onCancel(arguments: Any?) {
                    BackupSessionBus.clearListenerIfMatches(registeredCallback)
                    registeredCallback = null
                }
            })
    }

    private fun handleMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "getDeviceName" -> {
                result.success(MediaDiscovery.getDeviceName(applicationContext))
            }

            "telegramGetAuthState" -> {
                val apiId = call.argument<Int>("apiId") ?: 0
                val apiHash = call.argument<String>("apiHash") ?: ""
                Thread {
                    val state = TelegramClientManager.ensureInitialized(applicationContext, apiId, apiHash)
                    runOnUiThread { result.success(state) }
                }.start()
            }

            "telegramSendPhone" -> {
                val phone = call.argument<String>("phone") ?: ""
                Thread {
                    val state = TelegramClientManager.sendPhoneNumber(phone)
                    runOnUiThread { result.success(state) }
                }.start()
            }

            "telegramSendCode" -> {
                val code = call.argument<String>("code") ?: ""
                Thread {
                    val state = TelegramClientManager.sendCode(code)
                    runOnUiThread { result.success(state) }
                }.start()
            }

            "telegramSendPassword" -> {
                val password = call.argument<String>("password") ?: ""
                Thread {
                    val state = TelegramClientManager.sendPassword(password)
                    runOnUiThread { result.success(state) }
                }.start()
            }

            "telegramLogout" -> {
                Thread {
                    val state = TelegramClientManager.logout(applicationContext)
                    runOnUiThread { result.success(state) }
                }.start()
            }

            "testWhatsApp" -> {
                val key = call.argument<String>("whatsappKey") ?: ""
                Thread {
                    val stats = WhatsAppDeltaExporter.estimateStats(applicationContext, key)
                    val totalBytes = stats.values.sumOf { (it["totalBytes"] as? Number)?.toLong() ?: 0L }
                    val ok = key.trim().length == 64 || stats.isNotEmpty()
                    val msg = if (key.trim().length != 64) {
                        "Enter a 64-digit WhatsApp backup key."
                    } else {
                        "WhatsApp key format valid (estimated ${totalBytes}B pending)."
                    }
                    runOnUiThread {
                        result.success(mapOf("ok" to ok, "message" to msg))
                    }
                }.start()
            }

            "getAppVersion" -> {
                val info = runCatching {
                    packageManager.getPackageInfo(packageName, 0)
                }.getOrNull()
                val versionName = (info?.versionName ?: "1.0.0").substringBefore('+')
                result.success(versionName)
            }

            // User-editable layered config (config.d/*.toml|*.json + overrides).
            // External files dir so the files are reachable over USB/file managers;
            // falls back to internal storage when external isn't mounted.
            "getConfigDir" -> {
                val base = getExternalFilesDir(null) ?: filesDir
                val dir = File(base, "config.d").apply { mkdirs() }
                result.success(dir.absolutePath)
            }

            "checkPermissions" -> {
                result.success(currentPermissionState())
            }

            "requestMediaPermissions" -> {
                val needed = requiredRuntimePermissions().filter {
                    ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
                }
                if (needed.isEmpty()) {
                    result.success(currentPermissionState())
                } else {
                    pendingPermissionResult = result
                    ActivityCompat.requestPermissions(this, needed.toTypedArray(), PERM_REQUEST_CODE)
                }
            }

            "requestHomeNetworkPermission" -> {
                val permission = Manifest.permission.ACCESS_FINE_LOCATION
                if (ContextCompat.checkSelfPermission(this, permission) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    result.success(currentPermissionState())
                } else {
                    pendingPermissionResult = result
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(permission),
                        PERM_REQUEST_CODE,
                    )
                }
            }

            "openAllFilesAccessSettings" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    runCatching { startActivity(intent) }.onFailure {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }
                result.success(true)
            }

            "pickFolder" -> {
                pendingFolderPickResult?.success(null)
                pendingFolderPickResult = result
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
                    )
                }
                runCatching {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, PICK_FOLDER_REQUEST_CODE)
                }.onFailure { e ->
                    pendingFolderPickResult = null
                    result.success(
                        mapOf("error" to (e.message ?: "Unable to open folder picker on this device.")),
                    )
                }
            }

            "pickConfigFile" -> {
                pendingConfigPickResult?.success(null)
                pendingConfigPickResult = result
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, PICK_CONFIG_FILE_REQUEST_CODE)
                }.onFailure { e ->
                    pendingConfigPickResult = null
                    result.success(
                        mapOf("error" to (e.message ?: "Unable to open file picker on this device.")),
                    )
                }
            }

            "saveConfigFile" -> {
                val filename = File(call.argument<String>("filename") ?: "uback-config.toml").name
                val content = call.argument<String>("content") ?: ""
                pendingConfigSaveResult?.success(mapOf("saved" to false))
                pendingConfigSaveResult = result
                pendingConfigSaveContent = content
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/toml"
                    putExtra(Intent.EXTRA_TITLE, filename)
                }
                runCatching {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, SAVE_CONFIG_FILE_REQUEST_CODE)
                }.onFailure { e ->
                    pendingConfigSaveResult = null
                    pendingConfigSaveContent = null
                    result.success(
                        mapOf(
                            "saved" to false,
                            "error" to (e.message ?: "Unable to open save dialog on this device."),
                        ),
                    )
                }
            }

            "shareConfigFile" -> {
                val filename = File(call.argument<String>("filename") ?: "uback-config.toml").name
                val content = call.argument<String>("content") ?: ""
                scope.launch {
                    try {
                        val shareUri = withContext(Dispatchers.IO) {
                            val dir = File(cacheDir, "share").apply { mkdirs() }
                            val file = File(dir, filename)
                            file.writeText(content, Charsets.UTF_8)
                            FileProvider.getUriForFile(
                                this@MainActivity,
                                "$packageName.fileprovider",
                                file,
                            )
                        }
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_STREAM, shareUri)
                            putExtra(Intent.EXTRA_SUBJECT, filename)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(shareIntent, "Share $filename"))
                        result.success(true)
                    } catch (e: Throwable) {
                        result.error("SHARE_ERROR", e.message ?: "Unable to share config file.", null)
                    }
                }
            }

            "requestSnapshotPermissions" -> {
                val rawSources = call.argument<List<*>>("sources")?.mapNotNull { it as? String }?.toSet() ?: emptySet()
                val needed = mutableListOf<String>()
                if ("snapshots.contacts" in rawSources &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.READ_CONTACTS)
                }
                if ("snapshots.sms" in rawSources &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.READ_SMS)
                }
                if ("snapshots.call_logs" in rawSources &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED
                ) {
                    needed.add(Manifest.permission.READ_CALL_LOG)
                }
                if (needed.isEmpty()) {
                    result.success(currentPermissionState())
                } else {
                    pendingPermissionResult = result
                    ActivityCompat.requestPermissions(this, needed.toTypedArray(), PERM_REQUEST_CODE)
                }
            }

            "discoverMedia" -> {
                val rawSources = call.argument<List<*>>("enabledSources")
                val enabledSources = rawSources
                    ?.mapNotNull { it as? String }
                    ?.toSet()
                    ?: MediaSourceClassifier.ALL_BUILTIN_SOURCE_IDS
                val customFolders = parseCustomFolders(call.argument<List<*>>("customFolders"))
                val perSourceLimit = call.argument<Number>("perSourceLimit")?.toInt()
                val whatsappKey = call.argument<String>("whatsappKey")
                scope.launch {
                    try {
                        val items = withContext(Dispatchers.IO) {
                            MediaDiscovery.discover(
                                context = applicationContext,
                                enabledSources = enabledSources,
                                customFolders = customFolders,
                                perSourceLimit = perSourceLimit,
                                whatsappKey = whatsappKey,
                            ).map { it.toMap() }
                        }
                        result.success(items)
                    } catch (e: Throwable) {
                        UbackLog.e("UBack", "discoverMedia failed", e)
                        result.error("DISCOVER_ERROR", e.message, null)
                    }
                }
            }

            "getSourceStats" -> {
                val customFolders = parseCustomFolders(call.argument<List<*>>("customFolders"))
                val whatsappKey = call.argument<String>("whatsappKey")
                scope.launch {
                    try {
                        val stats = withContext(Dispatchers.IO) {
                            MediaDiscovery.getSourceStats(applicationContext, customFolders, whatsappKey)
                        }
                        result.success(stats)
                    } catch (e: Throwable) {
                        UbackLog.e("UBack", "getSourceStats failed", e)
                        result.error("STATS_ERROR", e.message, null)
                    }
                }
            }

            "testConnection" -> {
                val configMap = call.arguments as? Map<*, *>
                if (configMap == null) {
                    result.error("INVALID_ARGS", "Expected destination config map", null)
                    return
                }
                val destType = configMap["destinationType"] as? String ?: "smb_nas"
                scope.launch {
                    try {
                        if (destType == "s3") {
                            val s3Cfg = S3BackupClient.S3Config(
                                endpoint = configMap["host"] as? String ?: "",
                                region = configMap["domain"] as? String ?: "us-east-1",
                                bucket = configMap["share"] as? String ?: "",
                                prefix = configMap["basePath"] as? String ?: "",
                                accessKey = configMap["username"] as? String ?: "",
                                secretKey = configMap["password"] as? String ?: "",
                            )
                            val (ok, msg) = withContext(Dispatchers.IO) {
                                S3BackupClient.testConnection(s3Cfg)
                            }
                            result.success(mapOf("ok" to ok, "message" to msg))
                        } else {
                            val smbConfig = SmbConnectionConfig.fromMap(configMap)
                            val msg = withContext(Dispatchers.IO) {
                                SmbTransferClient(smbConfig).use { it.testConnection() }
                            }
                            result.success(mapOf("ok" to true, "message" to msg))
                        }
                    } catch (e: Throwable) {
                        result.success(
                            mapOf(
                                "ok" to false,
                                "message" to (e.message ?: e.javaClass.simpleName),
                            ),
                        )
                    }
                }
            }

            "syncRemoteState" -> {
                val smbMap = call.argument<Map<*, *>>("smbConfig")
                val deviceFolder = call.argument<String>("deviceFolder") ?: "android"
                if (smbMap == null) {
                    result.success(false)
                    return
                }
                val destType = smbMap["destinationType"] as? String ?: "smb_nas"
                scope.launch {
                    val synced = withContext(Dispatchers.IO) {
                        runCatching {
                            if (destType == "s3") {
                                val s3Cfg = S3BackupClient.S3Config(
                                    endpoint = smbMap["host"] as? String ?: "",
                                    region = smbMap["domain"] as? String ?: "us-east-1",
                                    bucket = smbMap["share"] as? String ?: "",
                                    prefix = smbMap["basePath"] as? String ?: "",
                                    accessKey = smbMap["username"] as? String ?: "",
                                    secretKey = smbMap["password"] as? String ?: "",
                                )
                                RemoteStateSync.pullAndMergeFromS3(applicationContext, s3Cfg, deviceFolder)
                            } else {
                                val smbConfig = SmbConnectionConfig.fromMap(smbMap)
                                SmbTransferClient(smbConfig).use { client ->
                                    client.reconnect()
                                    RemoteStateSync.pullAndMergeFromSmb(
                                        context = applicationContext,
                                        smbClient = client,
                                        basePath = smbConfig.basePath,
                                        deviceFolder = deviceFolder,
                                    )
                                }
                            }
                            true
                        }.getOrDefault(false)
                    }
                    result.success(synced)
                }
            }

            "startBackup" -> {
                if (BackupSessionBus.isRunning.get()) {
                    result.error("ALREADY_RUNNING", "Backup is already running", null)
                    return
                }
                val smbMap = call.argument<Map<*, *>>("smbConfig")
                val mode = call.argument<String>("mode") ?: "copy"
                val deviceFolder = call.argument<String>("deviceFolder") ?: "android"
                val rawItems = call.argument<List<Map<*, *>>>("items") ?: emptyList()
                val trigger = call.argument<String>("trigger") ?: "manual"

                if (smbMap == null) {
                    result.error("INVALID_ARGS", "Missing smbConfig", null)
                    return
                }

                val items = rawItems.map { m ->
                    BackupItemPayload(
                        id = m["id"] as? String ?: "",
                        contentUri = m["contentUri"] as? String,
                        fileName = m["fileName"] as? String ?: "",
                        localPath = m["localPath"] as? String ?: "",
                        sourceFolder = m["sourceFolder"] as? String ?: "camera",
                        sizeBytes = (m["sizeBytes"] as? Number)?.toLong() ?: 0L,
                        createdAtMs = (m["createdAtMs"] as? Number)?.toLong() ?: 0L,
                        isSnapshot = (m["isSnapshot"] as? Boolean) ?: false,
                        isReadOnly = (m["isReadOnly"] as? Boolean) ?: false,
                        deltaScope = m["deltaScope"] as? String,
                        deltaMaxRowId = (m["deltaMaxRowId"] as? Number)?.toLong() ?: 0L,
                        remoteDirRel = m["remoteDirRel"] as? String,
                    )
                }

                val destType = smbMap["destinationType"] as? String ?: "smb_nas"
                val parallelEnabled = (smbMap["parallelEnabled"] as? Boolean) ?: false
                val s3Cfg = if (destType == "s3") {
                    S3BackupClient.S3Config(
                        endpoint = smbMap["host"] as? String ?: "",
                        region = smbMap["domain"] as? String ?: "us-east-1",
                        bucket = smbMap["share"] as? String ?: "",
                        prefix = smbMap["basePath"] as? String ?: "",
                        accessKey = smbMap["username"] as? String ?: "",
                        secretKey = smbMap["password"] as? String ?: "",
                    )
                } else {
                    null
                }

                BackupSessionBus.pendingRequest = BackupJobRequest(
                    smbConfig = SmbConnectionConfig.fromMap(smbMap),
                    mode = mode,
                    deviceFolder = deviceFolder,
                    items = items,
                    destinationType = destType,
                    s3Config = s3Cfg,
                    smbParallelEnabled = parallelEnabled,
                    trigger = trigger,
                    retention = (smbMap["retention"] as? Map<*, *>)?.entries
                        ?.mapNotNull { entry ->
                            (entry.value as? Number)?.toInt()?.let { entry.key.toString() to it }
                        }
                        ?.toMap()
                        ?: emptyMap(),
                )

                val intent = Intent(this, BackupForegroundService::class.java).apply {
                    action = BackupForegroundService.ACTION_START
                }
                ContextCompat.startForegroundService(this, intent)
                result.success(true)
            }

            "pauseBackup" -> {
                BackupSessionBus.requestPause()
                val intent = Intent(this, BackupForegroundService::class.java).apply {
                    action = BackupForegroundService.ACTION_PAUSE
                }
                runCatching { startService(intent) }
                result.success(true)
            }

            "resumeBackup" -> {
                BackupSessionBus.requestResume()
                val intent = Intent(this, BackupForegroundService::class.java).apply {
                    action = BackupForegroundService.ACTION_RESUME
                }
                runCatching { startService(intent) }
                result.success(true)
            }

            "stopBackup" -> {
                BackupSessionBus.requestCancel()
                val intent = Intent(this, BackupForegroundService::class.java).apply {
                    action = BackupForegroundService.ACTION_STOP
                }
                runCatching { startService(intent) }
                result.success(true)
            }

            "getBackupStatus" -> {
                result.success(BackupSessionBus.latestEvent)
            }

            "scheduleSaveConfig" -> {
                val raw = call.arguments as? Map<*, *>
                if (raw == null) {
                    result.error("INVALID_ARGS", "Expected schedule config map", null)
                    return
                }
                val config = ScheduleConfig.fromMap(
                    raw,
                    parseCustomFolders(call.argument<List<*>>("customFolders")),
                )
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        ScheduleConfigStore.save(applicationContext, config)
                    }
                    if (!saved) {
                        result.success(
                            mapOf("ok" to false, "message" to "Unable to seal schedule config"),
                        )
                        return@launch
                    }
                    if (config.enabled) {
                        ScheduleWork.enqueue(applicationContext, config)
                    } else {
                        ScheduleWork.cancel(applicationContext)
                    }
                    result.success(mapOf("ok" to true, "enabled" to config.enabled))
                }
            }

            "scheduleClearConfig" -> {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        ScheduleConfigStore.clear(applicationContext)
                        ScheduleWork.cancel(applicationContext)
                    }
                    result.success(true)
                }
            }

            "scheduleGetStatus" -> {
                scope.launch {
                    result.success(
                        withContext(Dispatchers.IO) { ScheduleWork.status(applicationContext) },
                    )
                }
            }

            "scheduleRunNow" -> {
                val id = call.argument<String>("scheduleId")?.trim().orEmpty()
                ScheduleWork.runNow(
                    applicationContext,
                    id.ifEmpty { ScheduleWork.NOW_ID },
                )
                result.success(true)
            }

            "getLastCrash" -> result.success(CrashReporter.lastCrash(applicationContext))

            "clearLastCrash" -> {
                CrashReporter.clearLastCrash(applicationContext)
                result.success(true)
            }

            else -> result.notImplemented()
        }
    }

    private fun parseCustomFolders(raw: List<*>?): List<CustomFolderSpec> {
        if (raw == null) return emptyList()
        return raw.mapNotNull { entry ->
            (entry as? Map<*, *>)?.let(CustomFolderSpec::fromMap)
        }
    }

    private fun requiredRuntimePermissions(): List<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return perms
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

        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val hasLocation =
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

        return mapOf(
            "hasMedia" to (hasMedia || hasAllFiles),
            "hasAllFiles" to hasAllFiles,
            "hasNotifications" to hasNotifications,
            "hasLocation" to hasLocation,
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERM_REQUEST_CODE) {
            pendingPermissionResult?.success(currentPermissionState())
            pendingPermissionResult = null
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            PICK_FOLDER_REQUEST_CODE -> {
                val pending = pendingFolderPickResult ?: return
                pendingFolderPickResult = null
                val uri = if (resultCode == RESULT_OK) data?.data else null
                if (uri == null) {
                    pending.success(null)
                    return
                }
                when (val outcome = FolderPickerHelper.resolveTreeUri(uri)) {
                    is FolderPickOutcome.Selected -> pending.success(
                        mapOf("relativePath" to outcome.relativePath),
                    )
                    is FolderPickOutcome.Error -> pending.success(
                        mapOf("error" to outcome.message),
                    )
                }
            }

            PICK_CONFIG_FILE_REQUEST_CODE -> {
                val pending = pendingConfigPickResult ?: return
                pendingConfigPickResult = null
                val uri = if (resultCode == RESULT_OK) data?.data else null
                if (uri == null) {
                    pending.success(null)
                    return
                }
                scope.launch {
                    val payload = withContext(Dispatchers.IO) {
                        readConfigText(uri)
                    }
                    pending.success(payload)
                }
            }

            SAVE_CONFIG_FILE_REQUEST_CODE -> {
                val pending = pendingConfigSaveResult ?: return
                val content = pendingConfigSaveContent ?: ""
                pendingConfigSaveResult = null
                pendingConfigSaveContent = null
                val uri = if (resultCode == RESULT_OK) data?.data else null
                if (uri == null) {
                    pending.success(mapOf("saved" to false))
                    return
                }
                scope.launch {
                    val payload = withContext(Dispatchers.IO) {
                        writeConfigText(uri, content)
                    }
                    pending.success(payload)
                }
            }
        }
    }

    private fun readConfigText(uri: Uri): Map<String, Any?> = runCatching {
        val stream = contentResolver.openInputStream(uri)
            ?: return mapOf("error" to "Unable to open selected file.")
        stream.use { input ->
            val maxBytes = 1024 * 1024 // 1 MiB cap for TOML config files
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    return mapOf("error" to "Selected file is too large to be a config.toml.")
                }
                out.write(buffer, 0, read)
            }
            mapOf("content" to out.toString(Charsets.UTF_8.name()))
        }
    }.getOrElse { e ->
        mapOf("error" to (e.message ?: "Unable to read selected file."))
    }

    private fun writeConfigText(uri: Uri, content: String): Map<String, Any?> = runCatching {
        val stream = contentResolver.openOutputStream(uri, "wt")
            ?: return mapOf("saved" to false, "error" to "Unable to open destination file.")
        stream.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        }
        mapOf("saved" to true)
    }.getOrElse { e ->
        mapOf("saved" to false, "error" to (e.message ?: "Unable to save file."))
    }

    override fun onResume() {
        super.onResume()
        BackupSessionBus.reEmitLatest()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val METHOD_CHANNEL = "uback/native"
        private const val EVENT_CHANNEL = "uback/progress"
        private const val PERM_REQUEST_CODE = 1042
        private const val PICK_FOLDER_REQUEST_CODE = 1043
        private const val PICK_CONFIG_FILE_REQUEST_CODE = 1044
        private const val SAVE_CONFIG_FILE_REQUEST_CODE = 1045
    }
}
