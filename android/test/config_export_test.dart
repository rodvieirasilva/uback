import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/config/app_settings.dart';
import 'package:uback/core/config/compile_time_defaults.dart';
import 'package:uback/core/config/config_export.dart';
import 'package:uback/core/config/source_selection.dart';

void main() {
  final providers = [
    {'id': 'camera.images', 'type': 'media', 'paths': ['DCIM/Camera']},
    {'id': 'dji', 'type': 'folder', 'paths': ['DJI/Media']},
  ];

  AppSettings settings() => CompileTimeDefaults.toSettings().copyWith(
        whatsappKey: 'test-whatsapp-key',
        telegramApiHash: 'telegram-hash-secret',
        telegramPassword: 'telegram-password-secret',
        password: 'smb-password-secret',
        telegramPhone: '+15550109999',
        savedSelections: const [
          SourceSelection(id: 'sel.gallery', name: 'Gallery', sourceIds: {'camera.images'}),
        ],
      );

  Map<String, dynamic> build(List<Map<String, dynamic>> list) => ConfigExport.build(
        settings: settings(),
        rawConfig: {
          'sources': {'providers': list},
        },
        deviceName: 'test-device',
      );

  test('never emits secret values', () {
    final encoded = ConfigExport.encode(build(providers));

    for (final secret in [
      'telegram-hash-secret',
      'telegram-password-secret',
      'smb-password-secret',
      '+15550109999',
      'test-whatsapp-key',
    ]) {
      expect(encoded, isNot(contains(secret)), reason: 'leaked $secret');
    }

    final export = build(providers);
    expect(export['secrets']['whatsapp.backup_key_64'], ConfigExport.secretMarker);
    expect(export['secrets']['telegram.api_hash'], ConfigExport.secretMarker);
    expect((export['destinations'] as List).single['password'], ConfigExport.secretMarker);
  });

  test('is deterministic regardless of provider order', () {
    final first = ConfigExport.encode(build(providers));
    final second = ConfigExport.encode(build(providers.reversed.toList()));
    expect(first, second);
  });

  test('carries the source tree, selections and enabled ids', () {
    final export = build(providers);
    expect(export['schema_version'], ConfigExport.schemaVersion);
    expect(export['device'], 'test-device');
    expect(
      ((export['sources'] as Map)['providers'] as List).map((e) => e['id']).toList(),
      ['camera.images', 'dji'],
    );
    expect(((export['selections'] as List).single)['id'], 'sel.gallery');
    expect(export['enabled_sources'], isA<List>());
  });
}
