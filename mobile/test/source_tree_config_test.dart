import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/media_source.dart';
import 'package:uback/core/backup/native_bridge.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/custom_folder_config.dart';
import 'package:uback/core/config/source_tree_config.dart';

/// The configured tree only needs a bridge instance; no bridge method is invoked here.
class _UnusedBridge implements NativeBackupBridge {
  @override
  dynamic noSuchMethod(Invocation invocation) =>
      throw UnimplementedError('NativeBackupBridge.${invocation.memberName} not used in this test');
}

void main() {
  ConfiguredSources decode(
    List<Map<String, dynamic>> exporters, {
    List<Map<String, dynamic>> groups = const [],
  }) =>
      ConfiguredSources.decode(jsonEncode({'groups': groups, 'exporters': exporters}));

  group('ConfiguredSources.decode', () {
    test('empty, invalid and empty-exporter inputs fall back to the built-in tree', () {
      expect(ConfiguredSources.decode(null).isConfigured, isFalse);
      expect(ConfiguredSources.decode('').isConfigured, isFalse);
      expect(ConfiguredSources.decode('not json').isConfigured, isFalse);
      expect(ConfiguredSources.decode('{"a":1}').isConfigured, isFalse);
      expect(ConfiguredSources.decode('[]').isConfigured, isFalse);
      expect(
        decode([
          {'kind': 'app', 'id': ''},
        ]).isConfigured,
        isFalse,
      );
    });

    test('declares groups once and parses the parent tree', () {
      final cfg = decode(
        [
          {'kind': 'app', 'id': 'camera.images', 'group': 'camera'},
        ],
        groups: [
          {'id': 'media', 'name': 'Media'},
          {'id': 'photos', 'name': 'Photos', 'parent': 'media'},
          {'id': 'camera', 'parent': 'photos'},
          {'id': 'camera', 'name': 'Duplicate'},
        ],
      );

      expect(cfg.groups.map((g) => g.id), ['media', 'photos', 'camera']);
      expect(cfg.groups[1].parentId, 'media');
      expect(cfg.groups[2].name, 'camera');
      expect(cfg.exporters.single.groupId, 'camera');
    });

    test('parses every exporter family and derives leaf ids', () {
      final cfg = decode([
        {'kind': 'app', 'id': 'camera.images', 'group': 'camera'},
        {'kind': 'folder', 'id': 'dji', 'path': 'DJI/Media', 'folder': 'custom/dji'},
        {'kind': 'file', 'path': 'Documents/notes.txt'},
        {
          'kind': 'whatsapp',
          'parts': ['databases', 'deltas'],
        },
        {'kind': 'telegram', 'parts': ['media']},
        {'kind': 'whatsapp', 'app': 'whatsapp_business', 'parts': ['media']},
      ]);

      expect(cfg.isConfigured, isTrue);
      expect(cfg.exporters[0].leafIds, {'camera.images'});
      expect(cfg.exporters[1].leafIds, {'dji'});
      expect(cfg.exporters[2].leafIds, {'custom.documents-notestxt'});
      expect(cfg.exporters[3].leafIds, {'whatsapp.databases', 'whatsapp.deltas'});
      expect(
        cfg.exporters[4].leafIds,
        {'telegram.images', 'telegram.videos', 'telegram.audios', 'telegram.documents'},
      );
      expect(cfg.exporters[5].leafIds, contains('whatsapp_business.received.images'));
    });

    test('defaultEnabledIds honours enabled=false', () {
      final cfg = decode([
        {'kind': 'app', 'id': 'camera.images', 'enabled': true},
        {'kind': 'app', 'id': 'camera.videos', 'enabled': false},
      ]);
      expect(cfg.defaultEnabledIds, {'camera.images'});
    });
  });

  group('folder-backed exporters', () {
    test('folder exporter keeps remote subpath and include globs', () {
      final folder = decode([
        {
          'kind': 'folder',
          'path': '/data/adb/glance',
          'folder': 'drone',
          'include': ['*.mp4', ' *.jpg '],
          'root': true,
          'include_hidden': true,
          'snapshot': false,
        },
      ]).folders.single;

      expect(folder.id, 'custom.data-adb-glance');
      expect(folder.slug, 'data-adb-glance');
      expect(folder.relativePath, '/data/adb/glance');
      expect(folder.remoteSubpath, 'drone');
      expect(folder.includePatterns, ['*.mp4', '*.jpg']);
      expect(folder.rootBacked, isTrue);
      expect(folder.includeHidden, isTrue);
      expect(folder.snapshot, isFalse);
      expect(folder.toMap()['remoteSubpath'], 'drone');
      expect(folder.toMap()['includePatterns'], ['*.mp4', '*.jpg']);
      expect(folder.toMap()['rootBacked'], isTrue);
      expect(folder.toMap()['includeHidden'], isTrue);
      expect(folder.toMap()['snapshot'], isFalse);
      final restored = CustomFolderConfig.fromMap(folder.toMap());
      expect(restored.rootBacked, isTrue);
      expect(restored.includeHidden, isTrue);
      expect(restored.snapshot, isFalse);
    });

    test('snapshot defaults to true for regular folder exporters', () {
      final folder = decode([
        {'kind': 'folder', 'path': 'DJI/Media'},
      ]).folders.single;
      expect(folder.snapshot, isTrue);
      expect(folder.toMap().containsKey('snapshot'), isFalse);
    });

    test('file exporter scans the parent folder filtered to the file name', () {
      final folder = decode([
        {'kind': 'file', 'path': 'Documents/report.pdf'},
      ]).folders.single;

      expect(folder.relativePath, 'Documents');
      expect(folder.includePatterns, ['report.pdf']);
      expect(folder.fileSource, isTrue);
      expect(folder.toMap()['fileSource'], isTrue);
      expect(CustomFolderConfig.fromMap(folder.toMap()).fileSource, isTrue);
    });

    test('folder exporter is not a single-file source', () {
      final folder = decode([
        {'kind': 'folder', 'path': 'DJI/Media'},
      ]).folders.single;
      expect(folder.fileSource, isFalse);
      expect(folder.toMap().containsKey('fileSource'), isFalse);
    });

    test('folder exporter forwards the media kind filter to the native bridge', () {
      final folder = decode([
        {
          'kind': 'folder',
          'path': 'DCIM/Camera',
          'id': 'camera.images',
          'folder': 'camera',
          'media': ['Image', ' video '],
        },
      ]).folders.single;

      expect(folder.id, 'camera.images');
      expect(folder.mediaKinds, ['image', 'video']);
      expect(folder.toMap()['mediaKinds'], ['image', 'video']);
      expect(CustomFolderConfig.fromMap(folder.toMap()).mediaKinds, ['image', 'video']);
    });

    test('configured folder normalizes unsafe remote subpaths', () {
      final folder = CustomFolderConfig.configured(
        relativePath: '/storage/emulated/0/Music/',
        displayName: 'Music',
        remoteSubpath: '../music//live/',
      );
      expect(folder.relativePath, 'Music');
      expect(folder.remoteSubpath, 'music/live');
    });
  });

  group('mergeFolders', () {
    test('dedupes by id and sorts most specific path first', () {
      final merged = CompileTimeDefaults.mergeFolders([
        CustomFolderConfig.create(relativePath: 'DJI'),
        CustomFolderConfig.create(relativePath: 'DJI/Media'),
      ]);
      expect(merged.first.relativePath, 'DJI/Media');
    });
  });

  group('configured media source tree', () {
    test('builds the configured groups and leaves instead of the built-in tree', () {
      final bridge = _UnusedBridge();
      final cfg = decode(
        [
          {'kind': 'app', 'id': 'camera.images', 'group': 'camera', 'name': 'Images'},
          {'kind': 'app', 'id': 'snapshots.sms', 'group': 'messages', 'name': 'SMS'},
          {'kind': 'folder', 'path': 'DJI/Media', 'name': 'DJI'},
          {'kind': 'whatsapp', 'parts': ['deltas']},
        ],
        groups: [
          {'id': 'camera', 'name': 'Camera'},
          {'id': 'device', 'name': 'Device'},
          {'id': 'messages', 'name': 'Messages', 'parent': 'device'},
        ],
      );

      final tree = buildMediaSources(bridge, configured: cfg);
      final ids = tree.map((s) => s.id).toList();
      expect(ids, containsAll(['cfg.camera', 'cfg.device', 'custom.dji-media', 'whatsapp']));

      final camera = tree.firstWhere((s) => s.id == 'cfg.camera');
      expect(camera.leafIds, {'camera.images'});

      final device = tree.firstWhere((s) => s.id == 'cfg.device');
      final messages = device.children.single;
      expect(messages.displayName, 'Messages');
      expect(messages.leafIds, {'snapshots.sms'});

      final whatsapp = tree.firstWhere((s) => s.id == 'whatsapp');
      expect(whatsapp.leafIds, {'whatsapp.deltas'});
    });

    test('nests declared groups through parent references', () {
      final tree = buildMediaSources(
        _UnusedBridge(),
        configured: decode(
          [
            {'kind': 'app', 'id': 'camera.images', 'group': 'camera'},
            {'kind': 'app', 'id': 'screenshots', 'group': 'screens'},
            {'kind': 'app', 'id': 'documents', 'group': 'files'},
          ],
          groups: [
            {'id': 'media', 'name': 'Media'},
            {'id': 'photos', 'name': 'Photos', 'parent': 'media'},
            {'id': 'camera', 'name': 'Camera', 'parent': 'photos'},
            {'id': 'screens', 'name': 'Screens', 'parent': 'photos'},
            {'id': 'files', 'name': 'Files', 'parent': 'media'},
          ],
        ),
      );

      expect(tree.map((s) => s.id), ['cfg.media']);
      final media = tree.single;
      final photos = media.children.firstWhere((g) => g.displayName == 'Photos');
      expect(photos.children.map((g) => g.displayName), ['Camera', 'Screens']);
      final camera = photos.children.firstWhere((g) => g.displayName == 'Camera');
      expect(camera.leafIds, {'camera.images'});
      final files = media.children.firstWhere((g) => g.displayName == 'Files');
      expect(files.leafIds, {'documents'});
      expect(media.leafIds, {'camera.images', 'screenshots', 'documents'});
    });

    test('treats missing parents and cycles as top-level groups', () {
      final tree = buildMediaSources(
        _UnusedBridge(),
        configured: decode(
          [
            {'kind': 'app', 'id': 'camera.images', 'group': 'a'},
            {'kind': 'app', 'id': 'documents', 'group': 'orphan'},
          ],
          groups: [
            {'id': 'a', 'parent': 'b'},
            {'id': 'b', 'parent': 'a'},
            {'id': 'orphan', 'parent': 'missing'},
          ],
        ),
      );

      expect(tree.map((s) => s.id), ['cfg.a', 'cfg.b', 'cfg.orphan']);
      expect(tree.firstWhere((s) => s.id == 'cfg.a').leafIds, {'camera.images'});
      expect(tree.firstWhere((s) => s.id == 'cfg.orphan').leafIds, {'documents'});
    });

    test('keeps a group for undeclared exporter references', () {
      final tree = buildMediaSources(
        _UnusedBridge(),
        configured: decode([
          {'kind': 'app', 'id': 'camera.images', 'group': 'Camera'},
        ]),
      );

      expect(tree.single.id, 'cfg.camera');
      expect(tree.single.displayName, 'Camera');
      expect(tree.single.leafIds, {'camera.images'});
    });

    test('falls back to the built-in tree when nothing is configured', () {
      final tree = buildMediaSources(_UnusedBridge(), configured: ConfiguredSources.empty);
      expect(tree.any((s) => s.id == 'camera'), isTrue);
      expect(tree.any((s) => s.id == 'cfg.Camera'), isFalse);
    });
  });
}
