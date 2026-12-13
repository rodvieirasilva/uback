import 'package:material_ui/material_ui.dart';

import '../../core/backup/media_source.dart';
import '../../core/config/schedule_settings.dart';
import '../../core/config/source_selection.dart';
import '../../core/testing/test_keys.dart';

/// Settings card for the two independent automation concepts:
///
/// * **Gallery auto-sync** - Google Photos style: continuously mirrors new
///   gallery/chat media (incremental, already verified files are skipped).
/// * **Scheduled backups** - WhatsApp style: a recurring full backup at a
///   chosen interval, gated by Wi-Fi / home network / battery.
class AutomationSection extends StatelessWidget {
  final ScheduleSettings schedule;
  final ValueChanged<ScheduleSettings> onChanged;
  final TextEditingController homeSsidCtrl;
  final List<SourceSelection> savedSelections;
  final String statusText;
  final bool runNowBusy;
  final VoidCallback? onRunNow;

  const AutomationSection({
    super.key,
    required this.schedule,
    required this.onChanged,
    required this.homeSsidCtrl,
    this.savedSelections = const [],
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
        GalleryPresets.custom => 'Saved selection',
        _ => 'Current selection',
      };

  String get _presetSummary {
    if (!schedule.galleryAutoSync) return 'Off · nothing is mirrored automatically';
    return switch (schedule.sourcePreset) {
      GalleryPresets.gallery => 'Gallery · ${GalleryPresets.gallerySourceIds.length} sources · incremental',
      GalleryPresets.galleryChats => 'Gallery + chats · incremental',
      GalleryPresets.custom => 'Saved selection · incremental',
      _ => 'Current selection · incremental',
    };
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final headerStyle = Theme.of(context).textTheme.labelMedium?.copyWith(
          color: cs.primary,
          letterSpacing: 1.1,
        );

    return withTestId(
      AppTestKeys.automationSectionId,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text('AUTOMATION', style: headerStyle),
          const SizedBox(height: 8),
          withTestId(
            AppTestKeys.galleryAutoSyncSectionId,
            child: _AutomationCard(
              icon: Icons.photo_library_outlined,
              title: 'Gallery auto-sync',
              subtitle:
                  'Google Photos style: mirrors new photos, videos and chats in the background. '
                  'Already verified files are skipped, so each run only transfers what changed.',
              children: [
                SwitchListTile(
                  key: AppTestKeys.scheduleGallerySync,
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: const Text('Mirror gallery automatically'),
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
                if (schedule.galleryAutoSync) ...[
                  DropdownButtonFormField<String>(
                    initialValue: schedule.sourcePreset,
                    decoration: const InputDecoration(labelText: 'What to mirror'),
                    items: [
                      for (final preset in GalleryPresets.all)
                        DropdownMenuItem(value: preset, child: Text(presetLabel(preset))),
                    ],
                    onChanged: (value) {
                      if (value == null) return;
                      var next = schedule.copyWith(sourcePreset: value);
                      if (value == GalleryPresets.custom &&
                          next.customSelectionId.isEmpty &&
                          savedSelections.isNotEmpty) {
                        next = next.copyWith(customSelectionId: savedSelections.first.id);
                      }
                      onChanged(next);
                    },
                  ),
                  if (schedule.sourcePreset == GalleryPresets.custom) ...[
                    const SizedBox(height: 8),
                    if (savedSelections.isEmpty)
                      Text(
                        'Save a selection on the Home screen first.',
                        style: Theme.of(context)
                            .textTheme
                            .bodySmall
                            ?.copyWith(color: cs.onSurfaceVariant),
                      )
                    else
                      DropdownButtonFormField<String>(
                        key: AppTestKeys.scheduleCustomSelection,
                        initialValue: savedSelections.any((s) => s.id == schedule.customSelectionId)
                            ? schedule.customSelectionId
                            : savedSelections.first.id,
                        decoration: const InputDecoration(labelText: 'Saved selection'),
                        items: [
                          for (final selection in savedSelections)
                            DropdownMenuItem(
                              value: selection.id,
                              child: Text(
                                '${selection.name} (${selection.sourceIds.length})',
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                        ],
                        onChanged: (value) {
                          if (value != null) {
                            onChanged(schedule.copyWith(customSelectionId: value));
                          }
                        },
                      ),
                  ],
                ],
                const SizedBox(height: 8),
                Text(
                  _presetSummary,
                  key: AppTestKeys.schedulePresetSummary,
                  style: Theme.of(context)
                      .textTheme
                      .bodySmall
                      ?.copyWith(color: cs.onSurfaceVariant),
                ),
              ],
            ),
          ),
          const SizedBox(height: 10),
          withTestId(
            AppTestKeys.scheduleSectionId,
            child: _AutomationCard(
              icon: Icons.schedule_outlined,
              title: 'Scheduled backups',
              subtitle:
                  'WhatsApp style: a recurring full backup at your chosen interval. '
                  'Runs in the background with Wi-Fi and battery gates.',
              children: [
                SwitchListTile(
                  key: AppTestKeys.scheduleEnable,
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: const Text('Enable scheduled backups'),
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
                      helperText:
                          'Only runs on this network. Reading the SSID asks for location permission on save; '
                          'NAS reachability is always checked.',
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
                    onChanged: (value) => onChanged(
                      schedule.copyWith(batteryFloorPercent: value.round()),
                    ),
                  ),
                  const SizedBox(height: 12),
                  Row(
                    children: [
                      Expanded(
                        child: Text(
                          statusText,
                          key: AppTestKeys.scheduleStatus,
                          maxLines: 3,
                          style: Theme.of(context)
                              .textTheme
                              .bodySmall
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
        ],
      ),
    );
  }
}

class _AutomationCard extends StatelessWidget {
  final IconData icon;
  final String title;
  final String subtitle;
  final List<Widget> children;

  const _AutomationCard({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.children,
  });

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final textTheme = Theme.of(context).textTheme;
    return Card(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(12, 10, 12, 12),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Icon(icon, size: 18, color: cs.primary),
                const SizedBox(width: 6),
                Expanded(
                  child: Text(
                    title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: textTheme.titleSmall?.copyWith(fontWeight: FontWeight.w600),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              subtitle,
              style: textTheme.bodySmall?.copyWith(color: cs.onSurfaceVariant),
            ),
            const SizedBox(height: 4),
            ...children,
          ],
        ),
      ),
    );
  }
}
