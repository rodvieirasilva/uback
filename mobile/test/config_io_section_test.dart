import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uback/core/config/app_settings.dart';
import 'package:uback/core/config/compile_time_defaults.dart';
import 'package:uback/ui/widgets/config_io_section.dart';

void main() {
  AppSettings settings({String host = 'nas.local'}) =>
      CompileTimeDefaults.toSettings().copyWith(host: host);

  Widget host(Widget child) => MaterialApp(home: Scaffold(body: child));

  testWidgets('export warns when unsaved changes exist and does not open the TOML', (tester) async {
    var current = settings();
    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(),
          currentSettings: () => current,
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (_) async {},
        ),
      ),
    );

    await tester.tap(find.text('Export TOML'));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('config_export_text')), findsOneWidget);
    await tester.tap(find.text('Close'));
    await tester.pumpAndSettle();

    current = settings(host: 'changed.local');
    await tester.tap(find.text('Export TOML'));
    await tester.pump();
    expect(
      find.text('You have unsaved changes - press SAVE first to include them in the export'),
      findsOneWidget,
    );
    expect(find.byKey(const ValueKey('config_export_text')), findsNothing);
  });
}
