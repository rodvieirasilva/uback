import '../backup/media_exporter.dart';

/// Lightweight O(1) persistent checkpoint cursor (< 200 bytes JSON) used to resume
/// huge multi-thousand-file backup queues across app restarts without storing megabytes in SharedPreferences.
class CheckpointCursor {
  final int cursorCreatedAtMs;
  final String cursorFileName;
  final int remainingFiles;
  final int remainingBytes;

  const CheckpointCursor({
    required this.cursorCreatedAtMs,
    required this.cursorFileName,
    required this.remainingFiles,
    required this.remainingBytes,
  });

  factory CheckpointCursor.fromMap(Map<Object?, Object?> map) => CheckpointCursor(
        cursorCreatedAtMs: (map['cursorCreatedAtMs'] as num?)?.toInt() ?? 0,
        cursorFileName: (map['cursorFileName'] as String?) ?? '',
        remainingFiles: (map['remainingFiles'] as num?)?.toInt() ?? 0,
        remainingBytes: (map['remainingBytes'] as num?)?.toInt() ?? 0,
      );

  Map<String, dynamic> toMap() => {
        'cursorCreatedAtMs': cursorCreatedAtMs,
        'cursorFileName': cursorFileName,
        'remainingFiles': remainingFiles,
        'remainingBytes': remainingBytes,
      };

  /// Returns true if [item] is at or after this stopped cursor in global oldest-first order.
  bool includes(BackupItem item) {
    final itemMs = item.createdAt.millisecondsSinceEpoch;
    if (itemMs > cursorCreatedAtMs) return true;
    if (itemMs < cursorCreatedAtMs) return false;
    return item.fileName.compareTo(cursorFileName) >= 0;
  }
}
