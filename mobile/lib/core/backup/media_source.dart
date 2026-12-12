import '../config/app_config.dart';
import '../config/custom_folder_config.dart';
import '../config/source_tree_config.dart';
import '../utils/path_sanitizer.dart';
import 'media_exporter.dart';
import 'native_bridge.dart';

/// Aggregated file count and estimated total size for a [MediaSource].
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
abstract final class GalleryPresets {
  static const String gallery = 'gallery';
  static const String galleryChats = 'gallery_chats';
  static const String current = 'current';
  static const String custom = 'custom';

  static const List<String> all = [gallery, galleryChats, current, custom];

  /// MediaStore-backed images/videos plus DCIM RAW and screenshots.
  static const Set<String> gallerySourceIds = {
    'camera.images',
    'camera.videos',
    'camera.raw',
    'screenshots',
  };

  static bool isChatSource(String id) =>
      id.startsWith('whatsapp.') ||
      id.startsWith('whatsapp_business.') ||
      id.startsWith('telegram.');

  /// Resolves [preset] against the sources currently registered on this device.
  static Set<String> resolve(
    String preset, {
    required Set<String> currentEnabled,
    required Iterable<String> availableIds,
  }) {
    switch (preset) {
      case gallery:
        return {...gallerySourceIds};
      case galleryChats:
        return {
          ...gallerySourceIds,
          ...availableIds.where(isChatSource),
        };
      case custom:
      case current:
      default:
        return {...currentEnabled};
    }
  }
}

BridgeMediaSource _whatsAppTree(
  NativeBackupBridge bridge, {
  required String idPrefix,
  required String title,
  required String remotePrefix,
}) {
  return BridgeMediaSource(
    bridge: bridge,
    id: idPrefix,
    displayName: title,
    subtitle: 'Received, Sent & Chat Databases',
    destinationSlug: remotePrefix,
    children: [
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.received',
        displayName: 'Received',
        subtitle: 'Incoming media & documents',
        destinationSlug: '$remotePrefix/received',
        children: [
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.images',
            displayName: 'Images',
            subtitle: '$title Images',
            destinationSlug: '$remotePrefix/received/images',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.videos',
            displayName: 'Videos',
            subtitle: '$title Video',
            destinationSlug: '$remotePrefix/received/videos',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.audios',
            displayName: 'Audios & Voice Notes',
            subtitle: '$title Audio & Voice Notes',
            destinationSlug: '$remotePrefix/received/audios',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.documents',
            displayName: 'Documents',
            subtitle: '$title Documents (PDF, Office, etc.)',
            destinationSlug: '$remotePrefix/received/documents',
          ),
        ],
      ),
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.sent',
        displayName: 'Sent',
        subtitle: 'Outgoing media & documents',
        destinationSlug: '$remotePrefix/sent',
        children: [
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.images',
            displayName: 'Images',
            subtitle: '$title Images/Sent',
            destinationSlug: '$remotePrefix/sent/images',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.videos',
            displayName: 'Videos',
            subtitle: '$title Video/Sent',
            destinationSlug: '$remotePrefix/sent/videos',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.audios',
            displayName: 'Audios',
            subtitle: '$title Audio/Sent',
            destinationSlug: '$remotePrefix/sent/audios',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.documents',
            displayName: 'Documents',
            subtitle: '$title Documents/Sent',
            destinationSlug: '$remotePrefix/sent/documents',
          ),
        ],
      ),
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.databases',
        displayName: 'Chat Databases (Read-Only)',
        subtitle: '$title Databases & Backups (never deleted)',
        destinationSlug: '$remotePrefix/databases',
      ),
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.deltas',
        displayName: 'Incremental Chat Deltas (.db)',
        subtitle: 'Decrypts .crypt15 with 64-digit key; exports only new rows',
        destinationSlug: '$remotePrefix/deltas',
      ),
    ],
  );
}

/// Full hierarchical registry of built-in and user-configured [MediaSource] trees.
/// When [configured] (or the build's `[sources]` config) is non-empty, it replaces the built-in tree.
List<MediaSource> buildMediaSources(
  NativeBackupBridge bridge, {
  List<CustomFolderConfig> customFolders = const [],
  ConfiguredSources? configured,
}) {
  final cfg = configured ?? CompileTimeDefaults.configuredSources;
  if (cfg.isConfigured) {
    return _buildConfiguredSources(bridge, cfg, customFolders);
  }
  return _buildBuiltInSources(bridge, customFolders: customFolders);
}

