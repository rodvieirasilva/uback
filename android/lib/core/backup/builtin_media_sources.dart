import '../config/app_config.dart';
import '../config/custom_folder_config.dart';
import 'media_source.dart';
import 'native_bridge.dart';

BridgeMediaSource _whatsAppTree(
  NativeBackupBridge bridge, {
  required String idPrefix,
  required String title,
  required String remotePrefix,
}) {
  return BridgeMediaSource(
    bridge: bridge,
    id: idPrefix,
    displayName: title,
    subtitle: 'Received, Sent & Chat Databases',
    destinationSlug: remotePrefix,
    children: [
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.received',
        displayName: 'Received',
        subtitle: 'Incoming media & documents',
        destinationSlug: '$remotePrefix/received',
        children: [
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.images',
            displayName: 'Images',
            subtitle: '$title Images',
            destinationSlug: '$remotePrefix/received/images',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.videos',
            displayName: 'Videos',
            subtitle: '$title Video',
            destinationSlug: '$remotePrefix/received/videos',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.audios',
            displayName: 'Audios & Voice Notes',
            subtitle: '$title Audio & Voice Notes',
            destinationSlug: '$remotePrefix/received/audios',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.received.documents',
            displayName: 'Documents',
            subtitle: '$title Documents (PDF, Office, etc.)',
            destinationSlug: '$remotePrefix/received/documents',
          ),
        ],
      ),
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.sent',
        displayName: 'Sent',
        subtitle: 'Outgoing media & documents',
        destinationSlug: '$remotePrefix/sent',
        children: [
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.images',
            displayName: 'Images',
            subtitle: '$title Images/Sent',
            destinationSlug: '$remotePrefix/sent/images',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.videos',
            displayName: 'Videos',
            subtitle: '$title Video/Sent',
            destinationSlug: '$remotePrefix/sent/videos',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.audios',
            displayName: 'Audios',
            subtitle: '$title Audio/Sent',
            destinationSlug: '$remotePrefix/sent/audios',
          ),
          BridgeMediaSource(
            bridge: bridge,
            id: '$idPrefix.sent.documents',
            displayName: 'Documents',
            subtitle: '$title Documents/Sent',
            destinationSlug: '$remotePrefix/sent/documents',
          ),
        ],
      ),
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.databases',
        displayName: 'Chat Databases (Read-Only)',
        subtitle: '$title Databases & Backups (never deleted)',
        destinationSlug: '$remotePrefix/databases',
      ),
      BridgeMediaSource(
        bridge: bridge,
        id: '$idPrefix.deltas',
        displayName: 'Incremental Chat Deltas (.db)',
        subtitle: 'Decrypts .crypt15 with 64-digit key; exports only new rows',
        destinationSlug: '$remotePrefix/deltas',
      ),
    ],
  );
}

/// Full hierarchical registry of built-in and user-configured [MediaSource] trees.

