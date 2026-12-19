import 'dart:convert';

import 'config_toml.dart';

/// One configuration file of a layered bundle (`config.d/`, an import zip, a
/// folder or a multi-file pick).
class ConfigBundleEntry {
  /// Path relative to the bundle root. It only drives merge order.
  final String path;
  final String content;

  const ConfigBundleEntry({required this.path, required this.content});
}

/// Merges layered configuration documents into one map.
///
/// Merge rules (docs/SOURCES.md):
/// 1. Files are merged in lexical [ConfigBundleEntry.path] order; later wins.
/// 2. Tables merge by key, scalars are replaced.
/// 3. Lists are replaced, except lists of tables that all carry a string `id`
///    (`[[sources.providers]]`): those merge entry by entry by id.
/// 4. A file is either TOML (default) or JSON (content starts with `{`).
abstract final class ConfigBundle {
  static Map<String, dynamic> merge(Iterable<ConfigBundleEntry> entries) {
    final ordered = entries.toList()..sort((a, b) => a.path.compareTo(b.path));
    validatePaths(ordered.map((e) => e.path));
    var merged = <String, dynamic>{};
    for (final entry in ordered) {
      final document = parse(entry.content, path: entry.path);
      _validateUniqueIds(document, entry.path);
      merged = mergeMaps(merged, document);
    }
    return merged;
  }

  /// Merges [overlay] on top of [base] with the same rules as file merging.
  static Map<String, dynamic> mergeMaps(
    Map<String, dynamic> base,
    Map<String, dynamic> overlay,
  ) {
    final merged = _deepCopy(base) as Map<String, dynamic>;
    _mergeInto(merged, overlay);
    return merged;
  }

  /// Parses one document. JSON is detected by a leading `{`, TOML otherwise.
  static Map<String, dynamic> parse(String raw, {String path = '<config>'}) {
    if (raw.trimLeft().startsWith('{')) {
      final decoded = jsonDecode(raw);
      if (decoded is! Map<String, dynamic>) {
        throw FormatException('$path: JSON root must be an object');
      }
      return decoded;
    }
    try {
      return TomlLite.parse(raw);
    } on FormatException catch (e) {
      throw FormatException('$path: ${e.message}');
    }
  }

  /// Rejects two files with the same stem (`x.toml` next to `x.json`), which
  /// would make precedence ambiguous.
  static void validatePaths(Iterable<String> paths) {
    final seen = <String, String>{};
    for (final path in paths) {
      final stem = path.replaceFirst(RegExp(r'\.(toml|json)$', caseSensitive: false), '');
      final previous = seen[stem];
      if (previous != null) {
        throw FormatException('duplicate config "$stem": $previous and $path');
      }
      seen[stem] = path;
    }
  }

  static void _mergeInto(Map<String, dynamic> target, Map<String, dynamic> incoming) {
    incoming.forEach((key, value) {
      final existing = target[key];
      if (existing is Map<String, dynamic> && value is Map<String, dynamic>) {
        _mergeInto(existing, value);
      } else if (existing is List && value is List && _isIdTable(existing) && _isIdTable(value)) {
        target[key] = _mergeIdLists(existing, value);
      } else {
        target[key] = value;
      }
    });
  }

  static bool _isIdTable(List<dynamic> list) =>
      list.isNotEmpty && list.every((e) => e is Map && e['id'] is String);

  /// Rejects two entries with the same `id` in one document: across files it is
  /// an override, inside a file it is almost always a copy-paste mistake.
  static void _validateUniqueIds(Object? node, String path) {
    if (node is Map<String, dynamic>) {
      node.forEach((_, value) => _validateUniqueIds(value, path));
    } else if (node is List) {
      if (_isIdTable(node)) {
        final ids = <String>{};
        for (final entry in node) {
          final id = (entry as Map)['id'] as String;
          if (!ids.add(id)) {
            throw FormatException('$path: duplicate id "$id" in the same document');
          }
        }
      }
      for (final entry in node) {
        _validateUniqueIds(entry, path);
      }
    }
  }

  static Object? _deepCopy(Object? value) {
    if (value is Map<String, dynamic>) {
      return {for (final entry in value.entries) entry.key: _deepCopy(entry.value)};
    }
    if (value is List) return value.map(_deepCopy).toList();
    return value;
  }

  static List<dynamic> _mergeIdLists(List<dynamic> base, List<dynamic> override) {
    final merged = <dynamic>[...base];
    for (final entry in override) {
      final id = (entry as Map)['id'];
      final index = merged.indexWhere((e) => (e as Map)['id'] == id);
      if (index < 0) {
        merged.add(entry);
      } else if (merged[index] is Map<String, dynamic> && entry is Map<String, dynamic>) {
        _mergeInto(merged[index] as Map<String, dynamic>, entry);
      } else {
        merged[index] = entry;
      }
    }
    return merged;
  }
}
