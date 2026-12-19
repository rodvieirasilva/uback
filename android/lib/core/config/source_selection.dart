import 'dart:convert';

/// A named, reusable set of enabled media-source ids.
///
/// Saved from the Home screen, applied from the Copy/Crop toolbar (which locks
/// the source toggles) or picked by the automation "custom" preset.
class SourceSelection {
  final String id;
  final String name;
  final Set<String> sourceIds;

  /// Configured group ids (e.g. `services`) kept unexpanded so they follow the
  /// build's source tree; they are resolved against the registered tree.
  final Set<String> groupIds;

  const SourceSelection({
    required this.id,
    required this.name,
    required this.sourceIds,
    this.groupIds = const {},
  });

  factory SourceSelection.create({
    required String name,
    required Set<String> sourceIds,
    Set<String> groupIds = const {},
  }) {
    final clean = name.trim();
    final slug = clean
        .toLowerCase()
        .replaceAll(RegExp(r'[^a-z0-9]+'), '-')
        .replaceAll(RegExp(r'^-+|-+$'), '');
    return SourceSelection(
      id: 'sel.${slug.isEmpty ? 'custom' : slug}',
      name: clean.isEmpty ? 'Custom selection' : clean,
      sourceIds: Set.unmodifiable(sourceIds),
      groupIds: Set.unmodifiable(groupIds),
    );
  }

  SourceSelection copyWith({String? name, Set<String>? sourceIds, Set<String>? groupIds}) =>
      SourceSelection(
        id: id,
        name: name ?? this.name,
        sourceIds: sourceIds ?? this.sourceIds,
        groupIds: groupIds ?? this.groupIds,
      );

  /// Short human summary, e.g. `12 sources · 2 groups`.
  String get summary {
    final parts = <String>[
      if (sourceIds.isNotEmpty) '${sourceIds.length} sources',
      if (groupIds.isNotEmpty) '${groupIds.length} groups',
    ];
    return parts.isEmpty ? 'Empty' : parts.join(' · ');
  }

  Map<String, dynamic> toMap() => {
        'id': id,
        'name': name,
        'sourceIds': sourceIds.toList()..sort(),
        if (groupIds.isNotEmpty) 'groups': groupIds.toList()..sort(),
      };

  factory SourceSelection.fromMap(Map<String, dynamic> map) => SourceSelection(
        id: (map['id'] ?? '').toString(),
        name: (map['name'] ?? '').toString(),
        sourceIds: ((map['sourceIds'] as List?) ?? const []).whereType<String>().toSet(),
        groupIds: ((map['groups'] as List?) ?? const []).whereType<String>().toSet(),
      );

  static String encodeList(List<SourceSelection> selections) =>
      jsonEncode(selections.map((e) => e.toMap()).toList());

  static List<SourceSelection> decodeList(String? raw) {
    if (raw == null || raw.trim().isEmpty) return const [];
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      return decoded
          .whereType<Map<String, dynamic>>()
          .map(SourceSelection.fromMap)
          .where((s) => s.id.isNotEmpty && s.name.isNotEmpty)
          .toList();
    } catch (_) {
      return const [];
    }
  }
}
