import '../config/custom_folder_config.dart';
import '../config/provider_config.dart';
import 'media_source.dart';
import 'native_bridge.dart';

/// Builds the UI source tree from a merged [SourceConfig].
///
/// Providers form the tree through `parent` at any depth. A provider whose
/// parent is missing or part of a cycle is attached at the top level, so the
/// tree is always acyclic even with a broken config.
List<MediaSource> buildMediaSourceTree(NativeBackupBridge bridge, SourceConfig config) {
  final children = <String, List<MediaSource>>{
    for (final provider in config.providers) provider.id: <MediaSource>[],
  };
  final byId = config.byId;
  final topLevel = <MediaSource>[];

  /// True when walking up from [parentId] reaches [childId] (a cycle).
  bool isCycle(String parentId, String childId) {
    final seen = <String>{childId};
    var current = parentId;
    while (current.isNotEmpty) {
      if (!seen.add(current)) return true;
      current = byId[current]?.parentId ?? '';
    }
    return false;
  }

  for (final provider in config.providers) {
    final node = BridgeMediaSource(
      bridge: bridge,
      id: provider.id,
      displayName: provider.name,
      subtitle: _subtitle(provider),
      destinationSlug: provider.destination,
      children: children[provider.id]!,
    );
    final parent = children[provider.parentId];
    if (provider.parentId.isEmpty || parent == null || isCycle(provider.parentId, provider.id)) {
      topLevel.add(node);
    } else {
      parent.add(node);
    }
  }
  return topLevel;
}

/// Maps folder/root providers to [CustomFolderConfig] for native discovery.
///
/// A provider with several paths yields one spec per path sharing the same id
/// and destination: every root is walked while stats and toggles stay under one
/// source id.
List<CustomFolderConfig> customFoldersFrom(SourceConfig config) {
  final out = <CustomFolderConfig>[];
  for (final provider in config.providers) {
    if (provider.type != 'folder' && provider.type != 'root') continue;
    for (final path in provider.paths) {
      out.add(
        CustomFolderConfig(
          id: provider.id,
          slug: _slug(provider),
          displayName: provider.name,
          relativePath: path,
          remoteSubpath: provider.destination,
          includePatterns: provider.include,
          mediaKinds: provider.mediaTypes,
          rootBacked: provider.type == 'root',
          includeHidden: provider.includeHidden,
          // A mirror keeps a stable path; everything else is a per-run snapshot.
          snapshot: provider.export['formatter'] != 'mirror',
        ),
      );
    }
  }
  return out;
}

String _subtitle(ProviderConfig provider) =>
    provider.paths.isNotEmpty ? provider.paths.first : provider.type;

String _slug(ProviderConfig provider) {
  final segments = provider.destination.split('/').where((s) => s.isNotEmpty).toList();
  return segments.isEmpty ? provider.id.replaceAll('.', '-') : segments.last;
}
