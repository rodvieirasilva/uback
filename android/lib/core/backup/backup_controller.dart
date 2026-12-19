import 'dart:async';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../config/app_config.dart';
import '../config/config_bundle.dart';
import '../config/custom_folder_config.dart';
import '../config/provider_config.dart';
import '../config/smb_destination_config.dart';
import '../config/source_config_store.dart';
import '../config/source_selection.dart';
import '../utils/path_sanitizer.dart';
import 'backup_destination.dart';
import 'backup_queue_tracker.dart';
import 'image_video_media_exporter.dart';
import 'media_exporter.dart';
import 'media_source.dart';
import 'native_bridge.dart';
import 'schedule_coordinator.dart';
import 'source_config_tree.dart';

class BackupController extends ChangeNotifier {
  final AppSettingsRepository _settingsRepo;
  final NativeBackupBridge _bridge;
  final List<MediaSource>? _customInjectedSources;
  late final DestinationRegistry _destinations;
  late List<MediaSource> _mediaSources;
  late final ImageVideoMediaExporter _exporter;

  StreamSubscription<BackupProgress>? _progressSub;

  AppSettings _settings = CompileTimeDefaults.toSettings();
  String _detectedDeviceName = 'android';
  String _appVersion = CompileTimeDefaults.appVersion;
  PermissionState _permissions = const PermissionState();
  Map<String, MediaSourceStats> _sourceStats = const {};
  bool _estimatingStats = false;
  bool _statsRefreshQueued = false;
  bool _hasEstimatedStats = false;
  BackupProgress _progress = const BackupProgress();
  ConnectionTestResult? _connectionResult;
  bool _testingConnection = false;
  bool _initialized = false;
  bool _disposed = false;
  String? _statusMessage;
  late final BackupQueueTracker _queue;
  late final ScheduleCoordinator _schedule;

  SourceConfig _sourceConfig = SourceConfig.empty;
  List<CustomFolderConfig> _runtimeFolders = const [];
  List<String> _sourceConfigWarnings = const [];
  String _configDir = '';

  BackupController({
    required this._settingsRepo,
    required this._bridge,
    DestinationRegistry? destinations,
    List<MediaSource>? mediaSources,
  }) : _customInjectedSources = mediaSources {
    _destinations = destinations ?? DestinationRegistry.defaults(_bridge);
    _mediaSources = List.unmodifiable(
      mediaSources ??
          buildMediaSources(
            _bridge,
            customFolders: CompileTimeDefaults.mergeFolders(_settings.customFolders),
          ),
    );
    _exporter = ImageVideoMediaExporter(
      bridge: _bridge,
      settingsProvider: () => _settings,
      deviceFolderProvider: () => resolvedDeviceFolder,
    );
    _queue = BackupQueueTracker(_settingsRepo);
    _schedule = ScheduleCoordinator(_bridge);
  }

  List<SmbDestinationConfig> _pendingExtraDestinations = const [];
  List<BackupItem> _multiDestItems = const [];

  AppSettings get settings => _settings;
  List<BackupDestination> get availableDestinations => _destinations.all;
  BackupDestination get activeDestination => _destinations.resolve(_settings.destinationType);
  List<MediaSource> get mediaSources => _mediaSources;
  String get detectedDeviceName => _detectedDeviceName;
  String get appVersion => _appVersion;
  String get appVersionLabel => CompileTimeDefaults.formatVersionLabel(_appVersion);
  String get resolvedDeviceFolder => _settings.resolvedDeviceFolder(_detectedDeviceName);
  PermissionState get permissions => _permissions;
  Map<String, MediaSourceStats> get sourceStats => _sourceStats;
  bool get estimatingStats => _estimatingStats;
  bool get hasEstimatedStats => _hasEstimatedStats;
  BackupMode get mode => _settings.lastMode;
  BackupLimitType get limitType => _settings.lastLimitType;
  int get limitValue => _settings.lastLimitValue;
  String get lastExporterId => _settings.lastExporterId;
  bool get mediaSourcesExpanded => _settings.mediaSourcesExpanded;
  Set<String> get expandedSourceGroupIds => _settings.expandedSourceGroupIds;
  BackupProgress get progress => _progress;
  ConnectionTestResult? get connectionResult => _connectionResult;
  bool get testingConnection => _testingConnection;
  bool get initialized => _initialized;
  String? get statusMessage => _statusMessage;
  MediaExporter get exporter => _exporter;
  List<BackupItem> get resumableQueue => _queue.resumableQueue;
  List<BackupItem> get failedItems => _queue.failedItems;
  bool get canRetryErrors => !_progress.isActive && _queue.failedItems.isNotEmpty;
  bool get canContinueFromStopped => !_progress.isActive && _queue.hasResumable;
  int get resumableFileCount => _queue.resumableFileCount;
  int get resumableTotalBytes => _queue.resumableTotalBytes;
  List<String> get sourceConfigWarnings => _sourceConfigWarnings;

