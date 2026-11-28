import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';
import '../widgets/portal_tabs.dart';

enum _WorkbenchTab { tasks, operations }

/// Role workbench rendering `/workbench` groups, upcoming reminders, incidents, history, and admin metrics.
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
  final TextEditingController _fromCtrl = TextEditingController();
  final TextEditingController _toCtrl = TextEditingController();

  _WorkbenchTab _tab = _WorkbenchTab.tasks;
  List<WorkbenchGroup> _groups = const <WorkbenchGroup>[];
  List<Map<String, Object?>> _upcoming = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _incidents = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _history = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _metrics = const <Map<String, Object?>>[];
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

  @override
  void dispose() {
    _fromCtrl.dispose();
    _toCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    final UserProfile? profile = widget.app.profile;
    if (profile == null) {
      return;
    }
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/workbench'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _groups = asJsonMapList(data['groups']).map(WorkbenchGroup.fromJson).toList();
      _upcoming = asJsonMapList(data['upcoming']);
      _incidents = asJsonMapList(data['incidents']);
      _history = asJsonMapList(data['history']);
      _loaded = true;
    });
  }

  Future<void> _loadOperations() async {
    final String from = _fromCtrl.text.trim();
    final String to = _toCtrl.text.trim();
    final String query = (from.isNotEmpty && to.isNotEmpty) ? '?from=$from&to=$to' : '';
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/workbench/operations$query'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      if (_fromCtrl.text.isEmpty) {
        _fromCtrl.text = jsonString(data, 'from');
      }
      if (_toCtrl.text.isEmpty) {
        _toCtrl.text = jsonString(data, 'to');
      }
      _metrics = asJsonMapList(data['metrics']);
    });
  }

  void _navigateTarget(String target) {
    final UserProfile? profile = widget.app.profile;
    if (profile == null || target.isEmpty) {
      return;
    }
    if (target.contains('/admin/operations') && profile.role == PortalRole.admin) {
      setState(() => _tab = _WorkbenchTab.operations);
      unawaited(_loadOperations());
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
      String p
          when p.contains('/admin/pets/qualifications') ||
              p.contains('/admin/pet-qualifications') =>
        PortalSection.adminPetQualifications,
      String p when p.contains('/admin/pets/refusals') || p.contains('/admin/pet-refusals') =>
        PortalSection.adminPetRefusals,
      String p when p.contains('/admin/catalog') => PortalSection.adminCatalog,
      String p when p.contains('/admin/partners') => PortalSection.adminPartners,
      String p when p.contains('/admin/households/handoffs') => PortalSection.adminHandoffs,
      String p
          when p.contains('/admin/households/utility-links') ||
              p.contains('/admin/utility-links') =>
        PortalSection.adminUtilityLinks,
      String p when p.contains('/admin/households/audit') => PortalSection.adminHouseholdAudit,
      String p when p.contains('/admin/repairs') => PortalSection.adminRepairs,
      String p when p.contains('/staff/meals/menu') => PortalSection.restaurantMenu,
      String p when p.contains('/staff/meals') || p.contains('/staff/restaurant') =>
        PortalSection.staffMealOrders,
      String p when p.contains('/staff/courier') => PortalSection.staffCourierDeliveries,
      String p when p.contains('/staff/plan-changes') || p.endsWith('/plan-changes') =>
        PortalSection.staffPlanChanges,
      String p when p.contains('/staff/repairs') || p.contains('/partner/repairs') =>
        profile.role == PortalRole.admin
            ? PortalSection.adminRepairs
            : PortalSection.staffRepairDispatches,
      String p when p.contains('/staff/pets') || p.contains('/staff/carer') =>
        PortalSection.staffCarerTasks,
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
    final bool isAdmin = profile.role == PortalRole.admin;

    return RefreshIndicator(
      onRefresh: _tab == _WorkbenchTab.operations ? _loadOperations : _load,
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
                onPressed: _tab == _WorkbenchTab.operations ? _loadOperations : _load,
                icon: const Icon(Icons.refresh, size: 17),
                label: const Text('刷新'),
              ),
            ],
          ),
          if (isAdmin) ...<Widget>[
            const SizedBox(height: 12),
            PortalSegmentedTabs<_WorkbenchTab>(
              options: const <PortalTabOption<_WorkbenchTab>>[
                PortalTabOption<_WorkbenchTab>(value: _WorkbenchTab.tasks, label: '工作台待办'),
                PortalTabOption<_WorkbenchTab>(value: _WorkbenchTab.operations, label: '运营概览'),
              ],
              selected: _tab,
              onSelected: (_WorkbenchTab next) {
                setState(() => _tab = next);
                if (next == _WorkbenchTab.operations && _metrics.isEmpty) {
                  unawaited(_loadOperations());
                }
              },
            ),
          ],
          const SizedBox(height: 16),
          if (widget.module.error.isNotEmpty) ...<Widget>[
            PortalNoticeBanner(message: widget.module.error, isError: true),
            const SizedBox(height: 12),
          ],
          PortalFadeSwitcher(
            child: _tab == _WorkbenchTab.operations
                ? Column(
                    key: const ValueKey<String>('wb-ops'),
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      PlanCard(
                        title: '运营统计区间',
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: <Widget>[
                            Row(
                              children: <Widget>[
                                Expanded(
                                  child: TextField(
                                    controller: _fromCtrl,
                                    decoration: const InputDecoration(labelText: '开始日期'),
                                  ),
                                ),
                                const SizedBox(width: 8),
                                Expanded(
                                  child: TextField(
                                    controller: _toCtrl,
                                    decoration: const InputDecoration(labelText: '结束日期'),
                                  ),
                                ),
                              ],
                            ),
                            const SizedBox(height: 10),
                            PortalActionButton(
                              label: '更新统计',
                              loading: widget.module.loading,
                              onPressed: () => unawaited(_loadOperations()),
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 12),
                      ..._metrics.map(
                        (Map<String, Object?> row) => Padding(
                          padding: const EdgeInsets.only(bottom: 10),
                          child: PlanCard(
                            title: jsonString(row, 'label'),
                            badge: PortalStatusPill(label: '${jsonInt(row, 'count')}'),
                            child: row['average'] != null
                                ? Text(
                                    '平均处理时长：${row['average']} 小时',
                                    style: theme.textTheme.bodySmall,
                                  )
                                : const Text('统计周期内累计总量'),
                          ),
                        ),
                      ),
                    ],
                  )
                : Column(
                    key: const ValueKey<String>('wb-tasks'),
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      if (_loaded && _groups.isEmpty && _upcoming.isEmpty)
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
                                      final String navTarget = item.target.isNotEmpty
                                          ? item.target
                                          : item.href;
                                      return PortalPressable(
                                        onTap: () => _navigateTarget(navTarget),
                                        padding: const EdgeInsets.symmetric(
                                          vertical: 10,
                                          horizontal: 4,
                                        ),
                                        border: Border(bottom: BorderSide(color: palette.border)),
                                        child: Row(
                                          children: <Widget>[
                                            Expanded(
                                              child: Column(
                                                crossAxisAlignment: CrossAxisAlignment.start,
                                                children: <Widget>[
                                                  Text(
                                                    item.label,
                                                    style: theme.textTheme.bodyLarge,
                                                  ),
                                                  if (item.contextText.isNotEmpty)
                                                    Text(
                                                      item.contextText,
                                                      style: theme.textTheme.bodySmall,
                                                    ),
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
                                      );
                                    }).toList(),
                                  ),
                          ),
                        ),
                      ),
                      if (_upcoming.isNotEmpty)
                        Padding(
                          padding: const EdgeInsets.only(bottom: 14),
                          child: PlanCard(
                            title: '近期预约与账单提醒',
                            collapsible: true,
                            badge: PortalStatusPill(label: '${_upcoming.length} 项'),
                            child: Column(
                              children: _upcoming.map((Map<String, Object?> row) {
                                return PortalPressable(
                                  onTap: () => _navigateTarget(jsonString(row, 'href')),
                                  padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 4),
                                  border: Border(bottom: BorderSide(color: palette.border)),
                                  child: Row(
                                    children: <Widget>[
                                      Expanded(
                                        child: Column(
                                          crossAxisAlignment: CrossAxisAlignment.start,
                                          children: <Widget>[
                                            Text(
                                              jsonString(row, 'title'),
                                              style: theme.textTheme.bodyLarge,
                                            ),
                                            if (jsonString(row, 'context').isNotEmpty)
                                              Text(
                                                jsonString(row, 'context'),
                                                style: theme.textTheme.bodySmall,
                                              ),
                                          ],
                                        ),
                                      ),
                                      Icon(Icons.chevron_right, size: 18, color: palette.muted),
                                    ],
                                  ),
                                );
                              }).toList(),
                            ),
                          ),
                        ),
                      if (_incidents.isNotEmpty)
                        Padding(
                          padding: const EdgeInsets.only(bottom: 14),
                          child: PlanCard(
                            title: '近期异常',
                            collapsible: true,
                            badge: const PortalStatusPill(
                              label: '异常跟进',
                              tone: PortalStatusTone.warning,
                            ),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.stretch,
                              children: _incidents.map((Map<String, Object?> entry) {
                                final int id = jsonInt(entry, 'id');
                                final String title = jsonString(entry, 'title');
                                return PortalPressable(
                                  onTap: () =>
                                      _navigateTarget(jsonString(entry, 'href', '/incidents')),
                                  padding: const EdgeInsets.symmetric(vertical: 8, horizontal: 4),
                                  border: Border(bottom: BorderSide(color: palette.border)),
                                  child: Column(
                                    crossAxisAlignment: CrossAxisAlignment.start,
                                    children: <Widget>[
                                      Text(
                                        id > 0 ? '#$id · $title' : title,
                                        style: theme.textTheme.titleSmall,
                                      ),
                                      if (jsonString(
                                        entry,
                                        'context',
                                        jsonString(entry, 'progress'),
                                      ).isNotEmpty)
                                        Text(
                                          jsonString(
                                            entry,
                                            'context',
                                            jsonString(entry, 'progress'),
                                          ),
                                          style: theme.textTheme.bodySmall,
                                        ),
                                    ],
                                  ),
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
                              return PortalPressable(
                                onTap: () => _navigateTarget(jsonString(entry, 'href')),
                                padding: const EdgeInsets.symmetric(vertical: 8, horizontal: 4),
                                border: Border(bottom: BorderSide(color: palette.border)),
                                child: Row(
                                  children: <Widget>[
                                    Expanded(
                                      child: Column(
                                        crossAxisAlignment: CrossAxisAlignment.start,
                                        children: <Widget>[
                                          Text(
                                            jsonString(entry, 'title', jsonString(entry, 'label')),
                                            style: theme.textTheme.bodyLarge,
                                          ),
                                          if (jsonString(entry, 'context').isNotEmpty)
                                            Text(
                                              jsonString(entry, 'context'),
                                              style: theme.textTheme.bodySmall,
                                            ),
                                        ],
                                      ),
                                    ),
                                    if (jsonString(entry, 'at').isNotEmpty)
                                      Text(
                                        jsonString(entry, 'at'),
                                        style: theme.textTheme.bodySmall,
                                      ),
                                  ],
                                ),
                              );
                            }).toList(),
                          ),
                        ),
                    ],
                  ),
          ),
        ],
      ),
    );
  }
}
