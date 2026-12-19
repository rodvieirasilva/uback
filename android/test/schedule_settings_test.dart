import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/media_source.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/schedule_settings.dart';

void main() {
  group('BackupSchedule', () {
    test('labels time and weekdays', () {
      const schedule = BackupSchedule(id: 's1', weekdays: {1, 3, 5}, hour: 22, minute: 5);
      expect(schedule.timeLabel, '22:05');
      expect(schedule.daysLabel, 'M W F');
      expect(const BackupSchedule(id: 's2').daysLabel, 'Every day');
    });

    test('encode/decode round-trips and drops invalid entries', () {
      const schedule = BackupSchedule(id: 's1', weekdays: {2, 7}, hour: 6, minute: 30);
      final restored = BackupSchedule.decodeList(BackupSchedule.encodeList([schedule])).single;
      expect(restored.id, 's1');
      expect(restored.weekdays, {2, 7});
      expect(restored.hour, 6);
      expect(restored.minute, 30);
      expect(BackupSchedule.decodeList('nope'), isEmpty);
      expect(BackupSchedule.decodeList(null), isEmpty);
    });
  });

  group('ScheduleSettings', () {
    test('defaults are conservative', () {
      const schedule = ScheduleSettings();
      expect(schedule.enabled, isFalse);
      expect(schedule.wifiOnly, isTrue);
      expect(schedule.chargingOnly, isFalse);
      expect(schedule.schedules, isNotEmpty);
      expect(schedule.batchLimit, greaterThan(0));
      expect(schedule.maxRunMinutes, greaterThan(0));
    });

    test('copyWith replaces only the given fields', () {
      const schedule = ScheduleSettings();
      final updated = schedule.copyWith(
        enabled: true,
        batteryFloorPercent: 35,
        schedules: [const BackupSchedule(id: 'nightly', hour: 23)],
      );
      expect(updated.enabled, isTrue);
      expect(updated.batteryFloorPercent, 35);
      expect(updated.schedules.single.id, 'nightly');
      expect(updated.wifiOnly, isTrue);
    });

    test('native config carries destination, sources, schedules and device folder', () {
      const schedule = ScheduleSettings(
        enabled: true,
        galleryAutoSync: true,
        schedules: [BackupSchedule(id: 's1', weekdays: {1, 4}, hour: 22, minute: 30)],
      );
      final config = schedule.toNativeConfig(
        destination: const {
          'destinationType': 'smb_nas',
          'host': 'nas',
          'port': 445,
          'share': 'backup',
          'basePath': 'phones',
          'domain': '',
          'username': 'u',
          'password': 'p',
        },
        enabledSourceIds: {'screenshots', 'camera.images'},
        deviceFolder: 'pixel',
        whatsappKey: 'secret',
        customFolders: [
          {'id': 'custom.dji'},
        ],
      );

      expect(config['enabled'], isTrue);
      expect(config['enabledSourceIds'], ['camera.images', 'screenshots']);
      expect(config['host'], 'nas');
      expect(config['deviceFolder'], 'pixel');
      expect(config['customFolders'], [
        {'id': 'custom.dji'},
      ]);
      final schedules = (config['schedules'] as List).cast<Map>();
      expect(schedules.single['id'], 's1');
      expect(schedules.single['days'], [1, 4]);
      expect(schedules.single['hour'], 22);
      expect(schedules.single['minute'], 30);
      // No WhatsApp source selected: the key never leaves the device unnecessarily.
      expect(config['whatsappKey'], '');
    });

    test('native config forwards the WhatsApp key when a WhatsApp source is selected', () {
      final config = const ScheduleSettings().toNativeConfig(
        destination: const {},
        enabledSourceIds: {'whatsapp.deltas'},
        deviceFolder: 'pixel',
        whatsappKey: ' key ',
      );
      expect(config['whatsappKey'], 'key');
    });
  });

  group('GalleryPresets', () {
    test('gallery resolves to camera + screenshots', () {
      expect(
        GalleryPresets.resolve(
          GalleryPresets.gallery,
          currentEnabled: {'documents'},
          availableIds: {'camera.images', 'whatsapp.deltas'},
        ),
        {'camera.images', 'camera.videos', 'camera.raw', 'screenshots'},
      );
    });

    test('gallery_chats adds every chat source registered on the device', () {
      final resolved = GalleryPresets.resolve(
        GalleryPresets.galleryChats,
        currentEnabled: const {},
        availableIds: {
          'camera.images',
          'whatsapp.deltas',
          'whatsapp.sent.images',
          'telegram.images',
          'documents',
        },
      );
      expect(resolved, containsAll(['camera.images', 'whatsapp.deltas', 'telegram.images']));
      expect(resolved, isNot(contains('documents')));
    });

    test('current keeps the existing selection', () {
      expect(
        GalleryPresets.resolve(
          GalleryPresets.current,
          currentEnabled: {'documents'},
          availableIds: const {},
        ),
        {'documents'},
      );
    });
  });

  group('AppSettingsRepository schedule persistence', () {
    test('round-trips automation settings and restores defaults on reset', () async {
      final plain = InMemoryKeyValueStore();
      final secure = InMemoryKeyValueStore();
      final defaults = CompileTimeDefaults.toSettings();
      final repo = AppSettingsRepository(
        plainStore: plain,
        secureStore: secure,
        defaults: defaults,
      );
      const schedule = ScheduleSettings(
        enabled: true,
        schedules: [
          BackupSchedule(
            id: 'weekday',
            weekdays: {1, 2, 3, 4, 5},
            hour: 23,
            minute: 15,
            sourceSelectionId: 'sel.nightly',
          ),
          BackupSchedule(id: 'weekend', weekdays: {6, 7}, hour: 10, minute: 0, enabled: false),
        ],
        wifiOnly: false,
        chargingOnly: true,
        homeSsid: 'Home',
        galleryAutoSync: true,
        batteryFloorPercent: 35,
        batchLimit: 50,
        maxRunMinutes: 12,
      );

      await repo.save(defaults.copyWith(schedule: schedule));
      final loaded = await AppSettingsRepository(
        plainStore: plain,
        secureStore: secure,
        defaults: defaults,
      ).load();

      expect(loaded.schedule.enabled, isTrue);
      expect(loaded.schedule.schedules.length, 2);
      expect(loaded.schedule.schedules.first.weekdays, {1, 2, 3, 4, 5});
      expect(loaded.schedule.schedules.first.sourceSelectionId, 'sel.nightly');
      expect(loaded.schedule.schedules.last.enabled, isFalse);
      expect(loaded.schedule.wifiOnly, isFalse);
      expect(loaded.schedule.chargingOnly, isTrue);
      expect(loaded.schedule.homeSsid, 'Home');
      expect(loaded.schedule.galleryAutoSync, isTrue);
      expect(loaded.schedule.batteryFloorPercent, 35);
      expect(loaded.schedule.batchLimit, 50);
      expect(loaded.schedule.maxRunMinutes, 12);

      final reset = await repo.resetToDefaults();
      expect(reset.schedule.enabled, isFalse);
      expect(reset.schedule.schedules, const ScheduleSettings().schedules);
    });
  });
}
