import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';

enum _HomeView { list, detail, handoffs, archive }

/// Household profile, invitations, diner/pet documents, business grants, handoffs, and archive screen.
class HouseholdScreen extends StatefulWidget {
  /// Creates a [HouseholdScreen].
  const HouseholdScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<HouseholdScreen> createState() => _HouseholdScreenState();
}

class _HouseholdScreenState extends State<HouseholdScreen> {
  final TextEditingController _homeNameCtrl = TextEditingController();
  final TextEditingController _inviteUserCtrl = TextEditingController();
  final TextEditingController _inviteRelCtrl = TextEditingController(text: '家人');
  final TextEditingController _petNameCtrl = TextEditingController();
  final TextEditingController _petNotesCtrl = TextEditingController();

  _HomeView _view = _HomeView.list;
  Map<String, Object?>? _overview;
  Map<String, Object?>? _detail;
  Map<String, Object?>? _handoffs;
  Map<String, Object?>? _archive;
  int _homeId = 0;

  String _grantMemberId = '';
  String _grantArea = 'MEAL';
  final String _grantAction = 'ORDER';
  String _petType = 'CAT';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_loadOverview());
      }
    });
  }

  @override
  void dispose() {
    _homeNameCtrl.dispose();
    _inviteUserCtrl.dispose();
    _inviteRelCtrl.dispose();
    _petNameCtrl.dispose();
    _petNotesCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadOverview() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/households'),
    );
    if (mounted && data != null) {
      setState(() => _overview = data);
    }
  }

  Future<void> _openDetail(int id) async {
    setState(() {
      _homeId = id;
      _view = _HomeView.detail;
    });
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/households/$id'),
    );
    if (mounted && data != null) {
      final List<Map<String, Object?>> members = asJsonMapList(data['members']);
      setState(() {
        _detail = data;
        if (_grantMemberId.isEmpty && members.isNotEmpty) {
          _grantMemberId = jsonString(members.first, 'accountId');
        }
      });
    }
  }

  Future<void> _createHousehold() async {
    final String name = _homeNameCtrl.text.trim();
    if (name.isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/households', <String, Object?>{'name': name}),
      successNotice: '家庭档案已创建。',
    );
    if (res != null && mounted) {
      _homeNameCtrl.clear();
      await _loadOverview();
    }
  }

  Future<void> _respondInvite(int inviteId, String decision) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/households/invitations/$inviteId/respond', <String, Object?>{
        'decision': decision,
      }),
      successNotice: decision == 'ACCEPTED' ? '已接受家庭邀请。' : '已拒绝家庭邀请。',
    );
    if (res != null && mounted) {
      await _loadOverview();
    }
  }

  Future<void> _inviteMember() async {
    if (_inviteUserCtrl.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/households/$_homeId/invitations', <String, Object?>{
        'username': _inviteUserCtrl.text.trim(),
        'relationship': _inviteRelCtrl.text.trim(),
      }),
      successNotice: '已发出成员邀请。',
    );
    if (res != null && mounted) {
      _inviteUserCtrl.clear();
      await _openDetail(_homeId);
    }
  }

  Future<void> _addPetItem() async {
    if (_petNameCtrl.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/households/$_homeId/items', <String, Object?>{
        'kind': 'PET',
        'name': _petNameCtrl.text.trim(),
        'petType': _petType,
        'preferences': _petNotesCtrl.text.trim(),
      }),
      successNotice: '家庭宠物档案已保存。',
    );
    if (res != null && mounted) {
      _petNameCtrl.clear();
      _petNotesCtrl.clear();
      await _openDetail(_homeId);
    }
  }

  Future<void> _grantPermission() async {
    final int? accountId = int.tryParse(_grantMemberId);
    if (accountId == null) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/households/$_homeId/grants', <String, Object?>{
        'granteeAccountId': accountId,
        'area': _grantArea,
        'action': _grantAction,
      }),
      successNotice: '家庭业务授权已生效。',
    );
    if (res != null && mounted) {
      await _openDetail(_homeId);
    }
  }

  Future<void> _revokeGrant(int grantId) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(
        '/households/$_homeId/grants/$grantId/revoke',
        const <String, Object?>{},
      ),
      successNotice: '已撤销该项授权。',
    );
    if (res != null && mounted) {
      await _openDetail(_homeId);
    }
  }

  Future<void> _removeMember(int accountId) async {
    final Map<String, Object?>? preview = await widget.module.runRead(
      () => widget.app.api.getJson('/households/$_homeId/members/$accountId/remove'),
    );
    if (!mounted || preview == null) {
      return;
    }
    final int version = jsonInt(preview, 'membershipVersion');
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(
        '/households/$_homeId/members/$accountId/remove',
        <String, Object?>{'membershipVersion': version},
      ),
      successNotice: '已移除家庭成员并收回授权。',
    );
    if (res != null && mounted) {
      await _openDetail(_homeId);
    }
  }

  Future<void> _openHandoffs() async {
    setState(() => _view = _HomeView.handoffs);
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/households/$_homeId/handoffs'),
    );
    if (mounted && data != null) {
      setState(() => _handoffs = data);
    }
  }

  Future<void> _updateHandoff(int handoffId, bool complete) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/households/$_homeId/handoffs/$handoffId', <String, Object?>{
        'complete': complete,
      }),
      successNotice: complete ? '交接事项已标记完成。' : '已认领交接事项。',
    );
    if (res != null && mounted) {
      await _openHandoffs();
    }
  }

  Future<void> _openArchive() async {
    setState(() => _view = _HomeView.archive);
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/households/$_homeId/archive'),
    );
    if (mounted && data != null) {
      setState(() => _archive = data);
    }
  }

  Future<void> _confirmArchive() async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/households/$_homeId/archive', const <String, Object?>{}),
      successNotice: '家庭档案已归档。',
    );
    if (res != null && mounted) {
      setState(() {
        _view = _HomeView.list;
        _detail = null;
      });
      await _loadOverview();
    }
  }

  @override
  Widget build(BuildContext context) {
    return PortalPageSwitcher(
      forward: _view != _HomeView.list,
      child: KeyedSubtree(
        key: ValueKey<String>('${_view.name}-$_homeId'),
        child: _buildBody(context),
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_view == _HomeView.handoffs) {
      final List<Map<String, Object?>> rows = asJsonMapList(_handoffs?['entries']);
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => unawaited(_openDetail(_homeId)),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回家庭详情'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (rows.isEmpty) const PlanCard(title: '撤权交接', child: Text('暂无待处理交接事项。')),
          ...rows.map((Map<String, Object?> h) {
            final int hid = jsonInt(h, 'id');
            final bool done = jsonBool(h, 'completed');
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: PlanCard(
                title: jsonString(h, 'kindLabel', '交接 #$hid'),
                description: jsonString(h, 'todo'),
                badge: PortalStatusPill(label: done ? '已完成' : '待处理'),
                child: !done
                    ? Row(
                        children: <Widget>[
                          OutlinedButton(
                            onPressed: () => unawaited(_updateHandoff(hid, false)),
                            child: const Text('认领'),
                          ),
                          const SizedBox(width: 8),
                          FilledButton(
                            onPressed: () => unawaited(_updateHandoff(hid, true)),
                            child: const Text('标记完成'),
                          ),
                        ],
                      )
                    : Text(jsonString(h, 'result')),
              ),
            );
          }),
        ],
      );
    }

    if (_view == _HomeView.archive && _archive != null) {
      final Map<String, Object?> home = asJsonMap(_archive!['home']);
      final List<Map<String, Object?>> blockers = asJsonMapList(_archive!['blockers']);
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => unawaited(_openDetail(_homeId)),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回家庭详情'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PlanCard(
            title: '归档家庭 · ${jsonString(home, 'name')}',
            description: '归档后将释放成员归属、关闭待处理邀请并撤销全部业务授权。',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (blockers.isNotEmpty) ...<Widget>[
                  const PortalNoticeBanner(message: '以下在办事项尚未结案，请先处理：', isError: true),
                  ...blockers.map((Map<String, Object?> b) => Text('· ${jsonString(b, 'label')}')),
                ] else
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_confirmArchive()),
                    child: const Text('确认归档家庭'),
                  ),
              ],
            ),
          ),
        ],
      );
    }

    if (_view == _HomeView.detail && _detail != null) {
      final Map<String, Object?> home = asJsonMap(_detail!['home']);
      final bool isOwner = jsonBool(home, 'owner');
      final List<Map<String, Object?>> members = asJsonMapList(_detail!['members']);
      final List<Map<String, Object?>> items = asJsonMapList(_detail!['items']);
      final List<Map<String, Object?>> grants = asJsonMapList(_detail!['grants']);

      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () {
                  setState(() {
                    _view = _HomeView.list;
                    _detail = null;
                  });
                  unawaited(_loadOverview());
                },
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回我的家庭'),
              ),
              const Spacer(),
              if (isOwner)
                OutlinedButton(
                  onPressed: () => unawaited(_openHandoffs()),
                  child: const Text('撤权交接'),
                ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          PlanCard(
            title: jsonString(home, 'name'),
            description: '负责人：${jsonString(home, 'ownerName')}',
            badge: PortalStatusPill(label: isOwner ? '负责人' : '成员'),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text('家庭成员（${members.length}）', style: theme.textTheme.titleSmall),
                ...members.map((Map<String, Object?> m) {
                  final int aid = jsonInt(m, 'accountId');
                  return ListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: Text(
                      '${jsonString(m, 'displayName')} · ${jsonString(m, 'relationship')}',
                    ),
                    trailing: isOwner
                        ? TextButton(
                            onPressed: () => unawaited(_removeMember(aid)),
                            child: const Text('移除'),
                          )
                        : null,
                  );
                }),
                if (isOwner) ...<Widget>[
                  const Divider(height: 20),
                  Text('邀请新成员', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 6),
                  Row(
                    children: <Widget>[
                      Expanded(
                        flex: 2,
                        child: TextField(
                          controller: _inviteUserCtrl,
                          decoration: const InputDecoration(labelText: '居民账号'),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: TextField(
                          controller: _inviteRelCtrl,
                          decoration: const InputDecoration(labelText: '关系'),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_inviteMember()),
                    child: const Text('发送邀请'),
                  ),
                ],
              ],
            ),
          ),
          const SizedBox(height: 12),
          PlanCard(
            title: '就餐与宠物档案',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                ...items.map((Map<String, Object?> row) {
                  final Map<String, Object?> item = asJsonMap(row['item']);
                  return ListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: Text('${jsonString(item, 'name')} · ${jsonString(row, 'kindLabel')}'),
                    subtitle: Text(jsonString(item, 'preferences')),
                  );
                }),
                if (isOwner) ...<Widget>[
                  const Divider(height: 20),
                  Text('新增宠物档案', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 6),
                  TextField(
                    controller: _petNameCtrl,
                    decoration: const InputDecoration(labelText: '宠物昵称'),
                  ),
                  const SizedBox(height: 6),
                  DropdownButtonFormField<String>(
                    initialValue: _petType,
                    decoration: const InputDecoration(labelText: '类别'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'CAT', child: Text('猫咪')),
                      DropdownMenuItem<String>(value: 'DOG', child: Text('狗狗')),
                      DropdownMenuItem<String>(value: 'OTHER', child: Text('其他')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _petType = v);
                      }
                    },
                  ),
                  const SizedBox(height: 6),
                  TextField(
                    controller: _petNotesCtrl,
                    decoration: const InputDecoration(labelText: '习惯与注意事项'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_addPetItem()),
                    child: const Text('添加宠物档案'),
                  ),
                ],
              ],
            ),
          ),
          const SizedBox(height: 12),
          PlanCard(
            title: '业务授权管理',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                ...grants.map((Map<String, Object?> g) {
                  final int gid = jsonInt(g, 'id');
                  final bool revoked = jsonString(g, 'revokedAt').isNotEmpty;
                  return ListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: Text('${jsonString(g, 'grantee')} · ${jsonString(g, 'action')}'),
                    subtitle: Text('${jsonString(g, 'area')} · ${revoked ? '已撤销' : '生效中'}'),
                    trailing: isOwner && !revoked
                        ? TextButton(
                            onPressed: () => unawaited(_revokeGrant(gid)),
                            child: const Text('撤销'),
                          )
                        : null,
                  );
                }),
                if (isOwner && members.isNotEmpty) ...<Widget>[
                  const Divider(height: 20),
                  DropdownButtonFormField<String>(
                    initialValue: _grantMemberId,
                    decoration: const InputDecoration(labelText: '被授权成员'),
                    items: members
                        .map(
                          (Map<String, Object?> m) => DropdownMenuItem<String>(
                            value: jsonString(m, 'accountId'),
                            child: Text(jsonString(m, 'displayName')),
                          ),
                        )
                        .toList(),
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _grantMemberId = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  DropdownButtonFormField<String>(
                    initialValue: _grantArea,
                    decoration: const InputDecoration(labelText: '授权业务'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'MEAL', child: Text('社区助餐')),
                      DropdownMenuItem<String>(value: 'PET', child: Text('宠物照护')),
                      DropdownMenuItem<String>(value: 'BILL', child: Text('水电账单')),
                      DropdownMenuItem<String>(value: 'REPAIR', child: Text('报修与便民')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _grantArea = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_grantPermission()),
                    child: const Text('授予业务权限'),
                  ),
                ],
                if (isOwner) ...<Widget>[
                  const Divider(height: 20),
                  OutlinedButton(
                    onPressed: () => unawaited(_openArchive()),
                    child: const Text('归档并注销此家庭'),
                  ),
                ],
              ],
            ),
          ),
        ],
      );
    }

    final List<Map<String, Object?>> homes = asJsonMapList(_overview?['entries']);
    final List<Map<String, Object?>> invites = asJsonMapList(_overview?['invitations']);
    final bool assigned = jsonBool(_overview ?? const <String, Object?>{}, 'assigned');

    return RefreshIndicator(
      onRefresh: _loadOverview,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Text('家庭档案与授权', style: theme.textTheme.headlineSmall),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (!assigned) ...<Widget>[
            PlanCard(
              title: '新建家庭档案',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  TextField(
                    controller: _homeNameCtrl,
                    decoration: const InputDecoration(labelText: '家庭名称（例如：江南苑 3 栋）'),
                  ),
                  const SizedBox(height: 10),
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_createHousehold()),
                    child: const Text('创建家庭'),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
          ],
          ...homes.map((Map<String, Object?> h) {
            final int id = jsonInt(h, 'id');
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
                          child: Text(jsonString(h, 'name'), style: theme.textTheme.titleSmall),
                        ),
                        PortalStatusPill(label: jsonBool(h, 'owner') ? '负责人' : '成员'),
                      ],
                    ),
                  ),
                ),
              ),
            );
          }),
          const SizedBox(height: 8),
          PlanCard(
            title: '收到的家庭邀请',
            child: invites.isEmpty
                ? const Text('暂无待处理家庭邀请。')
                : Column(
                    children: invites.map((Map<String, Object?> inv) {
                      final int iid = jsonInt(inv, 'id');
                      return ListTile(
                        dense: true,
                        contentPadding: EdgeInsets.zero,
                        title: Text(
                          '${jsonString(inv, 'householdName')} · ${jsonString(inv, 'relationship')}',
                        ),
                        subtitle: Text('邀请人：${jsonString(inv, 'inviterName')}'),
                        trailing: Wrap(
                          spacing: 6,
                          children: <Widget>[
                            if (!assigned)
                              FilledButton(
                                onPressed: () => unawaited(_respondInvite(iid, 'ACCEPTED')),
                                child: const Text('接受'),
                              ),
                            OutlinedButton(
                              onPressed: () => unawaited(_respondInvite(iid, 'DECLINED')),
                              child: const Text('拒绝'),
                            ),
                          ],
                        ),
                      );
                    }).toList(),
                  ),
          ),
        ],
      ),
    );
  }
}
