import 'dart:convert';
import 'dart:io';

import 'config_bundle.dart';
import 'provider_config.dart';

/// A file that was skipped or a problem that did not stop the load.
class ConfigFileWarning {
  final String file;
  final String message;

  const ConfigFileWarning(this.file, this.message);

  @override
  String toString() => '$file: $message';
}

class LoadedSourceConfig {
  final SourceConfig config;

  /// The merged documents before typing, used as the base for imports.
  final Map<String, dynamic> raw;
  final List<ConfigFileWarning> warnings;

  const LoadedSourceConfig({
    required this.config,
    required this.raw,
    this.warnings = const [],
  });
}

/// Diff between the current configuration and the result of an import.
class ConfigImportPreview {
  /// The documents being imported, ready to be written as overrides.
  final Map<String, dynamic> patch;

  /// The merged configuration after applying [patch].
  final Map<String, dynamic> result;

  final List<String> addedProviders;
  final List<String> updatedProviders;
  final List<String> disabledProviders;
  final List<String> addedSettings;
  final List<String> changedSettings;
  final List<ConfigFileWarning> warnings;

  const ConfigImportPreview({
    required this.patch,
    required this.result,
    this.addedProviders = const [],
    this.updatedProviders = const [],
    this.disabledProviders = const [],
    this.addedSettings = const [],
    this.changedSettings = const [],
    this.warnings = const [],
  });

  bool get hasChanges =>
      addedProviders.isNotEmpty ||
      updatedProviders.isNotEmpty ||
      disabledProviders.isNotEmpty ||
      addedSettings.isNotEmpty ||
      changedSettings.isNotEmpty;
}

/// Reads and writes the layered source configuration on the device:
///
/// `config.d/*.toml|*.json` are merged in lexical order and `99-overrides.json`
/// (written by the app) wins over all of them. The shipped catalog is an asset
/// and is never copied here.
class SourceConfigStore {
  final Directory root;

  SourceConfigStore(this.root);

  static const String overridesFileName = '99-overrides.json';
  static const Set<String> _extensions = {'.toml', '.json'};

  File get overridesFile => File('${root.path}/$overridesFileName');

  Future<LoadedSourceConfig> load() async {
    final document = await _readDocuments();
    final merged = document.entries.isEmpty
        ? <String, dynamic>{}
        : ConfigBundle.merge(document.entries);
    final config = SourceConfig.fromMerged(merged);
    return LoadedSourceConfig(
      config: config,
      raw: merged,
      warnings: [...document.warnings, ...config.validate().map((m) => ConfigFileWarning('<tree>', m))],
    );
  }

  /// Merges [entries] on top of the current config without writing anything.
  Future<ConfigImportPreview> previewImport(Iterable<ConfigBundleEntry> entries) async {
    final current = await load();
    final incoming = _parseEntries(entries);
    if (incoming.entries.isEmpty) {
      return ConfigImportPreview(
        patch: const {},
        result: current.raw,
        warnings: incoming.warnings,
      );
    }
    final patch = ConfigBundle.merge(incoming.entries);
    final result = ConfigBundle.mergeMaps(current.raw, patch);
    return _diff(
      current: current,
      result: result,
      patch: patch,
      warnings: [...current.warnings, ...incoming.warnings],
    );
  }

  /// Imports [entries] into the app-owned overrides file, atomically.
  Future<ConfigImportPreview> applyImport(Iterable<ConfigBundleEntry> entries) async {
    final preview = await previewImport(entries);
    if (preview.patch.isNotEmpty) {
      await writeOverrides(preview.patch);
    }
    return preview;
  }

  /// Merges [patch] into the overrides file. The write is temp + rename, so a
  /// crash never leaves a half-written configuration.
  Future<void> writeOverrides(Map<String, dynamic> patch) async {
    await root.create(recursive: true);
    final existing = await overridesFile.exists()
        ? ConfigBundle.parse(await overridesFile.readAsString(), path: overridesFileName)
        : <String, dynamic>{};
    final merged = ConfigBundle.mergeMaps(existing, patch);
    final temp = File('${overridesFile.path}.tmp');
    await temp.writeAsString(
      const JsonEncoder.withIndent('  ').convert(merged),
      flush: true,
    );
    await temp.rename(overridesFile.path);
  }

