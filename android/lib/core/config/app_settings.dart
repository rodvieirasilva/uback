import '../backup/backup_destination.dart';
import '../backup/media_exporter.dart';
import '../backup/media_source.dart';
import '../utils/path_sanitizer.dart';
import 'custom_folder_config.dart';
import 'retention_settings.dart';
import 'schedule_settings.dart';
import 'smb_destination_config.dart';
import 'source_selection.dart';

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
  final List<SourceSelection> savedSelections;
  final String activeSelectionId;
  final RetentionSettings retention;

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
    this.savedSelections = const [],
    this.activeSelectionId = '',
    this.retention = const RetentionSettings(),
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
        'retention': retention.toMap(),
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
    List<SourceSelection>? savedSelections,
    String? activeSelectionId,
    RetentionSettings? retention,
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
      savedSelections: savedSelections ?? this.savedSelections,
      activeSelectionId: activeSelectionId ?? this.activeSelectionId,
      retention: retention ?? this.retention,
    );
  }
}
