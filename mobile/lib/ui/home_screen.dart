import 'package:material_ui/material_ui.dart';

import '../core/backup/backup_controller.dart';
import '../core/backup/media_exporter.dart';
import '../core/testing/test_keys.dart';
import '../l10n/l10n.dart';
import '../core/utils/path_sanitizer.dart';
import 'settings_screen.dart';
import 'widgets/adaptive_layout.dart';
import 'widgets/batch_limit_selector.dart';
import 'widgets/connection_banner.dart';
import 'widgets/error_log_sheet.dart';
import 'widgets/media_sources_card.dart';
import 'widgets/mode_selector.dart';
import 'widgets/permissions_card.dart';
import 'widgets/progress_dashboard.dart';

class HomeScreen extends StatefulWidget {
  final BackupController controller;

  const HomeScreen({super.key, required this.controller});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> with WidgetsBindingObserver {
  late final TextEditingController _limitCtrl;
  final FocusNode _limitFocusNode = FocusNode();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _limitCtrl = TextEditingController(text: widget.controller.limitValue.toString());
    widget.controller.addListener(_syncLimitText);
  }

  void _syncLimitText() {
    final target = widget.controller.limitValue.toString();
    if (_limitCtrl.text != target && !_limitFocusNode.hasFocus) {
      _limitCtrl.text = target;
    }
  }