List<MediaSource> _buildBuiltInSources(
  NativeBackupBridge bridge, {
  List<CustomFolderConfig> customFolders = const [],
}) {
  return [
    BridgeMediaSource(
      bridge: bridge,
      id: 'camera',
      displayName: 'Camera',
      subtitle: 'DCIM/Camera & Expert RAW',
      destinationSlug: 'camera',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'camera.images',
          displayName: 'Images',
          subtitle: 'Camera photos',
          destinationSlug: 'camera',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'camera.videos',
          displayName: 'Videos',
          subtitle: 'Camera videos',
          destinationSlug: 'camera',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'camera.raw',
          displayName: 'Expert RAW',
          subtitle: 'DCIM/Expert RAW (.dng)',
          destinationSlug: 'camera/raw',
        ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'screenshots',
      displayName: 'Screenshots',
      subtitle: 'DCIM & Pictures/Screenshots',
      destinationSlug: 'screenshots',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'screen_recordings',
      displayName: 'Screen Recordings',
      subtitle: 'DCIM/Screen recordings & Movies/Screenrecords',
      destinationSlug: 'screen-recordings',
    ),
    _whatsAppTree(
      bridge,
      idPrefix: 'whatsapp',
      title: 'WhatsApp',
      remotePrefix: 'whatsapp',
    ),
    _whatsAppTree(
      bridge,
      idPrefix: 'whatsapp_business',
      title: 'WhatsApp Business',
      remotePrefix: 'whatsapp-business',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'telegram',
      displayName: 'Telegram',
      subtitle: 'Images, Videos, Audios & Documents',
      destinationSlug: 'telegram',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.images',
          displayName: 'Images',
          subtitle: 'Telegram Images',
          destinationSlug: 'telegram/images',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.videos',
          displayName: 'Videos',
          subtitle: 'Telegram Video',
          destinationSlug: 'telegram/videos',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.audios',
          displayName: 'Audios',
          subtitle: 'Telegram Audio',
          destinationSlug: 'telegram/audios',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.documents',
          displayName: 'Documents',
          subtitle: 'Telegram Documents',
          destinationSlug: 'telegram/documents',
        ),
        if (CompileTimeDefaults.enableTelegram)
          BridgeMediaSource(
            bridge: bridge,
            id: 'telegram.deltas',
            displayName: 'Incremental Chat Deltas (.db)',
            subtitle: 'Syncs new Telegram messages via TDLib',
            destinationSlug: 'telegram/deltas',
          ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'editors',
      displayName: 'Photo Editors & Social',
      subtitle: 'Lightroom, Snapseed, Instagram & Restored',
      destinationSlug: 'editors',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.lightroom',
          displayName: 'Lightroom',
          subtitle: 'Pictures/Lightroom',
          destinationSlug: 'editors/lightroom',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.snapseed',
          displayName: 'Snapseed',
          subtitle: 'Pictures/Snapseed',
          destinationSlug: 'editors/snapseed',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.instagram',
          displayName: 'Instagram',
          subtitle: 'Pictures & Movies/Instagram',
          destinationSlug: 'editors/instagram',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.other',
          displayName: 'Restored & Canva',
          subtitle: 'DCIM/Restored, Canva, Pinterest',
          destinationSlug: 'editors/other',
        ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'recordings',
      displayName: 'Recorded Audios',
      subtitle: 'Voice Recorder & Recordings',
      destinationSlug: 'recordings',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'documents',
      displayName: 'Documents',
      subtitle: 'Internal /Documents folder',
      destinationSlug: 'documents',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'downloads',
      displayName: 'Downloads',
      subtitle: '/Download (opt-in)',
      destinationSlug: 'downloads',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'downloads.media',
          displayName: 'Images & Videos',
          subtitle: 'Downloaded photos & videos',
          destinationSlug: 'downloads/media',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'downloads.documents',
          displayName: 'Documents & PDFs',
          subtitle: 'PDF, Office, CSV, Markdown',
          destinationSlug: 'downloads/documents',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'downloads.other',
          displayName: 'Other Files',
          subtitle: 'Archives, APKs & other downloads',
          destinationSlug: 'downloads/other',
        ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'snapshots',
      displayName: 'Device Snapshots',
      subtitle: 'Read-only Contacts, SMS & Call Logs exports',
      destinationSlug: 'snapshots',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'snapshots.contacts',
          displayName: 'Contacts (.vcf)',
          subtitle: 'Export contacts vCard snapshot',
          destinationSlug: 'snapshots/contacts',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'snapshots.sms',
          displayName: 'SMS Messages (.json)',
          subtitle: 'Export SMS snapshot',
          destinationSlug: 'snapshots/sms',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'snapshots.call_logs',
          displayName: 'Call Logs (.json)',
          subtitle: 'Export call history snapshot',
          destinationSlug: 'snapshots/call-logs',
        ),
      ],
    ),
    if (customFolders.isNotEmpty)
      BridgeMediaSource(
        bridge: bridge,
        id: 'custom',
        displayName: 'Custom Folders',
        subtitle: 'User-configured device folders',
        destinationSlug: 'custom',
        children: [
          for (final folder in customFolders)
            BridgeMediaSource(
              bridge: bridge,
              id: folder.id,
              displayName: folder.displayName,
              subtitle: folder.relativePath,
              destinationSlug: 'custom/${folder.slug}',
            ),
        ],
      ),
  ];
}

