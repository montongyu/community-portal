import 'package:community_portal_flutter/config/portal_config.dart';
import 'package:community_portal_flutter/services/portal_api_client.dart';
import 'package:community_portal_flutter/services/settings_store.dart';
import 'package:community_portal_flutter/state/app_controller.dart';
import 'package:community_portal_flutter/state/module_controller.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;

import 'test_helpers/test_fixtures.dart';

void main() {
  setUp(resetMockPreferences);

  group('AppController & ModuleController', () {
    test('persists font preset, background opacity, and custom image per origin', () async {
      final PortalApiClient api = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: createPortalMockClient(),
      );
      final SettingsStore store = SettingsStore();
      final AppController app = AppController(api: api, store: store);
      addTearDown(() {
        app.dispose();
        api.dispose();
      });

      await app.updateEndpoint('https://example.test');
      await app.setFontStyle(PortalFontStyle.mono);
      await app.setCustomBackground(kTinyPngBytes);
      await app.setBackgroundOpacity(78);

      final AppController restored = AppController(api: api, store: store);
      addTearDown(restored.dispose);
      await restored.initialize();

      expect(restored.appearance.fontStyle, PortalFontStyle.mono);
      expect(restored.appearance.backgroundOpacity, 78);
      expect(restored.appearance.hasCustomBackground, isTrue);
    });

    test('retains identical submissionId across 5xx retry and resets after success', () async {
      final List<String> bodies = <String>[];
      final PortalApiClient api = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: createPortalMockClient(
          failNextRepairPost: true,
          onRequest: (http.BaseRequest req) {
            if (req.url.path == '/api/mobile/v1/repairs' && req.method == 'POST') {
              bodies.add(req.toString());
            }
          },
        ),
      );
      final ModuleController module = ModuleController(api: api, onExpired: () async {});
      addTearDown(() {
        module.dispose();
        api.dispose();
      });

      final int? firstAttempt = await module.submitRepairOrder(
        location: '东门',
        description: '路灯不亮',
        photoBytes: kTinyPngBytes,
      );
      expect(firstAttempt, isNull);
      expect(module.unknownSubmitOutcome, isTrue);
      final String? savedToken = module.pendingSubmissionId;
      expect(savedToken, isNotNull);

      final int? retryAttempt = await module.submitRepairOrder(
        location: '东门',
        description: '路灯不亮',
        photoBytes: kTinyPngBytes,
      );
      expect(retryAttempt, 42);
      expect(module.unknownSubmitOutcome, isFalse);
      expect(module.pendingSubmissionId, isNull);
      expect(bodies.length, 2);
    });
  });
}
