import 'dart:convert';

import 'app_settings.dart';

/// Configuration for a backup destination (SMB or S3 / S3-compatible).
class SmbDestinationConfig {
  final String id;
  final String type; // 'smb_nas' or 's3'
  final String name;
  final bool enabled;
  final bool parallelEnabled;
  final String host;
  final int port;
  final String share;
  final String basePath;
  final String username;
  final String password;
  final String domain;

  const SmbDestinationConfig({
    required this.id,
    this.type = 'smb_nas',
    required this.name,
    this.enabled = true,
    this.parallelEnabled = false,
    required this.host,
    this.port = 445,
    required this.share,
    this.basePath = '',
    this.username = '',
    this.password = '',
    this.domain = '',
  });

  bool get isS3 => type == 's3';

  String get typeLabel => isS3 ? 'S3' : 'SMB';

  bool get isConfigured => host.trim().isNotEmpty && share.trim().isNotEmpty;

  String get displaySummary {
    final cleanBase = basePath.trim().replaceAll(RegExp(r'^/+|/+$'), '');
    final suffix = cleanBase.isEmpty ? '' : '/$cleanBase';
    if (isS3) {
      return 's3://${share.trim()}$suffix (${host.trim()})';
    }
    final portPart = port == 445 ? '' : ':$port';
    return 'smb://${host.trim()}$portPart/${share.trim()}$suffix';
  }

  SmbDestinationConfig copyWith({
    String? id,
    String? type,
    String? name,
    bool? enabled,
    bool? parallelEnabled,
    String? host,
    int? port,
    String? share,
    String? basePath,
    String? username,
    String? password,
    String? domain,
  }) =>
      SmbDestinationConfig(
        id: id ?? this.id,
        type: type ?? this.type,
        name: name ?? this.name,
        enabled: enabled ?? this.enabled,
        parallelEnabled: parallelEnabled ?? this.parallelEnabled,
        host: host ?? this.host,
        port: port ?? this.port,
        share: share ?? this.share,
        basePath: basePath ?? this.basePath,
        username: username ?? this.username,
        password: password ?? this.password,
        domain: domain ?? this.domain,
      );

  /// Projects this destination onto [base] so native SMB/S3 calls can execute against it.
  AppSettings toAppSettings(AppSettings base) => base.copyWith(
        destinationType: type,
        smbParallelEnabled: parallelEnabled,
        host: host.trim(),
        port: port,
        share: share.trim(),
        basePath: basePath.trim(),
        username: username.trim(),
        password: password,
        domain: domain.trim(),
      );

  /// Public metadata (no credentials) for plain SharedPreferences storage.
  Map<String, dynamic> toPublicJson() => {
        'id': id,
        'type': type,
        'name': name,
        'enabled': enabled,
        'parallelEnabled': parallelEnabled,
        'host': host,
        'port': port,
        'share': share,
        'basePath': basePath,
        'domain': domain,
      };

  factory SmbDestinationConfig.fromPublicJson(
    Map<String, dynamic> map, {
    String username = '',
    String password = '',
  }) =>
      SmbDestinationConfig(
        id: (map['id'] ?? '').toString(),
        type: (map['type'] ?? 'smb_nas').toString(),
        name: (map['name'] ?? '').toString(),
        enabled: map['enabled'] != false,
        parallelEnabled: map['parallelEnabled'] == true,
        host: (map['host'] ?? '').toString(),
        port: (map['port'] is int)
            ? map['port'] as int
            : int.tryParse((map['port'] ?? '445').toString()) ?? 445,
        share: (map['share'] ?? '').toString(),
        basePath: (map['basePath'] ?? '').toString(),
        domain: (map['domain'] ?? '').toString(),
        username: username,
        password: password,
      );

  static String encodePublicList(List<SmbDestinationConfig> list) =>
      jsonEncode(list.map((e) => e.toPublicJson()).toList());

  static List<Map<String, dynamic>> decodePublicMaps(String raw) {
    if (raw.trim().isEmpty) return const [];
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      return decoded.whereType<Map<String, dynamic>>().toList();
    } catch (_) {
      return const [];
    }
  }

  /// Decodes the build-time `[[destinations]]` list (credentials included) injected
  /// as `UBACK_DESTINATIONS`.
  static List<SmbDestinationConfig> decodeConfiguredList(String raw) {
    if (raw.trim().isEmpty) return const [];
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! List) return const [];
      final out = <SmbDestinationConfig>[];
      for (var i = 0; i < decoded.length; i++) {
        final entry = decoded[i];
        if (entry is! Map<String, dynamic>) continue;
        final name = (entry['name'] ?? '').toString().trim();
        final id = (entry['id'] ?? '').toString().trim();
        out.add(
          SmbDestinationConfig(
            id: id.isEmpty ? 'dest-${i + 1}' : id,
            type: (entry['type'] ?? 'smb_nas').toString(),
            name: name.isEmpty ? 'Destination ${i + 1}' : name,
            enabled: entry['enabled'] != false,
            parallelEnabled: entry['parallelEnabled'] == true,
            host: (entry['host'] ?? '').toString().trim(),
            port: (entry['port'] as num?)?.toInt() ??
                int.tryParse('${entry['port']}') ??
                445,
            share: (entry['share'] ?? '').toString().trim(),
            basePath: (entry['basePath'] ?? '').toString().trim(),
            username: (entry['username'] ?? '').toString().trim(),
            password: (entry['password'] ?? '').toString(),
            domain: (entry['domain'] ?? '').toString().trim(),
          ),
        );
      }
      return out;
    } catch (_) {
      return const [];
    }
  }
}
