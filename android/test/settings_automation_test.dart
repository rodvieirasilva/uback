import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uback/core/backup/backup_controller.dart';
import 'package:uback/core/backup/native_bridge.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/schedule_settings.dart';
import 'package:uback/core/config/source_selection.dart';
import 'package:uback/core/testing/test_keys.dart';
import 'package:uback/ui/widgets/automation_section.dart';
import 'package:uback/ui/widgets/selections_section.dart';

/// Only the automation API is exercised; everything else must stay untouched.
class _ScheduleFakeBridge implements NativeBackupBridge, ScheduleBridge {
  Map<String, Object?>? saved;
  bool cleared = false;

  @override
  Future<bool> saveScheduleConfig(Map<String, Object?> config) async {
    saved = config;
    return true;
  }

  @override
  Future<void> clearScheduleConfig() async {
    cleared = true;
  }

  @override
  Future<Map<String, Object?>> getScheduleStatus() async => const {'enabled': true};

  @override
  Future<bool> runScheduleNow({String scheduleId = ''}) async => true;

  @override
  dynamic noSuchMethod(Invocation invocation) =>
      throw UnimplementedError('NativeBackupBridge.${invocation.memberName} not used');
}

void main() {
  Widget host(Widget child) => MaterialApp(
    home: Scaffold(body: SingleChildScrollView(child: child)),
  );

  group('AutomationSection', () {
    testWidgets('enabling the schedule reveals its options and emits updates', (tester) async {
      var schedule = const ScheduleSettings();
      final homeSsidCtrl = TextEditingController();
      addTearDown(homeSsidCtrl.dispose);

      await tester.pumpWidget(
        StatefulBuilder(
          builder: (context, setState) => host(
            AutomationSection(
              schedule: schedule,
              onChanged: (value) => setState(() => schedule = value),
              homeSsidCtrl: homeSsidCtrl,
              statusText: 'Automation not scheduled',
            ),
          ),
        ),
      );

      expect(find.byKey(AppTestKeys.scheduleEnable), findsOneWidget);
      expect(find.byKey(AppTestKeys.scheduleWifiOnly), findsNothing);

      await tester.tap(find.byKey(AppTestKeys.scheduleEnable));
      await tester.pumpAndSettle();

      expect(schedule.enabled, isTrue);
      expect(find.byKey(AppTestKeys.scheduleWifiOnly), findsOneWidget);
      expect(find.byKey(AppTestKeys.scheduleChargingOnly), findsOneWidget);
      expect(find.byKey(AppTestKeys.scheduleGallerySync), findsOneWidget);
      expect(find.byKey(AppTestKeys.scheduleStatus), findsOneWidget);
      expect(find.text('Automation not scheduled'), findsOneWidget);

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleWifiOnly));
      await tester.tap(find.byKey(AppTestKeys.scheduleWifiOnly));
      await tester.pumpAndSettle();
      expect(schedule.wifiOnly, isFalse);
    });

    testWidgets('rclone notice is read-only and only shown when enabled', (tester) async {
      final homeSsidCtrl = TextEditingController();
      addTearDown(homeSsidCtrl.dispose);

      await tester.pumpWidget(
        host(
          AutomationSection(
            schedule: const ScheduleSettings(enabled: true, rcloneEnabled: true),
            onChanged: (_) {},
            homeSsidCtrl: homeSsidCtrl,
            statusText: '',
            readOnly: true,
          ),
        ),
      );
      expect(find.byIcon(Icons.lock_outline), findsOneWidget);

      await tester.pumpWidget(
        host(
          AutomationSection(
            schedule: const ScheduleSettings(enabled: true),
            onChanged: (_) {},
            homeSsidCtrl: homeSsidCtrl,
            statusText: '',
          ),
        ),
      );
      expect(find.byIcon(Icons.lock_outline), findsNothing);
    });

    testWidgets(
        'read-only schedule allows toggling enable while preserving rclone options and locking other controls',
        (tester) async {
      var schedule = const ScheduleSettings(
        enabled: true,
        wifiOnly: true,
        rcloneEnabled: true,
        rclonePath: '/data/local/tmp/rclone',
        rcloneRoot: true,
        rcloneArgs: ['--transfers', '8'],
        rcloneVerify: 'folder',
        schedules: [
          BackupSchedule(id: 's1'),
          BackupSchedule(id: 's2'),
        ],
      );
      final homeSsidCtrl = TextEditingController();
      addTearDown(homeSsidCtrl.dispose);

      await tester.pumpWidget(
        StatefulBuilder(
          builder: (context, setState) => host(
            AutomationSection(
              schedule: schedule,
              onChanged: (value) => setState(() => schedule = value),
              homeSsidCtrl: homeSsidCtrl,
              statusText: 'Waiting',
              readOnly: true,
            ),
          ),
        ),
      );

      expect(find.byIcon(Icons.lock_outline), findsOneWidget);

      // Delete is disabled in read-only mode even when multiple schedules exist.
      expect(
        tester.widget<IconButton>(find.byKey(AppTestKeys.scheduleRemove('s1'))).onPressed,
        isNull,
      );
      expect(
        tester.widget<IconButton>(find.byKey(AppTestKeys.scheduleRemove('s2'))).onPressed,
        isNull,
      );

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleWifiOnly));
      await tester.tap(find.byKey(AppTestKeys.scheduleWifiOnly));
      await tester.pumpAndSettle();
      expect(schedule.wifiOnly, isTrue);

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleEnable));
      await tester.tap(find.byKey(AppTestKeys.scheduleEnable));
      await tester.pumpAndSettle();
      expect(schedule.enabled, isFalse);
      expect(schedule.rcloneEnabled, isTrue);
      expect(schedule.rclonePath, '/data/local/tmp/rclone');
      expect(schedule.rcloneRoot, isTrue);
      expect(schedule.rcloneArgs, ['--transfers', '8']);
      expect(schedule.rcloneVerify, 'folder');
    });

    testWidgets('gallery sync exposes the preset dropdown and summary', (tester) async {
      var schedule = const ScheduleSettings(enabled: true);
      final homeSsidCtrl = TextEditingController();
      addTearDown(homeSsidCtrl.dispose);

      await tester.pumpWidget(
        StatefulBuilder(
          builder: (context, setState) => host(
            AutomationSection(
              schedule: schedule,
              onChanged: (value) => setState(() => schedule = value),
              homeSsidCtrl: homeSsidCtrl,
              statusText: 'Waiting for Wi-Fi / battery',
            ),
          ),
        ),
      );

      expect(find.text('Off · nothing is mirrored automatically'), findsOneWidget);

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleGallerySync));
      await tester.tap(find.byKey(AppTestKeys.scheduleGallerySync));
      await tester.pumpAndSettle();

      expect(schedule.galleryAutoSync, isTrue);
      expect(find.text('Gallery · incremental mirror'), findsOneWidget);
    });

    testWidgets('schedule list adds, edits weekdays and removes entries', (tester) async {
      var schedule = const ScheduleSettings(enabled: true);
      final homeSsidCtrl = TextEditingController();
      addTearDown(homeSsidCtrl.dispose);

      await tester.pumpWidget(
        StatefulBuilder(
          builder: (context, setState) => host(
            AutomationSection(
              schedule: schedule,
              onChanged: (value) => setState(() => schedule = value),
              homeSsidCtrl: homeSsidCtrl,
              savedSelections: const [
                SourceSelection(
                  id: 'sel.nightly',
                  name: 'Nightly',
                  sourceIds: {'camera.images', 'screenshots'},
                ),
              ],
              statusText: 'Waiting',
            ),
          ),
        ),
      );

      expect(find.byKey(AppTestKeys.scheduleDay('default', 1)), findsOneWidget);
      // The last remaining schedule cannot be removed.
      expect(
        tester
            .widget<IconButton>(find.byKey(AppTestKeys.scheduleRemove('default')))
            .onPressed,
        isNull,
      );

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleAdd));
      await tester.tap(find.byKey(AppTestKeys.scheduleAdd));
      await tester.pumpAndSettle();
      expect(schedule.schedules.length, 2);
      expect(schedule.schedules.last.id, 's1');

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleDay('s1', 2)));
      await tester.tap(find.byKey(AppTestKeys.scheduleDay('s1', 2)));
      await tester.pumpAndSettle();
      expect(schedule.schedules.last.weekdays.contains(2), isFalse);

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleSelection('s1')));
      await tester.tap(find.byKey(AppTestKeys.scheduleSelection('s1')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Nightly').last);
      await tester.pumpAndSettle();
      expect(schedule.schedules.last.sourceSelectionId, 'sel.nightly');
      expect(find.textContaining('· Nightly'), findsWidgets);

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleRemove('s1')));
      await tester.tap(find.byKey(AppTestKeys.scheduleRemove('s1')));
      await tester.pumpAndSettle();
      expect(schedule.schedules.length, 1);
      expect(schedule.schedules.single.id, 'default');
    });

    testWidgets('run now invokes the callback', (tester) async {
      var ran = false;
      final homeSsidCtrl = TextEditingController();
      addTearDown(homeSsidCtrl.dispose);

      await tester.pumpWidget(
        host(
          AutomationSection(
            schedule: const ScheduleSettings(enabled: true),
            onChanged: (_) {},
            homeSsidCtrl: homeSsidCtrl,
            statusText: 'Waiting',
            onRunNowFor: (_) => ran = true,
          ),
        ),
      );

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleRunNow));
      await tester.tap(find.byKey(AppTestKeys.scheduleRunNow));
      expect(ran, isTrue);
    });
  });

  group('SelectionsSection', () {
    testWidgets('renders saved selections and their actions', (tester) async {
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: SelectionsSection(
              selections: const [
                SourceSelection(
                  id: 'sel.nightly',
                  name: 'Nightly',
                  sourceIds: {'camera.images'},
                ),
              ],
              activeSelectionId: 'sel.nightly',
              onCreate: (name) async =>
                  SourceSelection.create(name: name, sourceIds: const {}),
              onApply: (id) async {},
              onDelete: (id) async {},
            ),
          ),
        ),
      );

      expect(find.text('Nightly'), findsOneWidget);
      expect(find.text('1 sources'), findsOneWidget);
      expect(find.byKey(AppTestKeys.savedSelectionDelete('sel.nightly')), findsOneWidget);
      expect(find.byKey(AppTestKeys.saveSelectionButton), findsOneWidget);
    });
  });

  group('BackupController schedule sync', () {
    test('saving settings seals the resolved config and disabling clears it', () async {
      final bridge = _ScheduleFakeBridge();
      final repo = AppSettingsRepository(
        plainStore: InMemoryKeyValueStore(),
        secureStore: InMemoryKeyValueStore(),
        defaults: CompileTimeDefaults.toSettings(),
      );
      final controller = BackupController(settingsRepo: repo, bridge: bridge);
      final base = CompileTimeDefaults.toSettings();

      await controller.saveSettings(
        base.copyWith(
          schedule: const ScheduleSettings(enabled: true, galleryAutoSync: true),
        ),
      );

      expect(bridge.saved, isNotNull);
      expect(bridge.saved!['galleryAutoSync'], isTrue);
      expect(bridge.saved!['enabledSourceIds'], contains('camera.images'));
      expect(bridge.saved!['deviceFolder'], isNotEmpty);

      await controller.saveSettings(
        base.copyWith(schedule: const ScheduleSettings(enabled: false)),
      );
      expect(bridge.cleared, isTrue);
    });
  });
}
