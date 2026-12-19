import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/backup_controller.dart';import 'package:uback/core/backup/backup_destination.dart';
import 'package:uback/core/backup/media_exporter.dart';
import 'package:uback/core/backup/media_source.dart';
import 'package:uback/core/backup/native_bridge.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/custom_folder_config.dart';
import 'package:uback/core/config/smb_destination_config.dart';

class _CustomDestination implements BackupDestination {
  bool tested = false;
  bool started = false;

  @override
  String get id => 'custom_cloud';

  @override
  String get displayName => 'Custom Cloud';

  @override
  String get description => 'Test pluggable destination';

  @override
  bool isConfigured(AppSettings settings) => true;

  @override
  Future<ConnectionTestResult> testConnection(AppSettings settings) async {
    tested = true;
    return const ConnectionTestResult(ok: true, message: 'Custom Cloud OK');
  }

  @override
  Future<void> startBackup({
    required AppSettings settings,
    required BackupMode mode,
    required String deviceFolder,
    required List<BackupItem> items,
  }) async {
    started = true;
  }

  @override
  Future<void> pauseBackup() async {}

  @override
  Future<void> resumeBackup() async {}

  @override
  Future<void> stopBackup() async {}
}

class _StubBridge implements NativeBackupBridge {
  @override
  Future<PermissionState> checkPermissions() async =>
      const PermissionState(hasMedia: true, hasAllFiles: true, hasNotifications: true);
  @override
  Future<List<BackupItem>> discoverMedia({
    required Set<String> enabledSourceIds,
    List<CustomFolderConfig> customFolders = const [],
    int? perSourceLimit,
    String? whatsappKey,
  }) async =>
      [
        BackupItem(
          id: '1',
          fileName: 'a.jpg',
          localPath: '/sdcard/DCIM/Camera/a.jpg',
          sourceId: 'camera.images',
          sourceFolder: 'camera',
          sizeBytes: 128,
          createdAt: DateTime(2024, 1, 1),
          mimeType: 'image/jpeg',
        ),
      ];
  @override
  Future<String> getAppVersion() async => '1.2.10';
  @override
  Future<BackupProgress> getBackupStatus() async => const BackupProgress();
  @override
  Future<String> getDeviceName() async => 'android';
  @override
  Future<Map<String, MediaSourceStats>> getSourceStats({
    List<CustomFolderConfig> customFolders = const [],
    String? whatsappKey,
  }) async =>
      const {};
  @override
  Future<void> openAllFilesAccessSettings() async {}
  @override
  Future<FolderPickResult?> pickFolder() async => null;
  @override
  Stream<BackupProgress> progressStream() => const Stream.empty();
  @override
  Future<PermissionState> requestMediaPermissions() => checkPermissions();
  @override
  Future<PermissionState> requestSnapshotPermissions(Set<String> snapshotSources) =>
      checkPermissions();
  @override
  Future<void> startBackup({
    required AppSettings settings,
    required BackupMode mode,
    required String deviceFolder,
    required List<BackupItem> items,
  }) async {}
  @override
  Future<void> pauseBackup() async {}
  @override
  Future<void> resumeBackup() async {}
  @override
  Future<void> stopBackup() async {}
  @override
  Future<ConnectionTestResult> testConnection(AppSettings settings) async =>
      const ConnectionTestResult(ok: true, message: 'SMB OK');
}

void main() {
  test('DestinationRegistry resolves configured destination and persists lastExporterId', () async {
    final bridge = _StubBridge();
    final custom = _CustomDestination();
    final registry = DestinationRegistry([SmbNasDestination(bridge), custom]);

    final plain = InMemoryKeyValueStore();
    final secure = InMemoryKeyValueStore();
    final repo = AppSettingsRepository(
      plainStore: plain,
      secureStore: secure,
      defaults: const AppSettings(
        destinationType: 'custom_cloud',
        host: '',
        port: 445,
        share: '',
        basePath: '',
        username: '',
        password: '',
        domain: '',
        deviceFolderOverride: '',
      ),
    );

    final controller = BackupController(
      settingsRepo: repo,
      bridge: bridge,
      destinations: registry,
    );
    await controller.init();

    expect(controller.activeDestination.id, 'custom_cloud');
    final conn = await controller.testConnection();
    expect(conn.ok, isTrue);
    expect(custom.tested, isTrue);

    await controller.startBackup();
    expect(custom.started, isTrue);

    final reloaded = await repo.load();
    expect(reloaded.lastExporterId, 'unified_media_exporter');
  });

  group('SmbDestinationConfig.decodeConfiguredList', () {
    test('parses declared destinations with credentials and defaults', () {
      final list = SmbDestinationConfig.decodeConfiguredList(
        jsonEncode([
          {
            'id': 'nas',
            'type': 'smb_nas',
            'name': 'NAS',
            'enabled': true,
            'host': 'nas.local',
            'port': 445,
            'share': 'backup',
            'basePath': 'phones',
            'username': 'u',
            'password': 'p',
            'domain': '',
          },
          {
            'type': 's3',
            'name': 'S3',
            'enabled': false,
            'host': 'https://s3.example',
            'share': 'bucket',
          },
        ]),
      );
      expect(list.length, 2);
      expect(list[0].id, 'nas');
      expect(list[0].password, 'p');
      expect(list[1].id, 'dest-2');
      expect(list[1].isS3, isTrue);
      expect(list[1].port, 445);
      expect(list[1].enabled, isFalse);
    });

    test('invalid json yields an empty list', () {
      expect(SmbDestinationConfig.decodeConfiguredList(''), isEmpty);
      expect(SmbDestinationConfig.decodeConfiguredList('nope'), isEmpty);
      expect(SmbDestinationConfig.decodeConfiguredList('{"a":1}'), isEmpty);
    });
  });

  test('seeds declarative extra destinations into plain and secure stores', () async {
    final plain = InMemoryKeyValueStore();
    final secure = InMemoryKeyValueStore();
    final defaults = CompileTimeDefaults.toSettings().copyWith(
      extraDestinations: [
        const SmbDestinationConfig(
          id: 'cloud',
          type: 's3',
          name: 'Cloud',
          host: 'https://s3.example',
          share: 'bucket',
          username: 'key',
          password: 'secret',
        ),
      ],
    );
    final repo = AppSettingsRepository(
      plainStore: plain,
      secureStore: secure,
      defaults: defaults,
    );

    final loaded = await repo.load();
    expect(loaded.extraDestinations.single.id, 'cloud');
    expect(loaded.extraDestinations.single.username, 'key');
    expect(await secure.read('uback_dest_cloud_pass'), 'secret');

    final again = await repo.load();
    expect(again.extraDestinations.length, 1);
  });
}
