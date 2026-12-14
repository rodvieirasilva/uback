import 'dart:convert';

import '../backup/media_exporter.dart';
import 'app_settings.dart';
import 'checkpoint_cursor.dart';
import 'compile_time_defaults.dart';
import 'custom_folder_config.dart';
import 'key_value_store.dart';
import 'retention_settings.dart';
import 'schedule_settings.dart';
import 'smb_destination_config.dart';
import 'source_selection.dart';

/// Persists full session configuration (destination, exporter, mode, batch limit,
/// collapsible UI state, source toggles, custom folders, and credentials) with
/// fallback to compile-time defaults.
class AppSettingsRepository {
  static const _kDestinationType = 'uback_destination_type';
  static const _kLastExporterId = 'uback_last_exporter_id';
  static const _kLastMode = 'uback_last_mode';
  static const _kLastLimitType = 'uback_last_limit_type';
  static const _kLastLimitValue = 'uback_last_limit_value';
  static const _kMediaSourcesExpanded = 'uback_media_sources_expanded';
  static const _kExpandedGroups = 'uback_expanded_source_groups';
  static const _kHost = 'uback_smb_host';
  static const _kPort = 'uback_smb_port';
  static const _kShare = 'uback_smb_share';
  static const _kBasePath = 'uback_smb_base_path';
  static const _kDomain = 'uback_smb_domain';
  static const _kDeviceOverride = 'uback_device_override';
  static const _kEnabledSources = 'uback_enabled_sources';
  static const _kCustomFolders = 'uback_custom_folders';
  static const _kScheduleEnabled = 'uback_schedule_enabled';
  static const _kScheduleJobs = 'uback_schedule_jobs';
  static const _kScheduleWifiOnly = 'uback_schedule_wifi_only';
  static const _kScheduleChargingOnly = 'uback_schedule_charging_only';
  static const _kScheduleHomeSsid = 'uback_schedule_home_ssid';
  static const _kScheduleGallerySync = 'uback_schedule_gallery_sync';
  static const _kScheduleBatteryFloor = 'uback_schedule_battery_floor';
  static const _kScheduleBatchLimit = 'uback_schedule_batch_limit';
  static const _kScheduleMaxRun = 'uback_schedule_max_run_minutes';
  static const _kSavedSelections = 'uback_saved_selections';
  static const _kActiveSelection = 'uback_active_selection';
  static const _kRetention = 'uback_retention';
  static const _kCheckpointQueue = 'uback_checkpoint_queue';
  static const _kCheckpointCursor = 'uback_checkpoint_cursor';

  static const _kSecretUser = 'uback_smb_username';
  static const _kSecretPass = 'uback_smb_password';
  static const _kSecretWhatsappKey = 'uback_whatsapp_key';
  static const _kTelegramApiId = 'uback_telegram_api_id';
  static const _kTelegramPhone = 'uback_telegram_phone';
  static const _kSecretTelegramApiHash = 'uback_telegram_api_hash';
  static const _kSecretTelegramPassword = 'uback_telegram_password';
  static const _kPrimaryDestEnabled = 'uback_primary_dest_enabled';
  static const _kSmbParallelEnabled = 'uback_smb_parallel_enabled';
  static const _kExtraDestinations = 'uback_extra_destinations';
  static String _destSecretUserKey(String id) => 'uback_dest_${id}_user';
  static String _destSecretPassKey(String id) => 'uback_dest_${id}_pass';

  final KeyValueStore _plainStore;
  final KeyValueStore _secureStore;
  final AppSettings _defaults;

  AppSettingsRepository({
    KeyValueStore? plainStore,
    KeyValueStore? secureStore,
    AppSettings? defaults,
  })  : _plainStore = plainStore ?? SharedPrefsStore(),
        _secureStore = secureStore ?? SecureKeyValueStore(),
        _defaults = defaults ?? CompileTimeDefaults.toSettings();

  AppSettings get compileTimeDefaults => _defaults;

  static Set<String> _migrateLegacySources(Set<String> raw) {
    final migrated = <String>{};
    for (final id in raw) {
      if (id == 'camera') {
        migrated.addAll({'camera.images', 'camera.videos', 'camera.raw'});
      } else {
        migrated.add(id);
      }
    }
    return migrated;
  }

