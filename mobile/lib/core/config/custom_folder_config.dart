import 'dart:convert';

import '../utils/path_sanitizer.dart';

/// User-defined folder under external storage (e.g. `DJI/Media`, `GoPro`, `Scans`)
/// exposed as a first-class toggleable [MediaSource].
///
/// Also used by build-time configured exporters (`[sources]` in `config.toml`), which may
/// override the remote sub-path and filter included files by glob patterns.
class CustomFolderConfig {
  final String id;
  final String slug;
  final String displayName;
  final String relativePath;

  /// Optional destination sub-path override (defaults to `custom/<slug>` natively).
  final String? remoteSubpath;

  /// Optional file-name globs (e.g. `*.mp4`, `IMG_*`) limiting what is backed up.
  final List<String> includePatterns;

  /// Optional media kind filter (`image`, `video`, `audio`, `document`, `other`).
  final List<String> mediaKinds;

  /// Root-only path (e.g. `/data/adb/<service>`) staged through `su` before backup.
  final bool rootBacked;

  /// Whether dot-files/dot-folders (e.g. `.env`, `.ssh`) are included in the scan.
  final bool includeHidden;

  /// Root-backed sources are uploaded as one timestamped snapshot per run by
  /// default. `false` keeps a stable path (mirroring the source tree), so
  /// re-runs only upload new files - incremental, like the media sources.
  final bool snapshot;

  /// Single-file exporter: [relativePath] is the parent folder and only the
  /// named file ([includePatterns]) is staged/copied from root storage.
  final bool fileSource;

  const CustomFolderConfig({
    required this.id,
    required this.slug,
    required this.displayName,
    required this.relativePath,
    this.remoteSubpath,
    this.includePatterns = const [],
    this.mediaKinds = const [],
    this.rootBacked = false,
    this.includeHidden = false,
    this.snapshot = true,
    this.fileSource = false,
  });

  factory CustomFolderConfig.create({
    required String relativePath,
    String? displayName,
  }) {
    final cleanRel = _cleanRelativePath(relativePath);
    final fallbackName = cleanRel.split('/').where((s) => s.isNotEmpty).lastOrNull ?? 'Custom';
    final name = (displayName != null && displayName.trim().isNotEmpty)
        ? displayName.trim()
        : fallbackName;
    final slug = PathSanitizer.sanitizeSourceFolder(cleanRel.replaceAll('/', '-'));
    return CustomFolderConfig(
      id: 'custom.$slug',
      slug: slug,
      displayName: name,
      relativePath: cleanRel,
    );
  }

  static String _cleanRelativePath(String raw) => raw
      .replaceAll('\\', '/')
      .replaceFirst(RegExp(r'^/storage/emulated/\d+/'), '')
      .replaceFirst(RegExp(r'^/sdcard/'), '')
      .replaceAll(RegExp(r'^/+|/+$'), '');

  /// Builds a folder spec for a declarative `[sources]` exporter.
  factory CustomFolderConfig.configured({
    required String relativePath,
    required String displayName,
    String? id,
    String? slug,
    String? remoteSubpath,
    List<String> includePatterns = const [],
    List<String> mediaKinds = const [],
    bool rootBacked = false,
    bool includeHidden = false,
    bool snapshot = true,
    bool fileSource = false,
  }) {
    final cleaned = _cleanRelativePath(relativePath);
    // Root-backed paths are absolute ("/data/adb/..."), not relative to /sdcard.
    final cleanRel = rootBacked ? '/${cleaned.replaceAll(RegExp(r'^/+'), '')}' : cleaned;
    final derivedSlug = PathSanitizer.sanitizeSourceFolder(
      (slug != null && slug.trim().isNotEmpty)
          ? slug.trim()
          : cleanRel.replaceAll('/', '-'),
    );
    final cleanSubpath = (remoteSubpath ?? '')
        .replaceAll('\\', '/')
        .split('/')
        .where((s) => s.isNotEmpty && s != '.' && s != '..')
        .join('/');
    final cleanKinds = mediaKinds
        .map((k) => k.trim().toLowerCase())
        .where((k) => k.isNotEmpty)
        .toList(growable: false);
    return CustomFolderConfig(
      id: (id != null && id.trim().isNotEmpty) ? id.trim() : 'custom.$derivedSlug',
      slug: derivedSlug,
      displayName: displayName.trim().isEmpty ? derivedSlug : displayName.trim(),
      relativePath: cleanRel,
      remoteSubpath: cleanSubpath.isEmpty ? null : cleanSubpath,
      includePatterns: includePatterns
          .map((p) => p.trim())
          .where((p) => p.isNotEmpty)
          .toList(growable: false),
      mediaKinds: cleanKinds,
      rootBacked: rootBacked,
      includeHidden: includeHidden,
      snapshot: snapshot,
      fileSource: fileSource,
    );
  }

  factory CustomFolderConfig.fromMap(Map<String, dynamic> map) {
    final rawSubpath = (map['remoteSubpath'] as String?)?.trim() ?? '';
    return CustomFolderConfig(
      id: (map['id'] as String?) ?? '',
      slug: (map['slug'] as String?) ?? 'custom',
      displayName: (map['displayName'] as String?) ?? 'Custom',
      relativePath: (map['relativePath'] as String?) ?? '',
      remoteSubpath: rawSubpath.isEmpty ? null : rawSubpath,
      includePatterns: ((map['includePatterns'] as List?) ?? const [])
          .whereType<String>()
          .map((e) => e.trim())
          .where((e) => e.isNotEmpty)
          .toList(growable: false),
      mediaKinds: ((map['mediaKinds'] as List?) ?? const [])
          .whereType<String>()
          .map((e) => e.trim().toLowerCase())
          .where((e) => e.isNotEmpty)
          .toList(growable: false),
      rootBacked: map['rootBacked'] == true,
      includeHidden: map['includeHidden'] == true,
      snapshot: map['snapshot'] != false,
      fileSource: map['fileSource'] == true,
    );
  }

  Map<String, dynamic> toMap() => {
        'id': id,
        'slug': slug,
        'displayName': displayName,
        'relativePath': relativePath,
        if (remoteSubpath != null) 'remoteSubpath': remoteSubpath,
        if (includePatterns.isNotEmpty) 'includePatterns': includePatterns,
        if (mediaKinds.isNotEmpty) 'mediaKinds': mediaKinds,
        if (rootBacked) 'rootBacked': true,
        if (includeHidden) 'includeHidden': true,
        if (!snapshot) 'snapshot': false,
        if (fileSource) 'fileSource': true,
      };

  static String encodeList(List<CustomFolderConfig> folders) =>
      jsonEncode(folders.map((f) => f.toMap()).toList());

  static List<CustomFolderConfig> decodeList(String? raw) {
    if (raw == null || raw.trim().isEmpty) return const [];
    try {
      final list = jsonDecode(raw) as List<dynamic>;
      return list
          .whereType<Map<String, dynamic>>()
          .map(CustomFolderConfig.fromMap)
          .where((f) => f.id.isNotEmpty && f.relativePath.isNotEmpty)
          .toList();
    } catch (_) {
      return const [];
    }
  }
}
