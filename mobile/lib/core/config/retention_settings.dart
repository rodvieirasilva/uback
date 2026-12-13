import 'dart:convert';

/// How many timestamped snapshots to keep per source family on the destination.
///
/// Only sources backed up as snapshots have retention: root services, chat
/// databases and the contacts/SMS/call-log exports. Media uses YYYY/MM.
class RetentionSettings {
  final int services;
  final int whatsapp;
  final int contacts;
  final int sms;
  final int callLogs;

  const RetentionSettings({
    this.services = 5,
    this.whatsapp = 5,
    this.contacts = 10,
    this.sms = 10,
    this.callLogs = 10,
  });

  static const List<int> options = [1, 2, 3, 5, 10, 20, 50];

  RetentionSettings copyWith({
    int? services,
    int? whatsapp,
    int? contacts,
    int? sms,
    int? callLogs,
  }) =>
      RetentionSettings(
        services: services ?? this.services,
        whatsapp: whatsapp ?? this.whatsapp,
        contacts: contacts ?? this.contacts,
        sms: sms ?? this.sms,
        callLogs: callLogs ?? this.callLogs,
      );

  Map<String, int> toMap() => {
        'services': services,
        'whatsapp': whatsapp,
        'contacts': contacts,
        'sms': sms,
        'callLogs': callLogs,
      };

  factory RetentionSettings.fromMap(Map<String, dynamic> map) => RetentionSettings(
        services: _positive(map['services'], 5),
        whatsapp: _positive(map['whatsapp'], 5),
        contacts: _positive(map['contacts'], 10),
        sms: _positive(map['sms'], 10),
        callLogs: _positive(map['callLogs'], 10),
      );

  static int _positive(Object? value, int fallback) {
    final parsed = value is num ? value.toInt() : int.tryParse('$value');
    return parsed != null && parsed > 0 ? parsed : fallback;
  }

  String encode() => jsonEncode(toMap());

  static RetentionSettings decode(String? raw) {
    if (raw == null || raw.trim().isEmpty) return const RetentionSettings();
    try {
      final decoded = jsonDecode(raw);
      if (decoded is! Map<String, dynamic>) return const RetentionSettings();
      return RetentionSettings.fromMap(decoded);
    } catch (_) {
      return const RetentionSettings();
    }
  }
}
