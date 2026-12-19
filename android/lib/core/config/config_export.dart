import 'dart:convert';

import 'app_settings.dart';

/// Builds the JSON document exported by the `ubackconfig` provider.
///
/// It is a recovery artifact, not a secret dump: passwords, the WhatsApp
/// backup key and the Telegram hash/password are replaced by a marker and must
/// be re-entered on restore (they live in the platform keystore).
abstract final class ConfigExport {
  static const int schemaVersion = 2;
  static const String secretMarker = 'keystore';

  static Map<String, dynamic> build({
    required AppSettings settings,
    required Map<String, dynamic> rawConfig,
    String deviceName = '',
  }) {
    final sources = rawConfig['sources'];
    return Map<String, dynamic>.from(_sorted({
      'schema_version': schemaVersion,
      'generator': 'uback',
      'device': deviceName,
      'sources': sources is Map<String, dynamic> ? sources : <String, dynamic>{},
      'enabled_sources': settings.enabledSourceIds.toList()..sort(),
      'selections': [
        for (final selection in settings.savedSelections)
          {
            'id': selection.id,
            'name': selection.name,
            'sources': selection.sourceIds.toList()..sort(),
            'groups': selection.groupIds.toList()..sort(),
          },
      ],
      'destinations': [
        {
          'type': settings.destinationType,
          'name': settings.destinationType == 's3' ? 'S3' : 'NAS',
          'enabled': settings.primaryDestinationEnabled,
          'host': settings.host,
          'port': settings.port,
          'share': settings.share,
          'base_path': settings.basePath,
          'username': settings.username,
          'domain': settings.domain,
          'password': secretMarker,
        },
      ],
      'secrets': {
        'whatsapp.backup_key_64': secretMarker,
        'telegram.api_hash': secretMarker,
        'telegram.password': secretMarker,
        'destinations.password': secretMarker,
      },
    }) as Map);
  }

  /// Stable JSON: map keys sorted and id-tables ordered by id, so an unchanged
  /// configuration produces an identical file (no needless re-uploads).
  static String encode(Map<String, dynamic> document) =>
      const JsonEncoder.withIndent('  ').convert(document);

  static Object? _sorted(Object? value) {
    if (value is Map) {
      final keys = value.keys.map((k) => '$k').toList()..sort();
      return {for (final key in keys) key: _sorted(value[key])};
    }
    if (value is List) {
      final items = value.map(_sorted).toList();
      if (items.isNotEmpty && items.every((e) => e is Map && e['id'] is String)) {
        items.sort((a, b) => ((a as Map)['id'] as String).compareTo((b as Map)['id'] as String));
      }
      return items;
    }
    return value;
  }
}
