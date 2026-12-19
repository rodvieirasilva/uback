import '../config/app_config.dart';
import '../config/custom_folder_config.dart';
import '../config/source_tree_config.dart';
import '../utils/path_sanitizer.dart';
import 'media_source.dart';
import 'native_bridge.dart';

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

List<MediaSource> buildConfiguredMediaSources(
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