  static BackupMode _parseMode(String? raw, BackupMode fallback) => switch (raw) {
        'copy' => BackupMode.copy,
        'crop' => BackupMode.crop,
        _ => fallback,
      };

  static BackupLimitType _parseLimitType(String? raw, BackupLimitType fallback) => switch (raw) {
        'all' => BackupLimitType.all,
        'files' => BackupLimitType.files,
        'megabytes' => BackupLimitType.megabytes,
        'recentDays' => BackupLimitType.recentDays,
        _ => fallback,
      };

  static Set<String> _parseCsvSet(String raw) =>
      raw.split(',').map((e) => e.trim()).where((e) => e.isNotEmpty).toSet();

  static bool _parseBool(String? raw, bool fallback) =>
      raw == null ? fallback : raw == 'true';

  Future<ScheduleSettings> _loadSchedule() async {
    final defaults = _defaults.schedule;
    final enabled = await _plainStore.read(_kScheduleEnabled);
    final jobs = await _plainStore.read(_kScheduleJobs);
    final wifiOnly = await _plainStore.read(_kScheduleWifiOnly);
    final chargingOnly = await _plainStore.read(_kScheduleChargingOnly);
    final homeSsid = await _plainStore.read(_kScheduleHomeSsid);
    final gallerySync = await _plainStore.read(_kScheduleGallerySync);
    final batteryFloor = await _plainStore.read(_kScheduleBatteryFloor);
    final batchLimit = await _plainStore.read(_kScheduleBatchLimit);
    final maxRun = await _plainStore.read(_kScheduleMaxRun);
    final storedJobs = BackupSchedule.decodeList(jobs);
    return ScheduleSettings(
      enabled: _parseBool(enabled, defaults.enabled),
      schedules: storedJobs.isEmpty ? defaults.schedules : storedJobs,
      wifiOnly: _parseBool(wifiOnly, defaults.wifiOnly),
      chargingOnly: _parseBool(chargingOnly, defaults.chargingOnly),
      homeSsid: homeSsid ?? defaults.homeSsid,
      galleryAutoSync: _parseBool(gallerySync, defaults.galleryAutoSync),
      batteryFloorPercent: int.tryParse(batteryFloor ?? '') ?? defaults.batteryFloorPercent,
      batchLimit: int.tryParse(batchLimit ?? '') ?? defaults.batchLimit,
      maxRunMinutes: int.tryParse(maxRun ?? '') ?? defaults.maxRunMinutes,
      // rclone & transfer mode are TOML-managed: UI saves never override them.
      mode: defaults.mode,
      rcloneEnabled: defaults.rcloneEnabled,
      rclonePath: defaults.rclonePath,
      rcloneRoot: defaults.rcloneRoot,
      rcloneArgs: defaults.rcloneArgs,
      rcloneVerify: defaults.rcloneVerify,
    );
  }

  Future<void> _saveSchedule(ScheduleSettings schedule) async {
    await _plainStore.write(_kScheduleEnabled, schedule.enabled.toString());
    await _plainStore.write(_kScheduleJobs, BackupSchedule.encodeList(schedule.schedules));
    await _plainStore.write(_kScheduleWifiOnly, schedule.wifiOnly.toString());
    await _plainStore.write(_kScheduleChargingOnly, schedule.chargingOnly.toString());
    await _plainStore.write(_kScheduleHomeSsid, schedule.homeSsid.trim());
    await _plainStore.write(_kScheduleGallerySync, schedule.galleryAutoSync.toString());
    await _plainStore.write(_kScheduleBatteryFloor, schedule.batteryFloorPercent.toString());
    await _plainStore.write(_kScheduleBatchLimit, schedule.batchLimit.toString());
    await _plainStore.write(_kScheduleMaxRun, schedule.maxRunMinutes.toString());
  }

