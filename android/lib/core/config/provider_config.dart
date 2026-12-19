/// Typed view over the merged source configuration (docs/SOURCES.md).
///
/// The raw documents may be TOML or JSON, written by hand or normalized by
/// `scripts/parse_config.py`, so [ProviderConfig.fromMap] accepts both
/// snake_case and camelCase keys.
library;

class ProviderConfig {
  final String id;
  final String type;
  final String parentId;
  final String name;
  final String destination;
  final List<String> paths;
  final List<String> mediaTypes;
  final List<String> include;
  final bool includeHidden;
  final bool enabledByDefault;
  final bool enabled;
  final String settingsKey;
  final Map<String, dynamic> export;

  const ProviderConfig({
    required this.id,
    required this.type,
    this.parentId = '',
    required this.name,
    required this.destination,
    this.paths = const [],
    this.mediaTypes = const [],
    this.include = const [],
    this.includeHidden = false,
    this.enabledByDefault = false,
    this.enabled = true,
    this.settingsKey = '',
    this.export = const {},
  });

  bool get isGroup => type == 'group';

  factory ProviderConfig.fromMap(Map<String, dynamic> map) {
    final id = _string(map['id']);
    final type = _string(map['type']).toLowerCase();
    return ProviderConfig(
      id: id,
      type: type.isEmpty ? 'group' : type,
      parentId: _string(map['parent']),
      name: _string(map['name']).isEmpty ? id : _string(map['name']),
      destination: _string(map['destination']).isEmpty
          ? id.replaceAll('.', '/')
          : _string(map['destination']),
      paths: _list(map['paths']),
      mediaTypes: _list(map['media_types'] ?? map['mediaTypes']).map((e) => e.toLowerCase()).toList(),
      include: _list(map['include']),
      includeHidden: _bool(map['include_hidden'] ?? map['includeHidden']),
      enabledByDefault: _bool(map['enabled_by_default'] ?? map['enabledByDefault']),
      enabled: map['enabled'] != false,
      settingsKey: _string(map['settings']).isEmpty ? type : _string(map['settings']),
      export: map['export'] is Map<String, dynamic>
          ? map['export'] as Map<String, dynamic>
          : const {},
    );
  }

  Map<String, dynamic> toMap() => {
        'id': id,
        'type': type,
        'parent': parentId,
        'name': name,
        'destination': destination,
        'paths': paths,
        'mediaTypes': mediaTypes,
        'include': include,
        'includeHidden': includeHidden,
        'enabledByDefault': enabledByDefault,
        'enabled': enabled,
        'settings': settingsKey,
        'export': export,
      };

  static String _string(Object? value) => (value == null ? '' : '$value').trim();

  static bool _bool(Object? value) => value == true;

  static List<String> _list(Object? value) {
    if (value is! List) return const [];
    return value
        .map((e) => '$e'.trim())
        .where((e) => e.isNotEmpty)
        .toList(growable: false);
  }
}

/// The `[sources]` section of a merged configuration.
class SourceConfig {
  final List<ProviderConfig> providers;

  /// Settings keyed globally (`telegram`, `whatsapp`, `folder`, ...).
  final Map<String, Map<String, dynamic>> settings;

  /// Type defaults (`[sources.types.<type>]`).
  final Map<String, Map<String, dynamic>> types;

  const SourceConfig({
    this.providers = const [],
    this.settings = const {},
    this.types = const {},
  });

  static const SourceConfig empty = SourceConfig();

  factory SourceConfig.fromMerged(Map<String, dynamic> merged) {
    final sources = merged['sources'];
    if (sources is! Map<String, dynamic>) return empty;

    final providers = <ProviderConfig>[];
    final rawProviders = sources['providers'];
    if (rawProviders is List) {
      for (final raw in rawProviders) {
        if (raw is Map<String, dynamic>) {
          final provider = ProviderConfig.fromMap(raw);
          if (provider.id.isNotEmpty) providers.add(provider);
        }
      }
    }

    return SourceConfig(
      providers: providers,
      settings: _sections(sources['settings']),
      types: _sections(sources['types']),
    );
  }

  Map<String, ProviderConfig> get byId => {for (final p in providers) p.id: p};

  /// Children of [parentId], `null` meaning the top level.
  List<ProviderConfig> childrenOf(String? parentId) {
    final parent = parentId ?? '';
    return providers
        .where((p) => (p.parentId.isEmpty ? '' : p.parentId) == parent)
        .toList(growable: false);
  }

  /// Non-fatal problems found while reading the tree: missing parents,
  /// parent cycles, duplicate ids. The tree still loads by treating bad
  /// parents as top level.
  List<String> validate() {
    final warnings = <String>[];
    final seen = <String>{};
    for (final provider in providers) {
      if (!seen.add(provider.id)) {
        warnings.add("duplicate provider id '${provider.id}'");
      }
    }
    final ids = seen;
    for (final provider in providers) {
      var parent = provider.parentId;
      if (parent.isEmpty) continue;
      if (!ids.contains(parent)) {
        warnings.add(
          "provider '${provider.id}' references missing parent '$parent' (kept at top level)",
        );
        continue;
      }
      final chain = <String>{provider.id};
      while (parent.isNotEmpty) {
        if (!chain.add(parent)) {
          warnings.add("provider '${provider.id}' has a parent cycle");
          break;
        }
        parent = byId[parent]?.parentId ?? '';
      }
    }
    return warnings;
  }

  static Map<String, Map<String, dynamic>> _sections(Object? raw) {
    if (raw is! Map<String, dynamic>) return const {};
    final out = <String, Map<String, dynamic>>{};
    raw.forEach((key, value) {
      if (value is Map<String, dynamic>) out[key] = value;
    });
    return out;
  }
}
