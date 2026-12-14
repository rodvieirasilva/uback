import '../backup/backup_destination.dart';
import '../backup/media_source.dart';
import 'app_settings.dart';
import 'custom_folder_config.dart';
import 'schedule_settings.dart';
import 'smb_destination_config.dart';
import 'source_selection.dart';
import 'source_tree_config.dart';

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
  static const String destinationsJson =
      String.fromEnvironment('UBACK_DESTINATIONS', defaultValue: '');
  static const String whatsappKey =
      String.fromEnvironment('UBACK_WHATSAPP_KEY', defaultValue: '');
  static const bool enableTelegram =
      bool.fromEnvironment('UBACK_ENABLE_TELEGRAM', defaultValue: true);
  static const bool enableRclone =
      bool.fromEnvironment('UBACK_ENABLE_RCLONE', defaultValue: false);
  static const bool enableRootService =
      bool.fromEnvironment('UBACK_ENABLE_ROOT_SERVICE', defaultValue: false);
  static const String rclonePath =
      String.fromEnvironment('UBACK_RCLONE_PATH', defaultValue: '');
  static const bool rcloneRoot =
      bool.fromEnvironment('UBACK_RCLONE_ROOT', defaultValue: false);
  static const String rcloneArgsJson =
      String.fromEnvironment('UBACK_RCLONE_ARGS', defaultValue: '');
  static const String rcloneVerify =
      String.fromEnvironment('UBACK_RCLONE_VERIFY', defaultValue: 'files');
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
  static const bool scheduleEnabled =
      bool.fromEnvironment('UBACK_SCHEDULE_ENABLED', defaultValue: false);
  static const String scheduleMode =
      String.fromEnvironment('UBACK_SCHEDULE_MODE', defaultValue: 'copy');
  static const bool scheduleGallerySync =
      bool.fromEnvironment('UBACK_SCHEDULE_GALLERY_SYNC', defaultValue: true);
  static const String scheduleJobsJson =
      String.fromEnvironment('UBACK_SCHEDULE_JOBS', defaultValue: '');
  static const String selectionsJson =
      String.fromEnvironment('UBACK_SELECTIONS', defaultValue: '');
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
    // `[[destinations]]` supersedes the legacy single `[destination]` + `[smb]`.
    final declared = SmbDestinationConfig.decodeConfiguredList(destinationsJson);
    SmbDestinationConfig? primary;
    for (final dest in declared) {
      if (dest.enabled) {
        primary = dest;
        break;
      }
    }
    if (primary == null && declared.isNotEmpty) primary = declared.first;
    final primaryDest = primary;
    final extras = primaryDest == null
        ? const <SmbDestinationConfig>[]
        : declared.where((d) => d.id != primaryDest.id).toList(growable: false);
    return AppSettings(
      destinationType: primaryDest?.type ??
          (destinationType.isEmpty ? SmbNasDestination.typeId : destinationType),
      host: primaryDest?.host ?? host,
      port: primaryDest?.port ?? int.tryParse(portStr) ?? 445,
      share: primaryDest?.share ?? share,
      basePath: primaryDest?.basePath ?? basePath,
      username: primaryDest?.username ?? username,
      password: primaryDest?.password ?? password,
      domain: primaryDest?.domain ?? domain,
      smbParallelEnabled: primaryDest?.parallelEnabled ?? smbParallelEnabled,
      primaryDestinationEnabled: primaryDest?.enabled ?? true,
      extraDestinations: extras,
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
        enabled: scheduleEnabled,
        wifiOnly: scheduleWifiOnly,
        mode: scheduleMode,
        galleryAutoSync: scheduleGallerySync,
        homeSsid: homeSsid,
        rcloneEnabled: enableRclone,
        rclonePath: rclonePath,
        rcloneRoot: rcloneRoot,
        rcloneArgs: BackupSchedule.decodeArgs(rcloneArgsJson),
        rcloneVerify: rcloneVerify,
        rootServiceEnabled: enableRootService,
        schedules: _declaredSchedules,
      ),
      savedSelections: SourceSelection.decodeList(selectionsJson),
    );
  }

  static List<BackupSchedule> get _declaredSchedules {
    final parsed = BackupSchedule.decodeList(scheduleJobsJson);
    return parsed.isEmpty ? const [BackupSchedule(id: 'default')] : parsed;
  }
}