  /// User folders from settings plus folder/root providers from `config.d`.
  List<CustomFolderConfig> get _discoveryFolders {
    final merged = [
      ...CompileTimeDefaults.mergeFolders(_settings.customFolders),
      ..._runtimeFolders,
    ];
    final seen = <String>{};
    return [
      for (final folder in merged)
        if (seen.add('${folder.id}|${folder.relativePath}')) folder,
    ];
  }

  Future<void> _loadSourceConfig() async {
    final bridge = _bridge;
    if (bridge is! ConfigDirBridge) return;
    try {
      final dir = await (bridge as ConfigDirBridge).getConfigDir();
      if (dir.isEmpty) return;
      _configDir = dir;
      final store = SourceConfigStore(Directory(dir));
      final loaded = await store.load();
      _sourceConfig = loaded.config;
      _sourceConfig = loaded.config;
      _runtimeFolders = customFoldersFrom(loaded.config);
      _sourceConfigWarnings =
          loaded.warnings.map((w) => w.toString()).toList(growable: false);
    } catch (error) {
      _sourceConfigWarnings = ['source config unavailable: $error'];
    }
  }

  bool get canImportSourceConfig => _configDir.isNotEmpty;

  /// Merges [content] (TOML or JSON) over the current source config without
  /// writing anything. `null` when no config directory is available.
  Future<ConfigImportPreview?> previewSourceConfigImport(
    String content, {
    String path = 'import.toml',
  }) async {
    if (_configDir.isEmpty) return null;
    return SourceConfigStore(Directory(_configDir))
        .previewImport([ConfigBundleEntry(path: path, content: content)]);
  }

  /// Writes the import to the app-owned overrides file and reloads the tree.
  Future<ConfigImportPreview?> applySourceConfigImport(
    String content, {
    String path = 'import.toml',
  }) async {
    if (_configDir.isEmpty) return null;
    final preview = await SourceConfigStore(Directory(_configDir))
        .applyImport([ConfigBundleEntry(path: path, content: content)]);
    await _loadSourceConfig();
    _rebuildMediaSources();
    notifyListeners();
    if (_permissions.hasMedia && !_progress.isActive) {
      unawaited(refreshSourceStats());
    }
    return preview;
  }

  void _rebuildMediaSources() {
    if (_customInjectedSources != null) return;
    _mediaSources = List.unmodifiable(
      _sourceConfig.providers.isEmpty
          ? buildMediaSources(_bridge, customFolders: _discoveryFolders)
          : buildMediaSourceTree(_bridge, _sourceConfig),
    );
  }

  Set<String> get _allRegisteredLeafIds {
    final ids = <String>{};
    for (final src in _mediaSources) {
      ids.addAll(src.leafIds);
    }
    return ids;
  }

  int get selectedFileCount {
    var total = 0;
    for (final leafId in _allRegisteredLeafIds) {
      if (_settings.isSourceEnabled(leafId)) {
        total += _sourceStats[leafId]?.fileCount ?? 0;
      }
    }
    return total;
  }

  int get selectedTotalBytes {
    var total = 0;
    for (final leafId in _allRegisteredLeafIds) {
      if (_settings.isSourceEnabled(leafId)) {
        total += _sourceStats[leafId]?.totalBytes ?? 0;
      }
    }
    return total;
  }

  BackupLimit? get currentLimit {
    return switch (limitType) {
      BackupLimitType.all => null,
      BackupLimitType.files => BackupLimit(maxFiles: limitValue > 0 ? limitValue : 1),
      BackupLimitType.megabytes =>
        BackupLimit(maxBytes: (limitValue > 0 ? limitValue : 1) * 1024 * 1024),
      BackupLimitType.recentDays =>
        BackupLimit(recentDays: limitValue > 0 ? limitValue : 30),
    };
  }

