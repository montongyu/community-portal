import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';

/// Recurring MEAL/PET plan management, weekly rule builder, generation, and per-day adjustments.
class RecurringPlanScreen extends StatefulWidget {
  /// Creates a [RecurringPlanScreen].
  const RecurringPlanScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<RecurringPlanScreen> createState() => _RecurringPlanScreenState();
}

class _RecurringPlanScreenState extends State<RecurringPlanScreen> {
  static const List<(String, String)> _weekdayOptions = <(String, String)>[
    ('MONDAY', '周一'),
    ('TUESDAY', '周二'),
    ('WEDNESDAY', '周三'),
    ('THURSDAY', '周四'),
    ('FRIDAY', '周五'),
    ('SATURDAY', '周六'),
    ('SUNDAY', '周日'),
  ];

  final TextEditingController _startsOnCtrl = TextEditingController();
  final TextEditingController _endsOnCtrl = TextEditingController();
  final TextEditingController _startTimeCtrl = TextEditingController(text: '11:30');
  final TextEditingController _endTimeCtrl = TextEditingController(text: '12:30');
  final TextEditingController _contactNameCtrl = TextEditingController();
  final TextEditingController _contactPhoneCtrl = TextEditingController();
  final TextEditingController _feeCtrl = TextEditingController(text: '35');
  final TextEditingController _dayReasonCtrl = TextEditingController();
  final TextEditingController _moveDateCtrl = TextEditingController();
  final TextEditingController _moveStartCtrl = TextEditingController(text: '10:00');
  final TextEditingController _moveEndCtrl = TextEditingController(text: '11:00');
  final Map<int, int> _variantQuantities = <int, int>{};

  List<Map<String, Object?>> _plans = const <Map<String, Object?>>[];
  Map<String, Object?>? _options;
  Map<String, Object?>? _detail;

