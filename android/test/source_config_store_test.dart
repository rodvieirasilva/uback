import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/config/config_bundle.dart';
import 'package:uback/core/config/provider_config.dart';
import 'package:uback/core/config/source_config_store.dart';

void main() {
  late Directory root;
  late SourceConfigStore store;

  setUp(() async {
    root = await Directory.systemTemp.createTemp('uback-config-test');
    store = SourceConfigStore(root);
  });

  tearDown(() async {
    if (await root.exists()) await root.delete(recursive: true);
  });

  Future<void> writeFile(String name, String content) =>
      File('${root.path}/$name').writeAsString(content);

  group('SourceConfig', () {
    test('parses providers with defaults from snake_case and camelCase', () {
      final config = SourceConfig.fromMerged({
        'sources': {
          'providers': [
            {
              'id': 'camera.images',
              'type': 'Media',
              'paths': ['DCIM/Camera'],
              'media_types': ['Image'],
            },
            {
              'id': 'dji',
              'type': 'folder',
              'name': 'DJI',
              'destination': 'custom/dji',
              'parent': 'media',
              'includeHidden': true,
              'enabled_by_default': true,
            },
          ],
          'settings': {
            'telegram': {'api_id': '1'},
          },
        },
      });

      final camera = config.byId['camera.images']!;
      expect(camera.type, 'media');
      expect(camera.destination, 'camera/images');
      expect(camera.mediaTypes, ['image']);
      expect(camera.settingsKey, 'media');
      expect(camera.parentId, isEmpty);

      final dji = config.byId['dji']!;
      expect(dji.parentId, 'media');
      expect(dji.destination, 'custom/dji');
      expect(dji.includeHidden, isTrue);
      expect(dji.enabledByDefault, isTrue);
      expect(config.settings['telegram'], {'api_id': '1'});
    });

    test('warns about missing parents and cycles but keeps the tree', () {
      final config = SourceConfig.fromMerged({
        'sources': {
          'providers': [
            {'id': 'a', 'type': 'group', 'parent': 'missing'},
            {'id': 'b', 'type': 'group', 'parent': 'c'},
            {'id': 'c', 'type': 'group', 'parent': 'b'},
          ],
        },
      });
      final warnings = config.validate();
      expect(warnings.any((w) => w.contains("missing parent 'missing'")), isTrue);
      expect(warnings.any((w) => w.contains('parent cycle')), isTrue);
      expect(config.providers, hasLength(3));
    });
  });

  group('SourceConfigStore', () {
    test('merges config.d files in lexical order', () async {
      await writeFile(
        '10-base.toml',
        '[sources]\nmode = "extend"\n[[sources.providers]]\nid = "camera.images"\nname = "Images"\n',
      );
      await writeFile(
        '20-device.json',
        jsonEncode({
          'sources': {
            'providers': [
              {'id': 'camera.images', 'name': 'Camera photos'},
              {'id': 'dji', 'type': 'folder', 'paths': ['DJI/Media']},
            ],
          },
        }),
      );

      final loaded = await store.load();
      expect(loaded.warnings, isEmpty);
      expect(loaded.config.byId['camera.images']!.name, 'Camera photos');
      expect(loaded.config.byId['dji']!.paths, ['DJI/Media']);
    });

    test('skips a broken file and keeps the rest', () async {
      await writeFile('10-good.toml', '[[sources.providers]]\nid = "a"\ntype = "group"\n');
      await writeFile('20-broken.toml', 'this is not toml');

      final loaded = await store.load();
      expect(loaded.config.byId.containsKey('a'), isTrue);
      expect(loaded.warnings, hasLength(1));
      expect(loaded.warnings.single.file, '20-broken.toml');
    });

    test('skips a duplicate stem in another format', () async {
      await writeFile('10-base.json', '{"sources": {"mode": "replace"}}');
      await writeFile('10-base.toml', '[sources]\nmode = "extend"\n');

      final loaded = await store.load();
      // Files are ordered lexically, so the first of the stem wins.
      expect(loaded.raw['sources']['mode'], 'replace');
      expect(loaded.warnings.single.message, contains('duplicate config'));
    });

    test('overrides are written atomically and win over config.d', () async {
      await writeFile('10-base.toml', '[[sources.providers]]\nid = "camera.images"\nname = "Images"\n');
      await store.writeOverrides({
        'sources': {
          'providers': [
            {'id': 'camera.images', 'name': 'Camera photos'},
          ],
        },
      });

      expect(await File('${root.path}/99-overrides.json').exists(), isTrue);
      expect(await File('${root.path}/99-overrides.json.tmp').exists(), isFalse);
      final loaded = await store.load();
      expect(loaded.config.byId['camera.images']!.name, 'Camera photos');

      await store.clearOverrides();
      final cleared = await store.load();
      expect(cleared.config.byId['camera.images']!.name, 'Images');
    });

    test('a second override write merges instead of replacing', () async {
      await store.writeOverrides({
        'sources': {
          'settings': {
            'telegram': {'api_id': '1'},
          },
        },
      });
      await store.writeOverrides({
        'sources': {
          'settings': {
            'telegram': {'api_hash': 'h'},
          },
        },
      });

      final loaded = await store.load();
      expect(loaded.config.settings['telegram'], {'api_id': '1', 'api_hash': 'h'});
    });

    test('previewImport reports added, updated, disabled and settings changes', () async {
      await writeFile(
        '10-base.toml',
        '[[sources.providers]]\nid = "camera.images"\nname = "Images"\n'
        '[[sources.providers]]\nid = "screenshots"\nname = "Screenshots"\n'
        '[sources.settings.telegram]\napi_id = "1"\n',
      );

      final preview = await store.previewImport([
        const ConfigBundleEntry(
          path: 'import.toml',
          content: '[[sources.providers]]\nid = "camera.images"\nname = "Camera photos"\n'
              '[[sources.providers]]\nid = "screenshots"\nenabled = false\n'
              '[[sources.providers]]\nid = "dji"\ntype = "folder"\npaths = ["DJI/Media"]\n'
              '[sources.settings.telegram]\napi_id = "2"\n',
        ),
      ]);

      expect(preview.addedProviders, ['dji']);
      expect(preview.updatedProviders, contains('camera.images'));
      expect(preview.disabledProviders, ['screenshots']);
      expect(preview.changedSettings, ['telegram']);
      expect(preview.hasChanges, isTrue);
      // Nothing was written by a preview.
      expect(await File('${root.path}/99-overrides.json').exists(), isFalse);
    });

    test('applyImport writes only the imported patch', () async {
      await writeFile('10-base.toml', '[[sources.providers]]\nid = "camera.images"\nname = "Images"\n');

      await store.applyImport([
        const ConfigBundleEntry(
          path: 'import.json',
          content: '{"sources": {"providers": [{"id": "dji", "type": "folder", "paths": ["DJI/Media"]}]}}',
        ),
      ]);

      final overrides = jsonDecode(
        await File('${root.path}/99-overrides.json').readAsString(),
      ) as Map<String, dynamic>;
      final ids = (overrides['sources']['providers'] as List)
          .map((e) => (e as Map)['id'])
          .toList();
      expect(ids, ['dji']);
      final loaded = await store.load();
      expect(loaded.config.byId.keys, containsAll(['camera.images', 'dji']));
    });
  });

  group('ConfigBundle duplicate ids', () {
    test('rejects two entries with the same id in one document', () {
      expect(
        () => ConfigBundle.merge([
          const ConfigBundleEntry(
            path: '10-base.toml',
            content: '[[sources.providers]]\nid = "a"\n[[sources.providers]]\nid = "a"\n',
          ),
        ]),
        throwsA(isA<FormatException>().having((e) => e.message, 'message', contains('duplicate id'))),
      );
    });

    test('allows the same id across documents as an override', () {
      final merged = ConfigBundle.merge([
        const ConfigBundleEntry(path: '10-base.toml', content: '[[sources.providers]]\nid = "a"\nname = "A"\n'),
        const ConfigBundleEntry(path: '20-device.toml', content: '[[sources.providers]]\nid = "a"\nname = "B"\n'),
      ]);
      final providers = merged['sources']['providers'] as List;
      expect(providers, hasLength(1));
      expect(providers.single['name'], 'B');
    });
  });
}
