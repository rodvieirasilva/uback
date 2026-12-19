import 'package:flutter_test/flutter_test.dart';
import 'package:uback/core/config/config_bundle.dart';

ConfigBundleEntry _toml(String path, String content) =>
    ConfigBundleEntry(path: path, content: content);

void main() {
  test('merges TOML files in path order with later values winning', () {
    final merged = ConfigBundle.merge([
      _toml('20-second.toml', '[sources]\nmode = "replace"\n'),
      _toml('10-first.toml', '[sources]\nmode = "extend"\nother = 1\n'),
    ]);

    expect(merged['sources'], {'mode': 'replace', 'other': 1});
  });

  test('tables deep merge and lists are replaced', () {
    final merged = ConfigBundle.merge([
      _toml(
        '10-base.toml',
        '''
[sources.settings.telegram]
api_id = 1
phone_number = "111"
tags = ["a", "b"]
''',
      ),
      _toml(
        '20-device.toml',
        '''
[sources.settings.telegram]
api_id = 2
tags = ["c"]
''',
      ),
    ]);

    expect(merged['sources']['settings']['telegram'], {
      'api_id': 2,
      'phone_number': '111',
      'tags': ['c'],
    });
  });

  test('provider lists merge by id and append new entries', () {
    final merged = ConfigBundle.merge([
      _toml(
        '10-base.toml',
        '''
[[sources.providers]]
id = "camera.images"
name = "Images"
paths = ["DCIM/Camera"]
''',
      ),
      _toml(
        '20-whatsapp.toml',
        '''
[[sources.providers]]
id = "camera.images"
name = "Camera photos"
paths = ["DCIM/Camera", "DCIM/100ANDRO"]

[[sources.providers]]
id = "dji"
name = "DJI"
''',
      ),
    ]);

    final providers = merged['sources']['providers'] as List;
    expect(providers, hasLength(2));
    expect(providers[0], {
      'id': 'camera.images',
      'name': 'Camera photos',
      'paths': ['DCIM/Camera', 'DCIM/100ANDRO'],
    });
    expect(providers[1], {'id': 'dji', 'name': 'DJI'});
  });

  test('mixes JSON and TOML documents', () {
    final merged = ConfigBundle.merge([
      _toml('10-base.toml', '[sources]\nmode = "extend"\n'),
      const ConfigBundleEntry(
        path: '20-import.json',
        content: '{"sources": {"mode": "replace", "settings": {"folder": {"hidden": true}}}}',
      ),
    ]);

    expect(merged['sources'], {
      'mode': 'replace',
      'settings': {
        'folder': {'hidden': true},
      },
    });
  });

  test('rejects two files with the same stem', () {
    expect(
      () => ConfigBundle.merge([
        _toml('whatsapp.toml', '[sources]\n'),
        _toml('whatsapp.json', '{}'),
      ]),
      throwsA(isA<FormatException>().having((e) => e.message, 'message', contains('duplicate'))),
    );
  });

  test('parses JSON objects and rejects malformed JSON', () {
    expect(ConfigBundle.parse('{"a": 1}'), {'a': 1});
    expect(
      () => ConfigBundle.parse('{1}'),
      throwsA(isA<FormatException>()),
    );
  });

  test('names the file in TOML parse errors', () {
    expect(
      () => ConfigBundle.parse('not toml at all', path: '10-broken.toml'),
      throwsA(isA<FormatException>().having((e) => e.message, 'message', contains('10-broken.toml'))),
    );
  });
}
