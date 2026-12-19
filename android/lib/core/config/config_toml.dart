import 'dart:convert';

import 'app_settings.dart';
import 'retention_settings.dart';
import 'schedule_settings.dart';
import 'smb_destination_config.dart';
import 'source_selection.dart';

/// Accepted rclone read-back scopes ("none" trusts rclone's own copy checks).
const Set<String> _rcloneVerifyValues = {'files', 'folder', 'none'};

/// Result of importing a TOML config: either settings plus warnings, or errors.
class ConfigImportResult {
  final AppSettings? settings;
  final List<String> errors;
  final List<String> warnings;

  const ConfigImportResult({this.settings, this.errors = const [], this.warnings = const []});

  bool get ok => settings != null && errors.isEmpty;
}

/// Encodes the runtime configuration as the same TOML schema used by
/// `config.toml`, and parses it back with validation.
abstract final class ConfigToml {
  static const int schemaVersion = 1;

  // ---------------------------------------------------------------- export

  static String encode(AppSettings settings) {
    final out = StringBuffer()
      ..writeln('# UBack configuration export')
      ..writeln('# Contains credentials - keep it private.')
      ..writeln('schema_version = $schemaVersion')
      ..writeln()
      ..writeln('[device]')
      ..writeln('folder = ${_value(settings.deviceFolderOverride)}')
      ..writeln();

    final destinations = [
      if (settings.primaryDestinationEnabled)
        SmbDestinationConfig(
          id: 'primary',
          type: settings.destinationType,
          name: settings.destinationType == 's3' ? 'S3' : 'NAS',
          enabled: true,
          parallelEnabled: settings.smbParallelEnabled,
          host: settings.host,
          port: settings.port,
          share: settings.share,
          basePath: settings.basePath,
          username: settings.username,
          password: settings.password,
          domain: settings.domain,
        ),
      ...settings.extraDestinations,
    ];
    for (final dest in destinations) {
      out
        ..writeln('[[destinations]]')
        ..writeln('type = ${_value(dest.type)}')
        ..writeln('name = ${_value(dest.name)}')
        ..writeln('enabled = ${_value(dest.enabled)}')
        ..writeln('host = ${_value(dest.host)}')
        ..writeln('port = ${_value(dest.port)}')
        ..writeln('share = ${_value(dest.share)}')
        ..writeln('base_path = ${_value(dest.basePath)}')
        ..writeln('username = ${_value(dest.username)}')
        ..writeln('password = ${_value(dest.password)}')
        ..writeln('domain = ${_value(dest.domain)}')
        ..writeln('parallel_enabled = ${_value(dest.parallelEnabled)}')
        ..writeln();
    }

    out
      ..writeln('[whatsapp]')
      ..writeln('backup_key_64 = ${_value(settings.whatsappKey)}')
      ..writeln()
      ..writeln('[telegram]')
      ..writeln('enabled = ${_value(settings.telegramApiId.isNotEmpty)}')
      ..writeln('api_id = ${_value(settings.telegramApiId)}')
      ..writeln('api_hash = ${_value(settings.telegramApiHash)}')
      ..writeln('phone_number = ${_value(settings.telegramPhone)}')
      ..writeln('password = ${_value(settings.telegramPassword)}')
      ..writeln()
      ..writeln('[schedule]')
      ..writeln('enabled = ${_value(settings.schedule.enabled)}')
      ..writeln('wifi_only = ${_value(settings.schedule.wifiOnly)}')
      ..writeln('charging_only = ${_value(settings.schedule.chargingOnly)}')
      ..writeln('gallery_auto_sync = ${_value(settings.schedule.galleryAutoSync)}')
      ..writeln('home_ssid = ${_value(settings.schedule.homeSsid)}')
      ..writeln('battery_floor = ${_value(settings.schedule.batteryFloorPercent)}')
      ..writeln('batch_limit = ${_value(settings.schedule.batchLimit)}')
      ..writeln('max_run_minutes = ${_value(settings.schedule.maxRunMinutes)}')
      ..writeln('mode = ${_value(settings.schedule.mode)}')
      ..writeln();
    for (final job in settings.schedule.schedules) {
      out
        ..writeln('[[schedule.jobs]]')
        ..writeln('id = ${_value(job.id)}')
        ..writeln('days = ${_value(job.weekdays.toList()..sort())}')
        ..writeln('hour = ${_value(job.hour)}')
        ..writeln('minute = ${_value(job.minute)}')
        ..writeln('enabled = ${_value(job.enabled)}')
        ..writeln('recent_days = ${_value(job.recentDays)}')
        ..writeln('selection = ${_value(_selectionKey(settings, job.sourceSelectionId))}');
      if (job.mode != null) {
        out.writeln('mode = ${_value(job.mode)}');
      }
      if (job.engine != null) {
        out.writeln('engine = ${_value(job.engine)}');
      }
      if (job.rcloneRoot != null) {
        out.writeln('rclone_root = ${_value(job.rcloneRoot)}');
      }
      if (job.rcloneVerify != null) {
        out.writeln('rclone_verify = ${_value(job.rcloneVerify)}');
      }
      if (job.rcloneArgs != null) {
        out.writeln('rclone_args = ${_value(job.rcloneArgs)}');
      }
      if (job.batchLimit != null) {
        out.writeln('batch_limit = ${_value(job.batchLimit)}');
      }
      if (job.maxRunMinutes != null) {
        out.writeln('max_run_minutes = ${_value(job.maxRunMinutes)}');
      }
      out.writeln();
    }

    out
      ..writeln('[rclone]')
      ..writeln('enabled = ${_value(settings.schedule.rcloneEnabled)}')
      ..writeln('path = ${_value(settings.schedule.rclonePath)}')
      ..writeln('root = ${_value(settings.schedule.rcloneRoot)}')
      ..writeln('verify = ${_value(settings.schedule.rcloneVerify)}')
      ..writeln('args = ${_value(settings.schedule.rcloneArgs)}')
      ..writeln();

    out
      ..writeln('[rootservice]')
      ..writeln('enabled = ${_value(settings.schedule.rootServiceEnabled)}')
      ..writeln();

    out
      ..writeln('[selections]')
      ..writeln('active = ${_value(settings.activeSelectionId)}')
      ..writeln();
    for (final selection in settings.savedSelections) {
      out
        ..writeln('[selections.${_bareKey(selection.id.replaceFirst('sel.', ''))}]')
        ..writeln('id = ${_value(selection.id)}')
        ..writeln('name = ${_value(selection.name)}')
        ..writeln('sources = ${_value(selection.sourceIds.toList()..sort())}');
      if (selection.groupIds.isNotEmpty) {
        out.writeln('groups = ${_value(selection.groupIds.toList()..sort())}');
      }
      out.writeln();
    }

    final retention = settings.retention;
    out
      ..writeln('[retention]')
      ..writeln('services = ${_value(retention.services)}')
      ..writeln('whatsapp = ${_value(retention.whatsapp)}')
      ..writeln('contacts = ${_value(retention.contacts)}')
      ..writeln('sms = ${_value(retention.sms)}')
      ..writeln('call_logs = ${_value(retention.callLogs)}')
      ..writeln()
      ..writeln('[backup]')
      ..writeln('enabled_sources = ${_value(settings.enabledSourceIds.toList()..sort())}');
    return '${out.toString().trimRight()}\n';
  }

