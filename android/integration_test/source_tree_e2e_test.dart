import 'package:flutter_test/flutter_test.dart';
import 'package:integration_test/integration_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uback/core/testing/test_keys.dart';
import 'package:uback/main.dart';

/// Focused, non-destructive E2E coverage for the source catalog:
/// classification counts, tri-state toggles and the custom-folder lifecycle.
///
/// Seeded media (scripts/e2e_seed_media.py) is assumed. Nothing here starts a
/// backup or deletes files, and every test restores the state it changed so the
/// full backup E2E can run afterwards.
Future<void> _waitForTextContains(
  WidgetTester tester,
  Key key,
  String expected, {
  Duration timeout = const Duration(seconds: 30),
}) async {
  String last = '';
  final deadline = DateTime.now().add(timeout);
  while (DateTime.now().isBefore(deadline)) {
    await tester.pump(const Duration(milliseconds: 250));
    final finder = find.byKey(key);
    if (finder.evaluate().isNotEmpty) {
      final widget = tester.widget<Text>(finder);
      last = widget.data ?? '';
      if (last.contains(expected)) {
        await tester.pumpAndSettle();
        return;
      }
    }
  }
  fail('Timed out waiting for $key to contain "$expected" (last: "$last")');
}

Future<void> _tapKey(WidgetTester tester, Key key) async {
  await tester.ensureVisible(find.byKey(key));
  await tester.tap(find.byKey(key));
  await tester.pumpAndSettle();
}

Future<void> _launch(WidgetTester tester) async {
  await tester.pumpWidget(UBackApp(key: UniqueKey()));
  await tester.pumpAndSettle(const Duration(seconds: 2));
}

void main() {
  IntegrationTestWidgetsFlutterBinding.ensureInitialized();

  testWidgets('Source catalog: seeded media classifies into the pinned sources', (tester) async {
    await _launch(tester);
    // 14 = 3 camera + 1 screenshot + 1 screen recording + 4 WhatsApp media
    //      + 2 WhatsApp databases + 1 WhatsApp delta + 1 recording + 1 document
    await _waitForTextContains(tester, AppTestKeys.mediaSourcesSummary, 'Selected: 14 files');

    // Per-group aggregates come from the same classifier as the backup run.
    await _waitForTextContains(tester, AppTestKeys.sourceStats('camera'), '3 files');
    await _waitForTextContains(tester, AppTestKeys.sourceStats('screenshots'), '1 file');
    await _waitForTextContains(tester, AppTestKeys.sourceStats('documents'), '1 file');
    await _waitForTextContains(tester, AppTestKeys.sourceStats('recordings'), '1 file');
    await _waitForTextContains(tester, AppTestKeys.sourceStats('whatsapp'), '7 files');

    // The WhatsApp tree is fully declared: received/sent media, DBs and deltas.
    await _tapKey(tester, AppTestKeys.sourceExpand('whatsapp'));
    expect(find.byKey(AppTestKeys.sourceExpand('whatsapp.received')), findsOneWidget);
    expect(find.byKey(AppTestKeys.sourceExpand('whatsapp.sent')), findsOneWidget);
    expect(find.byKey(AppTestKeys.sourceToggle('whatsapp.databases')), findsOneWidget);
    expect(find.byKey(AppTestKeys.sourceToggle('whatsapp.deltas')), findsOneWidget);

    // Collapse again to restore the initial UI state.
    await _tapKey(tester, AppTestKeys.sourceExpand('whatsapp'));
  });

  testWidgets('Source catalog: a leaf toggle changes the selection and restores it', (tester) async {
    await _launch(tester);
    await _waitForTextContains(tester, AppTestKeys.mediaSourcesSummary, 'Selected: 14 files');

    await _tapKey(tester, AppTestKeys.sourceExpand('whatsapp'));
    await _tapKey(tester, AppTestKeys.sourceExpand('whatsapp.received'));
    await _tapKey(tester, AppTestKeys.sourceToggle('whatsapp.received.images'));
    await _waitForTextContains(tester, AppTestKeys.mediaSourcesSummary, 'Selected: 13 files');

    await _tapKey(tester, AppTestKeys.sourceToggle('whatsapp.received.images'));
    await _waitForTextContains(tester, AppTestKeys.mediaSourcesSummary, 'Selected: 14 files');
  });

  testWidgets('Source catalog: custom folder add, save, remove and save', (tester) async {
    await _launch(tester);
    await _waitForTextContains(tester, AppTestKeys.mediaSourcesSummary, 'Selected: 14 files');

    await _tapKey(tester, AppTestKeys.openSettings);
    await tester.enterText(find.byKey(AppTestKeys.settingsCustomFolderPath), 'DJI/Media');
    await tester.enterText(find.byKey(AppTestKeys.settingsCustomFolderName), 'DJI Drone');
    await _tapKey(tester, AppTestKeys.settingsAddCustomFolder);
    expect(find.byKey(AppTestKeys.settingsRemoveCustomFolder('custom.dji-media')), findsOneWidget);
    await _tapKey(tester, AppTestKeys.settingsSave);
    await _waitForTextContains(tester, AppTestKeys.mediaSourcesSummary, 'Selected: 15 files');

    await _tapKey(tester, AppTestKeys.openSettings);
    await _tapKey(tester, AppTestKeys.settingsRemoveCustomFolder('custom.dji-media'));
    await _tapKey(tester, AppTestKeys.settingsSave);
    await _waitForTextContains(tester, AppTestKeys.mediaSourcesSummary, 'Selected: 14 files');
  });
}
