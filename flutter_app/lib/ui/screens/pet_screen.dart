import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/auth_photo_view.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';
import '../widgets/portal_tabs.dart';

enum _PetDetailTab { care, applications, visit, changes }

/// Resident pet care module supporting demand publishing, carer selection, visit verification, and rescheduling.
class PetScreen extends StatefulWidget {
  /// Creates a [PetScreen].
  const PetScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<PetScreen> createState() => _PetScreenState();
}

class _PetScreenState extends State<PetScreen> {
  final TextEditingController _dateCtrl = TextEditingController();
  final TextEditingController _startCtrl = TextEditingController(text: '09:00');
  final TextEditingController _endCtrl = TextEditingController(text: '11:00');
  final TextEditingController _durationCtrl = TextEditingController(text: '30');
  final TextEditingController _feeCtrl = TextEditingController(text: '40');
  final TextEditingController _contactCtrl = TextEditingController();
  final TextEditingController _cancelNoteCtrl = TextEditingController();
  final TextEditingController _verifyNoteCtrl = TextEditingController();
  final TextEditingController _reviewNoteCtrl = TextEditingController();
  final TextEditingController _moveStartCtrl = TextEditingController();
  final TextEditingController _moveEndCtrl = TextEditingController();
  final TextEditingController _moveReasonCtrl = TextEditingController();
  final Map<int, TextEditingController> _appMsgCtrls = <int, TextEditingController>{};
  final Uuid _uuid = const Uuid();

  List<Map<String, Object?>> _tasks = const <Map<String, Object?>>[];
  Map<String, Object?>? _options;
  Map<String, Object?>? _detail;
  bool _publishing = false;
  int _taskId = 0;
  int _page = 1;
  int _lastPage = 1;
  _PetDetailTab _tab = _PetDetailTab.care;

