import 'dart:convert';

import '../backup/backup_destination.dart';
import '../backup/media_exporter.dart';
import '../backup/media_source.dart';
import '../utils/path_sanitizer.dart';
import 'custom_folder_config.dart';
import 'key_value_store.dart';
import 'schedule_settings.dart';
import 'smb_destination_config.dart';
import 'source_tree_config.dart';

export 'key_value_store.dart';

/// Compile-time defaults injected via `--dart-define-from-file=dart_defines.json`
/// generated from local (gitignored) `config.toml`.
class CompileTimeDefaults {
  static const String destinationType =
      String.fromEnvironment('UBACK_DESTINATION_TYPE', defaultValue: SmbNasDestination.typeId);
  static const String host = String.fromEnvironment('UBACK_SMB_HOST', defaultValue: '');
  static const String portStr = String.fromEnvironment('UBACK_SMB_PORT', defaultValue: '445');
  static const String share = String.fromEnvironment('UBACK_SMB_SHARE', defaultValue: '');
  static const String basePath = String.fromEnvironment('UBACK_SMB_BASE_PATH', defaultValue: '');
  static const String username = String.fromEnvironment('UBACK_SMB_USERNAME', defaultValue: '');
  static const String password = String.fromEnvironment('UBACK_SMB_PASSWORD', defaultValue: '');
  static const String domain = String.fromEnvironment('UBACK_SMB_DOMAIN', defaultValue: '');
  static const bool smbParallelEnabled =
      bool.fromEnvironment('UBACK_SMB_PARALLEL', defaultValue: false);
  static const String whatsappKey =
      String.fromEnvironment('UBACK_WHATSAPP_KEY', defaultValue: '');
  static const bool enableTelegram =
      bool.fromEnvironment('UBACK_ENABLE_TELEGRAM', defaultValue: true);
  static const String telegramApiId =
      String.fromEnvironment('UBACK_TELEGRAM_API_ID', defaultValue: '');
  static const String telegramApiHash =
      String.fromEnvironment('UBACK_TELEGRAM_API_HASH', defaultValue: '');
  static const String telegramPhone =
      String.fromEnvironment('UBACK_TELEGRAM_PHONE', defaultValue: '');
  static const String telegramPassword =
      String.fromEnvironment('UBACK_TELEGRAM_PASSWORD', defaultValue: '');
  static const String e2eDeviceOverride =
      String.fromEnvironment('UBACK_E2E_DEVICE_OVERRIDE', defaultValue: '');
  static const String deviceFolder =
      String.fromEnvironment('UBACK_DEVICE_FOLDER', defaultValue: '');
  static const String sourceTreeJson =
      String.fromEnvironment('UBACK_SOURCE_TREE', defaultValue: '');
  static const String homeSsid =
      String.fromEnvironment('UBACK_HOME_SSID', defaultValue: '');
  static const bool scheduleWifiOnly =
      bool.fromEnvironment('UBACK_SCHEDULE_WIFI_ONLY', defaultValue: true);
  static const bool scheduleGallerySync =
      bool.fromEnvironment('UBACK_SCHEDULE_GALLERY_SYNC', defaultValue: true);
  static const String appVersion =
      String.fromEnvironment('UBACK_APP_VERSION', defaultValue: '1.3.0');
  static const String buildDate =
      String.fromEnvironment('UBACK_BUILD_DATE', defaultValue: '');
  static const String gitSha =
      String.fromEnvironment('UBACK_GIT_SHA', defaultValue: '');

  /// Formats the user-facing version footer without any `+buildNumber` suffix,
  /// appending the release date and short commit SHA when available:
  /// e.g. `UBack v1.2.2 • 2026-11-20 • 23bb0c1`.
  static String formatVersionLabel(
    String rawVersion, {
    String? buildDateOverride,
    String? gitShaOverride,
  }) {
    final cleanVersion = rawVersion.split('+').first.trim();
    final parts = <String>['UBack v${cleanVersion.isEmpty ? '1.0.0' : cleanVersion}'];
    final date = (buildDateOverride ?? buildDate).trim();
    final sha = (gitShaOverride ?? gitSha).trim();
    if (date.isNotEmpty) parts.add(date);
    if (sha.isNotEmpty) parts.add(sha);
    return parts.join(' • ');
  }

