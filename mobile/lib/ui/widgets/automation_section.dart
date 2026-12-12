import 'package:material_ui/material_ui.dart';

import '../../core/backup/media_source.dart';
import '../../core/config/schedule_settings.dart';
import '../../core/testing/test_keys.dart';

/// Settings card for scheduled backups and gallery auto-sync.
///
/// All values live in [ScheduleSettings]; the parent screen persists them and the
/// controller seals the resolved config natively on save.
class AutomationSection extends StatelessWidget {
  final ScheduleSettings schedule;
  final ValueChanged<ScheduleSettings> onChanged;
  final TextEditingController homeSsidCtrl;
  final String statusText;
  final bool runNowBusy;
  final VoidCallback? onRunNow;

  const AutomationSection({
    super.key,
    required this.schedule,
    required this.onChanged,
    required this.homeSsidCtrl,
    required this.statusText,
    this.runNowBusy = false,
    this.onRunNow,
  });

  static const List<int> intervalOptions = [15, 60, 360, 720, 1440];

  static String intervalLabel(int minutes) {
    if (minutes % 1440 == 0) return '${minutes ~/ 1440} day';
    if (minutes % 60 == 0) return '${minutes ~/ 60} h';
    return '$minutes min';
  }

  static String presetLabel(String preset) => switch (preset) {
    GalleryPresets.gallery => 'Gallery only',
    GalleryPresets.galleryChats => 'Gallery + chats',
    GalleryPresets.custom => 'Custom selection',
    _ => 'Current selection',
  };

  String get _presetSummary {
    if (!schedule.galleryAutoSync) return 'Current selection · Copy';
    return switch (schedule.sourcePreset) {
      GalleryPresets.gallery =>
        'Gallery · ${GalleryPresets.gallerySourceIds.length} sources · Copy',
      GalleryPresets.galleryChats => 'Gallery + chats · Copy',
      GalleryPresets.custom => 'Custom selection · Copy',
      _ => 'Current selection · Copy',
    };
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final headerStyle = Theme.of(context).textTheme.labelMedium
        ?.copyWith(color: cs.primary, letterSpacing: 1.1);

    return withTestId(
      AppTestKeys.automationSectionId,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text('AUTOMATION', style: headerStyle),
          const SizedBox(height: 8),
          Card(
            child: Padding(
              padding: const EdgeInsets.all(12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SwitchListTile(
                    key: AppTestKeys.scheduleEnable,
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('Scheduled backups'),
                    subtitle: const Text('Runs in the background with Wi-Fi and battery gates'),
                    value: schedule.enabled,
                    onChanged: (value) => onChanged(schedule.copyWith(enabled: value)),
                  ),
                  if (schedule.enabled) ...[
                    const Divider(height: 12),
                    DropdownButtonFormField<int>(
                      key: AppTestKeys.scheduleInterval,
                      initialValue: schedule.intervalMinutes,
                      decoration: const InputDecoration(labelText: 'Frequency'),
                      items: [
                        for (final minutes in intervalOptions)
                          DropdownMenuItem(value: minutes, child: Text(intervalLabel(minutes))),
                      ],
                      onChanged: (value) {
                        if (value != null) {
                          onChanged(schedule.copyWith(intervalMinutes: value));
                        }
                      },
                    ),
                    SwitchListTile(
                      key: AppTestKeys.scheduleWifiOnly,
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Wi-Fi only'),
                      value: schedule.wifiOnly,
                      onChanged: (value) => onChanged(schedule.copyWith(wifiOnly: value)),
                    ),
                    SwitchListTile(
                      key: AppTestKeys.scheduleChargingOnly,
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Charging only'),
                      value: schedule.chargingOnly,
                      onChanged: (value) => onChanged(schedule.copyWith(chargingOnly: value)),
                    ),
                    TextField(
                      key: AppTestKeys.scheduleHomeSsid,
                      controller: homeSsidCtrl,
                      decoration: const InputDecoration(
                        labelText: 'Home Wi-Fi SSID (optional)',
                        helperText: 'Needs location permission; NAS reachability is still checked',
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text('Battery floor: ${schedule.batteryFloorPercent}%'),
                    Slider(
                      key: AppTestKeys.scheduleBatteryFloor,
                      value: schedule.batteryFloorPercent.toDouble(),
                      min: 10,
                      max: 50,
                      divisions: 8,
                      label: '${schedule.batteryFloorPercent}%',
                      onChanged: (value) =>
                          onChanged(schedule.copyWith(batteryFloorPercent: value.round())),
                    ),
                    SwitchListTile(
                      key: AppTestKeys.scheduleGallerySync,
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Gallery auto-sync'),
                      subtitle: const Text('Incremental: already verified files are skipped'),
                      value: schedule.galleryAutoSync,
                      onChanged: (value) => onChanged(
                        schedule.copyWith(
                          galleryAutoSync: value,
                          sourcePreset: value && schedule.sourcePreset == GalleryPresets.current
                              ? GalleryPresets.gallery
                              : schedule.sourcePreset,
                        ),
                      ),
                    ),
                    if (schedule.galleryAutoSync)
                      DropdownButtonFormField<String>(
                        initialValue: schedule.sourcePreset,
                        decoration: const InputDecoration(labelText: 'Source preset'),
                        items: [
                          for (final preset in GalleryPresets.all)
                            DropdownMenuItem(value: preset, child: Text(presetLabel(preset))),
                        ],
                        onChanged: (value) {
                          if (value != null) {
                            onChanged(schedule.copyWith(sourcePreset: value));
                          }
                        },
                      ),
                    const SizedBox(height: 8),
                    Text(
                      _presetSummary,
                      key: AppTestKeys.schedulePresetSummary,
                      style: Theme.of(context).textTheme.bodySmall
                          ?.copyWith(color: cs.onSurfaceVariant),
                    ),
                    const SizedBox(height: 12),
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            statusText,
                            key: AppTestKeys.scheduleStatus,
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis,
                            style: Theme.of(context).textTheme.bodySmall
                                ?.copyWith(color: cs.onSurfaceVariant),
                          ),
                        ),
                        const SizedBox(width: 8),
                        OutlinedButton.icon(
                          key: AppTestKeys.scheduleRunNow,
                          onPressed: runNowBusy ? null : onRunNow,
                          icon: const Icon(Icons.play_arrow_rounded, size: 18),
                          label: const Text('Run now', maxLines: 1),
                        ),
                      ],
                    ),
                  ],
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
