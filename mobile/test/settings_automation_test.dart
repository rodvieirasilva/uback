import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uback/core/backup/backup_controller.dart';
import 'package:uback/core/backup/native_bridge.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/schedule_settings.dart';
import 'package:uback/core/testing/test_keys.dart';
import 'package:uback/ui/widgets/automation_section.dart';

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
  Future<bool> runScheduleNow() async => true;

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
      expect(find.text('Gallery only'), findsOneWidget);
      expect(find.text('Gallery · 4 sources · incremental'), findsOneWidget);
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
            onRunNow: () => ran = true,
          ),
        ),
      );

      await tester.ensureVisible(find.byKey(AppTestKeys.scheduleRunNow));
      await tester.tap(find.byKey(AppTestKeys.scheduleRunNow));
      expect(ran, isTrue);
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
          schedule: const ScheduleSettings(
            enabled: true,
            galleryAutoSync: true,
            sourcePreset: 'gallery',
          ),
        ),
      );

      expect(bridge.saved, isNotNull);
      expect(bridge.saved!['sourcePreset'], 'gallery');
      expect(bridge.saved!['enabledSourceIds'], contains('camera.images'));
      expect(bridge.saved!['deviceFolder'], isNotEmpty);

      await controller.saveSettings(
        base.copyWith(schedule: const ScheduleSettings(enabled: false)),
      );
      expect(bridge.cleared, isTrue);
    });
  });
}