  static String _selectionKey(AppSettings settings, String selectionId) {
    if (selectionId.isEmpty) return '';
    for (final selection in settings.savedSelections) {
      if (selection.id == selectionId) {
        return selection.id.startsWith('sel.') ? selection.id.substring(4) : selection.id;
      }
    }
    return selectionId;
  }

  // ---------------------------------------------------------------- import

  static ConfigImportResult decode(
    String raw, {
    required AppSettings current,
    required Set<String> availableSourceIds,
    required bool telegramSupported,
    required Set<String> destinationTypes,
    Set<String> availableGroupIds = const {},
  }) {
    final Map<String, dynamic> data;
    try {
      data = TomlLite.parse(raw);
    } on FormatException catch (e) {
      return ConfigImportResult(errors: [e.message]);
    }

    final errors = <String>[];
    final warnings = <String>[];

    final version = data['schema_version'];
    if (version != null && (version is! int || version > schemaVersion)) {
      errors.add('Unsupported schema_version: $version (this build supports $schemaVersion)');
    }
    if (data.containsKey('sources')) {
      warnings.add('The [sources] tree is a build-time setting and was ignored.');
    }

    final device = _map(data['device']);
    final deviceFolder = _string(device['folder']);

    final destinations = <SmbDestinationConfig>[];
    final rawDestinations = data['destinations'];
    if (rawDestinations is List) {
      for (var i = 0; i < rawDestinations.length; i++) {
        final entry = _map(rawDestinations[i]);
        final type = _string(entry['type']).isEmpty ? 'smb_nas' : _string(entry['type']);
        if (!destinationTypes.contains(type)) {
          errors.add('Destination ${i + 1}: unsupported type "$type"');
          continue;
        }
        final host = _string(entry['host']);
        final share = _string(entry['share']);
        if (host.isEmpty || share.isEmpty) {
          errors.add('Destination ${i + 1}: host and share are required');
          continue;
        }
        destinations.add(
          SmbDestinationConfig(
            id: _string(entry['id']).isEmpty ? 'dest-${i + 1}' : _string(entry['id']),
            type: type,
            name: _string(entry['name']).isEmpty ? 'Destination ${i + 1}' : _string(entry['name']),
            enabled: entry['enabled'] as bool? ?? true,
            parallelEnabled: entry['parallel_enabled'] as bool? ?? false,
            host: host,
            port: entry['port'] is int ? entry['port'] as int : 445,
            share: share,
            basePath: _string(entry['base_path']),
            username: _string(entry['username']),
            password: _string(entry['password']),
            domain: _string(entry['domain']),
          ),
        );
      }
    }

    final selections = <SourceSelection>[];
    final rawSelections = _map(data['selections']);
    var activeSelectionId = _string(rawSelections['active']);
    for (final entry in rawSelections.entries) {
      if (entry.key == 'active') continue;
      final spec = _map(entry.value);
      final id = _string(spec['id']).isEmpty ? 'sel.${entry.key}' : _string(spec['id']);
      final sources = _stringList(spec['sources']);
      final groups = _stringList(spec['groups']);
      final unknown = sources.where((s) => !availableSourceIds.contains(s)).toList();
      if (unknown.isNotEmpty) {
        warnings.add('Selection ${entry.key}: unknown sources ignored: ${unknown.join(', ')}');
      }
      if (availableGroupIds.isNotEmpty) {
        final unknownGroups = groups.where((g) => !availableGroupIds.contains(g)).toList();
        if (unknownGroups.isNotEmpty) {
          warnings.add(
            'Selection ${entry.key}: unknown groups ignored: ${unknownGroups.join(', ')}',
          );
        }
      }
      selections.add(
        SourceSelection(
          id: id,
          name: _string(spec['name']).isEmpty ? entry.key : _string(spec['name']),
          sourceIds: sources.where(availableSourceIds.contains).toSet(),
          groupIds: availableGroupIds.isEmpty
              ? groups.toSet()
              : groups.where(availableGroupIds.contains).toSet(),
        ),
      );
    }
    if (activeSelectionId.isNotEmpty && !selections.any((s) => s.id == activeSelectionId)) {
      errors.add('Active selection "$activeSelectionId" is not defined');
    }

    final scheduleMap = _map(data['schedule']);
    final scheduleMode = _string(scheduleMap['mode']);
    if (scheduleMode.isNotEmpty && scheduleMode != 'copy' && scheduleMode != 'crop') {
      errors.add('Schedule: mode must be "copy" or "crop"');
    }
    final jobs = <BackupSchedule>[];
    final rawJobs = scheduleMap['jobs'];
    if (rawJobs is List) {
      for (var i = 0; i < rawJobs.length; i++) {
        final job = _map(rawJobs[i]);
        final id = _string(job['id']).isEmpty ? 'job-${i + 1}' : _string(job['id']);
        final days = (_list(job['days']).whereType<num>().map((e) => e.toInt()))
            .where((d) => d >= 1 && d <= 7)
            .toSet();
        if (days.isEmpty) errors.add('Schedule "$id": days must be 1..7');
        final hour = (job['hour'] as num?)?.toInt() ?? 0;
        final minute = (job['minute'] as num?)?.toInt() ?? 0;
        if (hour < 0 || hour > 23) errors.add('Schedule "$id": hour must be 0..23');
        if (minute < 0 || minute > 59) errors.add('Schedule "$id": minute must be 0..59');
        final selectionKey = _string(job['selection']);
        final selectionId = selectionKey.isEmpty
            ? ''
            : (selectionKey.startsWith('sel.') ? selectionKey : 'sel.$selectionKey');
        if (selectionId.isNotEmpty && !selections.any((s) => s.id == selectionId)) {
          errors.add('Schedule "$id" references unknown selection "$selectionKey"');
        }
        final jobBatchLimit = (job['batch_limit'] as num?)?.toInt();
        if (jobBatchLimit != null && jobBatchLimit < 0) {
          errors.add('Schedule "$id": batch_limit must be >= 0 (0 = unlimited)');
        }
        final jobMaxRun = (job['max_run_minutes'] as num?)?.toInt();
        if (jobMaxRun != null && jobMaxRun < 0) {
          errors.add('Schedule "$id": max_run_minutes must be >= 0 (0 = unlimited)');
        }
        final jobMode = _string(job['mode']);
        if (jobMode.isNotEmpty && jobMode != 'copy' && jobMode != 'crop') {
          errors.add('Schedule "$id": mode must be "copy" or "crop"');
        }
        final jobEngine = _string(job['engine']);
        if (jobEngine.isNotEmpty && !const {'smb', 'rclone', 'rootservice'}.contains(jobEngine)) {
          errors.add('Schedule "$id": engine must be "smb", "rclone" or "rootservice"');
        }
        final rawJobRcloneArgs = job['rclone_args'];
        if (rawJobRcloneArgs != null && rawJobRcloneArgs is! List) {
          errors.add('Schedule "$id": rclone_args must be a list');
        }
        final jobRcloneVerify = _string(job['rclone_verify']);
        if (jobRcloneVerify.isNotEmpty && !_rcloneVerifyValues.contains(jobRcloneVerify)) {
          errors.add('Schedule "$id": rclone_verify must be "files", "folder" or "none"');
        }
        jobs.add(
          BackupSchedule(
            id: id,
            weekdays: days.isEmpty ? const {1, 2, 3, 4, 5, 6, 7} : days,
            hour: hour.clamp(0, 23),
            minute: minute.clamp(0, 59),
            enabled: job['enabled'] as bool? ?? true,
            sourceSelectionId: selectionId,
            recentDays: ((job['recent_days'] as num?)?.toInt() ?? 0).clamp(0, 3650),
            batchLimit: jobBatchLimit?.clamp(0, 100000),
            maxRunMinutes: jobMaxRun?.clamp(0, 10080),
            mode: (jobMode == 'copy' || jobMode == 'crop') ? jobMode : null,
            engine: const {'smb', 'rclone', 'rootservice'}.contains(jobEngine)
                ? jobEngine
                : null,
            rcloneRoot: job['rclone_root'] is bool ? job['rclone_root'] as bool : null,
            rcloneVerify: _rcloneVerifyValues.contains(jobRcloneVerify)
                ? jobRcloneVerify
                : null,
            rcloneArgs: rawJobRcloneArgs is List
                ? rawJobRcloneArgs
                    .whereType<String>()
                    .where((a) => a.trim().isNotEmpty)
                    .toList(growable: false)
                : null,
          ),
        );
      }
    }

    final telegram = _map(data['telegram']);
    final telegramEnabled = telegram['enabled'] as bool?;
    final telegramWanted = telegram.isNotEmpty &&
        (telegramEnabled ??
            (_string(telegram['api_id']).isNotEmpty ||
                _string(telegram['api_hash']).isNotEmpty));
    if (telegramWanted && !telegramSupported) {
      errors.add('Telegram is configured but this UBack build does not support it.');
    }

    final rcloneMap = _map(data['rclone']);
    final rawRcloneArgs = rcloneMap['args'];
    if (rawRcloneArgs != null && rawRcloneArgs is! List) {
      errors.add('[rclone]: args must be a list');
    }
    final rcloneVerifyRaw = _string(rcloneMap['verify']);
    if (rcloneVerifyRaw.isNotEmpty && !_rcloneVerifyValues.contains(rcloneVerifyRaw)) {
      errors.add('[rclone]: verify must be "files", "folder" or "none"');
    }
    final rcloneArgs = rawRcloneArgs is List
        ? rawRcloneArgs
            .whereType<String>()
            .where((a) => a.trim().isNotEmpty)
            .toList(growable: false)
        : current.schedule.rcloneArgs;

    final rootServiceMap = _map(data['rootservice']);

    final retentionMap = _map(data['retention']);
    final backupMap = _map(data['backup']);
    final enabledSources = _stringList(backupMap['enabled_sources']);
    final unknownSources = enabledSources.where((s) => !availableSourceIds.contains(s)).toList();
    if (unknownSources.isNotEmpty) {
      warnings.add('Unknown sources ignored: ${unknownSources.join(', ')}');
    }

    if (errors.isNotEmpty) {
      return ConfigImportResult(errors: errors, warnings: warnings);
    }

    final primary = destinations.where((d) => d.enabled).firstOrNull ?? destinations.firstOrNull;
    final extras = primary == null
        ? const <SmbDestinationConfig>[]
        : destinations.where((d) => d.id != primary.id).toList(growable: false);

    final settings = current.copyWith(
      destinationType: primary?.type ?? current.destinationType,
      host: primary?.host ?? current.host,
      port: primary?.port ?? current.port,
      share: primary?.share ?? current.share,
      basePath: primary?.basePath ?? current.basePath,
      username: primary?.username ?? current.username,
      password: primary?.password ?? current.password,
      domain: primary?.domain ?? current.domain,
      smbParallelEnabled: primary?.parallelEnabled ?? current.smbParallelEnabled,
      primaryDestinationEnabled: primary?.enabled ?? current.primaryDestinationEnabled,
      extraDestinations: extras,
      deviceFolderOverride: deviceFolder.isEmpty ? current.deviceFolderOverride : deviceFolder,
      whatsappKey: _string(_map(data['whatsapp'])['backup_key_64']),
      telegramApiId: telegramWanted ? _string(telegram['api_id']) : '',
      telegramApiHash: telegramWanted ? _string(telegram['api_hash']) : '',
      telegramPhone: telegramWanted ? _string(telegram['phone_number']) : '',
      telegramPassword: telegramWanted ? _string(telegram['password']) : '',
      savedSelections: selections,
      activeSelectionId: activeSelectionId,
      enabledSourceIds: enabledSources.isEmpty
          ? current.enabledSourceIds
          : enabledSources.where(availableSourceIds.contains).toSet(),
      schedule: current.schedule.copyWith(
        enabled: scheduleMap['enabled'] as bool? ?? current.schedule.enabled,
        wifiOnly: scheduleMap['wifi_only'] as bool? ?? true,
        chargingOnly: scheduleMap['charging_only'] as bool? ?? false,
        galleryAutoSync: scheduleMap['gallery_auto_sync'] as bool? ?? false,
        homeSsid: _string(scheduleMap['home_ssid']),
        batteryFloorPercent: ((scheduleMap['battery_floor'] as num?)?.toInt() ?? 20).clamp(0, 100),
        batchLimit: ((scheduleMap['batch_limit'] as num?)?.toInt() ?? 200).clamp(0, 100000),
        maxRunMinutes: ((scheduleMap['max_run_minutes'] as num?)?.toInt() ?? 30).clamp(0, 10080),
        mode: (scheduleMode == 'copy' || scheduleMode == 'crop') ? scheduleMode : 'copy',
        rcloneEnabled: rcloneMap['enabled'] as bool? ?? current.schedule.rcloneEnabled,
        rclonePath: rcloneMap.containsKey('path')
            ? _string(rcloneMap['path'])
            : current.schedule.rclonePath,
        rcloneRoot: rcloneMap['root'] as bool? ?? current.schedule.rcloneRoot,
        rcloneArgs: rcloneArgs,
        rcloneVerify: _rcloneVerifyValues.contains(rcloneVerifyRaw)
            ? rcloneVerifyRaw
            : current.schedule.rcloneVerify,
        rootServiceEnabled:
            rootServiceMap['enabled'] as bool? ?? current.schedule.rootServiceEnabled,
        schedules: jobs.isEmpty ? current.schedule.schedules : jobs,
      ),
      retention: RetentionSettings(
        services: ((retentionMap['services'] as num?)?.toInt() ?? current.retention.services)
            .clamp(1, 1000),
        whatsapp: ((retentionMap['whatsapp'] as num?)?.toInt() ?? current.retention.whatsapp)
            .clamp(1, 1000),
        contacts: ((retentionMap['contacts'] as num?)?.toInt() ?? current.retention.contacts)
            .clamp(1, 1000),
        sms: ((retentionMap['sms'] as num?)?.toInt() ?? current.retention.sms).clamp(1, 1000),
        callLogs: ((retentionMap['call_logs'] as num?)?.toInt() ?? current.retention.callLogs)
            .clamp(1, 1000),
      ),
    );
    return ConfigImportResult(settings: settings, warnings: warnings);
  }

