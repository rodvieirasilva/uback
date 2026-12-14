import 'dart:convert';

/// One recurring backup window: selected weekdays at a fixed local time.
class BackupSchedule {
  final String id;

  /// `DateTime.monday` (1) .. `DateTime.sunday` (7).
  final Set<int> weekdays;
  final int hour;
  final int minute;
  final bool enabled;

  /// Saved selection to back up (empty = the current Home selection).
  final String sourceSelectionId;

  /// Only back up files modified in the last N days (0 = everything).
  final int recentDays;

  /// Per-window overrides of the schedule-wide limits (null = inherit).
  /// 0 means unlimited.
  final int? batchLimit;
  final int? maxRunMinutes;

  /// Per-window transfer mode override: "copy" or "crop" (null = inherit).
  final String? mode;

  /// Transfer engine override: "smb", "rclone" or "rootservice" (null = inherit).
  final String? engine;

  /// Per-window override for running rclone through su (null = inherit).
  final bool? rcloneRoot;

  /// Per-window verification scope: "files" or "folder" (null = inherit).
  final String? rcloneVerify;

  /// Extra rclone flags for this window, appended after the generated ones.
  final List<String>? rcloneArgs;

  const BackupSchedule({
    required this.id,
    this.weekdays = const {1, 2, 3, 4, 5, 6, 7},
    this.hour = 3,
    this.minute = 0,
    this.enabled = true,
    this.sourceSelectionId = '',
    this.recentDays = 0,
    this.batchLimit,
    this.maxRunMinutes,
    this.mode,
    this.engine,
    this.rcloneRoot,
    this.rcloneVerify,
    this.rcloneArgs,
  });

  static const List<String> weekdayLabels = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];

  String get timeLabel =>
      '${hour.toString().padLeft(2, '0')}:${minute.toString().padLeft(2, '0')}';

  String get daysLabel {
    if (weekdays.length == 7) return 'Every day';
    if (weekdays.isEmpty) return 'No days';
    final sorted = weekdays.toList()..sort();
    return sorted.map((d) => weekdayLabels[d - 1]).join(' ');
  }

  BackupSchedule copyWith({
    Set<int>? weekdays,
    int? hour,
    int? minute,
    bool? enabled,
    String? sourceSelectionId,
    int? recentDays,
    int? batchLimit,
    int? maxRunMinutes,
    String? mode,
    String? engine,
    bool? rcloneRoot,
    String? rcloneVerify,
    List<String>? rcloneArgs,
  }) =>
      BackupSchedule(
        id: id,
        weekdays: weekdays ?? this.weekdays,
        hour: hour ?? this.hour,
        minute: minute ?? this.minute,
        enabled: enabled ?? this.enabled,
        sourceSelectionId: sourceSelectionId ?? this.sourceSelectionId,
        recentDays: recentDays ?? this.recentDays,
        batchLimit: batchLimit ?? this.batchLimit,
        maxRunMinutes: maxRunMinutes ?? this.maxRunMinutes,
        mode: mode ?? this.mode,
        engine: engine ?? this.engine,
        rcloneRoot: rcloneRoot ?? this.rcloneRoot,
        rcloneVerify: rcloneVerify ?? this.rcloneVerify,
        rcloneArgs: rcloneArgs ?? this.rcloneArgs,
      );

  Map<String, Object?> toMap() => {
        'id': id,
        'days': weekdays.toList()..sort(),
        'hour': hour,
        'minute': minute,
        'enabled': enabled,
        'sourceSelection': sourceSelectionId,
        'recentDays': recentDays,
        if (batchLimit != null) 'batchLimit': batchLimit,
        if (maxRunMinutes != null) 'maxRunMinutes': maxRunMinutes,
        if (mode != null) 'mode': mode,
        if (engine != null) 'engine': engine,
        if (rcloneRoot != null) 'rcloneRoot': rcloneRoot,
        if (rcloneVerify != null) 'rcloneVerify': rcloneVerify,
        if (rcloneArgs != null) 'rcloneArgs': rcloneArgs,
      };

  factory BackupSchedule.fromMap(Map<String, dynamic> map) => BackupSchedule(
        id: (map['id'] ?? '').toString(),
        weekdays: ((map['days'] as List?) ?? const [])
            .whereType<num>()
            .map((e) => e.toInt())
            .where((d) => d >= 1 && d <= 7)
            .toSet(),
        hour: ((map['hour'] as num?)?.toInt() ?? 3).clamp(0, 23),
        minute: ((map['minute'] as num?)?.toInt() ?? 0).clamp(0, 59),
        enabled: map['enabled'] != false,
        sourceSelectionId: (map['sourceSelection'] ?? '').toString(),
        recentDays: ((map['recentDays'] as num?)?.toInt() ?? 0).clamp(0, 3650),
        batchLimit: (map['batchLimit'] as num?)?.toInt().clamp(0, 100000),
        maxRunMinutes: (map['maxRunMinutes'] as num?)?.toInt().clamp(0, 10080),
        mode: switch (map['mode']) {
          'copy' => 'copy',
          'crop' => 'crop',
          _ => null,
        },
        engine: switch (map['engine']) {
          'smb' => 'smb',
          'rclone' => 'rclone',
          'rootservice' => 'rootservice',
          _ => null,
        },
        rcloneRoot: map['rcloneRoot'] is bool ? map['rcloneRoot'] as bool : null,
        rcloneVerify: switch (map['rcloneVerify']) {
          'files' => 'files',
          'folder' => 'folder',
          'none' => 'none',
          _ => null,
        },
        rcloneArgs: (map['rcloneArgs'] as List?)
            ?.whereType<String>()
            .where((a) => a.trim().isNotEmpty)
            .toList(growable: false),
      );

  static String encodeList(List<BackupSchedule> schedules) =>
      jsonEncode(schedules.map((e) => e.toMap()).toList());

  /// Decodes a JSON string list (e.g. rclone args from the build config).
  static List<String> decodeArgs(String? raw) {
    if (raw == null || raw.trim().isEmpty) return const [];
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      return decoded
          .whereType<String>()
          .where((a) => a.trim().isNotEmpty)
          .toList(growable: false);
    } catch (_) {
      return const [];
    }
  }

  static List<BackupSchedule> decodeList(String? raw) {
    if (raw == null || raw.trim().isEmpty) return const [];
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      return decoded
          .whereType<Map<String, dynamic>>()
          .map(BackupSchedule.fromMap)
          .where((s) => s.id.isNotEmpty)
          .toList();
    } catch (_) {
      return const [];
    }
  }
}

