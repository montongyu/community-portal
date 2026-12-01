import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'config/portal_config.dart';
import 'models/portal_models.dart';
import 'services/portal_api_client.dart';
import 'services/settings_store.dart';
import 'state/app_controller.dart';
import 'state/module_controller.dart';
import 'ui/screens/admin_screens.dart';
import 'ui/screens/bill_screen.dart';
import 'ui/screens/calendar_screen.dart';
import 'ui/screens/household_screen.dart';
import 'ui/screens/inbox_screen.dart';
import 'ui/screens/incident_screen.dart';
import 'ui/screens/login_screen.dart';
import 'ui/screens/meal_screen.dart';
import 'ui/screens/pet_screen.dart';
import 'ui/screens/plans_screen.dart';
import 'ui/screens/register_screen.dart';
import 'ui/screens/repair_screen.dart';
import 'ui/screens/service_module_screens.dart';
import 'ui/screens/square_screen.dart';
import 'ui/screens/staff_work_screen.dart';
import 'ui/screens/workbench_screen.dart';
import 'ui/theme/portal_theme.dart';
import 'ui/widgets/portal_shell.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  final PortalApiClient api = PortalApiClient(baseUrl: kDefaultPortalOrigin);
  final SettingsStore store = SettingsStore();
  final AppController app = AppController(api: api, store: store);
  unawaited(app.initialize());
  runApp(CommunityPortalApp(app: app));
}

/// Root [MaterialApp] wiring theme, font presets, custom background, auth, and sidebar navigation.
class CommunityPortalApp extends StatefulWidget {
  /// Creates the root [CommunityPortalApp].
  const CommunityPortalApp({required this.app, super.key});

  /// Root application state controller.
  final AppController app;

  @override
  State<CommunityPortalApp> createState() => _CommunityPortalAppState();
}

class _CommunityPortalAppState extends State<CommunityPortalApp> {
  late final ModuleController _module;
  bool _registerMode = false;

  @override
  void initState() {
    super.initState();
    _module = ModuleController(api: widget.app.api, onExpired: widget.app.handleSessionExpired);
  }

  @override
  void dispose() {
    _module.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge(<Listenable>[widget.app, _module]),
    builder: (BuildContext context, Widget? child) {
      final AppearanceState appearance = widget.app.appearance;
      return MaterialApp(
        title: '社区一站式服务平台',
        debugShowCheckedModeBanner: false,
        themeMode: appearance.mode.toFlutterMode(),
        theme: buildPortalTheme(brightness: Brightness.light, appearance: appearance),
        darkTheme: buildPortalTheme(brightness: Brightness.dark, appearance: appearance),
        home: switch (widget.app.phase) {
          AuthPhase.loading => const Scaffold(body: Center(child: CircularProgressIndicator())),
          AuthPhase.signedOut =>
            _registerMode
                ? RegisterScreen(
                    controller: widget.app,
                    onBackToLogin: () => setState(() => _registerMode = false),
                  )
                : LoginScreen(
                    controller: widget.app,
                    onOpenRegister: () => setState(() => _registerMode = true),
                  ),
          AuthPhase.signedIn => PortalShell(
            controller: widget.app,
            busy: _module.loading || _module.saving,
            child: _buildActiveScreen(),
          ),
        },
      );
    },
  );

  Widget _buildActiveScreen() => switch (widget.app.section) {
    PortalSection.workbench => WorkbenchScreen(app: widget.app, module: _module),
    PortalSection.inbox => InboxScreen(app: widget.app, module: _module),
    PortalSection.square => SquareScreen(app: widget.app, module: _module),
    PortalSection.meals => MealScreen(app: widget.app, module: _module),
    PortalSection.pets => PetScreen(app: widget.app, module: _module),
    PortalSection.repairs => RepairScreen(app: widget.app, module: _module),
    PortalSection.bills => BillScreen(app: widget.app, module: _module),
    PortalSection.calendar => CalendarScreen(app: widget.app, module: _module),
    PortalSection.plans => RecurringPlanScreen(app: widget.app, module: _module),
    PortalSection.households => HouseholdScreen(app: widget.app, module: _module),
    PortalSection.incidents => IncidentScreen(app: widget.app, module: _module),
    PortalSection.profile => ProfileScreen(app: widget.app, module: _module),
    PortalSection.staffMealOrders ||
    PortalSection.restaurantMenu ||
    PortalSection.staffCourierDeliveries ||
    PortalSection.staffPlanChanges ||
    PortalSection.staffRepairDispatches ||
    PortalSection.staffCarerTasks => StaffWorkScreen(
      key: ValueKey<PortalSection>(widget.app.section),
      app: widget.app,
      module: _module,
      section: widget.app.section,
    ),
    PortalSection.adminRegistrations ||
    PortalSection.adminRepairs ||
    PortalSection.adminBills ||
    PortalSection.adminReminders ||
    PortalSection.adminIncidents ||
    PortalSection.adminPostReviews ||
    PortalSection.adminWishes ||
    PortalSection.adminEvents ||
    PortalSection.adminReports ||
    PortalSection.adminPetQualifications ||
    PortalSection.adminPetRefusals ||
    PortalSection.adminCatalog ||
    PortalSection.adminPartners ||
    PortalSection.adminUtilityLinks ||
    PortalSection.adminHandoffs ||
    PortalSection.adminHouseholdAudit => AdminConsoleScreen(
      key: ValueKey<PortalSection>(widget.app.section),
      app: widget.app,
      module: _module,
      section: widget.app.section,
    ),
  };
}