  @override
  void dispose() {
    widget.controller.removeListener(_syncLimitText);
    WidgetsBinding.instance.removeObserver(this);
    _limitCtrl.dispose();
    _limitFocusNode.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      widget.controller.onAppResumed();
    }
  }

  void _openSettings() {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => SettingsScreen(controller: widget.controller),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: widget.controller,
      builder: (context, _) {
        final ctrl = widget.controller;
        final isRunning = ctrl.progress.isActive;
        final cs = Theme.of(context).colorScheme;

        return Scaffold(
          appBar: AppBar(
            title: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                withTestId(
                  AppTestKeys.appLogoId,
                  child: Image.asset(
                    'assets/icon/uback_logo.png',
                    key: AppTestKeys.appLogo,
                    width: 28,
                    height: 28,
                  ),
                ),
                const SizedBox(width: 10),
                const Flexible(
                  child: Text('UBack', overflow: TextOverflow.ellipsis),
                ),
              ],
            ),
            actions: [
              withTestId(
                AppTestKeys.testConnectionId,
                child: IconButton(
                  key: AppTestKeys.testConnection,
                  tooltip: 'Test Connection',
                  onPressed: ctrl.testingConnection || isRunning ? null : () => ctrl.testConnection(),
                  icon: ctrl.testingConnection
                      ? const SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.wifi_tethering),
                ),
              ),
              withTestId(
                AppTestKeys.openSettingsId,
                child: IconButton(
                  key: AppTestKeys.openSettings,
                  tooltip: 'Settings',
                  onPressed: isRunning ? null : _openSettings,
                  icon: const Icon(Icons.settings),
                ),
              ),
            ],
          ),
          body: AdaptiveTwoPaneLayout(
            portraitBuilder: (_) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ..._buildBanners(ctrl),
                ModeSelector(
                  selectedMode: ctrl.mode,
                  enabled: !isRunning,
                  onSelect: ctrl.setMode,
                ),
                const SizedBox(height: 12),
                _buildSelectionBar(ctrl, isRunning),
                const SizedBox(height: 12),
                _buildSourcesCard(ctrl, isRunning),
                const SizedBox(height: 16),
                ..._buildControlsAndProgress(context, ctrl, isRunning, cs),
              ],
            ),
            leftPaneBuilder: (_) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ..._buildBanners(ctrl),
                ModeSelector(
                  selectedMode: ctrl.mode,
                  enabled: !isRunning,
                  onSelect: ctrl.setMode,
                ),
                const SizedBox(height: 12),
                _buildSelectionBar(ctrl, isRunning),
                const SizedBox(height: 12),
                ..._buildControlsAndProgress(context, ctrl, isRunning, cs),
              ],
            ),
            rightPaneBuilder: (_) => _buildSourcesCard(ctrl, isRunning),
          ),
        );
      },
    );
  }

  List<Widget> _buildBanners(BackupController ctrl) => [
        if (ctrl.connectionResult != null) ...[
          ConnectionBanner(result: ctrl.connectionResult!),
          const SizedBox(height: 12),
        ],
        if (ctrl.initialized)
          PermissionsAlertCard(
            permissions: ctrl.permissions,
            mode: ctrl.mode,
            onGrantMedia: ctrl.requestMediaPermissions,
            onGrantAllFiles: ctrl.openAllFilesAccessSettings,
          ),
      ];

  Widget _buildSourcesCard(BackupController ctrl, bool isRunning) => MediaSourcesCard(
        sources: ctrl.mediaSources,
        enabledSourceIds: ctrl.settings.enabledSourceIds,
        sectionExpanded: ctrl.mediaSourcesExpanded,
        expandedNodeIds: ctrl.expandedSourceGroupIds,
        stats: ctrl.sourceStats,
        estimating: ctrl.estimatingStats,
        hasEstimated: ctrl.hasEstimatedStats,
        selectedFiles: ctrl.selectedFileCount,
        selectedBytes: ctrl.selectedTotalBytes,
        enabled: !isRunning && !ctrl.isSelectionLocked,
        selectionLocked: ctrl.isSelectionLocked,
        onSectionExpandedChanged: ctrl.setMediaSourcesExpanded,
        onToggleNodeExpanded: ctrl.toggleSourceGroupExpanded,
        onToggle: ctrl.toggleSourceNode,
        onRefreshEstimate: ctrl.refreshSourceStats,
      );

  Widget _buildSelectionBar(BackupController ctrl, bool isRunning) {
    final l10n = context.l10n;
    final active = ctrl.activeSelection;
    return Row(
      children: [
        Expanded(
          child: OutlinedButton.icon(
            key: AppTestKeys.savedSelectionButton,
            onPressed: isRunning ? null : () => _showSelectionsSheet(ctrl),
            icon: Icon(
              active != null ? Icons.lock_outline : Icons.bookmark_border,
              size: 18,
            ),
            label: Text(
              active?.name ?? l10n.selections,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
          ),
        ),
        if (active != null) ...[
          const SizedBox(width: 8),
          IconButton(
            tooltip: l10n.unlockMediaSources,
            onPressed: isRunning ? null : ctrl.clearActiveSelection,
            icon: const Icon(Icons.lock_open),
          ),
        ],
      ],
    );
  }

  Future<void> _showSelectionsSheet(BackupController ctrl) async {
    await showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      builder: (sheetCtx) => AnimatedBuilder(
        animation: ctrl,
        builder: (context, _) {
          final l10n = context.l10n;
          return ListView(
          shrinkWrap: true,
          children: [
            ListTile(
              leading: const Icon(Icons.tune),
              title: Text(l10n.manualSelection),
              subtitle: Text(l10n.manualSelectionSubtitle),
              trailing: ctrl.activeSelection == null ? const Icon(Icons.check) : null,
              onTap: () {
                ctrl.clearActiveSelection();
                Navigator.pop(sheetCtx);
              },
            ),
            for (final selection in ctrl.savedSelections)
              ListTile(
                key: AppTestKeys.savedSelectionEntry(selection.id),
                leading: const Icon(Icons.bookmark_outline),
                title: Text(
                  selection.name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                subtitle: Text(l10n.savedSelectionSourceCount(selection.sourceIds.length)),
                trailing: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (ctrl.activeSelection?.id == selection.id) const Icon(Icons.check),
                    IconButton(
                      key: AppTestKeys.savedSelectionDelete(selection.id),
                      tooltip: l10n.deleteSelection,
                      icon: const Icon(Icons.delete_outline),
                      onPressed: () => ctrl.removeSavedSelection(selection.id),
                    ),
                  ],
                ),
                onTap: () {
                  ctrl.applySavedSelection(selection.id);
                  Navigator.pop(sheetCtx);
                },
              ),
            if (ctrl.savedSelections.isEmpty)
              ListTile(
                leading: const Icon(Icons.info_outline),
                title: Text(l10n.noSavedSelections),
                subtitle: Text(l10n.saveSelectionHint),
              ),
          ],
        );
        },
      ),
    );
  }

  Future<void> _promptSaveSelection(BackupController ctrl) async {
    final l10n = context.l10n;
    final nameCtrl = TextEditingController(text: ctrl.activeSelection?.name ?? '');
    final name = await showDialog<String>(
      context: context,
      builder: (dialogCtx) => AlertDialog(
        title: Text(l10n.saveSelectionTitle),
        content: TextField(
          controller: nameCtrl,
          autofocus: true,
          decoration: InputDecoration(
            labelText: l10n.selectionNameLabel,
            hintText: l10n.selectionNameHint,
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogCtx),
            child: Text(l10n.cancel),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(dialogCtx, nameCtrl.text.trim()),
            child: Text(l10n.save),
          ),
        ],
      ),
    );
    nameCtrl.dispose();
    if (name == null || name.isEmpty) return;
    await ctrl.saveCurrentSelection(name);
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(l10n.savedSelectionSnack(name))),
    );
  }

  List<Widget> _buildControlsAndProgress(
    BuildContext context,
    BackupController ctrl,
    bool isRunning,
    ColorScheme cs,
  ) =>
      [
        BatchLimitSelector(
          limitType: ctrl.limitType,
          valueController: _limitCtrl,
          focusNode: _limitFocusNode,
          enabled: !isRunning,
          onSelectType: (type) {
            ctrl.setLimitType(type);
            _limitCtrl.text = ctrl.limitValue.toString();
          },
          onChangeValue: ctrl.setLimitValue,
        ),
        const SizedBox(height: 18),
        _PrimaryActionButton(
          runState: ctrl.progress.state,
          mode: ctrl.mode,
          canContinue: ctrl.canContinueFromStopped,
          resumableFiles: ctrl.resumableFileCount,
          resumableBytes: ctrl.resumableTotalBytes,
          onStart: ctrl.startBackup,
          onContinue: ctrl.continueBackup,
          onPause: ctrl.pauseBackup,
          onResume: ctrl.resumeBackup,
          onStop: ctrl.stopBackup,
        ),
        const SizedBox(height: 6),
        Center(
          child: TextButton.icon(
            key: AppTestKeys.saveSelectionButton,
            onPressed: isRunning ? null : () => _promptSaveSelection(ctrl),
            icon: const Icon(Icons.bookmark_add_outlined, size: 18),
            label: Text(
              ctrl.activeSelection != null
                  ? context.l10n.updateSelection
                  : context.l10n.saveSelection,
            ),
          ),
        ),
        if (ctrl.statusMessage != null) ...[
          const SizedBox(height: 10),
          Text(
            ctrl.statusMessage!,
            style: TextStyle(color: cs.error, fontSize: 13),
          ),
        ],
        const SizedBox(height: 18),
        ProgressDashboard(
          progress: ctrl.progress,
          onViewErrors: () => showErrorLogSheet(context, ctrl.progress.errors),
          onRetryErrors: ctrl.canRetryErrors ? ctrl.retryErrors : null,
        ),
        const SizedBox(height: 16),
        Center(
          child: withTestId(
            AppTestKeys.appVersionId,
            child: Text(
              ctrl.appVersionLabel,
              key: AppTestKeys.appVersion,
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.bodySmall?.copyWith(
                    color: cs.onSurfaceVariant,
                  ),
            ),
          ),
        ),
      ];
}

