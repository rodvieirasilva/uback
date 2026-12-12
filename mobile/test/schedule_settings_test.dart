import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/media_source.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/schedule_settings.dart';

void main() {
  group('ScheduleSettings', () {
    test('defaults are conservative', () {
      const schedule = ScheduleSettings();
      expect(schedule.enabled, isFalse);
      expect(schedule.wifiOnly, isTrue);
      expect(schedule.chargingOnly, isFalse);
      expect(schedule.intervalMinutes, greaterThanOrEqualTo(ScheduleSettings.minIntervalMinutes));
      expect(schedule.batchLimit, greaterThan(0));
      expect(schedule.maxRunMinutes, greaterThan(0));
    });

    test('copyWith replaces only the given fields', () {
      const schedule = ScheduleSettings(intervalMinutes: 60);
      final updated = schedule.copyWith(enabled: true, batteryFloorPercent: 35);
      expect(updated.enabled, isTrue);
      expect(updated.batteryFloorPercent, 35);
      expect(updated.intervalMinutes, 60);
      expect(updated.wifiOnly, isTrue);
    });

    test('native config carries destination, sources and device folder', () {
      const schedule = ScheduleSettings(
        enabled: true,
        galleryAutoSync: true,
        sourcePreset: GalleryPresets.gallery,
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
      expect(config['sourcePreset'], 'gallery');
      expect(config['customFolders'], [
        {'id': 'custom.dji'},
      ]);
      // No WhatsApp source selected: the key never leaves the device unnecessarily.
      expect(config['whatsappKey'], '');
    });

    test('native config clamps intervals and forwards the WhatsApp key when needed', () {
      final config = const ScheduleSettings(intervalMinutes: 1).toNativeConfig(
        destination: const {},
        enabledSourceIds: {'whatsapp.deltas'},
        deviceFolder: 'pixel',
        whatsappKey: ' key ',
      );
      expect(config['intervalMinutes'], ScheduleSettings.minIntervalMinutes);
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
        intervalMinutes: 360,
        wifiOnly: false,
        chargingOnly: true,
        homeSsid: 'Home',
        galleryAutoSync: true,
        sourcePreset: GalleryPresets.gallery,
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
      expect(loaded.schedule.intervalMinutes, 360);
      expect(loaded.schedule.wifiOnly, isFalse);
      expect(loaded.schedule.chargingOnly, isTrue);
      expect(loaded.schedule.homeSsid, 'Home');
      expect(loaded.schedule.galleryAutoSync, isTrue);
      expect(loaded.schedule.sourcePreset, GalleryPresets.gallery);
      expect(loaded.schedule.batteryFloorPercent, 35);
      expect(loaded.schedule.batchLimit, 50);
      expect(loaded.schedule.maxRunMinutes, 12);

      final reset = await repo.resetToDefaults();
      expect(reset.schedule.enabled, isFalse);
      expect(reset.schedule.intervalMinutes, const ScheduleSettings().intervalMinutes);
    });
  });
}
