import 'package:material_ui/material_ui.dart';

import '../../core/config/source_selection.dart';
import '../../core/testing/test_keys.dart';

/// Manages the reusable source selections used by schedules.
///
/// Selections are created from the current Home selection (or updated there),
/// applied from Home, and deleted here.
class SelectionsSection extends StatelessWidget {
  final List<SourceSelection> selections;
  final String activeSelectionId;
  final Future<SourceSelection> Function(String name) onCreate;
  final Future<void> Function(String id) onApply;
  final Future<void> Function(String id) onDelete;

  const SelectionsSection({
    super.key,
    required this.selections,
    required this.activeSelectionId,
    required this.onCreate,
    required this.onApply,
    required this.onDelete,
  });

  Future<void> _add(BuildContext context) async {
    final nameCtrl = TextEditingController();
    final name = await showDialog<String>(
      context: context,
      builder: (dialogCtx) => AlertDialog(
        title: const Text('Save current sources'),
        content: TextField(
          controller: nameCtrl,
          autofocus: true,
          decoration: const InputDecoration(
            labelText: 'Selection name',
            hintText: 'Nightly',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogCtx),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(dialogCtx, nameCtrl.text.trim()),
            child: const Text('Save'),
          ),
        ],
      ),
    );
    nameCtrl.dispose();
    if (name != null && name.isNotEmpty) await onCreate(name);
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text(
          'SELECTIONS',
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
                  'Saved source sets. Create one from the sources selected on the Home screen; '
                  'schedules can back up any of them.',
                  style: Theme.of(context)
                      .textTheme
                      .bodySmall
                      ?.copyWith(color: cs.onSurfaceVariant),
                ),
                if (selections.isEmpty)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 8),
                    child: Text(
                      'No saved selections yet.',
                      style: Theme.of(context)
                          .textTheme
                          .bodySmall
                          ?.copyWith(color: cs.onSurfaceVariant),
                    ),
                  )
                else
                  for (final selection in selections)
                    ListTile(
                      key: AppTestKeys.savedSelectionEntry(selection.id),
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      leading: Icon(
                        selection.id == activeSelectionId
                            ? Icons.lock_outline
                            : Icons.bookmark_outline,
                      ),
                      title: Text(
                        selection.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                      subtitle: Text('${selection.sourceIds.length} sources'),
                      trailing: IconButton(
                        key: AppTestKeys.savedSelectionDelete(selection.id),
                        tooltip: 'Delete selection',
                        icon: const Icon(Icons.delete_outline),
                        onPressed: () => onDelete(selection.id),
                      ),
                      onTap: () => onApply(selection.id),
                    ),
                const SizedBox(height: 6),
                Align(
                  alignment: Alignment.centerLeft,
                  child: OutlinedButton.icon(
                    key: AppTestKeys.saveSelectionButton,
                    onPressed: () => _add(context),
                    icon: const Icon(Icons.bookmark_add_outlined, size: 18),
                    label: const Text('Save current sources as selection'),
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}
