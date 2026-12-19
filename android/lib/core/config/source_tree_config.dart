import 'dart:convert';

import 'custom_folder_config.dart';

/// Exporter families supported by the declarative `[sources]` config.
enum ExporterKind { folder, file, whatsapp, telegram, app }

/// A group declared once under `[sources.groups.<id>]`.
///
/// Groups form a real tree through [parentId], and exporters reference a group
/// by [id]: a group's display name lives in exactly one config entry instead of
/// being repeated on every leaf.
class ConfiguredGroup {
  final String id;
  final String name;

  /// Id of the parent group (empty = top-level group).
  final String parentId;

  const ConfiguredGroup({required this.id, required this.name, this.parentId = ''});

  factory ConfiguredGroup.fromMap(Map<String, dynamic> map) {
    final id = ((map['id'] as String?) ?? '').trim();
    final name = ((map['name'] as String?) ?? '').trim();
    return ConfiguredGroup(
      id: id,
      name: name.isEmpty ? id : name,
      parentId: ((map['parent'] as String?) ?? '').trim(),
    );
  }
}

/// A single declarative exporter entry from `config.toml` `[[sources.exporters]]`.
///
/// Every backup option is expressed as one family:
/// - [ExporterKind.folder] / [ExporterKind.file]: a device folder (optionally filtered).
/// - [ExporterKind.whatsapp] / [ExporterKind.telegram]: chat media, databases and deltas.
/// - [ExporterKind.app]: an app-specific native source id.
class ConfiguredExporter {
  /// Id of the declared `[sources.groups.<id>]` this exporter belongs to.
  final String groupId;
  final String id;
  final String name;
  final String subtitle;
  final ExporterKind kind;
  final bool enabled;
  final String path;
  final String folder;
  final List<String> include;
  final List<String> media;
  final Set<String> parts;
  final String app;
  final bool rootBacked;
  final bool includeHidden;

  /// Root-backed folders: timestamped snapshot per run (default) or a stable,
  /// incremental path mirroring the source tree.
  final bool snapshot;

  const ConfiguredExporter({
    required this.groupId,
    required this.id,
    required this.name,
    required this.subtitle,
    required this.kind,
    required this.enabled,
    required this.path,
    required this.folder,
    required this.include,
    required this.media,
    required this.parts,
    required this.app,
    this.rootBacked = false,
    this.includeHidden = false,
    this.snapshot = true,
  });

  static ExporterKind _parseKind(String raw) => switch (raw.trim().toLowerCase()) {
        'folder' => ExporterKind.folder,
        'file' => ExporterKind.file,
        'whatsapp' => ExporterKind.whatsapp,
        'telegram' => ExporterKind.telegram,
        _ => ExporterKind.app,
      };

  factory ConfiguredExporter.fromMap(Map<String, dynamic> map) {
    final kindRaw = (map['kind'] as String?) ?? 'app';
    final kind = _parseKind(kindRaw);
    final path = ((map['path'] as String?) ?? '').trim();
    final id = ((map['id'] as String?) ?? '').trim();
    final name = ((map['name'] as String?) ?? '').trim();
    final fallbackName = path.split('/').where((s) => s.isNotEmpty).lastOrNull ?? id;
    return ConfiguredExporter(
      groupId: ((map['group'] as String?) ?? '').trim(),
      id: kind == ExporterKind.app || kind == ExporterKind.folder || kind == ExporterKind.file
          ? id
          : '',
      name: name.isNotEmpty ? name : fallbackName,
      subtitle: ((map['subtitle'] as String?) ?? '').trim(),
      kind: kind,
      enabled: (map['enabled'] as bool?) ?? true,
      path: path,
      folder: ((map['folder'] as String?) ?? '').trim(),
      include: ((map['include'] as List?) ?? const [])
          .whereType<String>()
          .map((e) => e.trim())
          .where((e) => e.isNotEmpty)
          .toList(growable: false),
      media: ((map['media'] as List?) ?? const [])
          .whereType<String>()
          .map((e) => e.trim().toLowerCase())
          .where((e) => e.isNotEmpty)
          .toList(growable: false),
      parts: ((map['parts'] as List?) ?? const ['media', 'databases', 'deltas'])
          .whereType<String>()
          .map((e) => e.trim().toLowerCase())
          .where((e) => e.isNotEmpty)
          .toSet(),
      app: ((map['app'] as String?) ?? 'whatsapp').trim().isEmpty
          ? 'whatsapp'
          : ((map['app'] as String?) ?? 'whatsapp').trim(),
      rootBacked: map['root'] == true,
      includeHidden: map['include_hidden'] == true,
      snapshot: map['snapshot'] != false,
    );
  }