  Future<void> init() async {
    // 1. Immediately attach progress stream & query live service status FIRST so reopening
    // the app while BackupForegroundService is running renders live progress immediately.
    _progressSub?.cancel();
    _progressSub = _bridge.progressStream().listen((event) {
      _progress = event;
      _queue.update(event);
      if (event.state == BackupRunState.completed && _pendingExtraDestinations.isNotEmpty) {
        final nextDest = _pendingExtraDestinations.first;
        _pendingExtraDestinations = _pendingExtraDestinations.sublist(1);
        final nextMode = _pendingExtraDestinations.isEmpty ? mode : BackupMode.copy;
        unawaited(
          activeDestination.startBackup(
            settings: nextDest.toAppSettings(_settings),
            mode: nextMode,
            deviceFolder: resolvedDeviceFolder,
            items: _multiDestItems,
          ),
        );
        return;
      }
      if (event.state == BackupRunState.cancelled || event.state == BackupRunState.error) {
        _pendingExtraDestinations = const [];
        _multiDestItems = const [];
      }
      notifyListeners();
      if (event.state == BackupRunState.completed ||
          event.state == BackupRunState.cancelled ||
          event.state == BackupRunState.error) {
        refreshSourceStats();
      }
    });
    try {
      _progress = await _bridge.getBackupStatus();
    } catch (_) {}
    notifyListeners();

    // 2. Load persisted settings & lightweight checkpoint cursor.
    _settings = await _settingsRepo.load();
    await _queue.restore();
    await _loadSourceConfig();
    _rebuildMediaSources();

    try {
      _detectedDeviceName = await _bridge.getDeviceName();
    } catch (_) {
      _detectedDeviceName = 'android';
    }
    try {
      _appVersion = await _bridge.getAppVersion();
    } catch (_) {
      _appVersion = CompileTimeDefaults.appVersion;
    }
    try {
      _permissions = await _bridge.checkPermissions();
    } catch (_) {}

    _initialized = true;
    notifyListeners();

    // Never launch a concurrent full-device MediaStore/filesystem scan while a backup is running!
    if (_permissions.hasMedia && !_progress.isActive) {
      unawaited(refreshSourceStats());
    }
  }

  Future<void> _persistSession(AppSettings updated) async {
    _settings = updated;
    notifyListeners();
    await _settingsRepo.save(updated);
  }

  Future<void> setMode(BackupMode nextMode) async {
    if (_progress.isActive) return;
    _statusMessage = null;
    await _persistSession(_settings.copyWith(lastMode: nextMode));
  }

  Future<void> setLimitType(BackupLimitType type) async {
    if (_progress.isActive) return;
    var nextVal = _settings.lastLimitValue;
    if (type == BackupLimitType.files && nextVal <= 0) {
      nextVal = 100;
    } else if (type == BackupLimitType.megabytes && nextVal <= 0) {
      nextVal = 500;
    } else if (type == BackupLimitType.recentDays &&
        (_settings.lastLimitType != BackupLimitType.recentDays || nextVal <= 0)) {
      nextVal = 30;
    }
    await _persistSession(
      _settings.copyWith(lastLimitType: type, lastLimitValue: nextVal),
    );
  }

  Future<void> setLimitValue(int value) async {
    if (_progress.isActive || value <= 0) return;
    await _persistSession(_settings.copyWith(lastLimitValue: value));
  }

  Future<void> setMediaSourcesExpanded(bool expanded) async {
    await _persistSession(_settings.copyWith(mediaSourcesExpanded: expanded));
  }

  Future<void> toggleSourceGroupExpanded(String groupId) async {
    final next = Set<String>.of(_settings.expandedSourceGroupIds);
    if (!next.remove(groupId)) {
      next.add(groupId);
    }
    await _persistSession(_settings.copyWith(expandedSourceGroupIds: next));
  }

  /// Toggles either a single leaf [MediaSource] or an entire hierarchical group
  /// and persists the selection immediately for the next session.
  Future<void> toggleSourceNode(MediaSource source, bool enabled) async {
    if (_progress.isActive || isSelectionLocked) return;
    final next = Set<String>.of(_settings.enabledSourceIds);
    if (enabled) {
      next.addAll(source.leafIds);
    } else {
      next.removeAll(source.leafIds);
    }
    _statusMessage = null;
    await _persistSession(_settings.copyWith(enabledSourceIds: next));

    // If user enabled any snapshot source, proactively request its runtime permission so stats update.
    if (enabled) {
      final newlyEnabledSnapshots = source.leafIds.intersection(snapshotSourceIds);
      if (newlyEnabledSnapshots.isNotEmpty) {
        await _bridge.requestSnapshotPermissions(newlyEnabledSnapshots);
        unawaited(refreshSourceStats());
      }
    }
  }

