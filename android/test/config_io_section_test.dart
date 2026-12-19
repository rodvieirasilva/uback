import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uback/core/config/app_settings.dart';
import 'package:uback/core/config/compile_time_defaults.dart';
import 'package:uback/core/config/source_config_store.dart';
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

  testWidgets('export can save and share the generated TOML file', (tester) async {
    String? savedFilename;
    String? savedContent;
    String? sharedFilename;
    String? sharedContent;

    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(host: 'nas.example'),
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (_) async {},
          saveConfigFile: ({required filename, required content}) async {
            savedFilename = filename;
            savedContent = content;
            return (saved: true, error: null);
          },
          shareConfigFile: ({required filename, required content}) async {
            sharedFilename = filename;
            sharedContent = content;
          },
        ),
      ),
    );

    await tester.tap(find.text('Export TOML'));
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('config_export_share')));
    await tester.pumpAndSettle();
    expect(sharedFilename, 'uback-config.toml');
    expect(sharedContent, contains('host = "nas.example"'));

    await tester.tap(find.byKey(const ValueKey('config_export_save')));
    await tester.pumpAndSettle();
    expect(savedFilename, 'uback-config.toml');
    expect(savedContent, contains('host = "nas.example"'));
    expect(find.text('Configuration saved'), findsOneWidget);
  });

  testWidgets('import can choose a .toml file and apply its settings', (tester) async {
    AppSettings? imported;
    const sampleToml = '''
[[destinations]]
type = "smb_nas"
host = "picked.local"
port = 445
share = "backup"
base_path = "uback"
''';

    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(),
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (s) async => imported = s,
          pickConfigFile: () async => (content: sampleToml, error: null),
        ),
      ),
    );

    await tester.tap(find.text('Import TOML'));
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('config_import_pick_file')));
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('config_import_confirm')));
    await tester.pumpAndSettle();

    expect(imported?.host, 'picked.local');
  });

  testWidgets('import displays file picker error when reading fails', (tester) async {
    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(),
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (_) async {},
          pickConfigFile: () async => (content: null, error: 'Unable to read selected file.'),
        ),
      ),
    );

    await tester.tap(find.text('Import TOML'));
    await tester.pumpAndSettle();

    await tester.tap(find.byKey(const ValueKey('config_import_pick_file')));
    await tester.pumpAndSettle();

    expect(find.text('• Unable to read selected file.'), findsOneWidget);
  });

  testWidgets('source tree import previews the diff and applies the bundle', (tester) async {
    String? appliedContent;
    String? appliedPath;

    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(),
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (_) async {},
          previewSourceConfig: (content, {path = 'import.toml'}) async =>
              const ConfigImportPreview(
            patch: {},
            result: {},
            addedProviders: ['dji'],
            updatedProviders: ['camera.images'],
            disabledProviders: ['screenshots'],
            changedSettings: ['telegram'],
          ),
          applySourceConfig: (content, {path = 'import.toml'}) async {
            appliedContent = content;
            appliedPath = path;
            return const ConfigImportPreview(patch: {}, result: {});
          },
        ),
      ),
    );

    await tester.tap(find.text('Import TOML'));
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const ValueKey('config_import_field')),
      '[[sources.providers]]\nid = "dji"\n',
    );

    await tester.tap(find.byKey(const ValueKey('config_import_source')));
    await tester.pumpAndSettle();

    // Diff summary before applying.
    expect(find.textContaining('Add: dji'), findsOneWidget);
    expect(find.textContaining('Update: camera.images'), findsOneWidget);
    expect(find.textContaining('Disable: screenshots'), findsOneWidget);
    expect(find.textContaining('Changed settings: telegram'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('config_import_source_confirm')));
    await tester.pumpAndSettle();

    expect(appliedContent, contains('id = "dji"'));
    expect(appliedPath, 'import.toml');
    expect(find.text('Source configuration imported'), findsOneWidget);
  });

  testWidgets('source tree import detects JSON content and reports no changes', (tester) async {
    String? appliedPath;

    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(),
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (_) async {},
          previewSourceConfig: (content, {path = 'import.toml'}) async =>
              const ConfigImportPreview(patch: {}, result: {}),
          applySourceConfig: (content, {path = 'import.toml'}) async {
            appliedPath = path;
            return const ConfigImportPreview(patch: {}, result: {});
          },
        ),
      ),
    );

    await tester.tap(find.text('Import TOML'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byKey(const ValueKey('config_import_field')), '{"sources": {}}');

    await tester.tap(find.byKey(const ValueKey('config_import_source')));
    await tester.pumpAndSettle();

    expect(find.text('Nothing to import from this source config'), findsOneWidget);
    expect(appliedPath, isNull);
  });

  testWidgets('source tree import button is hidden without callbacks', (tester) async {
    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(),
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (_) async {},
        ),
      ),
    );

    await tester.tap(find.text('Import TOML'));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('config_import_source')), findsNothing);
  });

  testWidgets('source config warnings are shown', (tester) async {
    await tester.pumpWidget(
      host(
        ConfigIoSection(
          settings: settings(),
          availableSourceIds: const {},
          destinationTypes: const {'smb_nas'},
          telegramSupported: false,
          onImport: (_) async {},
          sourceConfigWarnings: const [
            '10-broken.toml: skipped: expected key = value',
            '<tree>: provider "x" has a parent cycle',
          ],
        ),
      ),
    );

    expect(find.textContaining('10-broken.toml'), findsOneWidget);
    expect(find.textContaining('parent cycle'), findsOneWidget);
  });
}