  static Map<String, dynamic> _map(Object? value) =>
      value is Map<String, dynamic> ? value : const <String, dynamic>{};

  static String _string(Object? value) => value == null ? '' : '$value';

  static List<Object?> _list(Object? value) => value is List ? value : const [];

  static List<String> _stringList(Object? value) =>
      _list(value).whereType<String>().toList(growable: false);

  static String _bareKey(String key) {
    final bare = RegExp(r'^[A-Za-z0-9_-]+$');
    return bare.hasMatch(key) ? key : jsonEncode(key);
  }

  static String _value(Object? value) {
    if (value == null) return '""';
    if (value is bool) return value ? 'true' : 'false';
    if (value is num) return '$value';
    if (value is List) return '[${value.map(_value).join(', ')}]';
    return jsonEncode('$value');
  }
}

/// Minimal TOML reader for the subset UBack writes: comments, scalars,
/// arrays of scalars, `[table]` and `[[array.of.tables]]`.
abstract final class TomlLite {
  static Map<String, dynamic> parse(String input) {
    final root = <String, dynamic>{};
    var current = root;
    final lines = input.split('\n');
    for (var i = 0; i < lines.length; i++) {
      final line = _stripComment(lines[i]).trim();
      if (line.isEmpty) continue;
      try {
        if (line.startsWith('[[')) {
          if (!line.endsWith(']]')) throw const FormatException('unterminated [[table]]');
          current = _arrayTable(root, _keyPath(line.substring(2, line.length - 2)));
        } else if (line.startsWith('[')) {
          if (!line.endsWith(']')) throw const FormatException('unterminated [table]');
          current = _table(root, _keyPath(line.substring(1, line.length - 1)));
        } else {
          final eq = _equalsIndex(line);
          if (eq < 0) throw const FormatException('expected key = value');
          final key = line.substring(0, eq).trim();
          final value = _parseValue(line.substring(eq + 1).trim());
          current[key] = value;
        }
      } on FormatException catch (e) {
        throw FormatException('line ${i + 1}: ${e.message}');
      }
    }
    return root;
  }