  Future<void> addCustomFolder({
    required String relativePath,
    String? displayName,
  }) async {
    final cleanPath = relativePath.trim();
    if (cleanPath.isEmpty) return;
    final created = CustomFolderConfig.create(
      relativePath: cleanPath,
      displayName: displayName,
    );
    final updatedFolders = [
      ..._settings.customFolders.where((f) => f.id != created.id),
      created,
    ];
    final nextEnabled = Set<String>.of(_settings.enabledSourceIds)..add(created.id);
    _settings = _settings.copyWith(
      customFolders: updatedFolders,
      enabledSourceIds: nextEnabled,
    );
    _rebuildMediaSources();
    notifyListeners();
    await _settingsRepo.save(_settings);
    unawaited(refreshSourceStats());
  }

  Future<void> removeCustomFolder(String folderId) async {
    final updatedFolders = _settings.customFolders.where((f) => f.id != folderId).toList();
    final nextEnabled = Set<String>.of(_settings.enabledSourceIds)..remove(folderId);
    _settings = _settings.copyWith(
      customFolders: updatedFolders,
      enabledSourceIds: nextEnabled,
    );
    _rebuildMediaSources();
    notifyListeners();
    await _settingsRepo.save(_settings);
    unawaited(refreshSourceStats());
  }

  List<SourceSelection> get savedSelections => _settings.savedSelections;

  /// Group id (raw and sanitized) -> the leaf source ids it contains.
  Map<String, Set<String>> get groupLeaves {
    final map = <String, Set<String>>{};
    void visit(MediaSource node) {
      final key = node.id.replaceFirst(RegExp(r'^cfg\.'), '');
      map[key] = node.leafIds;
      map[PathSanitizer.sanitizeSourceFolder(key)] = node.leafIds;
      for (final child in node.children) {
        visit(child);
      }
    }

    for (final source in _mediaSources) {
      visit(source);
    }
    return map;
  }

  /// Expands a selection (explicit sources + group references) to available leaves.
  Set<String> resolveSelection(SourceSelection selection) {
    final available = _allRegisteredLeafIds;
    final ids = selection.sourceIds.where(available.contains).toSet();
    if (selection.groupIds.isNotEmpty) {
      final leaves = groupLeaves;
      for (final group in selection.groupIds) {
        ids.addAll(
          leaves[group] ??
              leaves[PathSanitizer.sanitizeSourceFolder(group)] ??
              const <String>{},
        );
      }
    }
    return ids.where(available.contains).toSet();
  }

  SourceSelection? get activeSelection {
    for (final selection in _settings.savedSelections) {
      if (selection.id == _settings.activeSelectionId) return selection;
    }
    return null;
  }

  /// When a saved selection is active the source toggles become read-only.
  bool get isSelectionLocked => activeSelection != null;

  /// Saves the current source selection under [name], replacing the active one
  /// when the name is unchanged.
  Future<SourceSelection> saveCurrentSelection(String name) async {
    final existing = activeSelection;
    final created = existing != null && existing.name == name.trim()
        ? existing.copyWith(
            sourceIds: Set.unmodifiable(_settings.enabledSourceIds),
            groupIds: const <String>{},
          )
        : SourceSelection.create(name: name, sourceIds: _settings.enabledSourceIds);
    final updated = [
      ..._settings.savedSelections.where((s) => s.id != created.id),
      created,
    ];
    await _persistSession(
      _settings.copyWith(savedSelections: updated, activeSelectionId: created.id),
    );
    return created;
  }

  Future<void> applySavedSelection(String selectionId) async {
    SourceSelection? match;
    for (final selection in _settings.savedSelections) {
      if (selection.id == selectionId) match = selection;
    }
    if (match == null) return;
    await _persistSession(
      _settings.copyWith(
        enabledSourceIds: resolveSelection(match),
        activeSelectionId: match.id,
      ),
    );
  }