  Future<AppSettings> load() async {
    final destinationType = await _plainStore.read(_kDestinationType);
    final lastExporterId = await _plainStore.read(_kLastExporterId);
    final lastModeRaw = await _plainStore.read(_kLastMode);
    final lastLimitTypeRaw = await _plainStore.read(_kLastLimitType);
    final lastLimitValueRaw = await _plainStore.read(_kLastLimitValue);
    final mediaExpandedRaw = await _plainStore.read(_kMediaSourcesExpanded);
    final expandedGroupsRaw = await _plainStore.read(_kExpandedGroups);
    final host = await _plainStore.read(_kHost);
    final portStr = await _plainStore.read(_kPort);
    final share = await _plainStore.read(_kShare);
    final basePath = await _plainStore.read(_kBasePath);
    final domain = await _plainStore.read(_kDomain);
    final deviceOverride = await _plainStore.read(_kDeviceOverride);
    final telegramApiId = await _plainStore.read(_kTelegramApiId);
    final telegramPhone = await _plainStore.read(_kTelegramPhone);
    final primaryDestEnabledRaw = await _plainStore.read(_kPrimaryDestEnabled);
    final smbParallelEnabledRaw = await _plainStore.read(_kSmbParallelEnabled);
    final extraDestinationsRaw = await _plainStore.read(_kExtraDestinations);
    final enabledSourcesRaw = await _plainStore.read(_kEnabledSources);
    final customFoldersRaw = await _plainStore.read(_kCustomFolders);
    final savedSelectionsRaw = await _plainStore.read(_kSavedSelections);
    final activeSelectionId = await _plainStore.read(_kActiveSelection);
    final retentionRaw = await _plainStore.read(_kRetention);
    final schedule = await _loadSchedule();

    final enabledSourceIds = enabledSourcesRaw != null
        ? _migrateLegacySources(_parseCsvSet(enabledSourcesRaw))
        : _defaults.enabledSourceIds;

    final expandedGroups = expandedGroupsRaw != null
        ? _parseCsvSet(expandedGroupsRaw)
        : _defaults.expandedSourceGroupIds;

    final customFolders = customFoldersRaw != null
        ? CustomFolderConfig.decodeList(customFoldersRaw)
        : _defaults.customFolders;

    String? username;
    String? password;
    String? whatsappKey;
    String? telegramApiHash;
    String? telegramPassword;
    try {
      username = await _secureStore
          .read(_kSecretUser)
          .timeout(const Duration(seconds: 2), onTimeout: () => null);
      password = await _secureStore
          .read(_kSecretPass)
          .timeout(const Duration(seconds: 2), onTimeout: () => null);
      whatsappKey = await _secureStore
          .read(_kSecretWhatsappKey)
          .timeout(const Duration(seconds: 2), onTimeout: () => null);
      telegramApiHash = await _secureStore
          .read(_kSecretTelegramApiHash)
          .timeout(const Duration(seconds: 2), onTimeout: () => null);
      telegramPassword = await _secureStore
          .read(_kSecretTelegramPassword)
          .timeout(const Duration(seconds: 2), onTimeout: () => null);
    } catch (_) {
      // Fallback safely to compile-time defaults if keystore read fails or times out
    }

    final extraDestinations = <SmbDestinationConfig>[];
    if (extraDestinationsRaw != null) {
      for (final map in SmbDestinationConfig.decodePublicMaps(extraDestinationsRaw)) {
        final id = (map['id'] ?? '').toString();
        String? dUser;
        String? dPass;
        if (id.isNotEmpty) {
          try {
            dUser = await _secureStore
                .read(_destSecretUserKey(id))
                .timeout(const Duration(seconds: 2), onTimeout: () => null);
            dPass = await _secureStore
                .read(_destSecretPassKey(id))
                .timeout(const Duration(seconds: 2), onTimeout: () => null);
          } catch (_) {}
        }
        extraDestinations.add(
          SmbDestinationConfig.fromPublicJson(
            map,
            username: dUser ?? '',
            password: dPass ?? '',
          ),
        );
      }
    } else if (_defaults.extraDestinations.isNotEmpty) {
      // First launch with declarative [[destinations]]: persist the extras once,
      // keeping credentials in secure storage like user-added destinations.
      extraDestinations.addAll(_defaults.extraDestinations);
      await _plainStore.write(
        _kExtraDestinations,
        SmbDestinationConfig.encodePublicList(extraDestinations),
      );
      for (final dest in extraDestinations) {
        await _secureStore.write(_destSecretUserKey(dest.id), dest.username.trim());
        await _secureStore.write(_destSecretPassKey(dest.id), dest.password);
      }
    }

    return AppSettings(
      destinationType: destinationType ?? _defaults.destinationType,
      lastExporterId: lastExporterId ?? _defaults.lastExporterId,
      lastMode: _parseMode(lastModeRaw, _defaults.lastMode),
      lastLimitType: _parseLimitType(lastLimitTypeRaw, _defaults.lastLimitType),
      lastLimitValue: int.tryParse(lastLimitValueRaw ?? '') ?? _defaults.lastLimitValue,
      mediaSourcesExpanded:
          mediaExpandedRaw != null ? mediaExpandedRaw == 'true' : _defaults.mediaSourcesExpanded,
      expandedSourceGroupIds: expandedGroups,
      host: host ?? _defaults.host,
      port: int.tryParse(portStr ?? '') ?? _defaults.port,
      share: share ?? _defaults.share,
      basePath: basePath ?? _defaults.basePath,
      username: username ?? _defaults.username,
      password: password ?? _defaults.password,
      domain: domain ?? _defaults.domain,
      smbParallelEnabled: smbParallelEnabledRaw != null
          ? smbParallelEnabledRaw == 'true'
          : _defaults.smbParallelEnabled,
      whatsappKey: whatsappKey ?? _defaults.whatsappKey,
      telegramApiId: telegramApiId ?? _defaults.telegramApiId,
      telegramApiHash: telegramApiHash ?? _defaults.telegramApiHash,
      telegramPhone: telegramPhone ?? _defaults.telegramPhone,
      telegramPassword: telegramPassword ?? _defaults.telegramPassword,
      primaryDestinationEnabled: primaryDestEnabledRaw != null
          ? primaryDestEnabledRaw == 'true'
          : _defaults.primaryDestinationEnabled,
      extraDestinations: extraDestinations,
      deviceFolderOverride: deviceOverride ?? _defaults.deviceFolderOverride,
      enabledSourceIds: enabledSourceIds,
      customFolders: customFolders,
      schedule: schedule,
      savedSelections: savedSelectionsRaw != null
          ? SourceSelection.decodeList(savedSelectionsRaw)
          : _defaults.savedSelections,
      activeSelectionId: activeSelectionId ?? _defaults.activeSelectionId,
      retention: retentionRaw != null
          ? RetentionSettings.decode(retentionRaw)
          : _defaults.retention,
    );
  }