  bool get isFolderBacked => kind == ExporterKind.folder || kind == ExporterKind.file;

  /// The folder spec this exporter adds to the native discovery, if any.
  CustomFolderConfig? toCustomFolder() {
    if (!isFolderBacked || path.isEmpty) return null;
    var relativePath = path;
    var includePatterns = include;
    var slug = path.replaceAll('/', '-');
    if (kind == ExporterKind.file) {
      final segments = path.split('/').where((s) => s.isNotEmpty).toList();
      if (segments.length > 1) {
        relativePath = segments.sublist(0, segments.length - 1).join('/');
        slug = '${relativePath.replaceAll('/', '-')}-${segments.last}';
        if (includePatterns.isEmpty) includePatterns = [segments.last];
      }
    }
    return CustomFolderConfig.configured(
      relativePath: relativePath,
      displayName: name,
      id: id.isEmpty ? null : id,
      slug: slug,
      remoteSubpath: folder,
      includePatterns: includePatterns,
      mediaKinds: media,
      rootBacked: rootBacked,
      includeHidden: includeHidden,
      snapshot: snapshot,
      fileSource: kind == ExporterKind.file,
    );
  }

  /// Native leaf source ids this exporter expands to.
  Set<String> get leafIds {
    switch (kind) {
      case ExporterKind.app:
        return id.isEmpty ? const {} : {id};
      case ExporterKind.folder:
      case ExporterKind.file:
        final f = toCustomFolder();
        return f == null ? const {} : {f.id};
      case ExporterKind.whatsapp:
        final prefix = app == 'whatsapp_business' ? 'whatsapp_business' : 'whatsapp';
        final ids = <String>{};
        if (parts.contains('media')) {
          for (final dir in const ['received', 'sent']) {
            for (final m in const ['images', 'videos', 'audios', 'documents']) {
              ids.add('$prefix.$dir.$m');
            }
          }
        }
        if (parts.contains('databases')) ids.add('$prefix.databases');
        if (parts.contains('deltas')) ids.add('$prefix.deltas');
        return ids;
      case ExporterKind.telegram:
        final ids = <String>{};
        if (parts.contains('media')) {
          ids.addAll(const [
            'telegram.images',
            'telegram.videos',
            'telegram.audios',
            'telegram.documents',
          ]);
        }
        if (parts.contains('deltas')) ids.add('telegram.deltas');
        return ids;
    }
  }
}

/// Parsed `[sources]` configuration (empty when the build keeps UBack's built-in tree).
class ConfiguredSources {
  final List<ConfiguredGroup> groups;
  final List<ConfiguredExporter> exporters;

  const ConfiguredSources({this.groups = const [], this.exporters = const []});

  static const ConfiguredSources empty = ConfiguredSources();

  bool get isConfigured => exporters.isNotEmpty;

  static ConfiguredSources decode(String? rawJson) {
    if (rawJson == null || rawJson.trim().isEmpty) return empty;
    try {
      final decoded = jsonDecode(rawJson);
      if (decoded is! Map<String, dynamic>) return empty;
      final groups = <ConfiguredGroup>[];
      final seenGroups = <String>{};
      for (final raw in (decoded['groups'] as List?) ?? const []) {
        if (raw is! Map<String, dynamic>) continue;
        final group = ConfiguredGroup.fromMap(raw);
        if (group.id.isEmpty || !seenGroups.add(group.id)) continue;
        groups.add(group);
      }
      final exporters = ((decoded['exporters'] as List?) ?? const [])
          .whereType<Map<String, dynamic>>()
          .map(ConfiguredExporter.fromMap)
          .where((e) => e.leafIds.isNotEmpty)
          .toList(growable: false);
      return ConfiguredSources(groups: groups, exporters: exporters);
    } catch (_) {
      return empty;
    }
  }

  List<CustomFolderConfig> get folders => exporters
      .map((e) => e.toCustomFolder())
      .whereType<CustomFolderConfig>()
      .toList(growable: false);

  Set<String> get defaultEnabledIds => {
        for (final e in exporters)
          if (e.enabled) ...e.leafIds,
      };
}