  Future<void> clearActiveSelection() async {
    if (_settings.activeSelectionId.isEmpty) return;
    await _persistSession(_settings.copyWith(activeSelectionId: ''));
  }

  Future<void> removeSavedSelection(String selectionId) async {
    final updated = _settings.savedSelections.where((s) => s.id != selectionId).toList();
    await _persistSession(
      _settings.copyWith(
        savedSelections: updated,
        activeSelectionId:
            _settings.activeSelectionId == selectionId ? '' : _settings.activeSelectionId,
      ),
    );
  }

  Future<void> _pollActiveBackupStatus() async {
    try {
      final latest = await _bridge.getBackupStatus();
      // Do not overwrite Dart-side 'scanning' phase before native service has started.
      if (_progress.state == BackupRunState.scanning && latest.state == BackupRunState.idle) {
        return;
      }
      final wasActive = _progress.isActive;
      _progress = latest;
      _queue.update(latest);
      notifyListeners();
      if (wasActive && !latest.isActive && _permissions.hasMedia) {
        unawaited(refreshSourceStats());
      }
    } catch (_) {}
  }

  /// Called when the app returns to the foreground after screen unlock or app switching.
  /// Immediately syncs live progress from [BackupForegroundService] and avoids redundant
  /// MediaStore re-scans while a backup is actively running.
  Future<void> onAppResumed() async {
    await _pollActiveBackupStatus();
    try {
      _permissions = await _bridge.checkPermissions();
      notifyListeners();
    } catch (_) {}
    if (_permissions.hasMedia && !_progress.isActive) {
      unawaited(refreshSourceStats());
    }
  }

  Future<void> refreshPermissions() async {
    _permissions = await _bridge.checkPermissions();
    notifyListeners();
    if (_permissions.hasMedia && !_progress.isActive) {
      unawaited(refreshSourceStats());
    }
  }

  Future<void> requestMediaPermissions() async {
    _permissions = await _bridge.requestMediaPermissions();
    notifyListeners();
    if (_permissions.hasMedia) {
      unawaited(refreshSourceStats());
    }
  }

  Future<void> openAllFilesAccessSettings() async {
    await _bridge.openAllFilesAccessSettings();
  }

  Future<FolderPickResult?> pickCustomFolder() => _bridge.pickFolder();

  Future<void> refreshSourceStats() async {
    if (_estimatingStats) {
      _statsRefreshQueued = true;
      return;
    }
    _estimatingStats = true;
    notifyListeners();
    try {
      _sourceStats = await _bridge.getSourceStats(
        customFolders: _discoveryFolders,
        whatsappKey: _settings.whatsappKey,
      );
      _hasEstimatedStats = true;
    } catch (error, stack) {
      // Keep the previous estimate if the query fails transiently, but leave a
      // trace: a silent failure would leave the UI stuck on "Tap to estimate".
      debugPrint('refreshSourceStats failed: $error\n$stack');
    } finally {
      _estimatingStats = false;
      notifyListeners();
      if (_statsRefreshQueued) {
        _statsRefreshQueued = false;
        unawaited(refreshSourceStats());
      }
    }
  }

  Future<void> saveSettings(AppSettings updated) async {
    final keyChanged = updated.whatsappKey != _settings.whatsappKey;
    _settings = updated;
    _rebuildMediaSources();
    await _settingsRepo.save(updated);
    await _schedule.sync(
      settings: updated,
      availableIds: _allRegisteredLeafIds,
      deviceFolder: resolvedDeviceFolder,
      resolveSelection: resolveSelection,
    );
    _connectionResult = null;
    notifyListeners();
    if (keyChanged && _permissions.hasMedia) {
      unawaited(refreshSourceStats());
    }
  }

  Future<Map<String, Object?>> loadScheduleStatus() async => _schedule.status();

  Future<bool> runScheduleNow({String scheduleId = ''}) async =>
      _schedule.runNow(scheduleId: scheduleId);

  /// Asks for the location permission needed to read the Wi-Fi SSID.
  Future<bool> requestHomeNetworkPermission() async {
    final bridge = _bridge;
    if (bridge is! HomeNetworkBridge) return false;
    // Dart cannot promote to an unrelated interface, so cast after the check.
    final homeNetwork = bridge as HomeNetworkBridge;
    try {
      return await homeNetwork.requestHomeNetworkPermission();
    } catch (_) {
      return false;
    }
  }

