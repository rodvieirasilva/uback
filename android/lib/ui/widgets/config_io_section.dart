import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import '../../core/backup/native_bridge.dart';
import '../../core/config/app_config.dart';
import '../../core/config/config_toml.dart';
import '../../core/config/source_config_store.dart';

typedef PickConfigFileFn = Future<({String? content, String? error})?> Function();
typedef SaveConfigFileFn = Future<({bool saved, String? error})> Function({
  required String filename,
  required String content,
});
typedef ShareConfigFileFn = Future<void> Function({
  required String filename,
  required String content,
});

/// Previews or applies a source-tree bundle (TOML or JSON) in the on-device
/// `config.d`. Returns `null` when no config directory is available.
typedef SourceConfigImportFn = Future<ConfigImportPreview?> Function(
  String content, {
  String path,
});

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
  final PickConfigFileFn pickConfigFile;
  final SaveConfigFileFn saveConfigFile;
  final ShareConfigFileFn shareConfigFile;
  final SourceConfigImportFn? previewSourceConfig;
  final SourceConfigImportFn? applySourceConfig;

  /// Problems found while loading `config.d` (skipped files, missing parents).
  final List<String> sourceConfigWarnings;

  const ConfigIoSection({
    super.key,
    required this.settings,
    required this.availableSourceIds,
    this.availableGroupIds = const {},
    required this.destinationTypes,
    required this.telegramSupported,
    required this.onImport,
    this.currentSettings,
    this.pickConfigFile = MethodChannelNativeBridge.pickConfigFile,
    this.saveConfigFile = MethodChannelNativeBridge.saveConfigFile,
    this.shareConfigFile = MethodChannelNativeBridge.shareConfigFile,
    this.previewSourceConfig,
    this.applySourceConfig,
    this.sourceConfigWarnings = const [],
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
          OutlinedButton.icon(
            key: const ValueKey('config_export_save'),
            onPressed: () async {
              final res = await saveConfigFile(
                filename: 'uback-config.toml',
                content: toml,
              );
              if (!dialogCtx.mounted) return;
              if (res.error != null) {
                ScaffoldMessenger.of(context).showSnackBar(
                  SnackBar(content: Text(res.error!)),
                );
                return;
              }
              if (res.saved) {
                Navigator.pop(dialogCtx);
                ScaffoldMessenger.of(context).showSnackBar(
                  const SnackBar(content: Text('Configuration saved')),
                );
              }
            },
            icon: const Icon(Icons.save_alt, size: 18),
            label: const Text('Save file'),
          ),
          OutlinedButton.icon(
            key: const ValueKey('config_export_share'),
            onPressed: () async {
              try {
                await shareConfigFile(
                  filename: 'uback-config.toml',
                  content: toml,
                );
              } catch (e) {
                if (!context.mounted) return;
                ScaffoldMessenger.of(context).showSnackBar(
                  SnackBar(content: Text('Unable to share config: $e')),
                );
              }
            },
            icon: const Icon(Icons.share, size: 18),
            label: const Text('Share'),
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

  Future<void> _import(BuildContext context) => showDialog<void>(
        context: context,
        builder: (_) => _ImportConfigDialog(
          settings: settings,
          availableSourceIds: availableSourceIds,
          availableGroupIds: availableGroupIds,
          destinationTypes: destinationTypes,
          telegramSupported: telegramSupported,
          onImport: onImport,
          pickConfigFile: pickConfigFile,
          previewSourceConfig: previewSourceConfig,
          applySourceConfig: applySourceConfig,
        ),
      );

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
                if (sourceConfigWarnings.isNotEmpty) ...[
                  for (final warning in sourceConfigWarnings)
                    Text(
                      '• $warning',
                      style: Theme.of(context)
                          .textTheme
                          .bodySmall
                          ?.copyWith(color: cs.error),
                    ),
                  const SizedBox(height: 10),
                ],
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

/// Owns the import form state (and its text controller) for the dialog's
/// lifetime, so the controller is disposed with the route instead of while it
/// is still animating out.
class _ImportConfigDialog extends StatefulWidget {
  final AppSettings settings;
  final Set<String> availableSourceIds;
  final Set<String> availableGroupIds;
  final Set<String> destinationTypes;
  final bool telegramSupported;
  final Future<void> Function(AppSettings) onImport;
  final PickConfigFileFn pickConfigFile;
  final SourceConfigImportFn? previewSourceConfig;
  final SourceConfigImportFn? applySourceConfig;

  const _ImportConfigDialog({
    required this.settings,
    required this.availableSourceIds,
    required this.availableGroupIds,
    required this.destinationTypes,
    required this.telegramSupported,
    required this.onImport,
    required this.pickConfigFile,
    this.previewSourceConfig,
    this.applySourceConfig,
  });

  @override
  State<_ImportConfigDialog> createState() => _ImportConfigDialogState();
}

class _ImportConfigDialogState extends State<_ImportConfigDialog> {
  final TextEditingController _textCtrl = TextEditingController();
  ConfigImportResult _result = const ConfigImportResult();
  bool _attempted = false;
  String? _fileError;

  @override
  void dispose() {
    _textCtrl.dispose();
    super.dispose();
  }

  Future<void> _pickFile() async {
    final picked = await widget.pickConfigFile();
    if (!mounted || picked == null) return;
    if (picked.error != null) {
      setState(() => _fileError = picked.error);
      return;
    }
    if (picked.content != null) {
      _textCtrl.text = picked.content!;
      setState(() {
        _fileError = null;
        _attempted = false;
      });
    }
  }

  Future<void> _importSettings() async {
    final decoded = ConfigToml.decode(
      _textCtrl.text,
      current: widget.settings,
      availableSourceIds: widget.availableSourceIds,
      availableGroupIds: widget.availableGroupIds,
      telegramSupported: widget.telegramSupported,
      destinationTypes: widget.destinationTypes,
    );
    if (!decoded.ok) {
      setState(() {
        _attempted = true;
        _result = decoded;
      });
      return;
    }
    await widget.onImport(decoded.settings!);
    if (mounted) Navigator.pop(context);
  }

  Future<void> _importSourceConfig() async {
    final content = _textCtrl.text;
    final path = content.trimLeft().startsWith('{') ? 'import.json' : 'import.toml';
    final preview = await widget.previewSourceConfig!(content, path: path);
    if (!mounted) return;
    if (preview == null) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Source config is not available on this device')),
      );
      return;
    }
    if (!preview.hasChanges) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Nothing to import from this source config')),
      );
      return;
    }
    final lines = <String>[
      if (preview.addedProviders.isNotEmpty) 'Add: ${preview.addedProviders.join(', ')}',
      if (preview.updatedProviders.isNotEmpty) 'Update: ${preview.updatedProviders.join(', ')}',
      if (preview.disabledProviders.isNotEmpty) 'Disable: ${preview.disabledProviders.join(', ')}',
      if (preview.addedSettings.isNotEmpty) 'New settings: ${preview.addedSettings.join(', ')}',
      if (preview.changedSettings.isNotEmpty)
        'Changed settings: ${preview.changedSettings.join(', ')}',
      for (final warning in preview.warnings) 'Warning: $warning',
    ];
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (confirmCtx) => AlertDialog(
        title: const Text('Import source tree'),
        content: SingleChildScrollView(child: Text(lines.join('\n'))),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(confirmCtx, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            key: const ValueKey('config_import_source_confirm'),
            onPressed: () => Navigator.pop(confirmCtx, true),
            child: const Text('Apply'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    await widget.applySourceConfig!(content, path: path);
    if (!mounted) return;
    final messenger = ScaffoldMessenger.of(context);
    Navigator.pop(context);
    messenger.showSnackBar(
      const SnackBar(content: Text('Source configuration imported')),
    );
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return AlertDialog(
      title: const Text('Import configuration'),
      content: SizedBox(
        width: double.maxFinite,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              OutlinedButton.icon(
                key: const ValueKey('config_import_pick_file'),
                onPressed: _pickFile,
                icon: const Icon(Icons.folder_open, size: 18),
                label: const Text('Choose .toml file'),
              ),
              const SizedBox(height: 10),
              TextField(
                key: const ValueKey('config_import_field'),
                controller: _textCtrl,
                minLines: 8,
                maxLines: 14,
                style: const TextStyle(fontFamily: 'monospace', fontSize: 11),
                decoration: const InputDecoration(
                  labelText: 'Paste config.toml or JSON',
                  alignLabelWithHint: true,
                ),
              ),
              if (_fileError != null) ...[
                const SizedBox(height: 8),
                Text('• $_fileError', style: TextStyle(color: cs.error)),
              ],
              if (_attempted) ...[
                const SizedBox(height: 8),
                for (final error in _result.errors)
                  Text('• $error', style: TextStyle(color: cs.error)),
                for (final warning in _result.warnings)
                  Text('• $warning', style: Theme.of(context).textTheme.bodySmall),
              ],
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Cancel'),
        ),
        if (widget.previewSourceConfig != null && widget.applySourceConfig != null)
          OutlinedButton.icon(
            key: const ValueKey('config_import_source'),
            onPressed: _importSourceConfig,
            icon: const Icon(Icons.account_tree_outlined, size: 18),
            label: const Text('Import source tree'),
          ),
        FilledButton(
          key: const ValueKey('config_import_confirm'),
          onPressed: _importSettings,
          child: const Text('Import'),
        ),
      ],
    );
  }
}
