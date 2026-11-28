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
      expect(find.byKey(const ValueKey<String>('portal-bottom-nav')), findsNothing);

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

    testWidgets('narrow shell renders bottom quick-select bar and opens sidebar drawer on swipe', (
      WidgetTester tester,
    ) async {
      useTestViewport(tester, const Size(412, 900));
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

      expect(find.byKey(const ValueKey<String>('portal-bottom-nav')), findsOneWidget);
      expect(find.byKey(const ValueKey<String>('bottom-nav-workbench')), findsOneWidget);
      expect(find.byKey(const ValueKey<String>('bottom-nav-square')), findsOneWidget);
      expect(find.byKey(const ValueKey<String>('bottom-nav-meals')), findsOneWidget);
      expect(find.byKey(const ValueKey<String>('bottom-nav-repairs')), findsOneWidget);
      expect(find.byKey(const ValueKey<String>('bottom-nav-bills')), findsOneWidget);

      await tester.tap(find.byKey(const ValueKey<String>('bottom-nav-bills')));
      await tester.pumpAndSettle();
      expect(app.section, PortalSection.bills);
      expect(find.text('账单 #88 · 水费'), findsOneWidget);

      await tester.tap(find.byKey(const ValueKey<String>('bottom-nav-meals')));
      await tester.pumpAndSettle();
      expect(app.section, PortalSection.meals);
      expect(find.text('清蒸鲈鱼套餐'), findsOneWidget);

      await tester.fling(
        find.byKey(const ValueKey<String>('portal-body-gesture-area')),
        const Offset(-220, 0),
        800,
      );
      await tester.pumpAndSettle();
      expect(find.byType(Drawer), findsOneWidget);
      expect(find.text('社区一站式服务'), findsOneWidget);
      expect(find.descendant(of: find.byType(Drawer), matching: find.text('李沐阳')), findsOneWidget);

      Navigator.of(tester.element(find.text('社区一站式服务'))).pop();
      await tester.pumpAndSettle();
      expect(find.byType(Drawer), findsNothing);
      expect(find.text('社区一站式服务'), findsNothing);

      await tester.fling(
        find.byKey(const ValueKey<String>('portal-body-gesture-area')),
        const Offset(220, 0),
        800,
      );
      await tester.pumpAndSettle();
      expect(find.byType(Drawer), findsOneWidget);
      expect(find.text('社区一站式服务'), findsOneWidget);
    });

    testWidgets(
      'resident meal screen displays options, proof modal, quote review, and order confirmation',
      (WidgetTester tester) async {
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

        await app.updateEndpoint('https://example.test');
        await app.login(username: 'campus_resident', password: 'pw');

        await tester.pumpWidget(CommunityPortalApp(app: app));
        await tester.pumpAndSettle();

        app.selectSection(PortalSection.meals);
        await tester.pumpAndSettle();

        expect(find.text('清蒸鲈鱼套餐'), findsOneWidget);
        expect(find.text('主要食材：鲈鱼、西兰花、糙米'), findsOneWidget);
        expect(find.text('余 6 份'), findsOneWidget);
        expect(find.text('标准份 · 软食 · ¥18.00'), findsOneWidget);
        expect(find.text('大份 · 常规 · ¥22.00'), findsOneWidget);
        expect(find.text('已停供'), findsOneWidget);

        await tester.tap(find.text('食材快照与证明'));
        await tester.pumpAndSettle();
        expect(find.text('当日晨检合格，来源江南农贸市场'), findsOneWidget);
        await tester.tap(find.text('关闭'));
        await tester.pumpAndSettle();

        await tester.tap(find.byTooltip('增加份数').first);
        await tester.pumpAndSettle();
        expect(find.text('核对订单（已选 1 份 · ¥18.00）'), findsOneWidget);

        await tester.dragUntilVisible(
          find.byKey(const ValueKey<String>('meal-review-btn')),
          find.byType(ListView).first,
          const Offset(0, -200),
        );
        await tester.pumpAndSettle();
        await tester.tap(find.byKey(const ValueKey<String>('meal-review-btn')));
        await tester.pumpAndSettle();

        expect(find.text('核对助餐订单'), findsOneWidget);
        expect(find.text('清蒸鲈鱼套餐 × 1'), findsOneWidget);
        expect(find.text('¥18.00'), findsWidgets);

        await tester.dragUntilVisible(
          find.byKey(const ValueKey<String>('meal-reserve-btn')),
          find.byType(ListView).first,
          const Offset(0, -200),
        );
        await tester.pumpAndSettle();
        await tester.tap(find.byKey(const ValueKey<String>('meal-reserve-btn')));
        await tester.pumpAndSettle();

        expect(find.text('助餐订单 #101 · 江南长者食堂'), findsOneWidget);
        expect(find.text('菜品明细'), findsOneWidget);
        expect(find.text('办理进度'), findsOneWidget);
        expect(find.text('备餐完成等待取餐。'), findsOneWidget);

        await tester.dragUntilVisible(
          find.byKey(const ValueKey<String>('meal-confirm-btn')),
          find.byType(ListView).first,
          const Offset(0, -200),
        );
        await tester.pumpAndSettle();
        await tester.tap(find.byKey(const ValueKey<String>('meal-confirm-btn')));
        await tester.pumpAndSettle();
        expect(find.text('确认后将登记本单已收餐。'), findsOneWidget);

        await tester.tap(
          find.descendant(
            of: find.byType(AlertDialog),
            matching: find.widgetWithText(FilledButton, '确认收餐'),
          ),
        );
        await tester.pumpAndSettle();
        expect(find.text('已确认收餐。'), findsOneWidget);
        expect(find.text('已完成'), findsWidgets);
      },
    );

    testWidgets(
      'repair booking and bill filter use calendar date/month pickers and time dropdowns',
      (WidgetTester tester) async {
        useTestViewport(tester, const Size(412, 900));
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

        app.selectSection(PortalSection.repairs);
        await tester.pumpAndSettle();

        await tester.tap(find.text('预约送水'));
        await tester.pumpAndSettle();

        final Finder bookingDateFinder = find.byKey(const ValueKey<String>('repair-booking-date'));
        expect(
          find.descendant(of: bookingDateFinder, matching: find.text('2026-11-29')),
          findsOneWidget,
        );

        await tester.tap(bookingDateFinder);
        await tester.pumpAndSettle();
        expect(find.text('2026 年 11 月'), findsOneWidget);
        await tester.tap(find.text('30'));
        await tester.pumpAndSettle();
        expect(
          find.descendant(of: bookingDateFinder, matching: find.text('2026-11-30')),
          findsOneWidget,
        );

        final Finder bookingStartFinder = find.byKey(
          const ValueKey<String>('repair-booking-start'),
        );
        await tester.tap(bookingStartFinder);
        await tester.pumpAndSettle();
        await tester.tap(find.text('10:00').last);
        await tester.pumpAndSettle();
        expect(
          find.descendant(of: bookingStartFinder, matching: find.text('10:00')),
          findsOneWidget,
        );

        app.selectSection(PortalSection.bills);
        await tester.pumpAndSettle();

        await tester.tap(find.text('筛选条件'));
        await tester.pumpAndSettle();

        final Finder billMonthFinder = find.byKey(const ValueKey<String>('bill-filter-month'));
        await tester.tap(billMonthFinder);
        await tester.pumpAndSettle();
        expect(find.text('10月'), findsOneWidget);
        await tester.tap(find.text('10月'));
        await tester.pumpAndSettle();

        final String expectedMonth = '${DateTime.now().year}-10';
        expect(
          find.descendant(of: billMonthFinder, matching: find.text(expectedMonth)),
          findsOneWidget,
        );
      },
    );
  });
}
