import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/auth_photo_view.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';

/// Unified community administrator console covering all 16 governance & operations sections.
class AdminConsoleScreen extends StatefulWidget {
  /// Creates an [AdminConsoleScreen].
  const AdminConsoleScreen({
    required this.app,
    required this.module,
    required this.section,
    super.key,
  });

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  /// Active administrator section.
  final PortalSection section;

  @override
  State<AdminConsoleScreen> createState() => _AdminConsoleScreenState();
}

class _AdminConsoleScreenState extends State<AdminConsoleScreen> {
  final TextEditingController _noteCtrl = TextEditingController();
  final TextEditingController _extraCtrl = TextEditingController();
  final TextEditingController _thirdCtrl = TextEditingController();
  final TextEditingController _fourthCtrl = TextEditingController();
  final TextEditingController _fifthCtrl = TextEditingController();
  final TextEditingController _sixthCtrl = TextEditingController();

  Map<String, Object?>? _data;
  Map<String, Object?>? _detail;
  int _selectedId = 0;
  final int _page = 1;
  String _wishStatus = 'REVIEWING';
  String _selectedAccountId = '';
  String _selectedHandlerId = '';
  String _selectedActionId = '';
  String _selectedKind = 'WATER';
  bool _creatingBill = false;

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
    _noteCtrl.dispose();
    _extraCtrl.dispose();
    _thirdCtrl.dispose();
    _fourthCtrl.dispose();
    _fifthCtrl.dispose();
    _sixthCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    final String path = switch (widget.section) {
      PortalSection.adminRegistrations => '/admin/registrations?page=$_page',
      PortalSection.adminRepairs => '/staff/repairs?page=1',
      PortalSection.adminBills => '/admin/bills?page=$_page',
      PortalSection.adminReminders => '/admin/utility-reminders',
      PortalSection.adminIncidents => '/admin/incidents',
      PortalSection.adminPostReviews => '/admin/square/reviews?page=$_page',
      PortalSection.adminWishes => '/admin/square/wishes',
      PortalSection.adminEvents => '/admin/square/events',
      PortalSection.adminReports => '/admin/square/reports',
      PortalSection.adminPetQualifications => '/admin/pets/qualifications',
      PortalSection.adminPetRefusals => '/admin/pets/refusals',
      PortalSection.adminCatalog => '/admin/catalog',
      PortalSection.adminPartners => '/admin/partners?page=1',
      PortalSection.adminUtilityLinks ||
      PortalSection.adminHouseholdAudit => '/admin/households/audit',
      PortalSection.adminHandoffs => '/admin/households/handoffs',
      _ => '/workbench',
    };
    Map<String, Object?>? options;
    if (widget.section == PortalSection.adminBills) {
      options = await widget.module.runRead(() => widget.app.api.getJson('/admin/bills/options'));
    } else if (widget.section == PortalSection.adminReminders) {
      options = await widget.module.runRead(
        () => widget.app.api.getJson('/admin/utility-reminders/options'),
      );
    }
    final Map<String, Object?>? main = await widget.module.runRead(
      () => widget.app.api.getJson(path),
    );
    if (!mounted || main == null) {
      return;
    }
    setState(() {
      _data = <String, Object?>{...main, '_options': ?options};
      final List<Map<String, Object?>> accounts = asJsonMapList(options?['accounts']);
      if (_selectedAccountId.isEmpty && accounts.isNotEmpty) {
        _selectedAccountId = jsonString(accounts.first, 'id');
      }
    });
  }

  Future<void> _openDetail(int id) async {
    final String path = switch (widget.section) {
      PortalSection.adminRepairs => '/staff/repairs/$id',
      PortalSection.adminBills => '/admin/bills/$id',
      PortalSection.adminReminders => '/admin/utility-reminders/$id',
      PortalSection.adminIncidents => '/admin/incidents/$id',
      PortalSection.adminPartners => '/admin/partners/$id',
      _ => '',
    };
    if (path.isEmpty) {
      return;
    }
    setState(() => _selectedId = id);
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson(path),
    );
    if (mounted && data != null) {
      setState(() {
        _detail = data;
        final List<Map<String, Object?>> actions = asJsonMapList(data['actions']);
        if (actions.isNotEmpty) {
          _selectedActionId = jsonString(actions.first, 'id');
        }
      });
    }
  }

  Future<void> _postAndReload(String path, Map<String, Object?> body, String notice) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(path, body),
      successNotice: notice,
    );
    if (mounted && res != null) {
      _noteCtrl.clear();
      _extraCtrl.clear();
      await _load();
    }
  }

  Future<void> _postDetail(String path, Map<String, Object?> body, String notice) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(path, body),
      successNotice: notice,
    );
    if (mounted && res != null) {
      _noteCtrl.clear();
      _extraCtrl.clear();
      setState(() => _detail = res);
    }
  }

  @override
  Widget build(BuildContext context) {
    final bool inSubPage = _creatingBill || (_selectedId > 0 && _detail != null);
    final String keyId = _creatingBill
        ? 'admin-create-bill'
        : (_selectedId > 0
              ? 'admin-${widget.section.name}-$_selectedId'
              : 'admin-${widget.section.name}');
    return PortalPageSwitcher(
      forward: inSubPage,
      child: KeyedSubtree(key: ValueKey<String>(keyId), child: _buildBody(context)),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_selectedId > 0 && _detail != null) {
      return _buildDetail(context, theme, palette);
    }

    if (_creatingBill && widget.section == PortalSection.adminBills) {
      final List<Map<String, Object?>> accounts = asJsonMapList(
        asJsonMap(_data?['_options'])['accounts'],
      );
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => setState(() => _creatingBill = false),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回账单列表'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PlanCard(
            title: '录入水电账单',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (accounts.isNotEmpty)
                  DropdownButtonFormField<String>(
                    initialValue: _selectedAccountId,
                    decoration: const InputDecoration(labelText: '水电户号'),
                    items: accounts
                        .map(
                          (Map<String, Object?> a) => DropdownMenuItem<String>(
                            value: jsonString(a, 'id'),
                            child: Text(
                              '${jsonString(a, 'kindLabel')} · ${jsonString(a, 'accountNumber')}',
                            ),
                          ),
                        )
                        .toList(),
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _selectedAccountId = v);
                      }
                    },
                  ),
                const SizedBox(height: 8),
                TextField(
                  controller: _noteCtrl,
                  decoration: const InputDecoration(labelText: '账期开始（YYYY-MM-DD）'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _extraCtrl,
                  decoration: const InputDecoration(labelText: '账期结束（YYYY-MM-DD）'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _thirdCtrl,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: '应缴金额（元）'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _fourthCtrl,
                  decoration: const InputDecoration(labelText: '资料来源（必填）'),
                ),
                const SizedBox(height: 12),
                FilledButton(
                  onPressed: () => unawaited(() async {
                    final double? amount = double.tryParse(_thirdCtrl.text.trim());
                    final int? accId = int.tryParse(_selectedAccountId);
                    if (amount == null || accId == null) {
                      return;
                    }
                    final Map<String, Object?>? saved = await widget.module.runWrite(
                      () => widget.app.api.postJson('/admin/bills', <String, Object?>{
                        'accountId': accId,
                        'periodStart': _noteCtrl.text.trim(),
                        'periodEnd': _extraCtrl.text.trim(),
                        'amount': amount,
                        'source': _fourthCtrl.text.trim(),
                        'dueDate': null,
                      }),
                      successNotice: '账单已录入。',
                    );
                    if (mounted && saved != null) {
                      setState(() => _creatingBill = false);
                      await _load();
                    }
                  }()),
                  child: const Text('保存账单'),
                ),
              ],
            ),
          ),
        ],
      );
    }

    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text(widget.section.title, style: theme.textTheme.headlineSmall)),
              if (widget.section == PortalSection.adminBills)
                Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: FilledButton(
                    onPressed: () => setState(() => _creatingBill = true),
                    child: const Text('＋ 录入账单'),
                  ),
                ),
              OutlinedButton(onPressed: _load, child: const Text('刷新')),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_data != null) ..._buildListBody(theme, palette, _data!),
        ],
      ),
    );
  }

  List<Widget> _buildListBody(ThemeData theme, PortalPalette palette, Map<String, Object?> data) {
    switch (widget.section) {
      case PortalSection.adminRegistrations:
        final List<Map<String, Object?>> rows = asJsonMapList(data['entries']);
        return <Widget>[
          if (rows.isEmpty) const PlanCard(title: '账号审核', child: Text('暂无待审核账号申请。')),
          ...rows.map((Map<String, Object?> r) {
            final int id = jsonInt(r, 'id');
            final String status = jsonString(r, 'status');
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: PlanCard(
                title: '${jsonString(r, 'displayName')}（${jsonString(r, 'username')}）',
                description: '${jsonString(r, 'roleLabel')} · ${jsonString(r, 'registeredAt')}',
                badge: PortalStatusPill(label: status),
                child: status == 'PENDING'
                    ? Row(
                        children: <Widget>[
                          FilledButton(
                            onPressed: () => unawaited(
                              _postAndReload('/admin/registrations/$id', const <String, Object?>{
                                'decision': 'ENABLED',
                                'note': '移动端审核通过',
                              }, '已批准账号启用。'),
                            ),
                            child: const Text('批准启用'),
                          ),
                          const SizedBox(width: 8),
                          OutlinedButton(
                            onPressed: () => unawaited(
                              _postAndReload('/admin/registrations/$id', const <String, Object?>{
                                'decision': 'REJECTED',
                                'note': '信息不符',
                              }, '已驳回申请。'),
                            ),
                            child: const Text('驳回'),
                          ),
                        ],
                      )
                    : const Text('已完成审核。'),
              ),
            );
          }),
        ];

      case PortalSection.adminRepairs:
      case PortalSection.adminBills:
      case PortalSection.adminReminders:
      case PortalSection.adminIncidents:
      case PortalSection.adminPartners:
        final List<Map<String, Object?>> rows = asJsonMapList(data['entries'] ?? data['incidents']);
        return <Widget>[
          if (rows.isEmpty) PlanCard(title: widget.section.title, child: const Text('暂无列表数据。')),
          ...rows.map((Map<String, Object?> r) {
            final int id = jsonInt(r, 'id');
            final String status = jsonString(r, 'statusLabel', jsonString(r, 'status'));
            final String title = switch (widget.section) {
              PortalSection.adminBills => '账单 #$id · ${jsonString(r, 'kindLabel')}',
              PortalSection.adminReminders => '提醒 #$id · ${jsonString(r, 'accountNumber')}',
              PortalSection.adminIncidents => '异常 #$id · ${jsonString(r, 'categoryLabel')}',
              PortalSection.adminPartners => jsonString(r, 'displayName'),
              _ => '工单 #$id · ${jsonString(r, 'category')}',
            };
            final String sub = switch (widget.section) {
              PortalSection.adminBills =>
                '户号 ${jsonString(r, 'accountNumber')} · ¥${jsonString(r, 'amount')}',
              PortalSection.adminReminders => jsonString(r, 'reason'),
              PortalSection.adminIncidents => jsonString(r, 'description'),
              PortalSection.adminPartners => jsonString(r, 'organization'),
              _ => jsonString(r, 'location'),
            };
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Material(
                color: palette.surface,
                child: InkWell(
                  onTap: () => unawaited(_openDetail(id)),
                  child: Container(
                    padding: const EdgeInsets.all(14),
                    decoration: BoxDecoration(border: Border.all(color: palette.border)),
                    child: Row(
                      children: <Widget>[
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: <Widget>[
                              Text(title, style: theme.textTheme.titleSmall),
                              if (sub.isNotEmpty) Text(sub, style: theme.textTheme.bodySmall),
                            ],
                          ),
                        ),
                        if (status.isNotEmpty)
                          PortalStatusPill(label: status, tone: PortalStatusPill.inferTone(status)),
                      ],
                    ),
                  ),
                ),
              ),
            );
          }),
        ];

      case PortalSection.adminPostReviews:
        final List<Map<String, Object?>> rows = asJsonMapList(data['entries']);
        return <Widget>[
          if (rows.isEmpty) const PlanCard(title: '帖子审核', child: Text('暂无待审核帖子。')),
          ...rows.map((Map<String, Object?> r) {
            final int id = jsonInt(r, 'id');
            final int ver = jsonInt(r, 'version', 1);
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: PlanCard(
                title: jsonString(r, 'title'),
                description: '${jsonString(r, 'author')} · ${jsonString(r, 'createdAt')}',
                badge: PortalStatusPill(label: jsonString(r, 'statusLabel')),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    Text(jsonString(r, 'body')),
                    if (jsonString(r, 'status') == 'PENDING') ...<Widget>[
                      const SizedBox(height: 10),
                      Row(
                        children: <Widget>[
                          FilledButton(
                            onPressed: () => unawaited(
                              _postAndReload('/admin/square/reviews/$id', <String, Object?>{
                                'version': ver,
                                'decision': 'APPROVED',
                                'reason': '审核通过',
                              }, '已通过帖子 #$id。'),
                            ),
                            child: const Text('通过'),
                          ),
                          const SizedBox(width: 8),
                          OutlinedButton(
                            onPressed: () => unawaited(
                              _postAndReload('/admin/square/reviews/$id', <String, Object?>{
                                'version': ver,
                                'decision': 'REJECTED',
                                'reason': '不符合规范',
                              }, '已驳回帖子 #$id。'),
                            ),
                            child: const Text('驳回'),
                          ),
                        ],
                      ),
                    ],
                  ],
                ),
              ),
            );
          }),
        ];

      case PortalSection.adminWishes:
        final List<Map<String, Object?>> rows = asJsonMapList(data['wishes']);
        return <Widget>[
          Padding(
            padding: const EdgeInsets.only(bottom: 10),
            child: PlanCard(
              title: '愿望处置参数',
              child: Column(
                children: <Widget>[
                  DropdownButtonFormField<String>(
                    initialValue: _wishStatus,
                    decoration: const InputDecoration(labelText: '目标状态'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'REVIEWING', child: Text('处理中')),
                      DropdownMenuItem<String>(value: 'DONE', child: Text('已完成')),
                      DropdownMenuItem<String>(value: 'DECLINED', child: Text('暂不办理')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _wishStatus = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _noteCtrl,
                    decoration: const InputDecoration(labelText: '跟进说明'),
                  ),
                ],
              ),
            ),
          ),
          ...rows.map((Map<String, Object?> r) {
            final int id = jsonInt(r, 'id');
            final int rev = jsonInt(r, 'revision');
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: PlanCard(
                title: jsonString(r, 'title'),
                description: jsonString(r, 'description'),
                badge: PortalStatusPill(label: jsonString(r, 'statusLabel')),
                child: FilledButton(
                  onPressed: () => unawaited(
                    _postAndReload('/admin/square/wishes/$id', <String, Object?>{
                      'revision': rev,
                      'status': _wishStatus,
                      'note': _noteCtrl.text.trim().isEmpty ? '已跟进处理' : _noteCtrl.text.trim(),
                    }, '已更新愿望 #$id 状态。'),
                  ),
                  child: const Text('保存状态'),
                ),
              ),
            );
          }),
        ];

      case PortalSection.adminEvents:
        final List<Map<String, Object?>> rows = asJsonMapList(data['events']);
        return <Widget>[
          PlanCard(
            title: '发布社区活动',
            collapsible: true,
            initiallyExpanded: false,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                TextField(
                  controller: _noteCtrl,
                  decoration: const InputDecoration(labelText: '活动名称'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _extraCtrl,
                  decoration: const InputDecoration(labelText: '活动地点'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _thirdCtrl,
                  decoration: const InputDecoration(labelText: '活动简介'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _fourthCtrl,
                  decoration: const InputDecoration(labelText: '开始时间（YYYY-MM-DDTHH:mm:ss）'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _fifthCtrl,
                  decoration: const InputDecoration(labelText: '结束时间（YYYY-MM-DDTHH:mm:ss）'),
                ),
                const SizedBox(height: 8),
                FilledButton(
                  onPressed: () => unawaited(
                    _postAndReload('/admin/square/events', <String, Object?>{
                      'name': _noteCtrl.text.trim(),
                      'location': _extraCtrl.text.trim(),
                      'description': _thirdCtrl.text.trim(),
                      'startsAt': _fourthCtrl.text.trim(),
                      'endsAt': _fifthCtrl.text.trim(),
                    }, '新社区活动已发布。'),
                  ),
                  child: const Text('发布活动'),
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
          ...rows.map((Map<String, Object?> r) {
            final int id = jsonInt(r, 'id');
            return Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: PlanCard(
                title: jsonString(r, 'name'),
                description: '${jsonString(r, 'location')} · ${jsonString(r, 'startsAt')}',
                badge: PortalStatusPill(label: jsonString(r, 'status')),
                child: !jsonBool(r, 'cancelled')
                    ? OutlinedButton(
                        onPressed: () => unawaited(
                          _postAndReload(
                            '/admin/square/events/$id/cancel',
                            const <String, Object?>{},
                            '已取消活动 #$id。',
                          ),
                        ),
                        child: const Text('取消活动'),
                      )
                    : const Text('活动已取消。'),
              ),
            );
          }),
        ];

      case PortalSection.adminReports:
        final List<Map<String, Object?>> rows = asJsonMapList(data['reports']);
        return <Widget>[
          if (rows.isEmpty) const PlanCard(title: '处理举报', child: Text('暂无邻里广场举报记录。')),
          ...rows.map((Map<String, Object?> r) {
            final int id = jsonInt(r, 'id');
            final bool resolved = jsonBool(r, 'resolved');
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: PlanCard(
                title: '举报 #$id · ${jsonString(r, 'title')}',
                description: jsonString(r, 'evidence'),
                badge: PortalStatusPill(label: resolved ? '已处理' : '待处理'),
                child: !resolved
                    ? FilledButton(
                        onPressed: () => unawaited(
                          _postAndReload('/admin/square/reports/$id', const <String, Object?>{
                            'result': '已核查并记录处理结果',
                          }, '举报已处理。'),
                        ),
                        child: const Text('登记处理结论'),
                      )
                    : Text(jsonString(r, 'resolution')),
              ),
            );
          }),
        ];

      case PortalSection.adminPetQualifications:
        final List<Map<String, Object?>> entries = asJsonMapList(data['entries']);
        return <Widget>[
          PlanCard(
            title: '登记居民宠物发布核验',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                TextField(
                  controller: _noteCtrl,
                  decoration: const InputDecoration(labelText: '居民账号'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _extraCtrl,
                  decoration: const InputDecoration(labelText: '核验依据'),
                ),
                const SizedBox(height: 8),
                FilledButton(
                  onPressed: () => unawaited(
                    _postAndReload('/admin/pets/verify-resident', <String, Object?>{
                      'username': _noteCtrl.text.trim(),
                      'evidence': _extraCtrl.text.trim(),
                    }, '已登记居民宠物核验。'),
                  ),
                  child: const Text('登记核验'),
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
          ...entries.map((Map<String, Object?> q) {
            final int aid = jsonInt(q, 'accountId');
            final String pType = jsonString(q, 'petType');
            return Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: PlanCard(
                title: '${jsonString(q, 'displayName')} · ${jsonString(q, 'petTypeLabel')}',
                description: jsonString(q, 'experience'),
                badge: PortalStatusPill(label: jsonString(q, 'status')),
                child: jsonString(q, 'status') == 'PENDING'
                    ? Row(
                        children: <Widget>[
                          FilledButton(
                            onPressed: () => unawaited(
                              _postAndReload(
                                '/admin/pets/qualifications/$aid/$pType',
                                const <String, Object?>{'decision': 'APPROVED', 'note': '通过'},
                                '已通过资格审核。',
                              ),
                            ),
                            child: const Text('通过'),
                          ),
                          const SizedBox(width: 8),
                          OutlinedButton(
                            onPressed: () => unawaited(
                              _postAndReload(
                                '/admin/pets/qualifications/$aid/$pType',
                                const <String, Object?>{'decision': 'REJECTED', 'note': '暂不符合'},
                                '已驳回资格申请。',
                              ),
                            ),
                            child: const Text('驳回'),
                          ),
                        ],
                      )
                    : const SizedBox.shrink(),
              ),
            );
          }),
        ];

      case PortalSection.adminPetRefusals:
        final List<Map<String, Object?>> rows = asJsonMapList(data['entries']);
        return <Widget>[
          if (rows.isEmpty) const PlanCard(title: '拒绝派单申请', child: Text('暂无拒绝派单申请。')),
          ...rows.map((Map<String, Object?> r) {
            final int id = jsonInt(r, 'id');
            return Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: PlanCard(
                title: '任务 #${jsonInt(r, 'taskId')} · ${jsonString(r, 'carer')}',
                description: jsonString(r, 'reason'),
                badge: PortalStatusPill(label: jsonString(r, 'status')),
                child: jsonBool(r, 'pending')
                    ? Row(
                        children: <Widget>[
                          FilledButton(
                            onPressed: () => unawaited(
                              _postAndReload('/admin/pets/refusals/$id', const <String, Object?>{
                                'decision': 'APPROVED',
                                'note': '同意调整',
                              }, '已同意拒绝派单申请。'),
                            ),
                            child: const Text('同意'),
                          ),
                          const SizedBox(width: 8),
                          OutlinedButton(
                            onPressed: () => unawaited(
                              _postAndReload('/admin/pets/refusals/$id', const <String, Object?>{
                                'decision': 'REJECTED',
                                'note': '请按原预约履约',
                              }, '已驳回。'),
                            ),
                            child: const Text('驳回'),
                          ),
                        ],
                      )
                    : Text(jsonString(r, 'reviewNote')),
              ),
            );
          }),
        ];

      case PortalSection.adminCatalog:
        final List<Map<String, Object?>> rests = asJsonMapList(data['restaurants']);
        final List<Map<String, Object?>> facs = asJsonMapList(data['facilities']);
        return <Widget>[
          PlanCard(
            title: '检查费与基础档案维护',
            description: '当前住户疏通上门检查费：¥${jsonString(data, 'checkFee', '0')}',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                TextField(
                  controller: _noteCtrl,
                  decoration: const InputDecoration(labelText: '新检查费（元）'),
                ),
                const SizedBox(height: 8),
                FilledButton(
                  onPressed: () {
                    final double? numVal = double.tryParse(_noteCtrl.text.trim());
                    if (numVal == null) {
                      return;
                    }
                    unawaited(
                      _postAndReload('/admin/catalog/check-fee', <String, Object?>{
                        'amount': numVal,
                      }, '上门检查费已保存。'),
                    );
                  },
                  child: const Text('更新检查费'),
                ),
                const Divider(height: 24),
                TextField(
                  controller: _extraCtrl,
                  decoration: const InputDecoration(labelText: '新餐厅名称'),
                ),
                const SizedBox(height: 8),
                TextField(
                  controller: _thirdCtrl,
                  decoration: const InputDecoration(labelText: '新餐厅地址'),
                ),
                const SizedBox(height: 8),
                OutlinedButton(
                  onPressed: () => unawaited(
                    _postAndReload('/admin/catalog/restaurants', <String, Object?>{
                      'name': _extraCtrl.text.trim(),
                      'address': _thirdCtrl.text.trim(),
                    }, '新餐厅已登记。'),
                  ),
                  child: const Text('登记餐厅'),
                ),
                const Divider(height: 24),
                Text('餐厅 ${rests.length} 家 · 公共设施 ${facs.length} 项'),
              ],
            ),
          ),
        ];

      case PortalSection.adminUtilityLinks:
      case PortalSection.adminHouseholdAudit:
        final List<Map<String, Object?>> homes = asJsonMapList(data['households']);
        final List<Map<String, Object?>> links = asJsonMapList(data['utilityLinks']);
        final List<Map<String, Object?>> conflicts = asJsonMapList(data['conflicts']);
        return <Widget>[
          PlanCard(
            title: '家庭与户号概览',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text('在册家庭 ${homes.length} 户 · 归属冲突 ${conflicts.length} 条'),
                const SizedBox(height: 10),
                if (homes.isNotEmpty &&
                    widget.section == PortalSection.adminUtilityLinks) ...<Widget>[
                  DropdownButtonFormField<String>(
                    initialValue: _selectedKind,
                    decoration: const InputDecoration(labelText: '费用类型'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'WATER', child: Text('水费')),
                      DropdownMenuItem<String>(value: 'ELECTRICITY', child: Text('电费')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _selectedKind = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _noteCtrl,
                    decoration: const InputDecoration(labelText: '水电户号'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _extraCtrl,
                    decoration: const InputDecoration(labelText: '服务地址'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(
                      _postAndReload('/admin/households/utility-links', <String, Object?>{
                        'householdId': jsonInt(homes.first, 'id'),
                        'kind': _selectedKind,
                        'number': _noteCtrl.text.trim(),
                        'address': _extraCtrl.text.trim(),
                      }, '户号已关联。'),
                    ),
                    child: const Text('手动关联户号'),
                  ),
                ],
              ],
            ),
          ),
          const SizedBox(height: 12),
          ...links.map((Map<String, Object?> q) {
            final int id = jsonInt(q, 'id');
            return Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: PlanCard(
                title: '${jsonString(q, 'householdName')} · ${jsonString(q, 'kindLabel')}',
                description: '${jsonString(q, 'accountNumber')} · ${jsonString(q, 'address')}',
                badge: PortalStatusPill(label: jsonString(q, 'statusLabel')),
                child: jsonString(q, 'status') == 'PENDING'
                    ? Row(
                        children: <Widget>[
                          FilledButton(
                            onPressed: () => unawaited(
                              _postAndReload(
                                '/admin/households/utility-links/$id',
                                const <String, Object?>{'decision': 'APPROVED', 'note': '核验通过'},
                                '已通过户号关联申请。',
                              ),
                            ),
                            child: const Text('通过'),
                          ),
                          const SizedBox(width: 8),
                          OutlinedButton(
                            onPressed: () => unawaited(
                              _postAndReload(
                                '/admin/households/utility-links/$id',
                                const <String, Object?>{'decision': 'REJECTED', 'note': '资料不符'},
                                '已驳回。',
                              ),
                            ),
                            child: const Text('驳回'),
                          ),
                        ],
                      )
                    : const SizedBox.shrink(),
              ),
            );
          }),
        ];

      case PortalSection.adminHandoffs:
        final List<Map<String, Object?>> rows = asJsonMapList(data['entries']);
        return <Widget>[
          if (rows.isEmpty) const PlanCard(title: '家庭业务交接', child: Text('暂无交接事项。')),
          ...rows.map((Map<String, Object?> h) {
            final int id = jsonInt(h, 'id');
            final bool done = jsonBool(h, 'completed');
            return Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: PlanCard(
                title: '${jsonString(h, 'household')} · ${jsonString(h, 'kindLabel')}',
                description: jsonString(h, 'todo'),
                badge: PortalStatusPill(label: done ? '已完成' : '待交接'),
                child: !done
                    ? FilledButton(
                        onPressed: () => unawaited(
                          _postAndReload('/admin/households/handoffs/$id', const <String, Object?>{
                            'complete': true,
                            'result': '管理员已完成交接核对',
                          }, '交接事项已标记完成。'),
                        ),
                        child: const Text('标记完成'),
                      )
                    : Text(jsonString(h, 'result')),
              ),
            );
          }),
        ];

      default:
        return <Widget>[];
    }
  }

  Widget _buildDetail(BuildContext context, ThemeData theme, PortalPalette palette) {
    final Map<String, Object?> d = _detail!;
    return ListView(
      padding: const EdgeInsets.all(20),
      children: <Widget>[
        Row(
          children: <Widget>[
            OutlinedButton.icon(
              onPressed: () {
                setState(() {
                  _selectedId = 0;
                  _detail = null;
                });
                unawaited(_load());
              },
              icon: const Icon(Icons.arrow_back, size: 17),
              label: const Text('返回列表'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        PortalNoticeBanner(message: widget.module.error, isError: true),
        PortalNoticeBanner(message: widget.module.notice),
        if (widget.section == PortalSection.adminIncidents) ...<Widget>[
          PlanCard(
            title: '异常 #$_selectedId · ${jsonString(asJsonMap(d['incident']), 'categoryLabel')}',
            description: jsonString(asJsonMap(d['incident']), 'description'),
            badge: PortalStatusPill(label: jsonString(asJsonMap(d['incident']), 'statusLabel')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (jsonBool(d, 'hasAttachment'))
                  AuthPhotoView(
                    api: widget.app.api,
                    path: '/admin/incidents/$_selectedId/attachment',
                  ),
                if (asJsonMapList(d['actions']).isNotEmpty) ...<Widget>[
                  const Divider(height: 24),
                  DropdownButtonFormField<String>(
                    initialValue: _selectedActionId,
                    decoration: const InputDecoration(labelText: '处理动作'),
                    items: asJsonMapList(d['actions'])
                        .map(
                          (Map<String, Object?> a) => DropdownMenuItem<String>(
                            value: jsonString(a, 'id'),
                            child: Text(jsonString(a, 'label')),
                          ),
                        )
                        .toList(),
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _selectedActionId = v);
                      }
                    },
                  ),
                  if (asJsonMapList(d['handlers']).isNotEmpty) ...<Widget>[
                    const SizedBox(height: 8),
                    DropdownButtonFormField<String>(
                      initialValue: _selectedHandlerId.isEmpty ? null : _selectedHandlerId,
                      decoration: const InputDecoration(labelText: '指派负责人（如需）'),
                      items: asJsonMapList(d['handlers'])
                          .map(
                            (Map<String, Object?> h) => DropdownMenuItem<String>(
                              value: jsonString(h, 'id'),
                              child: Text(jsonString(h, 'displayName')),
                            ),
                          )
                          .toList(),
                      onChanged: (String? v) => setState(() => _selectedHandlerId = v ?? ''),
                    ),
                  ],
                  const SizedBox(height: 8),
                  TextField(
                    controller: _noteCtrl,
                    decoration: const InputDecoration(labelText: '公开说明'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _extraCtrl,
                    decoration: const InputDecoration(labelText: '内部记录'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(
                      _postDetail('/admin/incidents/$_selectedId/actions', <String, Object?>{
                        'revision': jsonInt(d, 'revision'),
                        'action': _selectedActionId,
                        'handlerId': int.tryParse(_selectedHandlerId),
                        'publicNote': _noteCtrl.text.trim(),
                        'internalNote': _extraCtrl.text.trim(),
                      }, '异常处置已保存。'),
                    ),
                    child: const Text('保存处置结果'),
                  ),
                ],
              ],
            ),
          ),
        ] else if (widget.section == PortalSection.adminBills) ...<Widget>[
          PlanCard(
            title: '水电账单 #$_selectedId',
            description: '应缴 ¥${jsonString(asJsonMap(d['bill']), 'amount')}',
            badge: PortalStatusPill(label: jsonString(asJsonMap(d['bill']), 'statusLabel')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                ...asJsonMapList(d['feedbacks']).map((Map<String, Object?> f) {
                  final int fid = jsonInt(f, 'id');
                  final int ver = jsonInt(f, 'versionNo', 1);
                  return Padding(
                    padding: const EdgeInsets.only(top: 10),
                    child: Container(
                      padding: const EdgeInsets.all(10),
                      decoration: BoxDecoration(border: Border.all(color: palette.border)),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Text(
                            '反馈 #$fid · ${jsonString(f, 'submitter')} · ¥${jsonString(f, 'amount')}',
                          ),
                          if (jsonBool(f, 'hasReceipt'))
                            AuthPhotoView(
                              api: widget.app.api,
                              path: '/admin/bills/$_selectedId/receipts/$fid',
                              height: 150,
                            ),
                          if (jsonBool(f, 'canReview')) ...<Widget>[
                            TextField(
                              controller: _noteCtrl,
                              decoration: const InputDecoration(labelText: '核对依据或退回理由'),
                            ),
                            const SizedBox(height: 8),
                            Row(
                              children: <Widget>[
                                FilledButton(
                                  onPressed: () => unawaited(
                                    _postDetail(
                                      '/admin/bills/$_selectedId/review',
                                      <String, Object?>{
                                        'version': ver,
                                        'feedbackId': fid,
                                        'decision': 'CONFIRMED',
                                        'basis': _noteCtrl.text.trim().isEmpty
                                            ? '核对一致'
                                            : _noteCtrl.text.trim(),
                                      },
                                      '缴费反馈已核对通过。',
                                    ),
                                  ),
                                  child: const Text('核对通过'),
                                ),
                                const SizedBox(width: 8),
                                OutlinedButton(
                                  onPressed: () => unawaited(
                                    _postDetail(
                                      '/admin/bills/$_selectedId/review',
                                      <String, Object?>{
                                        'version': ver,
                                        'feedbackId': fid,
                                        'decision': 'RETURNED',
                                        'basis': _noteCtrl.text.trim().isEmpty
                                            ? '凭证不清晰'
                                            : _noteCtrl.text.trim(),
                                      },
                                      '已退回补充。',
                                    ),
                                  ),
                                  child: const Text('退回补充'),
                                ),
                              ],
                            ),
                          ],
                        ],
                      ),
                    ),
                  );
                }),
              ],
            ),
          ),
        ] else if (widget.section == PortalSection.adminPartners) ...<Widget>[
          PlanCard(
            title: jsonString(asJsonMap(d['partner']), 'displayName'),
            description: jsonString(asJsonMap(d['partner']), 'organization'),
            badge: PortalStatusPill(label: jsonString(asJsonMap(d['partner']), 'statusLabel')),
            child: Wrap(
              spacing: 8,
              runSpacing: 8,
              children:
                  const <(String, String)>[
                    ('ACTIVE', '合作中'),
                    ('SUSPENDED', '暂停派单'),
                    ('TERMINATED', '终止合作'),
                  ].map(((String, String) st) {
                    return OutlinedButton(
                      onPressed: () => unawaited(
                        _postDetail('/admin/partners/$_selectedId/status', <String, Object?>{
                          'status': st.$1,
                          'note': '',
                        }, '已更新状态为 ${st.$2}'),
                      ),
                      child: Text(st.$2),
                    );
                  }).toList(),
            ),
          ),
        ] else if (widget.section == PortalSection.adminRepairs) ...<Widget>[
          PlanCard(
            title: '报修工单 #$_selectedId · ${jsonString(d, 'category')}',
            description: jsonString(d, 'location'),
            badge: PortalStatusPill(label: jsonString(d, 'statusLabel')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text(jsonString(d, 'description')),
                const SizedBox(height: 10),
                TextField(
                  controller: _noteCtrl,
                  decoration: const InputDecoration(labelText: '办理 / 验收备注'),
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: <Widget>[
                    if (jsonBool(d, 'canAccept'))
                      FilledButton(
                        onPressed: () => unawaited(
                          _postDetail('/staff/repairs/$_selectedId/accept', <String, Object?>{
                            'note': _noteCtrl.text.trim().isEmpty ? '已受理' : _noteCtrl.text.trim(),
                          }, '已受理工单。'),
                        ),
                        child: const Text('受理工单'),
                      ),
                    if (jsonBool(d, 'canInspect'))
                      FilledButton(
                        onPressed: () => unawaited(
                          _postDetail('/staff/repairs/$_selectedId/inspect', <String, Object?>{
                            'note': _noteCtrl.text.trim().isEmpty ? '验收通过' : _noteCtrl.text.trim(),
                          }, '已验收通过。'),
                        ),
                        child: const Text('验收通过'),
                      ),
                  ],
                ),
                if (jsonBool(d, 'canAssign') &&
                    asJsonMapList(d['partners']).isNotEmpty) ...<Widget>[
                  const Divider(height: 20),
                  ...asJsonMapList(d['partners']).map(
                    (Map<String, Object?> p) => ListTile(
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      title: Text(jsonString(p, 'name')),
                      trailing: OutlinedButton(
                        onPressed: () => unawaited(
                          _postDetail('/staff/repairs/$_selectedId/assign', <String, Object?>{
                            'assigneeId': jsonInt(p, 'id'),
                          }, '已派单给 ${jsonString(p, 'name')}。'),
                        ),
                        child: const Text('派单'),
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ] else if (widget.section == PortalSection.adminReminders) ...<Widget>[
          PlanCard(
            title: '人工提醒 #$_selectedId',
            description: jsonString(asJsonMap(asJsonMap(d['detail'])['reminder']), 'reason'),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                FilledButton(
                  onPressed: () => unawaited(
                    _postDetail(
                      '/admin/utility-reminders/$_selectedId/send',
                      const <String, Object?>{},
                      '已推送人工提醒消息。',
                    ),
                  ),
                  child: const Text('推送人工提醒'),
                ),
              ],
            ),
          ),
        ],
      ],
    );
  }
}
