/// Source presets used by scheduled gallery auto-sync.
abstract final class GalleryPresets {
  static const String gallery = 'gallery';
  static const String galleryChats = 'gallery_chats';
  static const String current = 'current';
  static const String custom = 'custom';

  static const List<String> all = [gallery, galleryChats, current, custom];

  /// MediaStore-backed images/videos plus DCIM RAW and screenshots.
  static const Set<String> gallerySourceIds = {
    'camera.images',
    'camera.videos',
    'camera.raw',
    'screenshots',
  };

  static bool isChatSource(String id) =>
      id.startsWith('whatsapp.') ||
      id.startsWith('whatsapp_business.') ||
      id.startsWith('telegram.');

  /// Resolves [preset] against the sources currently registered on this device.
  static Set<String> resolve(
    String preset, {
    required Set<String> currentEnabled,
    required Iterable<String> availableIds,
  }) {
    switch (preset) {
      case gallery:
        return {...gallerySourceIds};
      case galleryChats:
        return {
          ...gallerySourceIds,
          ...availableIds.where(isChatSource),
        };
      case custom:
      case current:
      default:
        return {...currentEnabled};
    }
  }
}