  Future<void> save(AppSettings settings) async {
    await _plainStore.write(_kDestinationType, settings.destinationType);
    await _plainStore.write(_kLastExporterId, settings.lastExporterId);
    await _plainStore.write(_kLastMode, settings.lastMode.name);
    await _plainStore.write(_kLastLimitType, settings.lastLimitType.name);
    await _plainStore.write(_kLastLimitValue, settings.lastLimitValue.toString());
    await _plainStore.write(_kMediaSourcesExpanded, settings.mediaSourcesExpanded.toString());
    final sortedExpanded = settings.expandedSourceGroupIds.toList()..sort();
    await _plainStore.write(_kExpandedGroups, sortedExpanded.join(','));
    await _plainStore.write(_kHost, settings.host.trim());
    await _plainStore.write(_kPort, settings.port.toString());
    await _plainStore.write(_kShare, settings.share.trim());
    await _plainStore.write(_kBasePath, settings.basePath.trim());
    await _plainStore.write(_kDomain, settings.domain.trim());
    await _plainStore.write(_kDeviceOverride, settings.deviceFolderOverride.trim());
    await _plainStore.write(_kTelegramApiId, settings.telegramApiId.trim());
    await _plainStore.write(_kTelegramPhone, settings.telegramPhone.trim());
    await _plainStore.write(
      _kPrimaryDestEnabled,
      settings.primaryDestinationEnabled.toString(),
    );
    await _plainStore.write(
      _kSmbParallelEnabled,
      settings.smbParallelEnabled.toString(),
    );
    await _plainStore.write(
      _kExtraDestinations,
      SmbDestinationConfig.encodePublicList(settings.extraDestinations),
    );
    final sortedSources = settings.enabledSourceIds.toList()..sort();
    await _plainStore.write(_kEnabledSources, sortedSources.join(','));
    await _plainStore.write(
      _kCustomFolders,
      CustomFolderConfig.encodeList(settings.customFolders),
    );
    await _saveSchedule(settings.schedule);
    await _plainStore.write(_kSavedSelections, SourceSelection.encodeList(settings.savedSelections));
    await _plainStore.write(_kActiveSelection, settings.activeSelectionId);
    await _plainStore.write(_kRetention, settings.retention.encode());

    await _secureStore.write(_kSecretUser, settings.username.trim());
    await _secureStore.write(_kSecretPass, settings.password);
    await _secureStore.write(_kSecretWhatsappKey, settings.whatsappKey.trim());
    await _secureStore.write(_kSecretTelegramApiHash, settings.telegramApiHash.trim());
    await _secureStore.write(_kSecretTelegramPassword, settings.telegramPassword);
    for (final dest in settings.extraDestinations) {
      await _secureStore.write(_destSecretUserKey(dest.id), dest.username.trim());
      await _secureStore.write(_destSecretPassKey(dest.id), dest.password);
    }
  }