List<MediaSource> defaultMediaSources(NativeBackupBridge bridge) =>
    buildMediaSources(bridge);

class _ConfiguredGroup {
  final NativeBackupBridge bridge;
  final String id;
  final String name;
  final List<MediaSource> children = [];

  _ConfiguredGroup({required this.bridge, required this.id, required this.name});

  /// Built once; [children] stays a live list so later additions are included.
  late final MediaSource node = BridgeMediaSource(
    bridge: bridge,
    id: id,
    displayName: name,
    subtitle: 'Configured group',
    destinationSlug: id.replaceAll('.', '/'),
    children: children,
  );
}

List<MediaSource> _buildConfiguredSources(
  NativeBackupBridge bridge,
  ConfiguredSources configured,
  List<CustomFolderConfig> userFolders,
) {
  final topLevel = <MediaSource>[];
  final groupNodes = <String, _ConfiguredGroup>{};
  final parentIds = <String, String>{};
  final usedIds = <String>{};

  String uniqueGroupId(String rawId) {
    final base = 'cfg.${PathSanitizer.sanitizeSourceFolder(rawId)}';
    var id = base;
    for (var suffix = 2; usedIds.contains(id); suffix++) {
      id = '$base-$suffix';
    }
    usedIds.add(id);
    return id;
  }

  // 1. Declare every group once, in config order, so definition order drives the UI.
  for (final group in configured.groups) {
    groupNodes[group.id] =
        _ConfiguredGroup(bridge: bridge, id: uniqueGroupId(group.id), name: group.name);
    parentIds[group.id] = group.parentId;
  }

  // 2. Attach groups to their parent, treating missing parents and cycles as top-level.
  bool hasParentCycle(String id) {
    final seen = <String>{id};
    var current = parentIds[id] ?? '';
    while (current.isNotEmpty) {
      if (!seen.add(current)) return true;
      current = parentIds[current] ?? '';
    }
    return false;
  }

  for (final group in configured.groups) {
    final node = groupNodes[group.id]!;
    final parentId = parentIds[group.id] ?? '';
    final parent = groupNodes[parentId];
    if (parent == null || hasParentCycle(group.id)) {
      topLevel.add(node.node);
    } else {
      parent.children.add(node.node);
    }
  }

  // 3. Exporters only reference a group id; undeclared references still get a group.
  _ConfiguredGroup groupForReference(String rawId) {
    final existing = groupNodes[rawId];
    if (existing != null) return existing;
    final created =
        _ConfiguredGroup(bridge: bridge, id: uniqueGroupId(rawId), name: rawId);
    groupNodes[rawId] = created;
    topLevel.add(created.node);
    return created;
  }

  for (final exporter in configured.exporters) {
    final node = _configuredNode(bridge, exporter);
    if (node == null) continue;
    if (exporter.groupId.isEmpty) {
      topLevel.add(node);
    } else {
      groupForReference(exporter.groupId).children.add(node);
    }
  }

  final configuredFolderIds = configured.folders.map((f) => f.id).toSet();
  final extraUserFolders =
      userFolders.where((f) => !configuredFolderIds.contains(f.id)).toList(growable: false);
  if (extraUserFolders.isNotEmpty) {
    final customGroup = _ConfiguredGroup(bridge: bridge, id: 'custom', name: 'Custom Folders');
    customGroup.children.addAll(extraUserFolders.map((f) => _folderLeaf(bridge, f)));
    topLevel.add(customGroup.node);
  }

  return topLevel;
}

MediaSource _folderLeaf(NativeBackupBridge bridge, CustomFolderConfig folder) =>
    BridgeMediaSource(
      bridge: bridge,
      id: folder.id,
      displayName: folder.displayName,
      subtitle: folder.relativePath,
      destinationSlug: folder.remoteSubpath ?? 'custom/${folder.slug}',
    );

