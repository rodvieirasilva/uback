import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/config/app_config.dart';
import '../../core/config/config_toml.dart';

/// Export the runtime configuration as TOML, or import a `config.toml`.
class ConfigIoSection extends StatelessWidget {
  final AppSettings settings;
  final Set<String> availableSourceIds;
  final Set<String> availableGroupIds;
  final Set<String> destinationTypes;
  final bool telegramSupported;
  final Future<void> Function(AppSettings) onImport;

  /// Current (possibly unsaved) settings from the form; export warns when they
  /// differ from [settings] so a stale TOML is never exported by accident.
  final AppSettings Function()? currentSettings;

  const ConfigIoSection({
    super.key,
    required this.settings,
    required this.availableSourceIds,
    this.availableGroupIds = const {},
    required this.destinationTypes,
    required this.telegramSupported,
    required this.onImport,
    this.currentSettings,
  });

  Future<void> _export(BuildContext context) async {
    final draft = currentSettings?.call();
    if (draft != null && ConfigToml.encode(draft) != ConfigToml.encode(settings)) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('You have unsaved changes - press SAVE first to include them in the export'),
        ),
      );
      return;
    }
    final toml = ConfigToml.encode(settings);
    await showDialog<void>(
      context: context,
      builder: (dialogCtx) => AlertDialog(
        title: const Text('Export configuration'),
        content: SizedBox(
          width: double.maxFinite,
          height: 380,
          child: SingleChildScrollView(
            child: SelectableText(
              toml,
              key: const ValueKey('config_export_text'),
              style: const TextStyle(fontFamily: 'monospace', fontSize: 11),
            ),
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogCtx),
            child: const Text('Close'),
          ),
          FilledButton.icon(
            onPressed: () async {
              await Clipboard.setData(ClipboardData(text: toml));
              if (dialogCtx.mounted) Navigator.pop(dialogCtx);
            },
            icon: const Icon(Icons.copy_all, size: 18),
            label: const Text('Copy TOML'),
          ),
        ],
      ),
    );
  }

  Future<void> _import(BuildContext context) async {
    final textCtrl = TextEditingController();
    var result = const ConfigImportResult();
    var attempted = false;
    await showDialog<void>(
      context: context,
      builder: (dialogCtx) => StatefulBuilder(
        builder: (dialogCtx, setState) => AlertDialog(
          title: const Text('Import configuration'),
          content: SizedBox(
            width: double.maxFinite,
            child: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  TextField(
                    key: const ValueKey('config_import_field'),
                    controller: textCtrl,
                    minLines: 8,
                    maxLines: 14,
                    style: const TextStyle(fontFamily: 'monospace', fontSize: 11),
                    decoration: const InputDecoration(
                      labelText: 'Paste config.toml',
                      alignLabelWithHint: true,
                    ),
                  ),
                  if (attempted) ...[
                    const SizedBox(height: 8),
                    for (final error in result.errors)
                      Text(
                        '• $error',
                        style: TextStyle(color: Theme.of(dialogCtx).colorScheme.error),
                      ),
                    for (final warning in result.warnings)
                      Text(
                        '• $warning',
                        style: Theme.of(dialogCtx).textTheme.bodySmall,
                      ),
                  ],
                ],
              ),
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogCtx),
              child: const Text('Cancel'),
            ),
            FilledButton(
              key: const ValueKey('config_import_confirm'),
              onPressed: () async {
                final decoded = ConfigToml.decode(
                  textCtrl.text,
                  current: settings,
                  availableSourceIds: availableSourceIds,
                  availableGroupIds: availableGroupIds,
                  telegramSupported: telegramSupported,
                  destinationTypes: destinationTypes,
                );
                if (!decoded.ok) {
                  setState(() {
                    attempted = true;
                    result = decoded;
                  });
                  return;
                }
                await onImport(decoded.settings!);
                if (dialogCtx.mounted) Navigator.pop(dialogCtx);
              },
              child: const Text('Import'),
            ),
          ],
        ),
      ),
    );
    textCtrl.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          'CONFIGURATION',
          style: Theme.of(context).textTheme.labelMedium?.copyWith(
                color: cs.primary,
                letterSpacing: 1.1,
              ),
        ),
        const SizedBox(height: 8),
        Card(
          child: Padding(
            padding: const EdgeInsets.all(12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  'Export these settings as TOML (credentials included) or import a '
                  'config.toml. The [sources] tree is build-time only and is ignored on import.',
                  style: Theme.of(context)
                      .textTheme
                      .bodySmall
                      ?.copyWith(color: cs.onSurfaceVariant),
                ),
                const SizedBox(height: 10),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    OutlinedButton.icon(
                      key: const ValueKey('settings_export_config'),
                      onPressed: () => _export(context),
                      icon: const Icon(Icons.upload_file, size: 18),
                      label: const Text('Export TOML'),
                    ),
                    OutlinedButton.icon(
                      key: const ValueKey('settings_import_config'),
                      onPressed: () => _import(context),
                      icon: const Icon(Icons.download_outlined, size: 18),
                      label: const Text('Import TOML'),
                    ),
                  ],
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}