/// Persisted automation preferences and the sealed payload handed to Kotlin.
///
/// Kotlin never re-derives the source tree: Dart resolves presets into
/// `enabledSourceIds` and sends the final destination + device folder.
class ScheduleSettings {
  final bool enabled;
  final bool wifiOnly;
  final bool chargingOnly;
  final String homeSsid;
  final bool galleryAutoSync;
  final int batteryFloorPercent;
  final int batchLimit;
  final int maxRunMinutes;

  /// Transfer mode for scheduled runs: "copy" (default) or "crop" (delete after
  /// the SHA-256 verification). Jobs may override it individually.
  final String mode;

  /// rclone engine defaults from `[rclone]` (engine still gated at build time).
  final bool rcloneEnabled;
  final String rclonePath;
  final bool rcloneRoot;
  final List<String> rcloneArgs;

  /// Post-copy verification scope: "files" (this run), "folder" (whole tree)
  /// or "none" (trust rclone's own copy checks; crop still verifies).
  final String rcloneVerify;

  /// Whether the root-service engine may run (build-gated; falls back to smbj).
  final bool rootServiceEnabled;
  final List<BackupSchedule> schedules;

  const ScheduleSettings({
    this.enabled = false,
    this.wifiOnly = true,
    this.chargingOnly = false,
    this.homeSsid = '',
    this.galleryAutoSync = false,
    this.batteryFloorPercent = 20,
    this.batchLimit = 200,
    this.maxRunMinutes = 30,
    this.mode = 'copy',
    this.rcloneEnabled = false,
    this.rclonePath = '',
    this.rcloneRoot = false,
    this.rcloneArgs = const [],
    this.rcloneVerify = 'files',
    this.rootServiceEnabled = false,
    this.schedules = const [BackupSchedule(id: 'default')],
  });

