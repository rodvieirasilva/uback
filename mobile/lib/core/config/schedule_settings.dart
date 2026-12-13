/// Persisted automation preferences and the sealed payload handed to Kotlin.
///
/// Kotlin never re-derives the source tree: Dart resolves presets into
/// `enabledSourceIds` and sends the final destination + device folder.
class ScheduleSettings {
  final bool enabled;
  final int intervalMinutes;
  final bool wifiOnly;
  final bool chargingOnly;
  final String homeSsid;
  final bool galleryAutoSync;
  final String sourcePreset;
  final String customSelectionId;
  final int batteryFloorPercent;
  final int batchLimit;
  final int maxRunMinutes;

  const ScheduleSettings({
    this.enabled = false,
    this.intervalMinutes = 60,
    this.wifiOnly = true,
    this.chargingOnly = false,
    this.homeSsid = '',
    this.galleryAutoSync = false,
    this.sourcePreset = 'current',
    this.customSelectionId = '',
    this.batteryFloorPercent = 20,
    this.batchLimit = 200,
    this.maxRunMinutes = 30,
  });

  static const int minIntervalMinutes = 15;

  ScheduleSettings copyWith({
    bool? enabled,
    int? intervalMinutes,
    bool? wifiOnly,
    bool? chargingOnly,
    String? homeSsid,
    bool? galleryAutoSync,
    String? sourcePreset,
    String? customSelectionId,
    int? batteryFloorPercent,
    int? batchLimit,
    int? maxRunMinutes,
  }) {
    return ScheduleSettings(
      enabled: enabled ?? this.enabled,
      intervalMinutes: intervalMinutes ?? this.intervalMinutes,
      wifiOnly: wifiOnly ?? this.wifiOnly,
      chargingOnly: chargingOnly ?? this.chargingOnly,
      homeSsid: homeSsid ?? this.homeSsid,
      galleryAutoSync: galleryAutoSync ?? this.galleryAutoSync,
      sourcePreset: sourcePreset ?? this.sourcePreset,
      customSelectionId: customSelectionId ?? this.customSelectionId,
      batteryFloorPercent: batteryFloorPercent ?? this.batteryFloorPercent,
      batchLimit: batchLimit ?? this.batchLimit,
      maxRunMinutes: maxRunMinutes ?? this.maxRunMinutes,
    );
  }

  /// Whether a source selection needs the WhatsApp backup key for delta export.
  static bool needsWhatsAppKey(Iterable<String> sourceIds) =>
      sourceIds.any((id) => id.startsWith('whatsapp.') || id.startsWith('whatsapp_business.'));

  /// `uback.schedule.v1` payload (sealed natively; credentials never returned to Dart).
  Map<String, Object?> toNativeConfig({
    required Map<String, dynamic> destination,
    required Set<String> enabledSourceIds,
    required String deviceFolder,
    required String whatsappKey,
    List<Map<String, dynamic>> customFolders = const [],
  }) {
    final sortedIds = enabledSourceIds.toList()..sort();
    return {
      'enabled': enabled,
      'intervalMinutes': intervalMinutes < minIntervalMinutes
          ? minIntervalMinutes
          : intervalMinutes,
      'wifiOnly': wifiOnly,
      'chargingOnly': chargingOnly,
      'homeSsid': homeSsid.trim(),
      'batteryFloorPercent': batteryFloorPercent,
      'maxRunMinutes': maxRunMinutes,
      'batchLimit': batchLimit,
      'galleryAutoSync': galleryAutoSync,
      'sourcePreset': sourcePreset,
      'enabledSourceIds': sortedIds,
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