class _PrimaryActionButton extends StatelessWidget {
  final BackupRunState runState;
  final BackupMode mode;
  final bool canContinue;
  final int resumableFiles;
  final int resumableBytes;
  final VoidCallback onStart;
  final VoidCallback onContinue;
  final VoidCallback onPause;
  final VoidCallback onResume;
  final VoidCallback onStop;

  const _PrimaryActionButton({
    required this.runState,
    required this.mode,
    required this.canContinue,
    required this.resumableFiles,
    required this.resumableBytes,
    required this.onStart,
    required this.onContinue,
    required this.onPause,
    required this.onResume,
    required this.onStop,
  });

  @override
  Widget build(BuildContext context) {
    final isPaused = runState == BackupRunState.paused;
    final isActive =
        runState == BackupRunState.scanning || runState == BackupRunState.running || isPaused;

    if (isActive) {
      return Row(
        children: [
          Expanded(
            child: isPaused
                ? withTestId(
                    AppTestKeys.resumeBackupId,
                    child: FilledButton.icon(
                      key: AppTestKeys.resumeBackup,
                      style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(54)),
                      onPressed: onResume,
                      icon: const Icon(Icons.play_arrow_rounded),
                      label: const Text(
                        'Resume',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(fontSize: 15, fontWeight: FontWeight.w600),
                      ),
                    ),
                  )
                : withTestId(
                    AppTestKeys.pauseBackupId,
                    child: FilledButton.tonalIcon(
                      key: AppTestKeys.pauseBackup,
                      style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(54)),
                      onPressed: runState == BackupRunState.running ? onPause : null,
                      icon: const Icon(Icons.pause_rounded),
                      label: const Text(
                        'Pause',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(fontSize: 15, fontWeight: FontWeight.w600),
                      ),
                    ),
                  ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: withTestId(
              AppTestKeys.stopBackupId,
              child: FilledButton.icon(
                key: AppTestKeys.stopBackup,
                style: FilledButton.styleFrom(
                  minimumSize: const Size.fromHeight(54),
                  backgroundColor: Colors.redAccent,
                  foregroundColor: Colors.white,
                ),
                onPressed: onStop,
                icon: const Icon(Icons.stop_circle_outlined),
                label: const Text(
                  'Stop',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(fontSize: 15, fontWeight: FontWeight.w600),
                ),
              ),
            ),
          ),
        ],
      );
    }

    final startButton = withTestId(
      AppTestKeys.startBackupId,
      child: canContinue
          ? OutlinedButton.icon(
              key: AppTestKeys.startBackup,
              style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(48)),
              onPressed: onStart,
              icon: const Icon(Icons.backup_rounded),
              label: Text(
                mode == BackupMode.crop ? 'Start Crop Backup' : 'Start Copy Backup',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600),
              ),
            )
          : FilledButton.icon(
              key: AppTestKeys.startBackup,
              style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(54)),
              onPressed: onStart,
              icon: const Icon(Icons.backup_rounded),
              label: Text(
                mode == BackupMode.crop ? 'Start Crop Backup' : 'Start Copy Backup',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600),
              ),
            ),
    );

    if (!canContinue) {
      return startButton;
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        withTestId(
          AppTestKeys.continueBackupId,
          child: FilledButton.icon(
            key: AppTestKeys.continueBackup,
            style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(54)),
            onPressed: onContinue,
            icon: const Icon(Icons.fast_forward_rounded),
            label: Text(
              'Continue From Last Stop ($resumableFiles files • '
              '${PathSanitizer.formatBytes(resumableBytes)})',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 14.5, fontWeight: FontWeight.w600),
            ),
          ),
        ),
        const SizedBox(height: 10),
        startButton,
      ],
    );
  }
}