  ScheduleSettings copyWith({
    bool? enabled,
    bool? wifiOnly,
    bool? chargingOnly,
    String? homeSsid,
    bool? galleryAutoSync,
    int? batteryFloorPercent,
    int? batchLimit,
    int? maxRunMinutes,
    String? mode,
    bool? rcloneEnabled,
    String? rclonePath,
    bool? rcloneRoot,
    List<String>? rcloneArgs,
    String? rcloneVerify,
    bool? rootServiceEnabled,
    List<BackupSchedule>? schedules,
  }) {
    return ScheduleSettings(
      enabled: enabled ?? this.enabled,
      wifiOnly: wifiOnly ?? this.wifiOnly,
      chargingOnly: chargingOnly ?? this.chargingOnly,
      homeSsid: homeSsid ?? this.homeSsid,
      galleryAutoSync: galleryAutoSync ?? this.galleryAutoSync,
      batteryFloorPercent: batteryFloorPercent ?? this.batteryFloorPercent,
      batchLimit: batchLimit ?? this.batchLimit,
      maxRunMinutes: maxRunMinutes ?? this.maxRunMinutes,
      mode: mode ?? this.mode,
      rcloneEnabled: rcloneEnabled ?? this.rcloneEnabled,
      rclonePath: rclonePath ?? this.rclonePath,
      rcloneRoot: rcloneRoot ?? this.rcloneRoot,
      rcloneArgs: rcloneArgs ?? this.rcloneArgs,
      rcloneVerify: rcloneVerify ?? this.rcloneVerify,
      rootServiceEnabled: rootServiceEnabled ?? this.rootServiceEnabled,
      schedules: schedules ?? this.schedules,
    );
  }

  /// Whether a source selection needs the WhatsApp backup key for delta export.
  static bool needsWhatsAppKey(Iterable<String> sourceIds) => sourceIds.any(
        (id) => id.startsWith('whatsapp.') || id.startsWith('whatsapp_business.'),
      );

  /// `uback.schedule.v1` payload (sealed natively; credentials never returned to Dart).
  Map<String, Object?> toNativeConfig({
    required Map<String, dynamic> destination,
    required Set<String> enabledSourceIds,
    required String deviceFolder,
    required String whatsappKey,
    List<Map<String, dynamic>> customFolders = const [],
    Map<String, Set<String>> sourcesByScheduleId = const {},
    Set<String> gallerySourceIds = const {},
  }) {
    final sortedIds = enabledSourceIds.toList()..sort();
    return {
      'enabled': enabled,
      'schedules': schedules.map((schedule) {
        final map = schedule.toMap();
        final ids = sourcesByScheduleId[schedule.id];
        if (ids != null && ids.isNotEmpty) {
          map['sourceIds'] = ids.toList()..sort();
        }
        return map;
      }).toList(),
      'wifiOnly': wifiOnly,
      'chargingOnly': chargingOnly,
      'homeSsid': homeSsid.trim(),
      'batteryFloorPercent': batteryFloorPercent,
      'maxRunMinutes': maxRunMinutes,
      'batchLimit': batchLimit,
      'mode': mode,
      'rcloneEnabled': rcloneEnabled,
      'rclonePath': rclonePath,
      'rcloneRoot': rcloneRoot,
      'rcloneArgs': rcloneArgs,
      'rcloneVerify': rcloneVerify,
      'rootServiceEnabled': rootServiceEnabled,
      'galleryAutoSync': galleryAutoSync,
      'enabledSourceIds': sortedIds,
      'gallerySourceIds': (gallerySourceIds.toList()..sort()),
      'destinationType': destination['destinationType'] ?? 'smb_nas',
      'host': destination['host'] ?? '',
      'port': destination['port'] ?? 445,
      'share': destination['share'] ?? '',
      'basePath': destination['basePath'] ?? '',
      'domain': destination['domain'] ?? '',
      'username': destination['username'] ?? '',
      'password': destination['password'] ?? '',
      'whatsappKey': needsWhatsAppKey(sortedIds) ? whatsappKey.trim() : '',
      'deviceFolder': deviceFolder,
      'customFolders': customFolders,
    };
  }
}
