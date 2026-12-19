import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/native_bridge.dart';
import 'package:uback/core/backup/source_config_tree.dart';
import 'package:uback/core/config/provider_config.dart';

class _NoopBridge extends Fake implements NativeBackupBridge {}

SourceConfig _config(List<Map<String, dynamic>> providers) =>
    SourceConfig.fromMerged({
      'sources': {'providers': providers},
    });

void main() {
  final bridge = _NoopBridge();

  test('builds a multi-level tree from parent references', () {
    final tree = buildMediaSourceTree(
      bridge,
      _config([
        {'id': 'media', 'type': 'group', 'name': 'Media'},
        {'id': 'media.photos', 'type': 'group', 'parent': 'media', 'name': 'Photos'},
        {
          'id': 'media.photos.camera',
          'type': 'folder',
          'parent': 'media.photos',
          'paths': ['DCIM/Camera'],
        },
      ]),
    );

    expect(tree, hasLength(1));
    expect(tree.single.id, 'media');
    expect(tree.single.children.single.id, 'media.photos');
    expect(tree.single.children.single.children.single.id, 'media.photos.camera');
    expect(tree.single.leafIds, {'media.photos.camera'});
  });

  test('keeps declaration order and treats a missing parent as top level', () {
    final tree = buildMediaSourceTree(
      bridge,
      _config([
        {'id': 'a', 'type': 'group'},
        {'id': 'b', 'type': 'group', 'parent': 'missing'},
        {'id': 'c', 'type': 'group', 'parent': 'a'},
      ]),
    );

    expect(tree.map((s) => s.id).toList(), ['a', 'b']);
    expect(tree.first.children.single.id, 'c');
  });

  test('breaks parent cycles instead of recursing forever', () {
    final tree = buildMediaSourceTree(
      bridge,
      _config([
        {'id': 'a', 'type': 'group', 'parent': 'b'},
        {'id': 'b', 'type': 'group', 'parent': 'a'},
      ]),
    );

    expect(tree.map((s) => s.id).toList(), ['a', 'b']);
    expect(tree.first.children, isEmpty);
    expect(tree.first.leafIds, {'a'});
  });

  test('maps folder and root providers to native custom folders', () {
    final folders = customFoldersFrom(
      _config([
        {'id': 'group', 'type': 'group'},
        {'id': 'media', 'type': 'media', 'paths': ['DCIM/Camera']},
        {
          'id': 'dji',
          'type': 'folder',
          'name': 'DJI',
          'paths': ['DJI/Media', 'DJI/Photos'],
          'destination': 'custom/dji',
          'include': ['*.mp4'],
          'media_types': ['video'],
          'include_hidden': true,
        },
        {
          'id': 'service',
          'type': 'root',
          'paths': ['/data/adb/mihomo'],
          'destination': 'services/mihomo',
          'export': {'formatter': 'mirror'},
        },
      ]),
    );

    expect(folders.map((f) => f.relativePath).toList(), [
      'DJI/Media',
      'DJI/Photos',
      '/data/adb/mihomo',
    ]);
    // Multi-path providers share one source id.
    expect(folders[0].id, 'dji');
    expect(folders[1].id, 'dji');
    expect(folders[0].remoteSubpath, 'custom/dji');
    expect(folders[0].includePatterns, ['*.mp4']);
    expect(folders[0].mediaKinds, ['video']);
    expect(folders[0].includeHidden, isTrue);
    expect(folders[0].rootBacked, isFalse);
    expect(folders[0].snapshot, isTrue);
    expect(folders[2].rootBacked, isTrue);
    expect(folders[2].snapshot, isFalse);
  });
}