  Future<void> clearOverrides() async {
    if (await overridesFile.exists()) await overridesFile.delete();
  }

  Future<_Documents> _readDocuments() async {
    final warnings = <ConfigFileWarning>[];
    final entries = <ConfigBundleEntry>[];
    if (!await root.exists()) return _Documents(entries, warnings);

    final files = (await root.list().toList())
        .whereType<File>()
        .where((f) => _extensions.contains(_extension(f.path)))
        .toList()
      ..sort((a, b) => a.path.compareTo(b.path));

    // Same stem in two formats: keep the first, skip the rest.
    final stems = <String>{};
    for (final file in files) {
      final name = _basename(file.path);
      final stem = name.substring(0, name.length - _extension(name).length);
      if (!stems.add(stem)) {
        warnings.add(ConfigFileWarning(name, 'duplicate config "$stem", skipped'));
        continue;
      }
      try {
        final content = await file.readAsString();
        ConfigBundle.parse(content, path: name);
        entries.add(ConfigBundleEntry(path: name, content: content));
      } on FileSystemException catch (e) {
        warnings.add(ConfigFileWarning(name, 'unreadable: ${e.message}'));
      } on FormatException catch (e) {
        warnings.add(ConfigFileWarning(name, 'skipped: ${e.message}'));
      }
    }
    return _Documents(entries, warnings);
  }

  _Documents _parseEntries(Iterable<ConfigBundleEntry> entries) {
    final warnings = <ConfigFileWarning>[];
    final valid = <ConfigBundleEntry>[];
    for (final entry in entries) {
      try {
        ConfigBundle.parse(entry.content, path: entry.path);
        valid.add(entry);
      } on FormatException catch (e) {
        warnings.add(ConfigFileWarning(entry.path, 'skipped: ${e.message}'));
      }
    }
    return _Documents(valid, warnings);
  }

  ConfigImportPreview _diff({
    required LoadedSourceConfig current,
    required Map<String, dynamic> result,
    required Map<String, dynamic> patch,
    required List<ConfigFileWarning> warnings,
  }) {
    final before = current.config;
    final after = SourceConfig.fromMerged(result);
    final beforeById = {for (final p in before.providers) p.id: jsonEncode(p.toMap())};
    final afterById = {for (final p in after.providers) p.id: jsonEncode(p.toMap())};

    final added = afterById.keys.where((id) => !beforeById.containsKey(id)).toList();
    final updated = afterById.keys
        .where((id) => beforeById.containsKey(id) && beforeById[id] != afterById[id])
        .toList();
    final disabled = after.providers
        .where((p) => !p.enabled && (before.byId[p.id]?.enabled ?? true))
        .map((p) => p.id)
        .toList();

    final addedSettings = after.settings.keys.where((k) => !before.settings.containsKey(k)).toList();
    final changedSettings = after.settings.keys.where((k) {
      final previous = before.settings[k];
      return previous != null && jsonEncode(previous) != jsonEncode(after.settings[k]);
    }).toList();

    return ConfigImportPreview(
      patch: patch,
      result: result,
      addedProviders: added,
      updatedProviders: updated,
      disabledProviders: disabled,
      addedSettings: addedSettings,
      changedSettings: changedSettings,
      warnings: [...warnings, ...after.validate().map((m) => ConfigFileWarning('<tree>', m))],
    );
  }

  static String _basename(String path) => path.split(Platform.pathSeparator).last;

  static String _extension(String path) {
    final name = _basename(path).toLowerCase();
    final dot = name.lastIndexOf('.');
    return dot < 0 ? '' : name.substring(dot);
  }
}

class _Documents {
  final List<ConfigBundleEntry> entries;
  final List<ConfigFileWarning> warnings;

  const _Documents(this.entries, this.warnings);
}
