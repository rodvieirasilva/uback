import '../config/app_config.dart';
import '../config/schedule_settings.dart';
import '../config/source_selection.dart';
import 'media_source.dart';
import 'native_bridge.dart';

/// Bridges persisted automation settings to the native scheduler.
///
/// Kept separate from [BackupController] so sealing/enqueueing rules stay in
/// one place and test fakes only opt in through [ScheduleBridge].
class ScheduleCoordinator {
  final ScheduleBridge? bridge;

  ScheduleCoordinator(Object bridge)
      : bridge = bridge is ScheduleBridge ? bridge : null;

  bool get isAvailable => bridge != null;

  /// Resolves the source set for automation.
  ///
  /// Gallery mirroring is deliberately fixed to the gallery preset (photos,
  /// videos, RAW, screenshots); scheduled backups use the current selection.
  Set<String> resolveSourceIds(
    ScheduleSettings schedule,
    AppSettings settings,
    Set<String> availableIds,
  ) {
    if (schedule.galleryAutoSync) {
      return GalleryPresets.gallerySourceIds.where(availableIds.contains).toSet();
    }
    return settings.enabledSourceIds.where(availableIds.contains).toSet();
  }

  /// Seals the automation config natively and (re)enqueues periodic work.
  Future<void> sync({
    required AppSettings settings,
    required Set<String> availableIds,
    required String deviceFolder,
    Set<String> Function(SourceSelection selection)? resolveSelection,
  }) async {
    final scheduleBridge = bridge;
    if (scheduleBridge == null) return;
    final schedule = settings.schedule;
    if (!schedule.enabled) {
      await scheduleBridge.clearScheduleConfig();
      return;
    }
    final sourcesByScheduleId = <String, Set<String>>{};
    final resolve =
        resolveSelection ?? (selection) => selection.sourceIds.where(availableIds.contains).toSet();
    for (final entry in schedule.schedules) {
      if (entry.sourceSelectionId.isEmpty) continue;
      for (final selection in settings.savedSelections) {
        if (selection.id == entry.sourceSelectionId) {
          sourcesByScheduleId[entry.id] = resolve(selection);
        }
      }
    }
    await scheduleBridge.saveScheduleConfig(
      schedule.toNativeConfig(
        destination: settings.toSmbMap(),
        enabledSourceIds: resolveSourceIds(schedule, settings, availableIds),
        deviceFolder: deviceFolder,
        whatsappKey: settings.whatsappKey,
        customFolders: settings.customFolders.map((f) => f.toMap()).toList(),
        sourcesByScheduleId: sourcesByScheduleId,
        gallerySourceIds: GalleryPresets.gallerySourceIds,
      ),
    );
  }

  Future<Map<String, Object?>> status() async => bridge?.getScheduleStatus() ?? const {};

  Future<bool> runNow({String scheduleId = ''}) async =>
      bridge?.runScheduleNow(scheduleId: scheduleId) ?? false;
}
