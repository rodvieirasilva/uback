import '../config/app_config.dart';
import '../config/custom_folder_config.dart';
import '../config/source_tree_config.dart';
import 'media_exporter.dart';
import 'native_bridge.dart';
import 'builtin_media_sources.dart';
import 'configured_media_sources.dart';

export 'gallery_presets.dart';

class MediaSourceStats {
  final int fileCount;
  final int totalBytes;
  final bool permissionRequired;
  final String? statusNote;

  const MediaSourceStats({
    this.fileCount = 0,
    this.totalBytes = 0,
    this.permissionRequired = false,
    this.statusNote,
  });

  factory MediaSourceStats.fromMap(Map<Object?, Object?> map) => MediaSourceStats(
        fileCount: (map['count'] as num?)?.toInt() ?? 0,
        totalBytes: (map['totalBytes'] as num?)?.toInt() ?? 0,
        permissionRequired: (map['permissionRequired'] as bool?) ?? false,
        statusNote: map['statusNote'] as String?,
      );

  MediaSourceStats operator +(MediaSourceStats other) => MediaSourceStats(
        fileCount: fileCount + other.fileCount,
        totalBytes: totalBytes + other.totalBytes,
        permissionRequired: permissionRequired || other.permissionRequired,
        statusNote: statusNote ?? other.statusNote,
      );
}

/// Extensible hierarchical contract for backup media sources and sub-items.
abstract class MediaSource {
  String get id;
  String get displayName;
  String get subtitle;
  String get destinationSlug;
  List<MediaSource> get children;

  bool get isGroup => children.isNotEmpty;

  Set<String> get leafIds {
    if (!isGroup) return {id};
    final out = <String>{};
    for (final child in children) {
      out.addAll(child.leafIds);
    }
    return out;
  }

  MediaSourceStats aggregateStats(Map<String, MediaSourceStats> leafStats) {
    if (!isGroup) {
      return leafStats[id] ?? const MediaSourceStats();
    }
    var total = const MediaSourceStats();
    for (final leaf in leafIds) {
      final stat = leafStats[leaf];
      if (stat != null) total = total + stat;
    }
    return total;
  }

  /// Tri-state selection value: `true` if all leaves enabled, `false` if none, `null` if partial.
  bool? selectionState(Set<String> enabledLeafIds) {
    final leaves = leafIds;
    final selectedCount = leaves.where(enabledLeafIds.contains).length;
    if (selectedCount == 0) return false;
    if (selectedCount == leaves.length) return true;
    return null;
  }

  Future<List<BackupItem>> discoverItems({int? perSourceLimit});
}

class BridgeMediaSource extends MediaSource {
  final NativeBackupBridge _bridge;
  @override
  final String id;
  @override
  final String displayName;
  @override
  final String subtitle;
  @override
  final String destinationSlug;
  @override
  final List<MediaSource> children;

  BridgeMediaSource({
    required this._bridge,
    required this.id,
    required this.displayName,
    required this.subtitle,
    required this.destinationSlug,
    this.children = const [],
  });

  @override
  Future<List<BackupItem>> discoverItems({int? perSourceLimit}) => _bridge.discoverMedia(
        enabledSourceIds: leafIds,
        perSourceLimit: perSourceLimit,
      );
}

/// High-signal personal sources enabled by default.
/// Noisy/opt-in sources (Downloads, WhatsApp Business, Telegram, Device Snapshots)
/// start unchecked until the user toggles them on (and persist across sessions once toggled).
const Set<String> defaultEnabledMediaSourceIds = {
  'camera.images',
  'camera.videos',
  'camera.raw',
  'screenshots',
  'screen_recordings',
  'whatsapp.received.images',
  'whatsapp.received.videos',
  'whatsapp.received.audios',
  'whatsapp.received.documents',
  'whatsapp.sent.images',
  'whatsapp.sent.videos',
  'whatsapp.sent.audios',
  'whatsapp.sent.documents',
  'whatsapp.databases',
  'whatsapp.deltas',
  'recordings',
  'documents',
  'editors.lightroom',
  'editors.snapseed',
  'editors.instagram',
  'editors.other',
};

const Set<String> snapshotSourceIds = {
  'snapshots.contacts',
  'snapshots.sms',
  'snapshots.call_logs',
};

/// Source presets used by scheduled gallery auto-sync.

List<MediaSource> buildMediaSources(
  NativeBackupBridge bridge, {
  List<CustomFolderConfig> customFolders = const [],
  ConfiguredSources? configured,
}) {
  final cfg = configured ?? CompileTimeDefaults.configuredSources;
  if (cfg.isConfigured) {
    return buildConfiguredMediaSources(bridge, cfg, customFolders);
  }
  return buildBuiltInMediaSources(bridge, customFolders: customFolders);
}

List<MediaSource> defaultMediaSources(NativeBackupBridge bridge) =>
    buildMediaSources(bridge);
