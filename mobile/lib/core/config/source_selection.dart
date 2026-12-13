import 'dart:convert';

/// A named, reusable set of enabled media-source ids.
///
/// Saved from the Home screen, applied from the Copy/Crop toolbar (which locks
/// the source toggles) or picked by the automation "custom" preset.
class SourceSelection {
  final String id;
  final String name;
  final Set<String> sourceIds;

  const SourceSelection({
    required this.id,
    required this.name,
    required this.sourceIds,
  });

  factory SourceSelection.create({
    required String name,
    required Set<String> sourceIds,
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
    );
  }

  Map<String, dynamic> toMap() => {
        'id': id,
        'name': name,
        'sourceIds': sourceIds.toList()..sort(),
      };

  factory SourceSelection.fromMap(Map<String, dynamic> map) => SourceSelection(
        id: (map['id'] ?? '').toString(),
        name: (map['name'] ?? '').toString(),
        sourceIds: ((map['sourceIds'] as List?) ?? const []).whereType<String>().toSet(),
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
