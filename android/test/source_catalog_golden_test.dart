import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/backup/media_source.dart';
import 'package:uback/core/backup/native_bridge.dart';
import 'package:uback/core/config/app_config.dart';
import 'package:uback/core/config/custom_folder_config.dart';
import 'package:uback/core/backup/media_exporter.dart';

class _NoopBridge implements NativeBackupBridge {
  @override
  Future<PermissionState> checkPermissions() async => const PermissionState();
  @override
  Future<List<BackupItem>> discoverMedia({
    required Set<String> enabledSourceIds,
    List<CustomFolderConfig> customFolders = const [],
    int? perSourceLimit,
    String? whatsappKey,
  }) async =>
      const [];
  @override
  Future<String> getAppVersion() async => '0.0.0';
  @override
  Future<BackupProgress> getBackupStatus() async => const BackupProgress();
  @override
  Future<String> getDeviceName() async => 'android';
  @override
  Future<Map<String, MediaSourceStats>> getSourceStats({
    List<CustomFolderConfig> customFolders = const [],
    String? whatsappKey,
  }) async =>
      const {};
  @override
  Future<void> openAllFilesAccessSettings() async {}
  @override
  Future<FolderPickResult?> pickFolder() async => null;
  @override
  Stream<BackupProgress> progressStream() => const Stream.empty();
  @override
  Future<PermissionState> requestMediaPermissions() async => const PermissionState();
  @override
  Future<PermissionState> requestSnapshotPermissions(Set<String> snapshotSources) async =>
      const PermissionState();
  @override
  Future<void> startBackup({
    required AppSettings settings,
    required BackupMode mode,
    required String deviceFolder,
    required List<BackupItem> items,
  }) async {}
  @override
  Future<void> pauseBackup() async {}
  @override
  Future<void> resumeBackup() async {}
  @override
  Future<void> stopBackup() async {}
  @override
  Future<ConnectionTestResult> testConnection(AppSettings settings) async =>
      const ConnectionTestResult(ok: true, message: 'ok');
}

Map<String, String> _leafDestinations(List<MediaSource> sources) {
  final out = <String, String>{};
  void visit(MediaSource node) {
    if (node.children.isEmpty) {
      out[node.id] = node.destinationSlug;
    } else {
      node.children.forEach(visit);
    }
  }

  sources.forEach(visit);
  return out;
}

void main() {
  test('every built-in leaf keeps its pinned id and destination', () {
    final expected = <String, String>{
      'camera.images': 'camera',
      'camera.videos': 'camera',
      'camera.raw': 'camera/raw',
      'screenshots': 'screenshots',
      'screen_recordings': 'screen-recordings',
      'whatsapp.received.images': 'whatsapp/received/images',
      'whatsapp.received.videos': 'whatsapp/received/videos',
      'whatsapp.received.audios': 'whatsapp/received/audios',
      'whatsapp.received.documents': 'whatsapp/received/documents',
      'whatsapp.sent.images': 'whatsapp/sent/images',
      'whatsapp.sent.videos': 'whatsapp/sent/videos',
      'whatsapp.sent.audios': 'whatsapp/sent/audios',
      'whatsapp.sent.documents': 'whatsapp/sent/documents',
      'whatsapp.databases': 'whatsapp/databases',
      'whatsapp.deltas': 'whatsapp/deltas',
      'whatsapp_business.received.images': 'whatsapp-business/received/images',
      'whatsapp_business.received.videos': 'whatsapp-business/received/videos',
      'whatsapp_business.received.audios': 'whatsapp-business/received/audios',
      'whatsapp_business.received.documents': 'whatsapp-business/received/documents',
      'whatsapp_business.sent.images': 'whatsapp-business/sent/images',
      'whatsapp_business.sent.videos': 'whatsapp-business/sent/videos',
      'whatsapp_business.sent.audios': 'whatsapp-business/sent/audios',
      'whatsapp_business.sent.documents': 'whatsapp-business/sent/documents',
      'whatsapp_business.databases': 'whatsapp-business/databases',
      'whatsapp_business.deltas': 'whatsapp-business/deltas',
      'telegram.images': 'telegram/images',
      'telegram.videos': 'telegram/videos',
      'telegram.audios': 'telegram/audios',
      'telegram.documents': 'telegram/documents',
      'telegram.deltas': 'telegram/deltas',
      'editors.lightroom': 'editors/lightroom',
      'editors.snapseed': 'editors/snapseed',
      'editors.instagram': 'editors/instagram',
      'editors.other': 'editors/other',
      'recordings': 'recordings',
      'documents': 'documents',
      'downloads.media': 'downloads/media',
      'downloads.documents': 'downloads/documents',
      'downloads.other': 'downloads/other',
      'snapshots.contacts': 'snapshots/contacts',
      'snapshots.sms': 'snapshots/sms',
      'snapshots.call_logs': 'snapshots/call-logs',
    };
    if (!CompileTimeDefaults.enableTelegram) {
      expected.remove('telegram.deltas');
    }

    final actual = _leafDestinations(defaultMediaSources(_NoopBridge()));
    expect(actual, expected);
  });

  test('built-in group ids stay stable', () {
    final sources = defaultMediaSources(_NoopBridge());
    expect(
      sources.map((s) => s.id).toList(),
      [
        'camera',
        'screenshots',
        'screen_recordings',
        'whatsapp',
        'whatsapp_business',
        'telegram',
        'editors',
        'recordings',
        'documents',
        'downloads',
        'snapshots',
      ],
    );
    final groups = {
      'camera',
      'whatsapp',
      'whatsapp_business',
      'telegram',
      'editors',
      'downloads',
      'snapshots',
    };
    for (final source in sources) {
      expect(source.isGroup, groups.contains(source.id), reason: '${source.id} group state');
    }
  });
}