  static String _stripComment(String line) {
    var inString = false;
    for (var i = 0; i < line.length; i++) {
      final ch = line[i];
      if (ch == '"' && (i == 0 || line[i - 1] != '\\')) inString = !inString;
      if (ch == '#' && !inString) return line.substring(0, i);
    }
    return line;
  }

  static int _equalsIndex(String line) {
    var inString = false;
    for (var i = 0; i < line.length; i++) {
      final ch = line[i];
      if (ch == '"' && (i == 0 || line[i - 1] != '\\')) inString = !inString;
      if (ch == '=' && !inString) return i;
    }
    return -1;
  }

  static List<String> _keyPath(String raw) {
    final parts = raw.split('.');
    return parts
        .map((part) {
          final clean = part.trim();
          if (clean.startsWith('"') && clean.endsWith('"')) {
            return clean.substring(1, clean.length - 1);
          }
          return clean;
        })
        .where((part) => part.isNotEmpty)
        .toList();
  }

  static Map<String, dynamic> _table(Map<String, dynamic> root, List<String> path) {
    Map<String, dynamic> current = root;
    for (final key in path) {
      final next = current[key];
      if (next is List) {
        if (next.isEmpty || next.last is! Map<String, dynamic>) {
          throw const FormatException('table conflicts with an array');
        }
        current = next.last as Map<String, dynamic>;
      } else if (next is Map<String, dynamic>) {
        current = next;
      } else if (next == null) {
        final created = <String, dynamic>{};
        current[key] = created;
        current = created;
      } else {
        throw FormatException('"$key" is already a value');
      }
    }
    return current;
  }