  bool _creating = false;
  int _selectedPlanId = 0;
  String _business = 'MEAL';
  String _itemId = '';
  String _restaurantId = '';
  String _mode = 'DINE_IN';
  String _petType = 'CAT';
  final Set<String> _weekdays = <String>{'MONDAY', 'WEDNESDAY', 'FRIDAY'};
  String _adjustDate = '';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_loadPlans());
      }
    });
  }

  @override
  void dispose() {
    _startsOnCtrl.dispose();
    _endsOnCtrl.dispose();
    _startTimeCtrl.dispose();
    _endTimeCtrl.dispose();
    _contactNameCtrl.dispose();
    _contactPhoneCtrl.dispose();
    _feeCtrl.dispose();
    _dayReasonCtrl.dispose();
    _moveDateCtrl.dispose();
    _moveStartCtrl.dispose();
    _moveEndCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadPlans() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/plans'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() => _plans = asJsonMapList(data['plans']));
  }

  Future<void> _openCreate(String business) async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/plans/options?business=$business'),
    );
    if (!mounted || data == null) {
      return;
    }
    final List<Map<String, Object?>> targets = asJsonMapList(data['targets']);
    final List<Map<String, Object?>> rests = asJsonMapList(data['restaurants']);
    final String today = jsonString(data, 'today');
    setState(() {
      _creating = true;
      _business = business;
      _options = data;
      _itemId = targets.isNotEmpty ? jsonString(targets.first, 'id') : '';
      _restaurantId = rests.isNotEmpty ? jsonString(rests.first, 'id') : '';
      _startsOnCtrl.text = today;
      if (today.isNotEmpty) {
        final DateTime? parsed = DateTime.tryParse(today);
        if (parsed != null) {
          _endsOnCtrl.text = parsed
              .add(const Duration(days: 28))
              .toIso8601String()
              .substring(0, 10);
        }
      }
      _contactNameCtrl.text = widget.app.profile?.displayName ?? '';
      _contactPhoneCtrl.text = widget.app.profile?.phone ?? '';
    });
  }

  Future<void> _submitPlan() async {
    final int? targetId = int.tryParse(_itemId);
    if (targetId == null || _weekdays.isEmpty) {
      return;
    }
    final Map<String, Object?> payload = <String, Object?>{
      'business': _business,
      'itemId': targetId,
      'startsOn': _startsOnCtrl.text.trim(),
      'endsOn': _endsOnCtrl.text.trim(),
      'weekdays': _weekdays.toList(),
      'startTime': _startTimeCtrl.text.trim(),
      'endTime': _endTimeCtrl.text.trim(),
    };
    if (_business == 'MEAL') {
      final Map<String, Object?> qtyMap = <String, Object?>{};
      _variantQuantities.forEach((int vid, int q) {
        if (q > 0) {
          qtyMap['$vid'] = q;
        }
      });
      payload
        ..['restaurantId'] = int.tryParse(_restaurantId)
        ..['mode'] = _mode
        ..['contactName'] = _contactNameCtrl.text.trim()
        ..['contactPhone'] = _contactPhoneCtrl.text.trim()
        ..['quantities'] = qtyMap;
    } else {
      payload
        ..['petType'] = _petType
        ..['durationMinutes'] = 30
        ..['fee'] = _feeCtrl.text.trim()
        ..['feeBasis'] = 'VISIT'
        ..['items'] = const <String>['FEED']
        ..['contact'] = _contactPhoneCtrl.text.trim();
    }
    final Map<String, Object?>? saved = await widget.module.runWrite(
      () => widget.app.api.postJson('/plans', payload),
      successNotice: '周期计划已保存。',
    );
    if (!mounted || saved == null) {
      return;
    }
    final int planId = jsonInt(saved, 'id');
    setState(() => _creating = false);
    if (planId > 0) {
      await _openDetail(planId);
    } else {
      await _loadPlans();
    }
  }

  Future<void> _openDetail(int id) async {
    setState(() {
      _selectedPlanId = id;
      _adjustDate = '';
    });
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/plans/$id'),
    );
    if (mounted && data != null) {
      setState(() => _detail = data);
    }
  }

  Future<void> _generateOccurrences({String? date}) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(
        '/plans/$_selectedPlanId/generate',
        date == null ? const <String, Object?>{} : <String, Object?>{'date': date},
      ),
      successNotice: date == null ? '已触发生成近期周期安排。' : '已重试生成 $date 的安排。',
    );
    if (mounted && res != null) {
      setState(() => _detail = res);
    }
  }

  Future<void> _submitDayChange(String date, String kind) async {
    final String reason = _dayReasonCtrl.text.trim();
    if (reason.isEmpty) {
      return;
    }
    final Map<String, Object?> payload = <String, Object?>{
      'kind': kind,
      'reason': reason,
      if (kind == 'RESCHEDULE') 'serviceDate': _moveDateCtrl.text.trim(),
      if (kind == 'RESCHEDULE') 'startTime': _moveStartCtrl.text.trim(),
      if (kind == 'RESCHEDULE') 'endTime': _moveEndCtrl.text.trim(),
    };
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/plans/$_selectedPlanId/days/$date/change', payload),
      successNotice: '已提交该日期的单次变更申请。',
    );
    if (mounted && res != null) {
      _dayReasonCtrl.clear();
      setState(() {
        _detail = res;
        _adjustDate = '';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final bool inSubPage = _creating || (_selectedPlanId > 0 && _detail != null);
    final String keyId = _creating
        ? 'create-$_business'
        : (_selectedPlanId > 0 ? 'detail-$_selectedPlanId' : 'list');
    return PortalPageSwitcher(
      forward: inSubPage,
      child: KeyedSubtree(key: ValueKey<String>(keyId), child: _buildBody(context)),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_creating) {
      final List<Map<String, Object?>> targets = asJsonMapList(_options?['targets']);
      final List<Map<String, Object?>> rests = asJsonMapList(_options?['restaurants']);
      final List<Map<String, Object?>> mealOptions = asJsonMapList(
        _options?['mealOptions'],
      ).where((Map<String, Object?> o) => jsonString(o, 'restaurantId') == _restaurantId).toList();

      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => setState(() => _creating = false),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回计划列表'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PlanCard(
            title: _business == 'MEAL' ? '新建助餐周期计划' : '新建宠物照护周期计划',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (targets.isNotEmpty)
                  DropdownButtonFormField<String>(
                    initialValue: _itemId,
                    decoration: const InputDecoration(labelText: '家庭对象'),
                    items: targets
                        .map(
                          (Map<String, Object?> t) => DropdownMenuItem<String>(
                            value: jsonString(t, 'id'),
                            child: Text(jsonString(t, 'name')),
                          ),
                        )
                        .toList(),
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _itemId = v);
                      }
                    },
                  ),
                const SizedBox(height: 10),
                Row(
                  children: <Widget>[
                    Expanded(
                      child: TextField(
                        controller: _startsOnCtrl,
                        decoration: const InputDecoration(labelText: '开始日期'),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: TextField(
                        controller: _endsOnCtrl,
                        decoration: const InputDecoration(labelText: '结束日期'),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 10),
                Row(
                  children: <Widget>[
                    Expanded(
                      child: TextField(
                        controller: _startTimeCtrl,
                        decoration: const InputDecoration(labelText: '开始时间'),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: TextField(
                        controller: _endTimeCtrl,
                        decoration: const InputDecoration(labelText: '结束时间'),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 10),
                Text('重复星期', style: theme.textTheme.labelMedium),
                const SizedBox(height: 6),
                Wrap(
                  spacing: 6,
                  runSpacing: 6,
                  children: _weekdayOptions.map(((String, String) w) {
                    final bool on = _weekdays.contains(w.$1);
                    return FilterChip(
                      label: Text(w.$2),
                      selected: on,
                      onSelected: (bool next) => setState(() {
                        if (next) {
                          _weekdays.add(w.$1);
                        } else {
                          _weekdays.remove(w.$1);
                        }
                      }),
                    );
                  }).toList(),
                ),
                if (_business == 'MEAL') ...<Widget>[
                  const SizedBox(height: 10),
                  if (rests.isNotEmpty)
                    DropdownButtonFormField<String>(
                      initialValue: _restaurantId,
                      decoration: const InputDecoration(labelText: '餐厅'),
                      items: rests
                          .map(
                            (Map<String, Object?> r) => DropdownMenuItem<String>(
                              value: jsonString(r, 'id'),
                              child: Text(jsonString(r, 'name')),
                            ),
                          )
                          .toList(),
                      onChanged: (String? v) {
                        if (v != null) {
                          setState(() {
                            _restaurantId = v;
                            _variantQuantities.clear();
                          });
                        }
                      },
                    ),
                  const SizedBox(height: 8),
                  DropdownButtonFormField<String>(
                    initialValue: _mode,
                    decoration: const InputDecoration(labelText: '取餐方式'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'DINE_IN', child: Text('到店取餐')),
                      DropdownMenuItem<String>(value: 'DELIVERY', child: Text('送餐到家')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _mode = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _contactNameCtrl,
                    decoration: const InputDecoration(labelText: '联系人'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _contactPhoneCtrl,
                    decoration: const InputDecoration(labelText: '联系电话'),
                  ),
                  const SizedBox(height: 10),
                  ...mealOptions.map((Map<String, Object?> opt) {
                    final int vid = jsonInt(opt, 'variantId');
                    final int qty = _variantQuantities[vid] ?? 0;
                    return Row(
                      children: <Widget>[
                        Expanded(
                          child: Text(
                            '${jsonString(opt, 'dishName')} · ${jsonString(opt, 'label', '标准')}',
                          ),
                        ),
                        IconButton(
                          onPressed: qty > 0
                              ? () => setState(() => _variantQuantities[vid] = qty - 1)
                              : null,
                          icon: const Icon(Icons.remove, size: 18),
                        ),
                        Text('$qty'),
                        IconButton(
                          onPressed: () => setState(() => _variantQuantities[vid] = qty + 1),
                          icon: const Icon(Icons.add, size: 18),
                        ),
                      ],
                    );
                  }),
                ] else ...<Widget>[
                  const SizedBox(height: 10),
                  DropdownButtonFormField<String>(
                    initialValue: _petType,
                    decoration: const InputDecoration(labelText: '宠物类别'),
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
                  const SizedBox(height: 8),
                  TextField(
                    controller: _feeCtrl,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(labelText: '单次模拟报酬（元）'),
                  ),
                ],
                const SizedBox(height: 14),
                FilledButton(
                  onPressed: widget.module.saving ? null : () => unawaited(_submitPlan()),
                  child: const Text('保存周期计划'),
                ),
              ],
            ),
          ),
        ],
      );
    }

    if (_selectedPlanId > 0 && _detail != null) {
      final Map<String, Object?> plan = asJsonMap(_detail!['plan']);
      final List<Map<String, Object?>> days = asJsonMapList(
        _detail!['occurrences'] ?? _detail!['days'],
      );
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () {
                  setState(() {
                    _selectedPlanId = 0;
                    _detail = null;
                  });
                  unawaited(_loadPlans());
                },
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回计划列表'),
              ),
              const Spacer(),
              FilledButton(
                onPressed: widget.module.saving ? null : () => unawaited(_generateOccurrences()),
                child: const Text('生成近期安排'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          PlanCard(
            title: jsonString(plan, 'name', '计划 #$_selectedPlanId'),
            description: jsonString(plan, 'ruleSummary'),
            badge: PortalStatusPill(label: jsonString(plan, 'business')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: days.isEmpty
                  ? const <Widget>[Text('暂无近期日程记录，可点击右上角生成安排。')]
                  : days.map((Map<String, Object?> d) {
                      final String date = jsonString(d, 'date');
                      final String stateLabel = jsonString(
                        d,
                        'statusLabel',
                        jsonString(d, 'status'),
                      );
                      final bool openAdjust = _adjustDate == date;
                      return Container(
                        margin: const EdgeInsets.only(bottom: 10),
                        padding: const EdgeInsets.all(12),
                        decoration: BoxDecoration(border: Border.all(color: palette.border)),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Row(
                              mainAxisAlignment: MainAxisAlignment.spaceBetween,
                              children: <Widget>[
                                Text(
                                  '$date · ${jsonString(d, 'timeWindow')}',
                                  style: theme.textTheme.titleSmall,
                                ),
                                PortalStatusPill(
                                  label: stateLabel,
                                  tone: PortalStatusPill.inferTone(stateLabel),
                                ),
                              ],
                            ),
                            const SizedBox(height: 6),
                            Wrap(
                              spacing: 8,
                              children: <Widget>[
                                OutlinedButton(
                                  onPressed: () {
                                    _moveDateCtrl.text = date;
                                    setState(() => _adjustDate = openAdjust ? '' : date);
                                  },
                                  child: Text(openAdjust ? '收起调整' : '暂停 / 取消 / 改约'),
                                ),
                                if (jsonString(d, 'status') == 'FAILED')
                                  OutlinedButton(
                                    onPressed: () => unawaited(_generateOccurrences(date: date)),
                                    child: const Text('重试生成'),
                                  ),
                              ],
                            ),
                            if (openAdjust) ...<Widget>[
                              const Divider(height: 20),
                              TextField(
                                controller: _dayReasonCtrl,
                                decoration: const InputDecoration(labelText: '变更原因（必填）'),
                              ),
                              const SizedBox(height: 8),
                              Row(
                                children: <Widget>[
                                  Expanded(
                                    child: TextField(
                                      controller: _moveDateCtrl,
                                      decoration: const InputDecoration(labelText: '改约日期'),
                                    ),
                                  ),
                                  const SizedBox(width: 6),
                                  Expanded(
                                    child: TextField(
                                      controller: _moveStartCtrl,
                                      decoration: const InputDecoration(labelText: '开始'),
                                    ),
                                  ),
                                  const SizedBox(width: 6),
                                  Expanded(
                                    child: TextField(
                                      controller: _moveEndCtrl,
                                      decoration: const InputDecoration(labelText: '结束'),
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 8),
                              Wrap(
                                spacing: 8,
                                children: <Widget>[
                                  OutlinedButton(
                                    onPressed: () => unawaited(_submitDayChange(date, 'PAUSE')),
                                    child: const Text('暂停本次'),
                                  ),
                                  OutlinedButton(
                                    onPressed: () => unawaited(_submitDayChange(date, 'CANCEL')),
                                    child: const Text('取消本次'),
                                  ),
                                  FilledButton(
                                    onPressed: () =>
                                        unawaited(_submitDayChange(date, 'RESCHEDULE')),
                                    child: const Text('申请改约'),
                                  ),
                                ],
                              ),
                            ],
                          ],
                        ),
                      );
                    }).toList(),
            ),
          ),
        ],
      );
    }

    return RefreshIndicator(
      onRefresh: _loadPlans,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text('周期计划', style: theme.textTheme.headlineSmall)),
              OutlinedButton(
                onPressed: () => unawaited(_openCreate('MEAL')),
                child: const Text('＋ 助餐计划'),
              ),
              const SizedBox(width: 8),
              OutlinedButton(
                onPressed: () => unawaited(_openCreate('PET')),
                child: const Text('＋ 宠物计划'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_plans.isEmpty) const PlanCard(title: '周期计划', child: Text('暂无周期计划，可点击上方新建。')),
          ..._plans.map((Map<String, Object?> p) {
            final int id = jsonInt(p, 'id');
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
                                jsonString(p, 'name', '计划 #$id'),
                                style: theme.textTheme.titleSmall,
                              ),
                              Text(
                                jsonString(p, 'scheduleSummary'),
                                style: theme.textTheme.bodySmall,
                              ),
                            ],
                          ),
                        ),
                        PortalStatusPill(
                          label: jsonString(p, 'businessLabel', jsonString(p, 'business')),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            );
          }),
        ],
      ),
    );
  }
}