  Future<AppSettings> resetSettingsToDefaults() async {
    _settings = await _settingsRepo.resetToDefaults();
    await _queue.clear();
    _rebuildMediaSources();
    await _schedule.sync(
      settings: _settings,
      availableIds: _allRegisteredLeafIds,
      deviceFolder: resolvedDeviceFolder,
      resolveSelection: resolveSelection,
    );
    _connectionResult = null;
    notifyListeners();
    if (_permissions.hasMedia) {
      unawaited(refreshSourceStats());
    }
    return _settings;
  }

  Future<ConnectionTestResult> testConnection([AppSettings? overrideSettings]) async {
    final target = overrideSettings ?? _settings;
    final dest = _destinations.resolve(target.destinationType);
    if (!dest.isConfigured(target)) {
      final res = ConnectionTestResult(
        ok: false,
        message: 'Configure ${dest.displayName} in Settings first.',
      );
      _connectionResult = res;
      notifyListeners();
      return res;
    }

    _testingConnection = true;
    _connectionResult = null;
    notifyListeners();

    try {
      final res = await dest.testConnection(target);
      _connectionResult = res;
      return res;
    } catch (e) {
      final res = ConnectionTestResult(ok: false, message: e.toString());
      _connectionResult = res;
      return res;
    } finally {
      _testingConnection = false;
      notifyListeners();
    }
  }

  Future<void> startBackup() async {
    if (_progress.isActive) return;
    _statusMessage = null;

    final dest = activeDestination;
    if (!dest.isConfigured(_settings)) {
      _statusMessage = 'Configure ${dest.displayName} in Settings before backing up.';
      notifyListeners();
      return;
    }

    if (_settings.enabledSourceIds.isEmpty) {
      _statusMessage = 'Enable at least one media source before starting backup.';
      notifyListeners();
      return;
    }

    _permissions = await _bridge.checkPermissions();
    if (!_permissions.hasMedia) {
      _permissions = await _bridge.requestMediaPermissions();
      if (!_permissions.hasMedia) {
        _statusMessage = 'Media permission is required to scan your selected sources.';
        notifyListeners();
        return;
      }
    }

    final activeSnapshots = _settings.enabledSourceIds.intersection(snapshotSourceIds);
    if (activeSnapshots.isNotEmpty) {
      await _bridge.requestSnapshotPermissions(activeSnapshots);
    }

    if (mode == BackupMode.crop && !_permissions.hasAllFiles) {
      _statusMessage =
          'Crop Mode requires "All files access" permission so verified files can be deleted automatically.';
      notifyListeners();
      return;
    }

    // Persist last used exporter/config right as the session starts.
    await _persistSession(
      _settings.copyWith(lastExporterId: _exporter.id),
    );

    _progress = const BackupProgress(
      state: BackupRunState.scanning,
      stage: 'scanning',
    );
    notifyListeners();

    try {
      // Pull remote `.uback/state.json` before discovery so fresh installs merge
      // Telegram & WhatsApp watermarks before exporting any deltas.
      if (_bridge is MethodChannelNativeBridge) {
        final enabledDests = _settings.enabledSmbDestinations;
        final syncTarget =
            enabledDests.isNotEmpty ? enabledDests.first.toAppSettings(_settings) : _settings;
        await MethodChannelNativeBridge.syncRemoteState(
          settings: syncTarget,
          deviceFolder: resolvedDeviceFolder,
        );
      }

      final planned = await _exporter.discoverItems(limit: currentLimit);

      if (planned.isEmpty) {
        await _queue.clear();
        _progress = const BackupProgress(
          state: BackupRunState.completed,
          stage: 'completed',
          total: 0,
          transferred: 0,
          skipped: 0,
          failed: 0,
          remaining: 0,
          bytesTransferred: 0,
          totalBytes: 0,
        );
        _statusMessage = 'No files found in the selected media sources.';
        notifyListeners();
        return;
      }

      await _launchPlannedItems(planned);
    } catch (e) {
      _progress = BackupProgress(
        state: BackupRunState.error,
        stage: 'error',
        errors: [BackupErrorEntry(fileName: 'Backup', message: e.toString())],
      );
      notifyListeners();
    }
  }