  static Map<String, dynamic> _arrayTable(Map<String, dynamic> root, List<String> path) {
    if (path.isEmpty) throw const FormatException('empty array table name');
    final parent = _table(root, path.sublist(0, path.length - 1));
    final key = path.last;
    final existing = parent[key];
    final List<dynamic> list;
    if (existing == null) {
      list = <dynamic>[];
      parent[key] = list;
    } else if (existing is List) {
      list = existing;
    } else {
      throw FormatException('"$key" is already a table');
    }
    final created = <String, dynamic>{};
    list.add(created);
    return created;
  }

  static Object? _parseValue(String raw) {
    if (raw.startsWith('"')) {
      if (!raw.endsWith('"') || raw.length < 2) {
        throw const FormatException('unterminated string');
      }
      return jsonDecode(raw) as String;
    }
    if (raw.startsWith('[')) {
      if (!raw.endsWith(']')) throw const FormatException('unterminated array');
      final inner = raw.substring(1, raw.length - 1).trim();
      if (inner.isEmpty) return <Object?>[];
      return _splitArray(inner).map((part) => _parseValue(part.trim())).toList();
    }
    if (raw == 'true') return true;
    if (raw == 'false') return false;
    final intValue = int.tryParse(raw);
    if (intValue != null) return intValue;
    final doubleValue = double.tryParse(raw);
    if (doubleValue != null) return doubleValue;
    throw FormatException('unsupported value: $raw');
  }

  static List<String> _splitArray(String raw) {
    final parts = <String>[];
    var inString = false;
    var start = 0;
    for (var i = 0; i < raw.length; i++) {
      final ch = raw[i];
      if (ch == '"' && (i == 0 || raw[i - 1] != '\\')) inString = !inString;
      if (ch == ',' && !inString) {
        parts.add(raw.substring(start, i));
        start = i + 1;
      }
    }
    parts.add(raw.substring(start));
    return parts.where((part) => part.trim().isNotEmpty).toList();
  }
}
