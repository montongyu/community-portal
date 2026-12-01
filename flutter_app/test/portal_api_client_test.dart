import 'package:community_portal_flutter/models/portal_models.dart';
import 'package:community_portal_flutter/services/portal_api_client.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

import 'test_helpers/test_fixtures.dart';

void main() {
  group('PortalApiClient', () {
    test('captures JSESSIONID cookie and attaches CSRF token on mutating requests', () async {
      final List<http.BaseRequest> seen = <http.BaseRequest>[];
      final MockClient mock = createPortalMockClient(onRequest: seen.add);
      final PortalApiClient client = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: mock,
      );
      addTearDown(client.dispose);

      final UserProfile profile = await client.login(username: 'resident', password: 'secret');
      expect(profile.username, 'campus_resident');
      expect(client.sessionCookie, 'sid-abc');

      final http.BaseRequest loginReq = seen.firstWhere(
        (http.BaseRequest r) => r.url.path == '/api/mobile/v1/login',
      );
      expect(loginReq.headers['X-CSRF-TOKEN'], 'tok-123');
    });

    test('maps 401 SESSION_EXPIRED responses cleanly', () async {
      final PortalApiClient client = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: createPortalMockClient(),
      );
      addTearDown(client.dispose);

      await expectLater(
        client.fetchSession(),
        throwsA(
          predicate<ApiException>((ApiException e) => e.isSessionExpired && e.statusCode == 401),
        ),
      );
    });
  });
}