  /// Declarative `[sources]` layout from the build config (empty = built-in tree).
  static final ConfiguredSources configuredSources = ConfiguredSources.decode(sourceTreeJson);

  /// Folder-backed exporters from `[sources]` (always present, not user-removable).
  static List<CustomFolderConfig> get configuredFolders => configuredSources.folders;

  /// Build exporters plus user-added folders, most specific path first so nested
  /// folders classify to the deepest matching exporter.
  static List<CustomFolderConfig> mergeFolders(List<CustomFolderConfig> userFolders) {
    final byId = <String, CustomFolderConfig>{};
    for (final f in [...configuredFolders, ...userFolders]) {
      byId.putIfAbsent(f.id, () => f);
    }
    final merged = byId.values.toList()
      ..sort((a, b) => b.relativePath.length.compareTo(a.relativePath.length));
    return merged;
  }

  static AppSettings toSettings() {
    return AppSettings(
      destinationType: destinationType.isEmpty ? SmbNasDestination.typeId : destinationType,
      host: host,
      port: int.tryParse(portStr) ?? 445,
      share: share,
      basePath: basePath,
      username: username,
      password: password,
      domain: domain,
      smbParallelEnabled: smbParallelEnabled,
      whatsappKey: whatsappKey,
      telegramApiId: telegramApiId,
      telegramApiHash: telegramApiHash,
      telegramPhone: telegramPhone,
      telegramPassword: telegramPassword,
      deviceFolderOverride:
          e2eDeviceOverride.trim().isNotEmpty ? e2eDeviceOverride : deviceFolder,
      enabledSourceIds: configuredSources.isConfigured
          ? configuredSources.defaultEnabledIds
          : defaultEnabledMediaSourceIds,
      schedule: ScheduleSettings(
        wifiOnly: scheduleWifiOnly,
        galleryAutoSync: scheduleGallerySync,
        homeSsid: homeSsid,
      ),
    );
  }
}

class AppSettings {
  final String destinationType;
  final String lastExporterId;
  final BackupMode lastMode;
  final BackupLimitType lastLimitType;
  final int lastLimitValue;
  final bool mediaSourcesExpanded;
  final Set<String> expandedSourceGroupIds;
  final String host;
  final int port;
  final String share;
  final String basePath;
  final String username;
  final String password;
  final String domain;
  final bool smbParallelEnabled;
  final String whatsappKey;
  final String telegramApiId;
  final String telegramApiHash;
  final String telegramPhone;
  final String telegramPassword;
  final bool primaryDestinationEnabled;
  final List<SmbDestinationConfig> extraDestinations;
  final String deviceFolderOverride;
  final Set<String> enabledSourceIds;
  final List<CustomFolderConfig> customFolders;
  final ScheduleSettings schedule;

  const AppSettings({
    this.destinationType = SmbNasDestination.typeId,
    this.lastExporterId = 'unified_media_exporter',
    this.lastMode = BackupMode.copy,
    this.lastLimitType = BackupLimitType.all,
    this.lastLimitValue = 100,
    this.mediaSourcesExpanded = true,
    this.expandedSourceGroupIds = const {},
    required this.host,
    required this.port,
    required this.share,
    required this.basePath,
    required this.username,
    required this.password,
    required this.domain,
    this.smbParallelEnabled = false,
    this.whatsappKey = '',
    this.telegramApiId = '',
    this.telegramApiHash = '',
    this.telegramPhone = '',
    this.telegramPassword = '',
    this.primaryDestinationEnabled = true,
    this.extraDestinations = const [],
    required this.deviceFolderOverride,
    this.enabledSourceIds = defaultEnabledMediaSourceIds,
    this.customFolders = const [],
    this.schedule = const ScheduleSettings(),
  });

  bool isSourceEnabled(String sourceId) => enabledSourceIds.contains(sourceId);

  bool get isConfigured =>
      (primaryDestinationEnabled && host.trim().isNotEmpty && share.trim().isNotEmpty) ||
      extraDestinations.any((d) => d.enabled && d.isConfigured);

