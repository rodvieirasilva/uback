import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/config_toml.dart';
import 'package:uback/core/config/retention_settings.dart';
import 'package:uback/core/config/schedule_settings.dart';
import 'package:uback/core/config/source_selection.dart';

void main() {
  AppSettings base() => CompileTimeDefaults.toSettings();

  ConfigImportResult import(String toml, {bool telegram = true}) => ConfigToml.decode(
        toml,
        current: base(),
        availableSourceIds: const {'camera.images', 'screenshots', 'whatsapp.deltas'},
        telegramSupported: telegram,
        destinationTypes: const {'smb_nas', 's3'},
      );

  group('TomlLite', () {
    test('parses tables, array tables, arrays and comments', () {
      final data = TomlLite.parse('''
# comment
schema_version = 1

[device]
folder = "pixel" # trailing comment

[[destinations]]
type = "smb_nas"
host = "nas"
port = 445

[[destinations]]
type = "s3"
share = "bucket"

[schedule]
days = [1, 2, 7]
wifi_only = true
''');
      expect(data['schema_version'], 1);
      expect((data['device'] as Map)['folder'], 'pixel');
      expect((data['destinations'] as List).length, 2);
      expect(((data['destinations'] as List).last as Map)['share'], 'bucket');
      expect(((data['schedule'] as Map)['days'] as List), [1, 2, 7]);
      expect((data['schedule'] as Map)['wifi_only'], true);
    });

    test('reports the line of malformed input', () {
      expect(
        () => TomlLite.parse('[device\nfolder = "x"'),
        throwsA(isA<FormatException>().having((e) => e.message, 'message', contains('line 1'))),
      );
    });
  });

  group('ConfigToml', () {
    test('round-trips destinations, telegram, schedule, selections and retention', () {
      final settings = base().copyWith(
        host: 'nas.local',
        share: 'backup',
        port: 445,
        username: 'u',
        password: 'p',
        whatsappKey: 'abcdef',
        telegramApiId: '123',
        telegramApiHash: 'hash',
        telegramPhone: '+5511',
        telegramPassword: 'pw',
        deviceFolderOverride: 'pixel',
        schedule: const ScheduleSettings(
          enabled: true,
          wifiOnly: false,
          galleryAutoSync: true,
          homeSsid: 'Home',
          mode: 'crop',
          rcloneEnabled: true,
          rclonePath: '/data/local/tmp/rclone',
          rcloneRoot: true,
          rcloneArgs: ['--transfers', '16'],
          rcloneVerify: 'folder',
          rootServiceEnabled: true,
          schedules: [
            BackupSchedule(
              id: 'daily',
              weekdays: {1, 3},
              hour: 22,
              minute: 30,
              recentDays: 2,
              sourceSelectionId: 'sel.gallery',
              batchLimit: 0,
              maxRunMinutes: 0,
              mode: 'copy',
              engine: 'rclone',
              rcloneRoot: false,
              rcloneArgs: ['--max-age', '2d'],
              rcloneVerify: 'none',
            ),
          ],
        ),
        savedSelections: const [
          SourceSelection(
            id: 'sel.gallery',
            name: 'Gallery',
            sourceIds: {'camera.images'},
            groupIds: {'camera'},
          ),
        ],
        activeSelectionId: 'sel.gallery',
        retention: const RetentionSettings(
          services: 3,
          whatsapp: 2,
          contacts: 7,
          sms: 8,
          callLogs: 9,
        ),
        enabledSourceIds: {'camera.images'},
      );

      final toml = ConfigToml.encode(settings);
      final result = import(toml);

      expect(result.errors, isEmpty, reason: result.errors.join('; '));
      final out = result.settings!;
      expect(out.host, 'nas.local');
      expect(out.password, 'p');
      expect(out.telegramApiId, '123');
      expect(out.whatsappKey, 'abcdef');
      expect(out.deviceFolderOverride, 'pixel');
      expect(out.schedule.wifiOnly, isFalse);
      expect(out.schedule.galleryAutoSync, isTrue);
      expect(out.schedule.homeSsid, 'Home');
      expect(out.schedule.schedules.single.sourceSelectionId, 'sel.gallery');
      expect(out.schedule.schedules.single.recentDays, 2);
      expect(out.schedule.schedules.single.batchLimit, 0);
      expect(out.schedule.schedules.single.maxRunMinutes, 0);
      expect(out.schedule.mode, 'crop');
      expect(out.schedule.schedules.single.mode, 'copy');
      expect(out.schedule.rcloneEnabled, isTrue);
      expect(out.schedule.rclonePath, '/data/local/tmp/rclone');
      expect(out.schedule.rcloneRoot, isTrue);
      expect(out.schedule.rcloneArgs, ['--transfers', '16']);
      expect(out.schedule.rcloneVerify, 'folder');
      expect(out.schedule.rootServiceEnabled, isTrue);
      expect(out.schedule.schedules.single.engine, 'rclone');
      expect(out.schedule.schedules.single.rcloneRoot, isFalse);
      expect(out.schedule.schedules.single.rcloneArgs, ['--max-age', '2d']);
      expect(out.schedule.schedules.single.rcloneVerify, 'none');
      expect(out.savedSelections.single.name, 'Gallery');
      expect(out.savedSelections.single.groupIds, {'camera'});
      expect(out.activeSelectionId, 'sel.gallery');
      expect(out.retention.services, 3);
      expect(out.retention.callLogs, 9);
      expect(out.enabledSourceIds, {'camera.images'});
    });

    test('rejects telegram when the build does not support it', () {
      final result = import('[telegram]\nenabled = true\napi_id = "1"\n', telegram: false);
      expect(result.ok, isFalse);
      expect(result.errors.single, contains('Telegram'));
    });

    test('rejects telegram with credentials when enabled is omitted and build lacks support', () {
      final result = import('[telegram]\napi_id = "1"\napi_hash = "abc"\n', telegram: false);
      expect(result.ok, isFalse);
      expect(result.errors.single, contains('Telegram'));
    });

    test('accepts telegram disabled even when credentials are present and build lacks support', () {
      final result = import(
        '[telegram]\nenabled = false\napi_id = "12345"\napi_hash = "secret"\nphone_number = "+5511"\n',
        telegram: false,
      );
      expect(result.ok, isTrue);
      expect(result.errors, isEmpty);
      expect(result.settings!.telegramApiId, isEmpty);
      expect(result.settings!.telegramApiHash, isEmpty);
      expect(result.settings!.telegramPhone, isEmpty);
      expect(result.settings!.telegramPassword, isEmpty);
    });

    test('rejects unsupported destination types and unknown selection refs', () {
      final result = import('''
[[destinations]]
type = "ftp"
host = "x"
share = "y"

[[schedule.jobs]]
id = "daily"
days = [1]
hour = 1
minute = 0
selection = "missing"
''');
      expect(result.ok, isFalse);
      expect(result.errors, contains('Destination 1: unsupported type "ftp"'));
      expect(
        result.errors,
        contains('Schedule "daily" references unknown selection "missing"'),
      );
    });

    group('warnings', () {
      test('unknown sources and the build-time sources tree are ignored with a warning', () {
        final result = import('''
[sources]
[backup]
enabled_sources = ["camera.images", "not.a.real.source"]
''');
        expect(result.ok, isTrue);
        expect(result.warnings.any((w) => w.contains('[sources]')), isTrue);
        expect(result.warnings.any((w) => w.contains('not.a.real.source')), isTrue);
        expect(result.settings!.enabledSourceIds, {'camera.images'});
      });
    });

    test('garbage input returns an error instead of throwing', () {
      final result = import('this is not toml');
      expect(result.ok, isFalse);
      expect(result.errors.single, contains('line 1'));
    });
  });
}
