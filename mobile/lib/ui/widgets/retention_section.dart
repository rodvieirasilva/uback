import 'package:material_ui/material_ui.dart';

import '../../core/config/retention_settings.dart';
import '../../core/testing/test_keys.dart';

/// How many timestamped snapshots to keep on the destination, per source.
///
/// Only snapshot sources are listed - media keeps its YYYY/MM layout and is
/// never pruned by this setting.
class RetentionSection extends StatelessWidget {
  final RetentionSettings retention;
  final ValueChanged<RetentionSettings> onChanged;

  const RetentionSection({
    super.key,
    required this.retention,
    required this.onChanged,
  });

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          'RETENTION',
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
                  'Snapshots kept per source on the destination. Older timestamped '
                  'folders are removed after a successful backup.',
                  style: Theme.of(context)
                      .textTheme
                      .bodySmall
                      ?.copyWith(color: cs.onSurfaceVariant),
                ),
                const SizedBox(height: 10),
                _row(
                  context,
                  'Services (root folders)',
                  retention.services,
                  (value) => onChanged(retention.copyWith(services: value)),
                ),
                _row(
                  context,
                  'WhatsApp databases',
                  retention.whatsapp,
                  (value) => onChanged(retention.copyWith(whatsapp: value)),
                ),
                _row(
                  context,
                  'Contacts',
                  retention.contacts,
                  (value) => onChanged(retention.copyWith(contacts: value)),
                ),
                _row(
                  context,
                  'SMS',
                  retention.sms,
                  (value) => onChanged(retention.copyWith(sms: value)),
                ),
                _row(
                  context,
                  'Call logs',
                  retention.callLogs,
                  (value) => onChanged(retention.copyWith(callLogs: value)),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }

  Widget _row(
    BuildContext context,
    String label,
    int value,
    ValueChanged<int> onChanged,
  ) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 2),
      child: Row(
        children: [
          Expanded(
            child: Text(label, maxLines: 2),
          ),
          const SizedBox(width: 8),
          DropdownButton<int>(
            key: AppTestKeys.retentionField(label),
            value: value,
            items: [
              for (final option in RetentionSettings.options)
                DropdownMenuItem(value: option, child: Text('$option')),
            ],
            onChanged: (next) {
              if (next != null) onChanged(next);
            },
          ),
        ],
      ),
    );
  }
}
