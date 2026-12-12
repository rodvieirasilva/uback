import 'dart:async';

import '../config/app_config.dart';
import 'media_exporter.dart';

/// Tracks the active backup queue, the resumable checkpoint and failed items.
///
/// Owns the O(1) progress bookkeeping so [BackupController] stays a thin
/// orchestrator and the checkpoint rules live in one testable place.
class BackupQueueTracker {
  final AppSettingsRepository _repo;

  List<BackupItem> _activeQueue = const [];
  List<BackupItem> _resumableQueue = const [];
  List<BackupItem> _failedItems = const [];
  CheckpointCursor? _checkpointCursor;
  int _completed = 0;

  BackupQueueTracker(this._repo);

  List<BackupItem> get activeQueue => _activeQueue;
  List<BackupItem> get resumableQueue => _resumableQueue;
  List<BackupItem> get failedItems => _failedItems;
  CheckpointCursor? get checkpointCursor => _checkpointCursor;

  bool get hasResumable => _resumableQueue.isNotEmpty || _checkpointCursor != null;

  int get resumableFileCount => _resumableQueue.isNotEmpty
      ? _resumableQueue.length
      : (_checkpointCursor?.remainingFiles ?? 0);

  int get resumableTotalBytes => _resumableQueue.isNotEmpty
      ? _resumableQueue.fold<int>(0, (sum, i) => sum + i.sizeBytes)
      : (_checkpointCursor?.remainingBytes ?? 0);

  /// Restores the persisted checkpoint queue/cursor on app start.
  Future<void> restore() async {
    _resumableQueue = await _repo.loadCheckpointQueue();
    _checkpointCursor = await _repo.loadCheckpointCursor();
  }

  /// Starts tracking [items] and persists the initial checkpoint.
  Future<void> prepare(List<BackupItem> items) async {
    _activeQueue = List.unmodifiable(items);
    _failedItems = const [];
    _completed = 0;
    _resumableQueue = List.unmodifiable(items.where((i) => !i.isSnapshot));
    if (_resumableQueue.isNotEmpty) {
      _checkpointCursor = CheckpointCursor(
        cursorCreatedAtMs: _resumableQueue.first.createdAt.millisecondsSinceEpoch,
        cursorFileName: _resumableQueue.first.fileName,
        remainingFiles: _resumableQueue.length,
        remainingBytes: _resumableQueue.fold<int>(0, (sum, i) => sum + i.sizeBytes),
      );
    } else {
      _checkpointCursor = null;
    }
    await _repo.saveCheckpointQueue(_resumableQueue);
  }

  /// Drops the active queue and the persisted checkpoint.
  Future<void> clear() async {    _activeQueue = const [];
    _resumableQueue = const [];
    _checkpointCursor = null;
    _completed = 0;
    await _repo.clearCheckpointQueue();
  }

  void clearFailedItems() {
    _failedItems = const [];
  }

  /// Folds one progress event into the queue/checkpoint state.
  void update(BackupProgress event) {
    if (_activeQueue.isEmpty) return;
    if (event.errors.isNotEmpty) {
      final failedNames = event.errors.map((e) => e.fileName).toSet();
      final matched = _activeQueue.where((i) => failedNames.contains(i.fileName)).toList();
      if (matched.isNotEmpty) {
        _failedItems = List.unmodifiable(matched);
      }
    }
    final done = (event.transferred + event.skipped).clamp(0, _activeQueue.length);
    if (done > _completed) {
      _completed = done;
    }

    if (event.state == BackupRunState.completed &&
        event.failed == 0 &&
        _completed >= _activeQueue.length) {
      unawaited(clear());
      return;
    }

    // While actively running, keep tracking O(1) integer [_completed] with ZERO
    // list allocations or SharedPreferences JSON serialization. Only slice and persist
    // when the backup pauses, cancels/stops, or finishes with errors!
    final shouldCommitCheckpoint = event.state == BackupRunState.paused ||
        event.state == BackupRunState.cancelled ||
        event.state == BackupRunState.error ||
        (event.state == BackupRunState.completed && _completed < _activeQueue.length);

    if (shouldCommitCheckpoint && _completed > 0 && _completed < _activeQueue.length) {
      final remainingSlice =
          _activeQueue.sublist(_completed).where((i) => !i.isSnapshot).toList();
      _resumableQueue = List.unmodifiable(remainingSlice);
      if (_resumableQueue.isNotEmpty) {
        _checkpointCursor = CheckpointCursor(
          cursorCreatedAtMs: _resumableQueue.first.createdAt.millisecondsSinceEpoch,
          cursorFileName: _resumableQueue.first.fileName,
          remainingFiles: _resumableQueue.length,
          remainingBytes: _resumableQueue.fold<int>(0, (sum, i) => sum + i.sizeBytes),
        );
      } else {
        _checkpointCursor = null;
      }
      unawaited(_repo.saveCheckpointQueue(_resumableQueue));
    }
  }
}
