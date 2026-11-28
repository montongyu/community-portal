import 'package:community_portal_flutter/config/portal_config.dart';
import 'package:community_portal_flutter/main.dart';
import 'package:community_portal_flutter/models/portal_models.dart';
import 'package:community_portal_flutter/services/portal_api_client.dart';
import 'package:community_portal_flutter/services/settings_store.dart';
import 'package:community_portal_flutter/state/app_controller.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'test_helpers/test_fixtures.dart';

void main() {
  setUp(resetMockPreferences);

  group('Portal UI Contract', () {
    testWidgets('login password field embeds eye visibility icon inside input', (
      WidgetTester tester,
    ) async {
      useTestViewport(tester, const Size(430, 900));
      final PortalApiClient api = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: createPortalMockClient(),
      );
      final AppController app = AppController(api: api, store: SettingsStore());
      addTearDown(() {
        app.dispose();
        api.dispose();
      });

      await app.initialize();
      await tester.pumpWidget(CommunityPortalApp(app: app));
      await tester.pumpAndSettle();

      expect(find.text('登录社区服务'), findsOneWidget);
      final Finder eyeFinder = find.byTooltip('显示密码');
      expect(eyeFinder, findsOneWidget);

      await tester.tap(eyeFinder);
      await tester.pumpAndSettle();
      expect(find.byTooltip('隐藏密码'), findsOneWidget);
    });

    testWidgets('wide shell renders persistent Shadcn sidebar and bottom-left avatar menu', (
      WidgetTester tester,
    ) async {
      useTestViewport(tester, const Size(1280, 820));
      final PortalApiClient api = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: createPortalMockClient(),
      );
      final AppController app = AppController(api: api, store: SettingsStore());
      addTearDown(() {
        app.dispose();
        api.dispose();
      });

      await app.updateEndpoint('https://example.test');
      final bool signedIn = await app.login(username: 'campus_resident', password: 'pw');
      expect(signedIn, isTrue);

      await tester.pumpWidget(CommunityPortalApp(app: app));
      await tester.pumpAndSettle();

      expect(find.text('社区一站式服务'), findsOneWidget);
      expect(find.text('李沐阳'), findsOneWidget);

      await tester.tap(find.byTooltip('调色盘与外观设置'));
      await tester.pumpAndSettle();
      expect(find.text('调色盘与外观设置'), findsOneWidget);
      expect(find.text(PortalFontStyle.mono.label), findsOneWidget);
      expect(find.text('自定义背景'), findsOneWidget);
    });

    testWidgets('resident navigates through dedicated Meal, Bill, and Calendar screens', (
      WidgetTester tester,
    ) async {
      useTestViewport(tester, const Size(1280, 820));
      final PortalApiClient api = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: createPortalMockClient(),
      );
      final AppController app = AppController(api: api, store: SettingsStore());
      addTearDown(() {
        app.dispose();
        api.dispose();
      });

      await app.updateEndpoint('https://example.test');
      await app.login(username: 'campus_resident', password: 'pw');

      await tester.pumpWidget(CommunityPortalApp(app: app));
      await tester.pumpAndSettle();

      app.selectSection(PortalSection.meals);
      await tester.pumpAndSettle();
      expect(find.text('清蒸鲈鱼套餐'), findsOneWidget);

      app.selectSection(PortalSection.bills);
      await tester.pumpAndSettle();
      expect(find.text('账单 #88 · 水费'), findsOneWidget);

      app.selectSection(PortalSection.calendar);
      await tester.pumpAndSettle();
      expect(find.text('交电费'), findsOneWidget);
    });

    testWidgets(
      'workbench, square avatars, and calendar month switching render and transition cleanly',
      (WidgetTester tester) async {
        useTestViewport(tester, const Size(1280, 820));
        final PortalApiClient api = PortalApiClient(
          baseUrl: 'https://example.test',
          httpClient: createPortalMockClient(),
        );
        final AppController app = AppController(api: api, store: SettingsStore());
        addTearDown(() {
          app.dispose();
          api.dispose();
        });

        await app.updateEndpoint('https://example.test');
        await app.login(username: 'campus_resident', password: 'pw');

        await tester.pumpWidget(CommunityPortalApp(app: app));
        await tester.pumpAndSettle();

        expect(find.text('公共报修处理'), findsOneWidget);
        expect(find.text('本周助餐配送'), findsOneWidget);
        expect(find.text('#9 · 水费读数复核'), findsOneWidget);
        expect(find.text('已提交路灯报修'), findsOneWidget);

        app.selectSection(PortalSection.square);
        await tester.pumpAndSettle();
        expect(find.text('周末广场跳蚤市场公告'), findsOneWidget);
        expect(find.text('张阿姨'), findsOneWidget);
        expect(find.byIcon(Icons.terrain_outlined), findsOneWidget);

        app.selectSection(PortalSection.calendar);
        await tester.pumpAndSettle();
        expect(find.text('2026 年 11 月'), findsOneWidget);
        expect(find.text('交电费'), findsOneWidget);

        await tester.tap(find.text('下月 ›'));
        await tester.pumpAndSettle();
        expect(find.text('2026 年 12 月'), findsOneWidget);
        expect(find.text('十二月物业缴费'), findsOneWidget);
      },
    );

    testWidgets('admin shell displays governance sidebar and loads AdminConsoleScreen sections', (
      WidgetTester tester,
    ) async {
      useTestViewport(tester, const Size(1280, 820));
      final PortalApiClient api = PortalApiClient(
        baseUrl: 'https://example.test',
        httpClient: createPortalMockClient(adminSession: true),
      );
      final AppController app = AppController(api: api, store: SettingsStore());
      addTearDown(() {
        app.dispose();
        api.dispose();
      });

      await app.updateEndpoint('https://example.test');
      await app.login(username: 'campus_admin', password: 'pw');

      await tester.pumpWidget(CommunityPortalApp(app: app));
      await tester.pumpAndSettle();

      expect(find.text('陈管理'), findsOneWidget);
      expect(find.text('水电管理'), findsOneWidget);

      app.selectSection(PortalSection.adminBills);
      await tester.pumpAndSettle();
      expect(find.text('账单 #88 · 水费'), findsOneWidget);

      app.selectSection(PortalSection.adminIncidents);
      await tester.pumpAndSettle();
      expect(find.text('异常 #12 · 水电争议'), findsOneWidget);
    });
  });
}