  Future<AppSettings> resetToDefaults() async {
    for (final key in [
      _kDestinationType,
      _kLastExporterId,
      _kLastMode,
      _kLastLimitType,
      _kLastLimitValue,
      _kMediaSourcesExpanded,
      _kExpandedGroups,
      _kHost,
      _kPort,
      _kShare,
      _kBasePath,
      _kDomain,
      _kDeviceOverride,
      _kTelegramApiId,
      _kTelegramPhone,
      _kPrimaryDestEnabled,
      _kSmbParallelEnabled,
      _kExtraDestinations,
      _kEnabledSources,
      _kCustomFolders,
      _kScheduleEnabled,
      _kScheduleJobs,
      _kScheduleWifiOnly,
      _kScheduleChargingOnly,
      _kScheduleHomeSsid,
      _kScheduleGallerySync,
      _kScheduleBatteryFloor,
      _kScheduleBatchLimit,
      _kScheduleMaxRun,
      _kSavedSelections,
      _kActiveSelection,
      _kRetention,
      _kCheckpointQueue,
      _kCheckpointCursor,
    ]) {
      await _plainStore.delete(key);
    }
    try {
      await _secureStore.delete(_kSecretUser);
      await _secureStore.delete(_kSecretPass);
      await _secureStore.delete(_kSecretWhatsappKey);
      await _secureStore.delete(_kSecretTelegramApiHash);
      await _secureStore.delete(_kSecretTelegramPassword);
    } catch (_) {}
    return _defaults;
  }

  /// Purges any legacy inline checkpoint queue from SharedPreferences so startup never stalls.
  Future<List<BackupItem>> loadCheckpointQueue() async {
    await _plainStore.delete(_kCheckpointQueue);
    return const [];
  }

  /// Loads the lightweight O(1) checkpoint cursor (< 200 bytes).
  Future<CheckpointCursor?> loadCheckpointCursor() async {
    await _plainStore.delete(_kCheckpointQueue);
    final raw = await _plainStore.read(_kCheckpointCursor);
    if (raw == null || raw.trim().isEmpty) return null;
    try {
      final decoded = jsonDecode(raw);
      if (decoded is Map<Object?, Object?>) {
        return CheckpointCursor.fromMap(decoded);
      }
      return null;
    } catch (_) {
      await _plainStore.delete(_kCheckpointCursor);
      return null;
    }
  }

  /// Persists ONLY a tiny O(1) cursor (< 200 bytes) when a backup starts, pauses, or stops
  /// (never storing a multi-megabyte JSON file list in SharedPreferences).
  Future<void> saveCheckpointQueue(List<BackupItem> items) async {
    await _plainStore.delete(_kCheckpointQueue);
    final persistable = items.where((i) => !i.isSnapshot).toList();
    if (persistable.isEmpty) {
      await clearCheckpointQueue();
      return;
    }
    final first = persistable.first;
    final totalBytes = persistable.fold<int>(0, (sum, i) => sum + i.sizeBytes);
    final cursor = CheckpointCursor(
      cursorCreatedAtMs: first.createdAt.millisecondsSinceEpoch,
      cursorFileName: first.fileName,
      remainingFiles: persistable.length,
      remainingBytes: totalBytes,
    );
    await _plainStore.write(_kCheckpointCursor, jsonEncode(cursor.toMap()));
  }

  Future<void> clearCheckpointQueue() async {
    await _plainStore.delete(_kCheckpointQueue);
    await _plainStore.delete(_kCheckpointCursor);
  }
}