  List<SmbDestinationConfig> get enabledSmbDestinations {
    final result = <SmbDestinationConfig>[];
    if (primaryDestinationEnabled && host.trim().isNotEmpty && share.trim().isNotEmpty) {
      result.add(
        SmbDestinationConfig(
          id: 'primary',
          type: destinationType,
          name: destinationType == S3BackupDestination.typeId ? 'S3' : 'SMB',
          enabled: true,
          parallelEnabled: smbParallelEnabled,
          host: host.trim(),
          port: port,
          share: share.trim(),
          basePath: basePath.trim(),
          username: username.trim(),
          password: password,
          domain: domain.trim(),
        ),
      );
    }
    for (final dest in extraDestinations) {
      if (dest.enabled && dest.isConfigured) {
        result.add(dest);
      }
    }
    return result;
  }

  String resolvedDeviceFolder(String detectedDeviceName) {
    final raw = deviceFolderOverride.trim().isNotEmpty
        ? deviceFolderOverride.trim()
        : detectedDeviceName;
    return PathSanitizer.sanitizeDeviceName(raw);
  }

  Map<String, dynamic> toSmbMap() => {
        'destinationType': destinationType,
        'parallelEnabled': smbParallelEnabled,
        'host': host.trim(),
        'port': port,
        'share': share.trim(),
        'basePath': basePath.trim(),
        'username': username.trim(),
        'password': password,
        'domain': domain.trim(),
      };

