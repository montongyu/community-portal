import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';

/// Role workbench rendering `/workspaces/{communityId}/{role}` groups as AI Elements [PlanCard]s.
class WorkbenchScreen extends StatefulWidget {
  /// Creates a [WorkbenchScreen].
  const WorkbenchScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<WorkbenchScreen> createState() => _WorkbenchScreenState();
}

class _WorkbenchScreenState extends State<WorkbenchScreen> {
  List<WorkbenchGroup> _groups = const <WorkbenchGroup>[];
  List<Map<String, Object?>> _incidents = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _history = const <Map<String, Object?>>[];
  bool _loaded = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_load());
      }
    });
  }

  Future<void> _load() async {
    final UserProfile? profile = widget.app.profile;
    if (profile == null) {
      return;
    }
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/workspaces/${profile.communityId}/${profile.role.apiName}'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _groups = asJsonMapList(data['groups']).map(WorkbenchGroup.fromJson).toList();
      _incidents = asJsonMapList(data['incidents']);
      _history = asJsonMapList(data['history']);
      _loaded = true;
    });
  }

  void _navigateTarget(String target) {
    final UserProfile? profile = widget.app.profile;
    if (profile == null) {
      return;
    }
    final PortalSection next = switch (target) {
      String p when p.contains('/admin/registrations') => PortalSection.adminRegistrations,
      String p when p.contains('/admin/utility-reminders') => PortalSection.adminReminders,
      String p when p.contains('/admin/bills') => PortalSection.adminBills,
      String p when p.contains('/admin/incidents') => PortalSection.adminIncidents,
      String p when p.contains('/admin/square/reviews') => PortalSection.adminPostReviews,
      String p when p.contains('/admin/square/wishes') => PortalSection.adminWishes,
      String p when p.contains('/admin/square/events') => PortalSection.adminEvents,
      String p when p.contains('/admin/square/reports') => PortalSection.adminReports,
      String p when p.contains('/admin/pets/qualifications') =>
        PortalSection.adminPetQualifications,
      String p when p.contains('/admin/pets/refusals') => PortalSection.adminPetRefusals,
      String p when p.contains('/admin/catalog') => PortalSection.adminCatalog,
      String p when p.contains('/admin/partners') => PortalSection.adminPartners,
      String p when p.contains('/admin/households/handoffs') => PortalSection.adminHandoffs,
      String p when p.contains('/admin/households/utility-links') =>
        PortalSection.adminUtilityLinks,
      String p when p.contains('/admin/households/audit') => PortalSection.adminHouseholdAudit,
      String p when p.contains('/admin/repairs') => PortalSection.adminRepairs,
      String p when p.contains('/staff/meals/menu') => PortalSection.restaurantMenu,
      String p when p.contains('/staff/meals') || p.contains('/staff/restaurant') =>
        PortalSection.staffMealOrders,
      String p when p.contains('/staff/courier') => PortalSection.staffCourierDeliveries,
      String p when p.contains('/staff/plan-changes') => PortalSection.staffPlanChanges,
      String p when p.contains('/staff/repairs') =>
        profile.role == PortalRole.admin
            ? PortalSection.adminRepairs
            : PortalSection.staffRepairDispatches,
      String p when p.contains('/staff/pets') => PortalSection.staffCarerTasks,
      String p when p.contains('/square') => PortalSection.square,
      String p when p.contains('/meals') => PortalSection.meals,
      String p when p.contains('/pets') => PortalSection.pets,
      String p when p.contains('/repairs') =>
        profile.role == PortalRole.resident
            ? PortalSection.repairs
            : (profile.role == PortalRole.admin
                  ? PortalSection.adminRepairs
                  : PortalSection.staffRepairDispatches),
      String p when p.contains('/bills') || p.contains('/utilities') =>
        profile.role == PortalRole.resident ? PortalSection.bills : PortalSection.adminBills,
      String p when p.contains('/calendar') => PortalSection.calendar,
      String p when p.contains('/plans') => PortalSection.plans,
      String p when p.contains('/households') => PortalSection.households,
      String p when p.contains('/incidents') =>
        profile.role == PortalRole.admin ? PortalSection.adminIncidents : PortalSection.incidents,
      String p when p.contains('/messages') => PortalSection.inbox,
      _ => PortalSection.workbench,
    };
    widget.app.selectSection(next);
  }

  @override
  Widget build(BuildContext context) {
    final UserProfile? profile = widget.app.profile;
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    if (profile == null) {
      return const SizedBox.shrink();
    }

    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text('${profile.role.identityName}工作台', style: theme.textTheme.headlineSmall),
                    Text(profile.communityName, style: theme.textTheme.bodySmall),
                  ],
                ),
              ),
              OutlinedButton.icon(
                onPressed: _load,
                icon: const Icon(Icons.refresh, size: 17),
                label: const Text('刷新'),
              ),
            ],
          ),
          const SizedBox(height: 16),
          if (widget.module.error.isNotEmpty) ...<Widget>[
            PortalNoticeBanner(message: widget.module.error, isError: true),
            const SizedBox(height: 12),
          ],
          if (_loaded && _groups.isEmpty)
            const PlanCard(title: '工作台状态', child: Text('当前暂无待办分组，可通过左侧栏直接进入各业务模块。')),
          ..._groups.map(
            (WorkbenchGroup group) => Padding(
              padding: const EdgeInsets.only(bottom: 14),
              child: PlanCard(
                title: group.label,
                collapsible: true,
                badge: PortalStatusPill(label: '${group.items.length} 项'),
                child: group.items.isEmpty
                    ? Text('暂无待办。', style: theme.textTheme.bodySmall)
                    : Column(
                        children: group.items.map((WorkbenchItem item) {
                          return InkWell(
                            onTap: () => _navigateTarget(item.target),
                            child: Container(
                              padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 4),
                              decoration: BoxDecoration(
                                border: Border(bottom: BorderSide(color: palette.border)),
                              ),
                              child: Row(
                                children: <Widget>[
                                  Expanded(
                                    child: Column(
                                      crossAxisAlignment: CrossAxisAlignment.start,
                                      children: <Widget>[
                                        Text(item.label, style: theme.textTheme.bodyLarge),
                                        if (item.contextText.isNotEmpty)
                                          Text(item.contextText, style: theme.textTheme.bodySmall),
                                      ],
                                    ),
                                  ),
                                  if (item.isRisk) ...<Widget>[
                                    const PortalStatusPill(
                                      label: '已逾期',
                                      tone: PortalStatusTone.danger,
                                    ),
                                    const SizedBox(width: 6),
                                  ],
                                  PortalStatusPill(label: '${item.count}'),
                                ],
                              ),
                            ),
                          );
                        }).toList(),
                      ),
              ),
            ),
          ),
          if (_incidents.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 14),
              child: PlanCard(
                title: '近期异常',
                collapsible: true,
                badge: const PortalStatusPill(label: '管理员跟进', tone: PortalStatusTone.warning),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: _incidents.map((Map<String, Object?> entry) {
                    return ListTile(
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      title: Text('#${jsonInt(entry, 'id')} · ${jsonString(entry, 'title')}'),
                      subtitle: Text(jsonString(entry, 'progress')),
                      onTap: () => widget.app.selectSection(PortalSection.incidents),
                    );
                  }).toList(),
                ),
              ),
            ),
          if (_history.isNotEmpty)
            PlanCard(
              title: '最近办理记录',
              collapsible: true,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: _history.map((Map<String, Object?> entry) {
                  return ListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: Text(jsonString(entry, 'label')),
                    trailing: Text(jsonString(entry, 'at'), style: theme.textTheme.bodySmall),
                    onTap: () => _navigateTarget(jsonString(entry, 'href')),
                  );
                }).toList(),
              ),
            ),
        ],
      ),
    );
  }
}
