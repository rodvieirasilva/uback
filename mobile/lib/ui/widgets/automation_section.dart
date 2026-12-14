import 'package:material_ui/material_ui.dart';

import '../../core/config/schedule_settings.dart';
import '../../core/config/source_selection.dart';
import '../../core/testing/test_keys.dart';
import '../../l10n/l10n.dart';

/// Settings card for the two independent automation concepts:
///
/// * **Gallery auto-sync** - Google Photos style: mirrors new gallery media
///   (incremental; already verified files are skipped).
/// * **Scheduled backups** - WhatsApp style: a list of recurring backups, each
///   with weekday checkboxes and an exact hour/minute.
class AutomationSection extends StatelessWidget {
  final ScheduleSettings schedule;
  final ValueChanged<ScheduleSettings> onChanged;
  final TextEditingController homeSsidCtrl;
  final List<SourceSelection> savedSelections;
  final String statusText;
  final bool runNowBusy;
  final ValueChanged<BackupSchedule>? onRunNowFor;

  /// TOML-managed schedule ([rclone] enabled): every config control is locked,
  /// Run now stays available.
  final bool readOnly;

  const AutomationSection({
    super.key,
    required this.schedule,
    required this.onChanged,
    required this.homeSsidCtrl,
    this.savedSelections = const [],
    required this.statusText,
    this.runNowBusy = false,
    this.onRunNowFor,
    this.readOnly = false,
  });

  static String nextScheduleId(List<BackupSchedule> schedules) {
    var max = 0;
    for (final schedule in schedules) {
      final match = RegExp(r'(\d+)$').firstMatch(schedule.id);
      final value = int.tryParse(match?.group(1) ?? '');
      if (value != null && value > max) max = value;
    }
    return 's${max + 1}';
  }