  String _petId = '';
  String _petType = 'CAT';
  String _feeBasis = 'VISIT';
  final Set<String> _careItems = <String>{};
  int _rating = 5;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_loadList());
      }
    });
  }

  @override
  void dispose() {
    _dateCtrl.dispose();
    _startCtrl.dispose();
    _endCtrl.dispose();
    _durationCtrl.dispose();
    _feeCtrl.dispose();
    _contactCtrl.dispose();
    _cancelNoteCtrl.dispose();
    _verifyNoteCtrl.dispose();
    _reviewNoteCtrl.dispose();
    _moveStartCtrl.dispose();
    _moveEndCtrl.dispose();
    _moveReasonCtrl.dispose();
    for (final TextEditingController c in _appMsgCtrls.values) {
      c.dispose();
    }
    super.dispose();
  }

  TextEditingController _msgCtrl(int appId) =>
      _appMsgCtrls.putIfAbsent(appId, TextEditingController.new);

  Future<void> _loadList() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/pets?page=$_page'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _tasks = asJsonMapList(data['entries']);
      _lastPage = jsonInt(data, 'lastPage', 1).clamp(1, 9999);
    });
  }

  Future<void> _openPublish() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/pets/options'),
    );
    if (!mounted || data == null) {
      return;
    }
    final List<Map<String, Object?>> pets = asJsonMapList(data['pets']);
    final String today = jsonString(data, 'today');
    String defaultDay = today;
    if (today.isNotEmpty) {
      final DateTime? dt = DateTime.tryParse(today);
      if (dt != null) {
        defaultDay = dt.add(const Duration(days: 1)).toIso8601String().substring(0, 10);
      }
    }
    setState(() {
      _publishing = true;
      _options = data;
      _petId = pets.isNotEmpty ? jsonString(pets.first, 'id') : '';
      if (_dateCtrl.text.isEmpty && defaultDay.isNotEmpty) {
        _dateCtrl.text = defaultDay;
      }
      if (_contactCtrl.text.isEmpty) {
        _contactCtrl.text = jsonString(data, 'phone');
      }
    });
  }

  Future<void> _submitPublish() async {
    final int? petIdVal = int.tryParse(_petId);
    final int? durationVal = int.tryParse(_durationCtrl.text.trim());
    final double? feeVal = double.tryParse(_feeCtrl.text.trim());
    if (petIdVal == null || durationVal == null || feeVal == null || _careItems.isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/pets', <String, Object?>{
        'requestId': _uuid.v4(),
        'form': <String, Object?>{
          'petId': petIdVal,
          'petType': _petType,
          'date': _dateCtrl.text.trim(),
          'start': _startCtrl.text.trim(),
          'end': _endCtrl.text.trim(),
          'durationMinutes': durationVal,
          'fee': _feeCtrl.text.trim(),
          'feeBasis': _feeBasis,
          'contact': _contactCtrl.text.trim(),
          'items': _careItems.toList()..sort(),
        },
      }),
      successNotice: '宠物照护需求已发布。',
    );
    if (!mounted || res == null) {
      return;
    }
    final int id = jsonInt(res, 'id');
    setState(() => _publishing = false);
    if (jsonBool(res, 'canView') && id > 0) {
      await _openDetail(id);
    } else {
      await _loadList();
    }
  }

  Future<void> _openDetail(int id) async {
    setState(() {
      _taskId = id;
      _tab = _PetDetailTab.care;
    });
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/pets/$id'),
    );
    if (mounted && data != null) {
      setState(() => _detail = data);
    }
  }

  Future<void> _sendAppMessage(int appId) async {
    final String note = _msgCtrl(appId).text.trim();
    if (note.isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/pets/$_taskId/applications/$appId/message', <String, Object?>{
        'requestId': _uuid.v4(),
        'note': note,
      }),
      successNotice: '沟通消息已发送。',
    );
    if (res != null && mounted) {
      _msgCtrl(appId).clear();
      await _openDetail(_taskId);
    }
  }

  Future<void> _selectCarer(int appId) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(
        '/pets/$_taskId/applications/$appId/select',
        const <String, Object?>{'note': ''},
      ),
      successNotice: '已同意照护申请，预约生效。',
    );
    if (res != null && mounted) {
      await _openDetail(_taskId);
    }
  }

  Future<void> _verifyTask() async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/pets/$_taskId/verify', <String, Object?>{
        'note': _verifyNoteCtrl.text.trim(),
      }),
      successNotice: '已完成照护验收。',
    );
    if (res != null && mounted) {
      _verifyNoteCtrl.clear();
      await _openDetail(_taskId);
    }
  }

  Future<void> _submitReview() async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/pet-cases/$_taskId/records/review', <String, Object?>{
        'rating': _rating,
        'note': _reviewNoteCtrl.text.trim(),
      }),
      successNotice: '已提交照护评价。',
    );
    if (res != null && mounted) {
      _reviewNoteCtrl.clear();
      await _openDetail(_taskId);
    }
  }

  Future<void> _reschedule() async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/pets/$_taskId/reschedule', <String, Object?>{
        'start': _moveStartCtrl.text.trim(),
        'end': _moveEndCtrl.text.trim(),
        'reason': _moveReasonCtrl.text.trim(),
      }),
      successNotice: '改约申请已提交。',
    );
    if (res != null && mounted) {
      _moveReasonCtrl.clear();
      await _openDetail(_taskId);
    }
  }

  Future<void> _cancelTask() async {
    if (_cancelNoteCtrl.text.trim().isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/pets/$_taskId/cancel', <String, Object?>{
        'confirmed': true,
        'note': _cancelNoteCtrl.text.trim(),
      }),
      successNotice: '已终止该照护预约。',
    );
    if (res != null && mounted) {
      _cancelNoteCtrl.clear();
      await _openDetail(_taskId);
    }
  }

  @override
  Widget build(BuildContext context) {
    final bool inSubPage = _publishing || (_taskId > 0 && _detail != null);
    final String keyId = _publishing ? 'publish' : (_taskId > 0 ? 'detail-$_taskId' : 'list');
    return PortalPageSwitcher(
      forward: inSubPage,
      child: KeyedSubtree(key: ValueKey<String>(keyId), child: _buildBody(context)),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_publishing) {
      final List<Map<String, Object?>> pets = asJsonMapList(_options?['pets']);
      final List<Map<String, Object?>> items = asJsonMapList(_options?['careItems']);
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => setState(() => _publishing = false),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回列表'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PlanCard(
            title: '发布单次宠物照护需求',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (pets.isEmpty)
                  const Text('请先在「家庭档案与授权」添加宠物档案后再发布照护需求。')
                else ...<Widget>[
                  DropdownButtonFormField<String>(
                    initialValue: _petId,
                    decoration: const InputDecoration(labelText: '选择宠物'),
                    items: pets
                        .map(
                          (Map<String, Object?> p) => DropdownMenuItem<String>(
                            value: jsonString(p, 'id'),
                            child: Text(jsonString(p, 'name')),
                          ),
                        )
                        .toList(),
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _petId = v);
                      }
                    },
                  ),
                  const SizedBox(height: 10),
                  DropdownButtonFormField<String>(
                    initialValue: _petType,
                    decoration: const InputDecoration(labelText: '宠物类别'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'CAT', child: Text('猫咪')),
                      DropdownMenuItem<String>(value: 'DOG', child: Text('狗狗')),
                      DropdownMenuItem<String>(value: 'OTHER', child: Text('其他小宠')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _petType = v);
                      }
                    },
                  ),
                  const SizedBox(height: 10),
                  TextField(
                    controller: _dateCtrl,
                    decoration: const InputDecoration(labelText: '照护日期（YYYY-MM-DD）'),
                  ),
                  const SizedBox(height: 10),
                  Row(
                    children: <Widget>[
                      Expanded(
                        child: TextField(
                          controller: _startCtrl,
                          decoration: const InputDecoration(labelText: '开始时间'),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: TextField(
                          controller: _endCtrl,
                          decoration: const InputDecoration(labelText: '结束时间'),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 10),
                  Row(
                    children: <Widget>[
                      Expanded(
                        child: TextField(
                          controller: _durationCtrl,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(labelText: '时长（分钟）'),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: TextField(
                          controller: _feeCtrl,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(labelText: '模拟报酬（元）'),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 10),
                  DropdownButtonFormField<String>(
                    initialValue: _feeBasis,
                    decoration: const InputDecoration(labelText: '计费方式'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'VISIT', child: Text('按次')),
                      DropdownMenuItem<String>(value: 'HOUR', child: Text('按小时')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _feeBasis = v);
                      }
                    },
                  ),
                  const SizedBox(height: 10),
                  TextField(
                    controller: _contactCtrl,
                    decoration: const InputDecoration(labelText: '紧急联系电话'),
                  ),
                  const SizedBox(height: 10),
                  Text('照护项目', style: theme.textTheme.labelMedium),
                  const SizedBox(height: 6),
                  Wrap(
                    spacing: 8,
                    runSpacing: 8,
                    children:
                        (items.isNotEmpty
                                ? items
                                : const <Map<String, Object?>>[
                                    <String, Object?>{'id': 'FEED', 'label': '添粮换水'},
                                    <String, Object?>{'id': 'LITTER', 'label': '清理猫砂/卫生'},
                                    <String, Object?>{'id': 'PLAY', 'label': '陪伴互动'},
                                  ])
                            .map((Map<String, Object?> item) {
                              final String keyId = jsonString(item, 'id');
                              final bool selected = _careItems.contains(keyId);
                              return FilterChip(
                                label: Text(jsonString(item, 'label', keyId)),
                                selected: selected,
                                onSelected: (bool on) => setState(() {
                                  if (on) {
                                    _careItems.add(keyId);
                                  } else {
                                    _careItems.remove(keyId);
                                  }
                                }),
                              );
                            })
                            .toList(),
                  ),
                  const SizedBox(height: 14),
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_submitPublish()),
                    child: const Text('发布需求'),
                  ),
                ],
              ],
            ),
          ),
        ],
      );
    }

    if (_taskId > 0 && _detail != null) {
      final Map<String, Object?> task = asJsonMap(_detail!['task']);
      final List<Map<String, Object?>> apps = asJsonMapList(_detail!['applications']);
      final List<Map<String, Object?>> records = asJsonMapList(
        _detail!['records'] ?? _detail!['visits'],
      );
      final String status = jsonString(task, 'status');
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () {
                  setState(() {
                    _taskId = 0;
                    _detail = null;
                  });
                  unawaited(_loadList());
                },
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回照护列表'),
              ),
              const SizedBox(width: 8),
              PortalStatusPill(label: status, tone: PortalStatusPill.inferTone(status)),
            ],
          ),
          const SizedBox(height: 10),
          PortalSegmentedTabs<_PetDetailTab>(
            options: const <PortalTabOption<_PetDetailTab>>[
              PortalTabOption<_PetDetailTab>(value: _PetDetailTab.care, label: '照护与约定'),
              PortalTabOption<_PetDetailTab>(value: _PetDetailTab.applications, label: '申请与沟通'),
              PortalTabOption<_PetDetailTab>(value: _PetDetailTab.visit, label: '回执与验收'),
              PortalTabOption<_PetDetailTab>(value: _PetDetailTab.changes, label: '改约与终止'),
            ],
            selected: _tab,
            onSelected: (_PetDetailTab next) => setState(() => _tab = next),
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_tab == _PetDetailTab.care)
            PlanCard(
              title: '任务 #$_taskId · ${jsonString(_detail!, 'petName', jsonString(task, 'kind'))}',
              description: '${jsonString(task, 'start')} 至 ${jsonString(task, 'end')}',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  Text('报酬：¥${jsonString(task, 'fee')} / ${jsonString(task, 'feeBasis')}'),
                  Text('入户地址：${jsonString(_detail!, 'address')}'),
                  Text('照护卡：${jsonString(_detail!, 'careCard')}'),
                  if (jsonBool(task, 'hasPhoto')) ...<Widget>[
                    const SizedBox(height: 10),
                    AuthPhotoView(api: widget.app.api, path: '/pets/$_taskId/photo'),
                  ],
                ],
              ),
            )
          else if (_tab == _PetDetailTab.applications) ...<Widget>[
            if (apps.isEmpty) const PlanCard(title: '照护申请', child: Text('暂无照护者提交申请。')),
            ...apps.map((Map<String, Object?> a) {
              final int aid = jsonInt(a, 'id');
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: PlanCard(
                  title: jsonString(a, 'carerName', '申请 #$aid'),
                  description: jsonString(a, 'note'),
                  badge: PortalStatusPill(label: jsonString(a, 'status')),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      TextField(
                        controller: _msgCtrl(aid),
                        decoration: const InputDecoration(labelText: '发送沟通消息'),
                      ),
                      const SizedBox(height: 8),
                      Row(
                        children: <Widget>[
                          OutlinedButton(
                            onPressed: widget.module.saving
                                ? null
                                : () => unawaited(_sendAppMessage(aid)),
                            child: const Text('发送消息'),
                          ),
                          const SizedBox(width: 8),
                          FilledButton(
                            onPressed: widget.module.saving
                                ? null
                                : () => unawaited(_selectCarer(aid)),
                            child: const Text('同意该照护者'),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              );
            }),
          ] else if (_tab == _PetDetailTab.visit) ...<Widget>[
            if (records.isEmpty)
              const PlanCard(title: '回执记录', child: Text('暂无照护到访记录。'))
            else
              ...records.map(
                (Map<String, Object?> r) => Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: PlanCard(
                    title: jsonString(r, 'typeLabel', '服务回执'),
                    description: jsonString(r, 'happenedAt'),
                    child: Text(jsonString(r, 'note')),
                  ),
                ),
              ),
            const SizedBox(height: 8),
            PlanCard(
              title: '居民验收与评价',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  TextField(
                    controller: _verifyNoteCtrl,
                    decoration: const InputDecoration(labelText: '验收说明'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_verifyTask()),
                    child: const Text('确认验收'),
                  ),
                  const Divider(height: 24),
                  DropdownButtonFormField<int>(
                    initialValue: _rating,
                    decoration: const InputDecoration(labelText: '服务评分（1–5 星）'),
                    items: <int>[
                      5,
                      4,
                      3,
                      2,
                      1,
                    ].map((int s) => DropdownMenuItem<int>(value: s, child: Text('$s 星'))).toList(),
                    onChanged: (int? v) {
                      if (v != null) {
                        setState(() => _rating = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _reviewNoteCtrl,
                    decoration: const InputDecoration(labelText: '评价内容'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_submitReview()),
                    child: const Text('提交服务评价'),
                  ),
                ],
              ),
            ),
          ] else ...<Widget>[
            PlanCard(
              title: '提出改约',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  TextField(
                    controller: _moveStartCtrl,
                    decoration: const InputDecoration(labelText: '新开始时间（YYYY-MM-DDTHH:mm:ss）'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _moveEndCtrl,
                    decoration: const InputDecoration(labelText: '新结束时间（YYYY-MM-DDTHH:mm:ss）'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _moveReasonCtrl,
                    decoration: const InputDecoration(labelText: '改约原因'),
                  ),
                  const SizedBox(height: 10),
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_reschedule()),
                    child: const Text('提交改约申请'),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
            PlanCard(
              title: '终止预约',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  TextField(
                    controller: _cancelNoteCtrl,
                    decoration: const InputDecoration(labelText: '终止原因'),
                  ),
                  const SizedBox(height: 10),
                  OutlinedButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_cancelTask()),
                    child: const Text('确认终止预约'),
                  ),
                ],
              ),
            ),
          ],
        ],
      );
    }

    return RefreshIndicator(
      onRefresh: _loadList,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text('宠物照护', style: theme.textTheme.headlineSmall)),
              FilledButton(onPressed: () => unawaited(_openPublish()), child: const Text('＋ 发布需求')),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_tasks.isEmpty) const PlanCard(title: '宠物照护任务', child: Text('暂无可查看的照护需求。')),
          ..._tasks.map((Map<String, Object?> row) {
            final int id = jsonInt(row, 'id');
            final String status = jsonString(row, 'statusLabel', jsonString(row, 'status'));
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
                              Text(
                                '照护 #$id · ${jsonString(row, 'petName', jsonString(row, 'kind'))}',
                                style: theme.textTheme.titleSmall,
                              ),
                              Text(
                                '${jsonString(row, 'start')} · ¥${jsonString(row, 'fee')}',
                                style: theme.textTheme.bodySmall,
                              ),
                            ],
                          ),
                        ),
                        PortalStatusPill(label: status, tone: PortalStatusPill.inferTone(status)),
                      ],
                    ),
                  ),
                ),
              ),
            );
          }),
          if (_lastPage > 1)
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                TextButton(
                  onPressed: _page > 1
                      ? () {
                          setState(() => _page--);
                          unawaited(_loadList());
                        }
                      : null,
                  child: const Text('上一页'),
                ),
                Text('$_page / $_lastPage'),
                TextButton(
                  onPressed: _page < _lastPage
                      ? () {
                          setState(() => _page++);
                          unawaited(_loadList());
                        }
                      : null,
                  child: const Text('下一页'),
                ),
              ],
            ),
        ],
      ),
    );
  }
}