  Future<bool> _validateReadyForBackup({required String mediaRequiredMessage}) async {
    final dest = activeDestination;
    if (!dest.isConfigured(_settings)) {
      _statusMessage = 'Configure ${dest.displayName} in Settings before backing up.';
      notifyListeners();
      return false;
    }

    _permissions = await _bridge.checkPermissions();
    if (!_permissions.hasMedia) {
      _permissions = await _bridge.requestMediaPermissions();
      if (!_permissions.hasMedia) {
        _statusMessage = mediaRequiredMessage;
        notifyListeners();
        return false;
      }
    }

    if (mode == BackupMode.crop && !_permissions.hasAllFiles) {
      _statusMessage =
          'Crop Mode requires "All files access" permission so verified files can be deleted automatically.';
      notifyListeners();
      return false;
    }
    return true;
  }

  /// Retries only the files that failed in the most recent backup run.
  Future<void> retryErrors() async {
    if (_progress.isActive || _queue.failedItems.isEmpty) return;
    _statusMessage = null;

    if (!await _validateReadyForBackup(
      mediaRequiredMessage: 'Media permission is required to retry failed files.',
    )) {
      return;
    }

    final toRetry = List<BackupItem>.of(_queue.failedItems);
    _queue.clearFailedItems();
    try {
      await _launchPlannedItems(toRetry);
    } catch (e) {
      _progress = BackupProgress(
        state: BackupRunState.error,
        stage: 'error',
        errors: [BackupErrorEntry(fileName: 'Backup', message: e.toString())],
      );
      notifyListeners();
    }
  }

  /// Continues a stopped or interrupted backup directly from the remaining checkpoint queue
  /// (or lightweight cursor for huge multi-thousand-file queues).
  Future<void> continueBackup() async {
    if (_progress.isActive || !canContinueFromStopped) return;
    _statusMessage = null;

    if (!await _validateReadyForBackup(
      mediaRequiredMessage: 'Media permission is required to continue backup.',
    )) {
      return;
    }

    try {
      if (_queue.resumableQueue.isNotEmpty) {
        await _launchPlannedItems(List<BackupItem>.of(_queue.resumableQueue));
        return;
      }
      final cursor = _queue.checkpointCursor;
      if (cursor != null) {
        _progress = const BackupProgress(
          state: BackupRunState.scanning,
          stage: 'scanning',
        );
        notifyListeners();
        final allPlanned = await _exporter.discoverItems(limit: currentLimit);
        final resumed = allPlanned.where(cursor.includes).toList();
        if (resumed.isEmpty) {
          await _queue.clear();
          _progress = const BackupProgress(
            state: BackupRunState.completed,
            stage: 'completed',
          );
          notifyListeners();
          return;
        }
        await _launchPlannedItems(resumed);
      }
    } catch (e) {
      _progress = BackupProgress(
        state: BackupRunState.error,
        stage: 'error',
        errors: [BackupErrorEntry(fileName: 'Backup', message: e.toString())],
      );
      notifyListeners();
    }
  }

  Future<void> _launchPlannedItems(List<BackupItem> items) async {
    await _queue.prepare(items);

    final totalBytes = items.fold<int>(0, (sum, i) => sum + i.sizeBytes);
    _progress = BackupProgress(
      state: BackupRunState.running,
      stage: 'connecting',
      total: items.length,
      remaining: items.length,
      totalBytes: totalBytes,
    );
    notifyListeners();

    final enabledDests = _settings.enabledSmbDestinations;
    final firstSettings =
        enabledDests.isNotEmpty ? enabledDests.first.toAppSettings(_settings) : _settings;
    _pendingExtraDestinations =
        enabledDests.length > 1 ? List.unmodifiable(enabledDests.sublist(1)) : const [];
    _multiDestItems = enabledDests.length > 1 ? List.unmodifiable(items) : const [];
    // Strict Deletion Gate: when multiple destinations are enabled, only run Crop deletion on the final destination.
    final firstMode = _pendingExtraDestinations.isEmpty ? mode : BackupMode.copy;

    await activeDestination.startBackup(
      settings: firstSettings,
      mode: firstMode,
      deviceFolder: resolvedDeviceFolder,
      items: items,
    );
  }

  Future<void> pauseBackup() async {
    await activeDestination.pauseBackup();
  }

  Future<void> resumeBackup() async {
    await activeDestination.resumeBackup();
  }

  Future<void> stopBackup() async {
    await activeDestination.stopBackup();
  }

  @override
  void notifyListeners() {
    if (_disposed) return;
    super.notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _progressSub?.cancel();
    super.dispose();
  }
}
