import '../config/app_config.dart';
import '../config/schedule_settings.dart';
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

  /// Resolves the selected preset against the sources registered on this device.
  Set<String> resolveSourceIds(
    ScheduleSettings schedule,
    AppSettings settings,
    Set<String> availableIds,
  ) {
    if (!schedule.galleryAutoSync) {
      return settings.enabledSourceIds.where(availableIds.contains).toSet();
    }
    if (schedule.sourcePreset == GalleryPresets.custom &&
        schedule.customSelectionId.isNotEmpty) {
      for (final selection in settings.savedSelections) {
        if (selection.id == schedule.customSelectionId) {
          return selection.sourceIds.where(availableIds.contains).toSet();
        }
      }
    }
    return GalleryPresets.resolve(
      schedule.sourcePreset,
      currentEnabled: settings.enabledSourceIds,
      availableIds: availableIds,
    );
  }

  /// Seals the automation config natively and (re)enqueues periodic work.
  Future<void> sync({
    required AppSettings settings,
    required Set<String> availableIds,
    required String deviceFolder,
  }) async {
    final scheduleBridge = bridge;
    if (scheduleBridge == null) return;
    final schedule = settings.schedule;
    if (!schedule.enabled) {
      await scheduleBridge.clearScheduleConfig();
      return;
    }
    await scheduleBridge.saveScheduleConfig(
      schedule.toNativeConfig(
        destination: settings.toSmbMap(),
        enabledSourceIds: resolveSourceIds(schedule, settings, availableIds),
        deviceFolder: deviceFolder,
        whatsappKey: settings.whatsappKey,
        customFolders: settings.customFolders.map((f) => f.toMap()).toList(),
      ),
    );
  }

  Future<Map<String, Object?>> status() async => bridge?.getScheduleStatus() ?? const {};

  Future<bool> runNow() async => bridge?.runScheduleNow() ?? false;
}