  AppSettings copyWith({
    String? destinationType,
    String? lastExporterId,
    BackupMode? lastMode,
    BackupLimitType? lastLimitType,
    int? lastLimitValue,
    bool? mediaSourcesExpanded,
    Set<String>? expandedSourceGroupIds,
    String? host,
    int? port,
    String? share,
    String? basePath,
    String? username,
    String? password,
    String? domain,
    bool? smbParallelEnabled,
    String? whatsappKey,
    String? telegramApiId,
    String? telegramApiHash,
    String? telegramPhone,
    String? telegramPassword,
    bool? primaryDestinationEnabled,
    List<SmbDestinationConfig>? extraDestinations,
    String? deviceFolderOverride,
    Set<String>? enabledSourceIds,
    List<CustomFolderConfig>? customFolders,
    ScheduleSettings? schedule,
  }) {
    return AppSettings(
      destinationType: destinationType ?? this.destinationType,
      lastExporterId: lastExporterId ?? this.lastExporterId,
      lastMode: lastMode ?? this.lastMode,
      lastLimitType: lastLimitType ?? this.lastLimitType,
      lastLimitValue: lastLimitValue ?? this.lastLimitValue,
      mediaSourcesExpanded: mediaSourcesExpanded ?? this.mediaSourcesExpanded,
      expandedSourceGroupIds: expandedSourceGroupIds ?? this.expandedSourceGroupIds,
      host: host ?? this.host,
      port: port ?? this.port,
      share: share ?? this.share,
      basePath: basePath ?? this.basePath,
      username: username ?? this.username,
      password: password ?? this.password,
      domain: domain ?? this.domain,
      smbParallelEnabled: smbParallelEnabled ?? this.smbParallelEnabled,
      whatsappKey: whatsappKey ?? this.whatsappKey,
      telegramApiId: telegramApiId ?? this.telegramApiId,
      telegramApiHash: telegramApiHash ?? this.telegramApiHash,
      telegramPhone: telegramPhone ?? this.telegramPhone,
      telegramPassword: telegramPassword ?? this.telegramPassword,
      primaryDestinationEnabled: primaryDestinationEnabled ?? this.primaryDestinationEnabled,
      extraDestinations: extraDestinations ?? this.extraDestinations,
      deviceFolderOverride: deviceFolderOverride ?? this.deviceFolderOverride,
      enabledSourceIds: enabledSourceIds ?? this.enabledSourceIds,
      customFolders: customFolders ?? this.customFolders,
      schedule: schedule ?? this.schedule,
    );
  }
}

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
  static const _kScheduleInterval = 'uback_schedule_interval_minutes';
  static const _kScheduleWifiOnly = 'uback_schedule_wifi_only';
  static const _kScheduleChargingOnly = 'uback_schedule_charging_only';
  static const _kScheduleHomeSsid = 'uback_schedule_home_ssid';
  static const _kScheduleGallerySync = 'uback_schedule_gallery_sync';
  static const _kSchedulePreset = 'uback_schedule_preset';
  static const _kScheduleBatteryFloor = 'uback_schedule_battery_floor';
  static const _kScheduleBatchLimit = 'uback_schedule_batch_limit';
  static const _kScheduleMaxRun = 'uback_schedule_max_run_minutes';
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
    final interval = await _plainStore.read(_kScheduleInterval);
    final wifiOnly = await _plainStore.read(_kScheduleWifiOnly);
    final chargingOnly = await _plainStore.read(_kScheduleChargingOnly);
    final homeSsid = await _plainStore.read(_kScheduleHomeSsid);
    final gallerySync = await _plainStore.read(_kScheduleGallerySync);
    final preset = await _plainStore.read(_kSchedulePreset);
    final batteryFloor = await _plainStore.read(_kScheduleBatteryFloor);
    final batchLimit = await _plainStore.read(_kScheduleBatchLimit);
    final maxRun = await _plainStore.read(_kScheduleMaxRun);
    return ScheduleSettings(
      enabled: _parseBool(enabled, defaults.enabled),
      intervalMinutes: int.tryParse(interval ?? '') ?? defaults.intervalMinutes,
      wifiOnly: _parseBool(wifiOnly, defaults.wifiOnly),
      chargingOnly: _parseBool(chargingOnly, defaults.chargingOnly),
      homeSsid: homeSsid ?? defaults.homeSsid,
      galleryAutoSync: _parseBool(gallerySync, defaults.galleryAutoSync),
      sourcePreset: preset ?? defaults.sourcePreset,
      batteryFloorPercent: int.tryParse(batteryFloor ?? '') ?? defaults.batteryFloorPercent,
      batchLimit: int.tryParse(batchLimit ?? '') ?? defaults.batchLimit,
      maxRunMinutes: int.tryParse(maxRun ?? '') ?? defaults.maxRunMinutes,
    );
  }

  Future<void> _saveSchedule(ScheduleSettings schedule) async {
    await _plainStore.write(_kScheduleEnabled, schedule.enabled.toString());
    await _plainStore.write(_kScheduleInterval, schedule.intervalMinutes.toString());
    await _plainStore.write(_kScheduleWifiOnly, schedule.wifiOnly.toString());
    await _plainStore.write(_kScheduleChargingOnly, schedule.chargingOnly.toString());
    await _plainStore.write(_kScheduleHomeSsid, schedule.homeSsid.trim());
    await _plainStore.write(_kScheduleGallerySync, schedule.galleryAutoSync.toString());
    await _plainStore.write(_kSchedulePreset, schedule.sourcePreset);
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
      _kScheduleInterval,
      _kScheduleWifiOnly,
      _kScheduleChargingOnly,
      _kScheduleHomeSsid,
      _kScheduleGallerySync,
      _kSchedulePreset,
      _kScheduleBatteryFloor,
      _kScheduleBatchLimit,
      _kScheduleMaxRun,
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

/// Lightweight O(1) persistent checkpoint cursor (< 200 bytes JSON) used to resume
/// huge multi-thousand-file backup queues across app restarts without storing megabytes in SharedPreferences.
class CheckpointCursor {
  final int cursorCreatedAtMs;
  final String cursorFileName;
  final int remainingFiles;
  final int remainingBytes;

  const CheckpointCursor({
    required this.cursorCreatedAtMs,
    required this.cursorFileName,
    required this.remainingFiles,
    required this.remainingBytes,
  });

  factory CheckpointCursor.fromMap(Map<Object?, Object?> map) => CheckpointCursor(
        cursorCreatedAtMs: (map['cursorCreatedAtMs'] as num?)?.toInt() ?? 0,
        cursorFileName: (map['cursorFileName'] as String?) ?? '',
        remainingFiles: (map['remainingFiles'] as num?)?.toInt() ?? 0,
        remainingBytes: (map['remainingBytes'] as num?)?.toInt() ?? 0,
      );

  Map<String, dynamic> toMap() => {
        'cursorCreatedAtMs': cursorCreatedAtMs,
        'cursorFileName': cursorFileName,
        'remainingFiles': remainingFiles,
        'remainingBytes': remainingBytes,
      };

  /// Returns true if [item] is at or after this stopped cursor in global oldest-first order.
  bool includes(BackupItem item) {
    final itemMs = item.createdAt.millisecondsSinceEpoch;
    if (itemMs > cursorCreatedAtMs) return true;
    if (itemMs < cursorCreatedAtMs) return false;
    return item.fileName.compareTo(cursorFileName) >= 0;
  }
}
