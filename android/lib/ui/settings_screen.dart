import 'package:material_ui/material_ui.dart';

import '../core/backup/backup_controller.dart';
import '../core/backup/native_bridge.dart';
import '../core/backup/telegram_connect_flow.dart';
import '../core/config/app_config.dart';
import '../core/config/retention_settings.dart';
import '../core/config/schedule_settings.dart';
import '../core/config/smb_destination_config.dart';
import '../core/testing/test_keys.dart';
import '../core/utils/path_sanitizer.dart';
import 'widgets/adaptive_layout.dart';
import 'widgets/automation_section.dart';
import 'widgets/connection_banner.dart';
import 'widgets/config_io_section.dart';
import 'widgets/connectors_section.dart';
import 'widgets/custom_folders_section.dart';
import 'widgets/destinations_section.dart';
import 'widgets/retention_section.dart';
import 'widgets/selections_section.dart';
import 'widgets/settings_components.dart';
import 'widgets/settings_sources_section.dart';

class SettingsScreen extends StatefulWidget {
  final BackupController controller;

  const SettingsScreen({super.key, required this.controller});

  @override
  State<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<SettingsScreen> {
  late final TextEditingController _hostCtrl;
  late final TextEditingController _portCtrl;
  late final TextEditingController _shareCtrl;
  late final TextEditingController _basePathCtrl;
  late final TextEditingController _usernameCtrl;
  late final TextEditingController _passwordCtrl;
  late final TextEditingController _domainCtrl;
  late final TextEditingController _whatsappKeyCtrl;
  late final TextEditingController _telegramApiIdCtrl;
  late final TextEditingController _telegramApiHashCtrl;
  late final TextEditingController _telegramPhoneCtrl;
  late final TextEditingController _telegramPasswordCtrl;
  late final TextEditingController _deviceOverrideCtrl;
  late final TextEditingController _homeSsidCtrl;

  late String _destinationType;
  bool _primaryDestinationEnabled = true;
  bool _smbParallelEnabled = false;
  List<SmbDestinationConfig> _extraDestinations = const [];
  String _telegramAuthState = 'uninitialized';
  ScheduleSettings _schedule = const ScheduleSettings();
  RetentionSettings _retention = const RetentionSettings();
  String _scheduleStatus = '';
  bool _scheduleRunBusy = false;

  @override
  void initState() {
    super.initState();
    final s = widget.controller.settings;
    _destinationType = s.destinationType;
    _hostCtrl = TextEditingController(text: s.host);
    _portCtrl = TextEditingController(text: s.port.toString());
    _shareCtrl = TextEditingController(text: s.share);
    _basePathCtrl = TextEditingController(text: s.basePath);
    _usernameCtrl = TextEditingController(text: s.username);
    _passwordCtrl = TextEditingController(text: s.password);
    _domainCtrl = TextEditingController(text: s.domain);
    _whatsappKeyCtrl = TextEditingController(text: s.whatsappKey);
    _telegramApiIdCtrl = TextEditingController(text: s.telegramApiId);
    _telegramApiHashCtrl = TextEditingController(text: s.telegramApiHash);
    _telegramPhoneCtrl = TextEditingController(text: s.telegramPhone);
    _telegramPasswordCtrl = TextEditingController(text: s.telegramPassword);
    _primaryDestinationEnabled = s.primaryDestinationEnabled;
    _smbParallelEnabled = s.smbParallelEnabled;
    _extraDestinations = List<SmbDestinationConfig>.of(s.extraDestinations);
    _deviceOverrideCtrl = TextEditingController(text: s.deviceFolderOverride);
    _schedule = s.schedule;
    _homeSsidCtrl = TextEditingController(text: s.schedule.homeSsid);
    _retention = s.retention;
    _refreshScheduleStatus();
  }

  @override
  void dispose() {
    _hostCtrl.dispose();
    _portCtrl.dispose();
    _shareCtrl.dispose();
    _basePathCtrl.dispose();
    _usernameCtrl.dispose();
    _passwordCtrl.dispose();
    _domainCtrl.dispose();
    _whatsappKeyCtrl.dispose();
    _telegramApiIdCtrl.dispose();
    _telegramApiHashCtrl.dispose();
    _telegramPhoneCtrl.dispose();
    _telegramPasswordCtrl.dispose();
    _deviceOverrideCtrl.dispose();
    _homeSsidCtrl.dispose();
    super.dispose();
  }

  AppSettings _collectSettings() => widget.controller.settings.copyWith(
        destinationType: _destinationType,
        host: _hostCtrl.text.trim(),
        port: int.tryParse(_portCtrl.text.trim()) ?? 445,
        share: _shareCtrl.text.trim(),
        basePath: _basePathCtrl.text.trim(),
        username: _usernameCtrl.text.trim(),
        password: _passwordCtrl.text,
        domain: _domainCtrl.text.trim(),
        whatsappKey: _whatsappKeyCtrl.text.trim(),
        telegramApiId: _telegramApiIdCtrl.text.trim(),
        telegramApiHash: _telegramApiHashCtrl.text.trim(),
        telegramPhone: _telegramPhoneCtrl.text.trim(),
        telegramPassword: _telegramPasswordCtrl.text,
        primaryDestinationEnabled: _primaryDestinationEnabled,
        smbParallelEnabled: _smbParallelEnabled,
        extraDestinations: List<SmbDestinationConfig>.unmodifiable(_extraDestinations),
        deviceFolderOverride: _deviceOverrideCtrl.text.trim(),
        schedule: _schedule.copyWith(homeSsid: _homeSsidCtrl.text.trim()),
        retention: _retention,
      );

  void _applySettings(AppSettings s) {
    setState(() => _destinationType = s.destinationType);
    _hostCtrl.text = s.host;
    _portCtrl.text = s.port.toString();
    _shareCtrl.text = s.share;
    _basePathCtrl.text = s.basePath;
    _usernameCtrl.text = s.username;
    _passwordCtrl.text = s.password;
    _domainCtrl.text = s.domain;
    _whatsappKeyCtrl.text = s.whatsappKey;
    _telegramApiIdCtrl.text = s.telegramApiId;
    _telegramApiHashCtrl.text = s.telegramApiHash;
    _telegramPhoneCtrl.text = s.telegramPhone;
    _telegramPasswordCtrl.text = s.telegramPassword;
    setState(() {
      _primaryDestinationEnabled = s.primaryDestinationEnabled;
      _smbParallelEnabled = s.smbParallelEnabled;
      _extraDestinations = List<SmbDestinationConfig>.of(s.extraDestinations);
    });
    _deviceOverrideCtrl.text = s.deviceFolderOverride;
    setState(() {
      _schedule = s.schedule;
      _homeSsidCtrl.text = s.schedule.homeSsid;
      _retention = s.retention;
    });
    _refreshScheduleStatus();
  }

  Future<void> _refreshScheduleStatus() async {
    final status = await widget.controller.loadScheduleStatus();
    if (!mounted) return;
    setState(() => _scheduleStatus = _scheduleStatusLabel(status));
  }

  String _scheduleStatusLabel(Map<String, Object?> status) {
    if (status['running'] == true) return 'Backup running now';
    if (status['enabled'] != true) {
      // The TOML may enable the schedule while the native side has nothing yet.
      return _schedule.enabled ? 'Press SAVE to activate the schedule' : 'Automation not scheduled';
    }
    final next = (status['nextRunAtMs'] as num?)?.toInt() ?? 0;
    if (next > 0) {
      final at = DateTime.fromMillisecondsSinceEpoch(next);
      final hh = at.hour.toString().padLeft(2, '0');
      final mm = at.minute.toString().padLeft(2, '0');
      return 'Next run ~$hh:$mm';
    }
    return 'Waiting for Wi-Fi / battery';
  }

  Future<void> _runScheduleNow(BackupSchedule entry) async {
    setState(() => _scheduleRunBusy = true);
    final ok = await widget.controller.runScheduleNow(scheduleId: entry.id);
    if (!mounted) return;
    setState(() => _scheduleRunBusy = false);
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(ok ? 'Scheduled run queued' : 'Automation bridge unavailable')),
    );
    await _refreshScheduleStatus();
  }

  Future<void> _save() async {
    if (_homeSsidCtrl.text.trim().isNotEmpty) {
      final granted = await widget.controller.requestHomeNetworkPermission();
      if (!granted && mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('Location permission is needed to read the Wi-Fi SSID at run time'),
          ),
        );
      }
    }
    await widget.controller.saveSettings(_collectSettings());
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Settings saved')));
    Navigator.of(context).pop();
  }

  Future<void> _resetDefaults() async {
    final defaults = await widget.controller.resetSettingsToDefaults();
    _applySettings(defaults);
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('Restored compile-time defaults')),
    );
  }

  Future<void> _showTelegramConnectDialog() async {
    final result = await TelegramConnectFlow.run(
      apiId: int.tryParse(_telegramApiIdCtrl.text.trim()) ?? 0,
      apiHash: _telegramApiHashCtrl.text.trim(),
      phone: _telegramPhoneCtrl.text.trim(),
      password: _telegramPasswordCtrl.text,
      getAuthState: MethodChannelNativeBridge.telegramGetAuthState,
      sendPhone: MethodChannelNativeBridge.telegramSendPhone,
      sendCode: MethodChannelNativeBridge.telegramSendCode,
      sendPassword: MethodChannelNativeBridge.telegramSendPassword,
      promptOtpCode: (err) async {
        if (!mounted) return null;
        return showDialog<String>(
          context: context,
          builder: (_) => _TelegramOtpDialog(errorMessage: err),
        );
      },
    );
    if (!mounted) return;
    setState(() => _telegramAuthState = result.state);
    if (result.message != null && result.message!.isNotEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(result.message!)));
    }
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: widget.controller,
      builder: (context, _) {
        final ctrl = widget.controller;
        final autoDevice = PathSanitizer.sanitizeDeviceName(ctrl.detectedDeviceName);

        return Scaffold(
          appBar: AppBar(
            title: const Text('Settings'),
            actions: [
              withTestId(
                AppTestKeys.settingsSaveId,
                child: TextButton(
                  key: AppTestKeys.settingsSave,
                  onPressed: _save,
                  child: const Text('SAVE'),
                ),
              ),
            ],
          ),
          body: AdaptiveTwoPaneLayout(
            portraitBuilder: (ctx) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ..._buildDestinationAndConnection(ctx, ctrl, autoDevice),
                const SizedBox(height: 24),
                ..._buildCustomFoldersAndPermissions(ctx, ctrl),
              ],
            ),
            leftPaneBuilder: (ctx) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: _buildDestinationAndConnection(ctx, ctrl, autoDevice),
            ),
            rightPaneBuilder: (ctx) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: _buildCustomFoldersAndPermissions(ctx, ctrl),
            ),
          ),
        );
      },
    );
  }

  List<Widget> _buildDestinationAndConnection(
    BuildContext context,
    BackupController ctrl,
    String autoDevice,
  ) =>
      [
        const SettingsSectionHeader(title: 'DEVICE'),
        const SizedBox(height: 10),
        withTestId(
          AppTestKeys.settingsDeviceOverrideId,
          child: TextField(
            key: AppTestKeys.settingsDeviceOverride,
            controller: _deviceOverrideCtrl,
            decoration: InputDecoration(
              labelText: 'Device Folder Override (optional)',
              helperText: 'Auto-detected: "${ctrl.detectedDeviceName}" -> $autoDevice',
            ),
          ),
        ),
        const SettingsSectionDivider(),
        const SettingsSectionHeader(title: 'DESTINATIONS'),
        const SizedBox(height: 10),
        DestinationFormCard(
          destinationType: _destinationType,
          availableDestinations: ctrl.availableDestinations,
          onDestinationTypeChanged: (val) => setState(() => _destinationType = val),
          enabled: _primaryDestinationEnabled,
          onEnabledChanged: (val) => setState(() => _primaryDestinationEnabled = val),
          parallelEnabled: _smbParallelEnabled,
          onParallelEnabledChanged: (val) => setState(() => _smbParallelEnabled = val),
          hostCtrl: _hostCtrl,
          portCtrl: _portCtrl,
          shareCtrl: _shareCtrl,
          basePathCtrl: _basePathCtrl,
          usernameCtrl: _usernameCtrl,
          passwordCtrl: _passwordCtrl,
          domainCtrl: _domainCtrl,
          testingConnection: ctrl.testingConnection,
          onTestConnection: () => ctrl.testConnection(_collectSettings()),
        ),
        if (ctrl.connectionResult != null) ...[
          const SizedBox(height: 10),
          ConnectionBanner(result: ctrl.connectionResult!),
        ],
        const SizedBox(height: 12),
        ExtraDestinationsSection(
          destinations: _extraDestinations,
          onChanged: (updated) => setState(() => _extraDestinations = updated),
          onTest: (dest) => ctrl.testConnection(dest.toAppSettings(_collectSettings())),
        ),
        const SettingsSectionDivider(),
        ConnectorsSection(
          whatsappKeyCtrl: _whatsappKeyCtrl,
          onTestWhatsapp: () async {
            final res = await MethodChannelNativeBridge.testWhatsApp(_whatsappKeyCtrl.text.trim());
            if (!context.mounted) return;
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(content: Text(res['message']?.toString() ?? 'WhatsApp test complete')),
            );
          },
          telegramApiIdCtrl: _telegramApiIdCtrl,
          telegramApiHashCtrl: _telegramApiHashCtrl,
          telegramPhoneCtrl: _telegramPhoneCtrl,
          telegramPasswordCtrl: _telegramPasswordCtrl,
          telegramAuthState: _telegramAuthState,
          onConnectTelegram: _showTelegramConnectDialog,
          onTestTelegram: () async {
            final apiId = int.tryParse(_telegramApiIdCtrl.text.trim()) ?? 0;
            final apiHash = _telegramApiHashCtrl.text.trim();
            final res = await MethodChannelNativeBridge.telegramGetAuthState(apiId, apiHash);
            if (!context.mounted) return;
            final st = res['state'] ?? 'uninitialized';
            setState(() => _telegramAuthState = st);
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(
                content: Text(
                  'Telegram status: $st${res['error'] != null ? ' (${res['error']})' : ''}',
                ),
              ),
            );
          },
          onDisconnectTelegram: () async {
            final res = await MethodChannelNativeBridge.telegramLogout();
            if (mounted) {
              setState(() => _telegramAuthState = res['state'] ?? 'uninitialized');
            }
          },
        ),
        const SizedBox(height: 16),
        Align(
          alignment: Alignment.centerRight,
          child: withTestId(
            AppTestKeys.settingsResetDefaultsId,
            child: OutlinedButton(
              key: AppTestKeys.settingsResetDefaults,
              onPressed: _resetDefaults,
              child: const Text('Reset Defaults', maxLines: 1, overflow: TextOverflow.ellipsis),
            ),
          ),
        ),
      ];

  List<Widget> _buildCustomFoldersAndPermissions(
    BuildContext context,
    BackupController ctrl,
  ) =>
      [
        const SettingsSectionDivider(),
        CustomFoldersSection(
          folders: ctrl.settings.customFolders,
          onBrowse: ctrl.pickCustomFolder,
          onAdd: (path, name) => ctrl.addCustomFolder(relativePath: path, displayName: name),
          onRemove: ctrl.removeCustomFolder,
        ),
        const SettingsSectionDivider(),
        AutomationSection(
          schedule: _schedule,
          onChanged: (value) => setState(() => _schedule = value),
          homeSsidCtrl: _homeSsidCtrl,
          savedSelections: ctrl.savedSelections,
          statusText: _scheduleStatus,
          runNowBusy: _scheduleRunBusy,
          onRunNowFor: _schedule.enabled ? _runScheduleNow : null,
          // [rclone] enabled means the schedule is TOML-managed: read-only here.
          readOnly: _schedule.rcloneEnabled,
        ),
        const SettingsSectionDivider(),
        SelectionsSection(
          selections: ctrl.savedSelections,
          activeSelectionId: ctrl.settings.activeSelectionId,
          onCreate: (name) => ctrl.saveCurrentSelection(name),
          onApply: ctrl.applySavedSelection,
          onDelete: ctrl.removeSavedSelection,
        ),
        const SettingsSectionDivider(),
        RetentionSection(
          retention: _retention,
          onChanged: (value) => setState(() => _retention = value),
        ),
        const SettingsSectionDivider(),
        SettingsPermissionsSection(
          hasAllFiles: ctrl.permissions.hasAllFiles,
          onOpenAllFilesAccess: ctrl.openAllFilesAccessSettings,
        ),
        // Last option: export/import reads the saved settings - the form warns
        // when something changed and was not saved yet.
        const SettingsSectionDivider(),
        ConfigIoSection(
          settings: ctrl.settings,
          currentSettings: _collectSettings,
          availableSourceIds: ctrl.mediaSources.expand((s) => s.leafIds).toSet(),
          availableGroupIds: ctrl.groupLeaves.keys.toSet(),
          destinationTypes: ctrl.availableDestinations.map((d) => d.id).toSet(),
          telegramSupported: CompileTimeDefaults.enableTelegram,
          previewSourceConfig: ctrl.previewSourceConfigImport,
          applySourceConfig: ctrl.applySourceConfigImport,
          sourceConfigWarnings: ctrl.sourceConfigWarnings,
          onImport: (settings) async {
            await ctrl.saveSettings(settings);
            if (!context.mounted) return;
            ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(content: Text('Configuration imported')),
            );
          },
        ),
        const SizedBox(height: 20),
        Center(
          child: Text(
            ctrl.appVersionLabel,
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.bodySmall?.copyWith(
                  color: Theme.of(context).colorScheme.onSurfaceVariant,
                ),
          ),
        ),
      ];
}

class _TelegramOtpDialog extends StatefulWidget {
  final String? errorMessage;

  const _TelegramOtpDialog({this.errorMessage});

  @override
  State<_TelegramOtpDialog> createState() => _TelegramOtpDialogState();
}

class _TelegramOtpDialogState extends State<_TelegramOtpDialog> {
  final _codeCtrl = TextEditingController();

  @override
  void dispose() {
    _codeCtrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final err = widget.errorMessage;
    return AlertDialog(
      title: const Text('Connect Telegram'),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (err != null && err.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Text(err, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ),
          TextField(
            controller: _codeCtrl,
            keyboardType: TextInputType.number,
            decoration: const InputDecoration(labelText: 'Telegram OTP Code'),
          ),
        ],
      ),
      actions: [
        TextButton(onPressed: () => Navigator.pop(context), child: const Text('Cancel')),
        FilledButton(
          onPressed: () => Navigator.pop(context, _codeCtrl.text.trim()),
          child: const Text('Submit'),
        ),
      ],
    );
  }
}
