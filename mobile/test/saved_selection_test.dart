import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/backup_controller.dart';
import 'package:uback/core/backup/native_bridge.dart';
import 'package:uback/core/backup/schedule_coordinator.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/schedule_settings.dart';
import 'package:uback/core/config/source_selection.dart';

class _UnusedBridge implements NativeBackupBridge {
  @override
  dynamic noSuchMethod(Invocation invocation) =>
      throw UnimplementedError('NativeBackupBridge.${invocation.memberName} not used');
}

class _ScheduleBridge implements ScheduleBridge {
  @override
  Future<bool> saveScheduleConfig(Map<String, Object?> config) async => true;

  @override
  Future<void> clearScheduleConfig() async {}

  @override
  Future<Map<String, Object?>> getScheduleStatus() async => const {};

  @override
  Future<bool> runScheduleNow({String scheduleId = ''}) async => true;
}

void main() {
  group('SourceSelection', () {
    test('create derives a stable id and encode/decode round-trips', () {
      final selection = SourceSelection.create(
        name: 'Nightly Gallery',
        sourceIds: {'b', 'a'},
        groupIds: {'camera'},
      );
      expect(selection.id, 'sel.nightly-gallery');

      final restored =
          SourceSelection.decodeList(SourceSelection.encodeList([selection])).single;
      expect(restored.id, selection.id);
      expect(restored.name, 'Nightly Gallery');
      expect(restored.sourceIds, {'a', 'b'});
      expect(restored.groupIds, {'camera'});
    });

    test('invalid json yields no selections', () {
      expect(SourceSelection.decodeList(null), isEmpty);
      expect(SourceSelection.decodeList('nope'), isEmpty);
      expect(SourceSelection.decodeList('{"a":1}'), isEmpty);
    });
  });

  group('BackupController saved selections', () {
    late BackupController controller;

    setUp(() {
      final repo = AppSettingsRepository(
        plainStore: InMemoryKeyValueStore(),
        secureStore: InMemoryKeyValueStore(),
        defaults: CompileTimeDefaults.toSettings(),
      );
      controller = BackupController(settingsRepo: repo, bridge: _UnusedBridge());
    });

    test('saving locks sources, applying restores them and removing unlocks', () async {
      final initial = Set<String>.of(controller.settings.enabledSourceIds);
      final saved = await controller.saveCurrentSelection('Nightly');
      expect(controller.savedSelections.single.id, saved.id);
      expect(controller.isSelectionLocked, isTrue);

      // Locked: toggling a source is ignored.
      await controller.toggleSourceNode(controller.mediaSources.first, false);
      expect(controller.settings.enabledSourceIds, initial);

      await controller.clearActiveSelection();
      expect(controller.isSelectionLocked, isFalse);
      await controller.toggleSourceNode(controller.mediaSources.first, false);
      expect(controller.settings.enabledSourceIds, isNot(initial));

      await controller.applySavedSelection(saved.id);
      expect(controller.settings.enabledSourceIds, saved.sourceIds);

      await controller.removeSavedSelection(saved.id);
      expect(controller.savedSelections, isEmpty);
      expect(controller.isSelectionLocked, isFalse);
    });

    test('group references expand against the media tree', () async {
      final groupSelection = const SourceSelection(
        id: 'sel.camera',
        name: 'Camera group',
        sourceIds: {},
        groupIds: {'camera'},
      );
      await controller.saveSettings(
        controller.settings.copyWith(savedSelections: [groupSelection]),
      );
      await controller.applySavedSelection('sel.camera');

      expect(
        controller.settings.enabledSourceIds,
        containsAll(['camera.images', 'camera.videos', 'camera.raw']),
      );
      expect(controller.activeSelection?.name, 'Camera group');
    });
  });

  group('ScheduleCoordinator source resolution', () {
    test('gallery mirroring always uses the fixed gallery preset', () {
      final coordinator = ScheduleCoordinator(_ScheduleBridge());
      final settings = CompileTimeDefaults.toSettings().copyWith(
        enabledSourceIds: {'documents'},
      );
      final ids = coordinator.resolveSourceIds(
        const ScheduleSettings(galleryAutoSync: true),
        settings,
        {'camera.images', 'screenshots', 'documents'},
      );
      expect(ids, {'camera.images', 'screenshots'});
    });

    test('scheduled backups use the current selection', () {
      final coordinator = ScheduleCoordinator(_ScheduleBridge());
      final settings = CompileTimeDefaults.toSettings().copyWith(
        enabledSourceIds: {'documents'},
      );
      final ids = coordinator.resolveSourceIds(
        const ScheduleSettings(),
        settings,
        {'camera.images', 'documents'},
      );
      expect(ids, {'documents'});
    });
  });
}