MediaSource? _configuredNode(NativeBackupBridge bridge, ConfiguredExporter exporter) {
  switch (exporter.kind) {
    case ExporterKind.folder:
    case ExporterKind.file:
      final folder = exporter.toCustomFolder();
      if (folder == null) return null;
      return BridgeMediaSource(
        bridge: bridge,
        id: folder.id,
        displayName: exporter.name,
        subtitle: exporter.subtitle.isNotEmpty ? exporter.subtitle : folder.relativePath,
        destinationSlug: folder.remoteSubpath ?? 'custom/${folder.slug}',
      );
    case ExporterKind.app:
      if (exporter.id.isEmpty) return null;
      return BridgeMediaSource(
        bridge: bridge,
        id: exporter.id,
        displayName: exporter.name,
        subtitle: exporter.subtitle,
        destinationSlug: exporter.folder.isNotEmpty ? exporter.folder : exporter.id,
      );
    case ExporterKind.whatsapp:
      return _configuredWhatsApp(bridge, exporter);
    case ExporterKind.telegram:
      return _configuredTelegram(bridge, exporter);
  }
}

MediaSource _configuredWhatsApp(NativeBackupBridge bridge, ConfiguredExporter exporter) {
  final isBusiness = exporter.app == 'whatsapp_business';
  final prefix = isBusiness ? 'whatsapp_business' : 'whatsapp';
  final remote = isBusiness ? 'whatsapp-business' : 'whatsapp';
  final title = exporter.name.isNotEmpty
      ? exporter.name
      : (isBusiness ? 'WhatsApp Business' : 'WhatsApp');
  final children = <MediaSource>[];
  if (exporter.parts.contains('media')) {
    for (final dir in const ['received', 'sent']) {
      final isReceived = dir == 'received';
      children.add(
        BridgeMediaSource(
          bridge: bridge,
          id: '$prefix.$dir',
          displayName: isReceived ? 'Received' : 'Sent',
          subtitle: isReceived ? 'Incoming media & documents' : 'Outgoing media & documents',
          destinationSlug: '$remote/$dir',
          children: [
            for (final entry in const [
              ('images', 'Images', 'Images'),
              ('videos', 'Videos', 'Video'),
              ('audios', 'Audios', 'Audio & Voice Notes'),
              ('documents', 'Documents', 'Documents (PDF, Office, etc.)'),
            ])
              BridgeMediaSource(
                bridge: bridge,
                id: '$prefix.$dir.${entry.$1}',
                displayName: entry.$2,
                subtitle: '$title ${entry.$3}',
                destinationSlug: '$remote/$dir/${entry.$1}',
              ),
          ],
        ),
      );
    }
  }
  if (exporter.parts.contains('databases')) {
    children.add(
      BridgeMediaSource(
        bridge: bridge,
        id: '$prefix.databases',
        displayName: 'Chat Databases (Read-Only)',
        subtitle: '$title Databases & Backups (never deleted)',
        destinationSlug: '$remote/databases',
      ),
    );
  }
  if (exporter.parts.contains('deltas')) {
    children.add(
      BridgeMediaSource(
        bridge: bridge,
        id: '$prefix.deltas',
        displayName: 'Incremental Chat Deltas (.db)',
        subtitle: 'Decrypts .crypt15 with 64-digit key; exports only new rows',
        destinationSlug: '$remote/deltas',
      ),
    );
  }
  return BridgeMediaSource(
    bridge: bridge,
    id: prefix,
    displayName: title,
    subtitle: exporter.subtitle.isNotEmpty ? exporter.subtitle : 'Media, Databases & Deltas',
    destinationSlug: remote,
    children: children,
  );
}

MediaSource _configuredTelegram(NativeBackupBridge bridge, ConfiguredExporter exporter) {
  final children = <MediaSource>[];
  if (exporter.parts.contains('media')) {
    children.addAll([
      for (final entry in const [
        ('images', 'Images', 'Telegram Images'),
        ('videos', 'Videos', 'Telegram Video'),
        ('audios', 'Audios', 'Telegram Audio'),
        ('documents', 'Documents', 'Telegram Documents'),
      ])
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.${entry.$1}',
          displayName: entry.$2,
          subtitle: entry.$3,
          destinationSlug: 'telegram/${entry.$1}',
        ),
    ]);
  }
  if (exporter.parts.contains('deltas') && CompileTimeDefaults.enableTelegram) {
    children.add(
      BridgeMediaSource(
        bridge: bridge,
        id: 'telegram.deltas',
        displayName: 'Incremental Chat Deltas (.db)',
        subtitle: 'Syncs new Telegram messages via TDLib',
        destinationSlug: 'telegram/deltas',
      ),
    );
  }
  return BridgeMediaSource(
    bridge: bridge,
    id: 'telegram',
    displayName: exporter.name.isNotEmpty ? exporter.name : 'Telegram',
    subtitle: exporter.subtitle.isNotEmpty ? exporter.subtitle : 'Media & Incremental Deltas',
    destinationSlug: 'telegram',
    children: children,
  );
}
