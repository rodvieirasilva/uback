import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/backup_engine.dart';
import 'package:uback/core/backup/backup_planner.dart';
import 'package:uback/core/backup/media_exporter.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/testing/test_keys.dart';
import 'package:uback/ui/widgets/batch_limit_selector.dart';

class _FakeMediaExporter implements MediaExporter {
  final List<BackupItem> items;
  final Set<String> failVerificationIds;
  final List<String> backedUpPaths = [];
  final List<String> cleanedUpIds = [];

  _FakeMediaExporter(this.items, {this.failVerificationIds = const {}});

  @override
  String get id => 'fake_exporter';

  @override
  String get mediaTypeName => 'Fake';

  @override
  Future<List<BackupItem>> discoverItems({BackupLimit? limit}) async => items;

  @override
  Future<bool> backupItem(BackupItem item, String destinationPath) async {
    backedUpPaths.add('$destinationPath/${item.fileName}');
    if (failVerificationIds.contains(item.id)) {
      return false;
    }
    return true;
  }

  @override
  Future<bool> cleanUpItem(BackupItem item) async {
    cleanedUpIds.add(item.id);
    return true;
  }
}

void main() {
  final sampleItems = [
    BackupItem(
      id: '2',
      fileName: 'IMG_NEW.jpg',
      localPath: '/sdcard/DCIM/Camera/IMG_NEW.jpg',
      sourceFolder: 'camera',
      sizeBytes: 2000,
      createdAt: DateTime(2025, 5, 10),
      mimeType: 'image/jpeg',
    ),
    BackupItem(
      id: '1',
      fileName: 'SS_OLD.png',
      localPath: '/sdcard/DCIM/Screenshots/SS_OLD.png',
      sourceFolder: 'screenshots',
      sizeBytes: 1000,
      createdAt: DateTime(2023, 2, 1),
      mimeType: 'image/png',
    ),
  ];

  test('Copy Mode transfers oldest-first into {device}/{source}/{YYYY}/{MM} and never deletes', () async {
    final exporter = _FakeMediaExporter(sampleItems);
    final engine = BackupEngine(exporter: exporter);

    final result = await engine.run(
      mode: BackupMode.copy,
      basePath: 'local/phone',
      deviceFolder: "Rodrigo's Phone",
    );

    expect(result.state, BackupRunState.completed);
    expect(result.transferred, 2);
    expect(result.failed, 0);
    expect(result.remaining, 0);
    expect(exporter.backedUpPaths, [
      'local/phone/rodrigo/screenshots/2023/02/SS_OLD.png',
      'local/phone/rodrigo/camera/2025/05/IMG_NEW.jpg',
    ]);
    expect(exporter.cleanedUpIds, isEmpty);
  });

  test('Crop Mode strictly skips deletion when post-transfer verification fails', () async {
    final exporter = _FakeMediaExporter(sampleItems, failVerificationIds: {'1'});
    final engine = BackupEngine(exporter: exporter);

    final result = await engine.run(
      mode: BackupMode.crop,
      basePath: 'local/phone',
      deviceFolder: 'rodrigo',
    );

    expect(result.state, BackupRunState.completed);
    expect(result.transferred, 1);
    expect(result.failed, 1);
    expect(result.remaining, 0);
    // File '1' failed verification -> MUST NOT be deleted! Only '2' is deleted.
    expect(exporter.cleanedUpIds, ['2']);
    expect(result.errors.single.fileName, 'SS_OLD.png');
  });

  test('Crop Mode NEVER deletes read-only sources such as WhatsApp Chat Databases', () async {
    final items = [
      ...sampleItems,
      BackupItem(
        id: 'wa_db',
        fileName: 'msgstore.db.crypt15',
        localPath: '/sdcard/Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db.crypt15',
        sourceId: 'whatsapp.databases',
        sourceFolder: 'whatsapp/databases',
        sizeBytes: 4096,
        createdAt: DateTime(2024, 6, 1),
        mimeType: 'application/octet-stream',
        isReadOnly: true,
      ),
    ];
    final exporter = _FakeMediaExporter(items);
    final engine = BackupEngine(exporter: exporter);

    final result = await engine.run(
      mode: BackupMode.crop,
      basePath: 'local/phone',
      deviceFolder: 'rodrigo',
    );

    expect(result.state, BackupRunState.completed);
    expect(result.transferred, 3);
    expect(result.failed, 0);
    // Normal verified files ('1', '2') are deleted, while read-only 'wa_db' is NEVER deleted!
    expect(exporter.cleanedUpIds, ['1', '2']);
    expect(exporter.backedUpPaths, contains('local/phone/rodrigo/whatsapp/databases/2024/06/msgstore.db.crypt15'));
  });

  test('BackupPlanner.plan with recentDays filters to last X days and sorts newest-first', () {
    final now = DateTime(2026, 11, 28, 12, 0);
    final items = [
      BackupItem(
        id: 'old',
        fileName: 'IMG_OLD.jpg',
        localPath: '/sdcard/DCIM/Camera/IMG_OLD.jpg',
        sourceFolder: 'camera',
        sizeBytes: 1000,
        createdAt: DateTime(2026, 10, 1),
        mimeType: 'image/jpeg',
      ),
      BackupItem(
        id: 'month',
        fileName: 'IMG_20D.jpg',
        localPath: '/sdcard/DCIM/Camera/IMG_20D.jpg',
        sourceFolder: 'camera',
        sizeBytes: 1000,
        createdAt: DateTime(2026, 11, 8, 12, 0),
        mimeType: 'image/jpeg',
      ),
      BackupItem(
        id: 'week',
        fileName: 'IMG_3D.jpg',
        localPath: '/sdcard/DCIM/Camera/IMG_3D.jpg',
        sourceFolder: 'camera',
        sizeBytes: 1000,
        createdAt: DateTime(2026, 11, 25, 12, 0),
        mimeType: 'image/jpeg',
      ),
      BackupItem(
        id: 'today',
        fileName: 'IMG_TODAY.jpg',
        localPath: '/sdcard/DCIM/Camera/IMG_TODAY.jpg',
        sourceFolder: 'camera',
        sizeBytes: 1000,
        createdAt: DateTime(2026, 11, 28, 9, 0),
        mimeType: 'image/jpeg',
      ),
    ];

    final lastWeek = BackupPlanner.plan(items, limit: const BackupLimit(recentDays: 7), now: now);
    expect(lastWeek.map((e) => e.id).toList(), ['today', 'week']);

    final lastMonth = BackupPlanner.plan(items, limit: const BackupLimit(recentDays: 30), now: now);
    expect(lastMonth.map((e) => e.id).toList(), ['today', 'week', 'month']);
  });

  test('AppSettingsRepository persists and restores BackupLimitType.recentDays', () async {
    final plain = InMemoryKeyValueStore();
    final secure = InMemoryKeyValueStore();
    final repo = AppSettingsRepository(plainStore: plain, secureStore: secure);
    final saved = CompileTimeDefaults.toSettings().copyWith(
      lastLimitType: BackupLimitType.recentDays,
      lastLimitValue: 7,
    );
    await repo.save(saved);
    final loaded = await repo.load();
    expect(loaded.lastLimitType, BackupLimitType.recentDays);
    expect(loaded.lastLimitValue, 7);
  });

  testWidgets('BatchLimitSelector supports Recent X days option with days suffix', (tester) async {
    BackupLimitType selected = BackupLimitType.all;
    final ctrl = TextEditingController(text: '30');
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: StatefulBuilder(
            builder: (context, setState) => BatchLimitSelector(
              limitType: selected,
              valueController: ctrl,
              enabled: true,
              onSelectType: (t) => setState(() => selected = t),
              onChangeValue: (_) {},
            ),
          ),
        ),
      ),
    );

    expect(find.byKey(AppTestKeys.limitRecentDays), findsOneWidget);
    await tester.tap(find.byKey(AppTestKeys.limitRecentDays));
    await tester.pumpAndSettle();

    expect(selected, BackupLimitType.recentDays);
    expect(find.text('BATCH LIMIT (MOST RECENT FIRST)'), findsOneWidget);
    expect(find.text('days'), findsOneWidget);
  });
}