  @override
  Widget build(BuildContext context) {
    final l10n = context.l10n;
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
          Text(l10n.automationTitle, style: headerStyle),
          const SizedBox(height: 8),
          withTestId(
            AppTestKeys.galleryAutoSyncSectionId,
            child: _AutomationCard(
              icon: Icons.photo_library_outlined,
              title: l10n.galleryAutoSyncTitle,
              subtitle: l10n.galleryAutoSyncSubtitle,
              children: [
                SwitchListTile(
                  key: AppTestKeys.scheduleGallerySync,
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: Text(l10n.galleryMirrorToggle),
                  value: schedule.galleryAutoSync,
                  onChanged: readOnly
                      ? null
                      : (value) => onChanged(schedule.copyWith(galleryAutoSync: value)),
                ),
                Text(
                  schedule.galleryAutoSync ? l10n.galleryMirrorOn : l10n.galleryMirrorOff,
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
              title: l10n.scheduledBackupsTitle,
              subtitle: l10n.scheduledBackupsSubtitle,
              children: [
                SwitchListTile(
                  key: AppTestKeys.scheduleEnable,
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: Text(l10n.scheduleEnable),
                  value: schedule.enabled,
                  onChanged: readOnly ? null : (value) => onChanged(schedule.copyWith(enabled: value)),
                ),
                if (schedule.enabled) ...[
                  const Divider(height: 12),
                  for (var index = 0; index < schedule.schedules.length; index++)
                    _ScheduleEntryCard(
                      index: index,
                      entry: schedule.schedules[index],
                      readOnly: readOnly,
                      savedSelections: savedSelections,
                      onRunNow: runNowBusy || !schedule.enabled
                          ? null
                          : () => onRunNowFor?.call(schedule.schedules[index]),
                      onChanged: (updated) {
                        final list = [...schedule.schedules];
                        list[index] = updated;
                        onChanged(schedule.copyWith(schedules: list));
                      },
                      onRemove: schedule.schedules.length <= 1
                          ? null
                          : () {
                              final list = [...schedule.schedules]..removeAt(index);
                              onChanged(schedule.copyWith(schedules: list));
                            },
                    ),
                  const SizedBox(height: 4),
                  OutlinedButton.icon(
                    key: AppTestKeys.scheduleAdd,
                    onPressed: readOnly ? null : () => onChanged(
                      schedule.copyWith(
                        schedules: [
                          ...schedule.schedules,
                          BackupSchedule(id: nextScheduleId(schedule.schedules)),
                        ],
                      ),
                    ),
                    icon: const Icon(Icons.add_alarm, size: 18),
                    label: Text(l10n.scheduleAdd),
                  ),
                  if (readOnly) ...[
                    const SizedBox(height: 8),
                    Row(
                      children: [
                        Icon(
                          Icons.lock_outline,
                          size: 16,
                          color: Theme.of(context).colorScheme.outline,
                        ),
                        const SizedBox(width: 6),
                        Expanded(
                          child: Text(
                            l10n.rcloneManagedByToml,
                            style: Theme.of(context).textTheme.bodySmall,
                          ),
                        ),
                      ],
                    ),
                  ],
                  const Divider(height: 20),
                  SwitchListTile(
                    key: AppTestKeys.scheduleWifiOnly,
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.wifiOnly),
                    value: schedule.wifiOnly,
                    onChanged: readOnly ? null : (value) => onChanged(schedule.copyWith(wifiOnly: value)),
                  ),
                  SwitchListTile(
                    key: AppTestKeys.scheduleChargingOnly,
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.chargingOnly),
                    value: schedule.chargingOnly,
                    onChanged: readOnly ? null : (value) => onChanged(schedule.copyWith(chargingOnly: value)),
                  ),
                  TextField(
                    key: AppTestKeys.scheduleHomeSsid,
                    controller: homeSsidCtrl,
                    enabled: !readOnly,
                    decoration: InputDecoration(
                      labelText: l10n.homeSsidLabel,
                      helperText: l10n.homeSsidHelper,
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(l10n.batteryFloor(schedule.batteryFloorPercent)),
                  Slider(
                    key: AppTestKeys.scheduleBatteryFloor,
                    value: schedule.batteryFloorPercent.toDouble(),
                    min: 10,
                    max: 50,
                    divisions: 8,
                    label: '${schedule.batteryFloorPercent}%',
                    onChanged: readOnly
                        ? null
                        : (value) => onChanged(
                              schedule.copyWith(batteryFloorPercent: value.round()),
                            ),
                  ),
                  const SizedBox(height: 12),
                  Text(
                    statusText,
                    key: AppTestKeys.scheduleStatus,
                    maxLines: 3,
                    style: Theme.of(context)
                        .textTheme
                        .bodySmall
                        ?.copyWith(color: cs.onSurfaceVariant),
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

class _ScheduleEntryCard extends StatelessWidget {
  final int index;
  final BackupSchedule entry;
  final List<SourceSelection> savedSelections;
  final ValueChanged<BackupSchedule> onChanged;
  final VoidCallback? onRemove;
  final VoidCallback? onRunNow;
  final bool readOnly;

  const _ScheduleEntryCard({
    required this.index,
    required this.entry,
    this.savedSelections = const [],
    required this.onChanged,
    this.onRemove,
    this.onRunNow,
    this.readOnly = false,
  });

  Future<void> _pickTime(BuildContext context) async {
    final picked = await showTimePicker(
      context: context,
      initialTime: TimeOfDay(hour: entry.hour, minute: entry.minute),
    );
    if (picked != null) {
      onChanged(entry.copyWith(hour: picked.hour, minute: picked.minute));
    }
  }

  String? _selectionName() {
    for (final selection in savedSelections) {
      if (selection.id == entry.sourceSelectionId) return selection.name;
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = context.l10n;
    final cs = Theme.of(context).colorScheme;
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      padding: const EdgeInsets.fromLTRB(8, 6, 8, 8),
      decoration: BoxDecoration(
        border: Border.all(color: cs.outlineVariant),
        borderRadius: BorderRadius.circular(10),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Checkbox(
                key: AppTestKeys.scheduleEntryEnabled(entry.id),
                value: entry.enabled,
                onChanged: readOnly
                    ? null
                    : (value) => onChanged(entry.copyWith(enabled: value ?? true)),
              ),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      l10n.scheduleEntryTitle(index + 1),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.titleSmall,
                    ),
                    Text(
                      '${entry.daysLabel} · '
                      '${_selectionName() ?? l10n.currentSelection}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.bodySmall?.copyWith(
                            color: cs.onSurfaceVariant,
                          ),
                    ),
                  ],
                ),
              ),
              TextButton.icon(
                key: AppTestKeys.scheduleTime(entry.id),
                onPressed: readOnly ? null : () => _pickTime(context),
                icon: const Icon(Icons.access_time, size: 16),
                label: Text(entry.timeLabel),
              ),
              IconButton(
                key: AppTestKeys.scheduleRunNow,
                tooltip: l10n.runNow,
                onPressed: onRunNow,
                icon: const Icon(Icons.play_arrow_rounded),
              ),
              IconButton(
                key: AppTestKeys.scheduleRemove(entry.id),
                tooltip: l10n.removeSchedule,
                onPressed: onRemove,
                icon: const Icon(Icons.delete_outline),
              ),
            ],
          ),
          Wrap(
            spacing: 6,
            runSpacing: 4,
            children: [
              for (var day = 1; day <= 7; day++)
                FilterChip(
                  key: AppTestKeys.scheduleDay(entry.id, day),
                  label: Text(BackupSchedule.weekdayLabels[day - 1]),
                  selected: entry.weekdays.contains(day),
                  onSelected: readOnly ? null : (selected) {
                    final next = Set<int>.of(entry.weekdays);
                    if (selected) {
                      next.add(day);
                    } else {
                      next.remove(day);
                    }
                    if (next.isNotEmpty) onChanged(entry.copyWith(weekdays: next));
                  },
                ),
            ],
          ),
          const SizedBox(height: 10),
          DropdownButtonFormField<String>(
            key: AppTestKeys.scheduleSelection(entry.id),
            initialValue: savedSelections.any((s) => s.id == entry.sourceSelectionId)
                ? entry.sourceSelectionId
                : '',
            isExpanded: true,
            decoration: InputDecoration(
              labelText: l10n.scheduleSourcesLabel,
              isDense: true,
              contentPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
            ),
            items: [
              DropdownMenuItem(value: '', child: Text(l10n.currentSelection)),
              for (final selection in savedSelections)
                DropdownMenuItem(
                  value: selection.id,
                  child: Text(
                    selection.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
            ],
            onChanged: readOnly
                ? null
                : (value) =>
                    onChanged(entry.copyWith(sourceSelectionId: value ?? '')),
          ),
          const SizedBox(height: 12),
          DropdownButtonFormField<int>(
            key: AppTestKeys.scheduleRecentDays(entry.id),
            initialValue: const [0, 2, 7, 30].contains(entry.recentDays) ? entry.recentDays : 0,
            isExpanded: true,
            decoration: InputDecoration(
              labelText: l10n.scheduleRecentDaysLabel,
              isDense: true,
              contentPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
            ),
            items: [
              DropdownMenuItem(value: 0, child: Text(l10n.filesAll)),
              for (final days in const [2, 7, 30])
                DropdownMenuItem(value: days, child: Text(l10n.filesLastDays(days))),
            ],
            onChanged: readOnly
                ? null
                : (value) => onChanged(entry.copyWith(recentDays: value ?? 0)),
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