List<MediaSource> buildBuiltInMediaSources(
  NativeBackupBridge bridge, {
  List<CustomFolderConfig> customFolders = const [],
}) {
  return [
    BridgeMediaSource(
      bridge: bridge,
      id: 'camera',
      displayName: 'Camera',
      subtitle: 'DCIM/Camera & Expert RAW',
      destinationSlug: 'camera',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'camera.images',
          displayName: 'Images',
          subtitle: 'Camera photos',
          destinationSlug: 'camera',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'camera.videos',
          displayName: 'Videos',
          subtitle: 'Camera videos',
          destinationSlug: 'camera',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'camera.raw',
          displayName: 'Expert RAW',
          subtitle: 'DCIM/Expert RAW (.dng)',
          destinationSlug: 'camera/raw',
        ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'screenshots',
      displayName: 'Screenshots',
      subtitle: 'DCIM & Pictures/Screenshots',
      destinationSlug: 'screenshots',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'screen_recordings',
      displayName: 'Screen Recordings',
      subtitle: 'DCIM/Screen recordings & Movies/Screenrecords',
      destinationSlug: 'screen-recordings',
    ),
    _whatsAppTree(
      bridge,
      idPrefix: 'whatsapp',
      title: 'WhatsApp',
      remotePrefix: 'whatsapp',
    ),
    _whatsAppTree(
      bridge,
      idPrefix: 'whatsapp_business',
      title: 'WhatsApp Business',
      remotePrefix: 'whatsapp-business',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'telegram',
      displayName: 'Telegram',
      subtitle: 'Images, Videos, Audios & Documents',
      destinationSlug: 'telegram',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.images',
          displayName: 'Images',
          subtitle: 'Telegram Images',
          destinationSlug: 'telegram/images',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.videos',
          displayName: 'Videos',
          subtitle: 'Telegram Video',
          destinationSlug: 'telegram/videos',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.audios',
          displayName: 'Audios',
          subtitle: 'Telegram Audio',
          destinationSlug: 'telegram/audios',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'telegram.documents',
          displayName: 'Documents',
          subtitle: 'Telegram Documents',
          destinationSlug: 'telegram/documents',
        ),
        if (CompileTimeDefaults.enableTelegram)
          BridgeMediaSource(
            bridge: bridge,
            id: 'telegram.deltas',
            displayName: 'Incremental Chat Deltas (.db)',
            subtitle: 'Syncs new Telegram messages via TDLib',
            destinationSlug: 'telegram/deltas',
          ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'editors',
      displayName: 'Photo Editors & Social',
      subtitle: 'Lightroom, Snapseed, Instagram & Restored',
      destinationSlug: 'editors',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.lightroom',
          displayName: 'Lightroom',
          subtitle: 'Pictures/Lightroom',
          destinationSlug: 'editors/lightroom',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.snapseed',
          displayName: 'Snapseed',
          subtitle: 'Pictures/Snapseed',
          destinationSlug: 'editors/snapseed',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.instagram',
          displayName: 'Instagram',
          subtitle: 'Pictures & Movies/Instagram',
          destinationSlug: 'editors/instagram',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'editors.other',
          displayName: 'Restored & Canva',
          subtitle: 'DCIM/Restored, Canva, Pinterest',
          destinationSlug: 'editors/other',
        ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'recordings',
      displayName: 'Recorded Audios',
      subtitle: 'Voice Recorder & Recordings',
      destinationSlug: 'recordings',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'documents',
      displayName: 'Documents',
      subtitle: 'Internal /Documents folder',
      destinationSlug: 'documents',
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'downloads',
      displayName: 'Downloads',
      subtitle: '/Download (opt-in)',
      destinationSlug: 'downloads',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'downloads.media',
          displayName: 'Images & Videos',
          subtitle: 'Downloaded photos & videos',
          destinationSlug: 'downloads/media',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'downloads.documents',
          displayName: 'Documents & PDFs',
          subtitle: 'PDF, Office, CSV, Markdown',
          destinationSlug: 'downloads/documents',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'downloads.other',
          displayName: 'Other Files',
          subtitle: 'Archives, APKs & other downloads',
          destinationSlug: 'downloads/other',
        ),
      ],
    ),
    BridgeMediaSource(
      bridge: bridge,
      id: 'snapshots',
      displayName: 'Device Snapshots',
      subtitle: 'Read-only Contacts, SMS & Call Logs exports',
      destinationSlug: 'snapshots',
      children: [
        BridgeMediaSource(
          bridge: bridge,
          id: 'snapshots.contacts',
          displayName: 'Contacts (.vcf)',
          subtitle: 'Export contacts vCard snapshot',
          destinationSlug: 'snapshots/contacts',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'snapshots.sms',
          displayName: 'SMS Messages (.json)',
          subtitle: 'Export SMS snapshot',
          destinationSlug: 'snapshots/sms',
        ),
        BridgeMediaSource(
          bridge: bridge,
          id: 'snapshots.call_logs',
          displayName: 'Call Logs (.json)',
          subtitle: 'Export call history snapshot',
          destinationSlug: 'snapshots/call-logs',
        ),
      ],
    ),
    if (customFolders.isNotEmpty)
      BridgeMediaSource(
        bridge: bridge,
        id: 'custom',
        displayName: 'Custom Folders',
        subtitle: 'User-configured device folders',
        destinationSlug: 'custom',
        children: [
          for (final folder in customFolders)
            BridgeMediaSource(
              bridge: bridge,
              id: folder.id,
              displayName: folder.displayName,
              subtitle: folder.relativePath,
              destinationSlug: 'custom/${folder.slug}',
            ),
        ],
      ),
  ];
}
