import 'dart:async';
import 'dart:typed_data';

import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';

/// Unified operational workbench for restaurant staff, couriers, service partners, and pet carers.
class StaffWorkScreen extends StatefulWidget {
  /// Creates a [StaffWorkScreen].
  const StaffWorkScreen({
    required this.app,
    required this.module,
    required this.section,
    super.key,
  });

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  /// Active staff section determining endpoints and actions.
  final PortalSection section;

  @override
  State<StaffWorkScreen> createState() => _StaffWorkScreenState();
}

class _StaffWorkScreenState extends State<StaffWorkScreen> {
  final TextEditingController _noteCtrl = TextEditingController();
  final TextEditingController _quoteAmountCtrl = TextEditingController();
  final TextEditingController _quoteNoteCtrl = TextEditingController();
  final TextEditingController _qualExpCtrl = TextEditingController();
  final TextEditingController _applyTimeCtrl = TextEditingController(text: '09:30');
  final TextEditingController _refuseCtrl = TextEditingController();
  final TextEditingController _slotDateCtrl = TextEditingController();
  final TextEditingController _slotTimeCtrl = TextEditingController(text: '11:30-13:00');
  final TextEditingController _dishNameCtrl = TextEditingController();
  final TextEditingController _dishPriceCtrl = TextEditingController(text: '15.00');
  final TextEditingController _dishDescCtrl = TextEditingController();
  final ImagePicker _picker = ImagePicker();

  Map<String, Object?>? _listData;
  Map<String, Object?>? _detailData;
  int _selectedId = 0;
  String _selectedCourier = '';
  String _quoteKind = 'ONSITE';
  String _qualKind = 'CAT';
  bool _doorsOk = true;
  bool _petOk = true;
  Uint8List? _pickedBytes;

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
    _quoteAmountCtrl.dispose();
    _quoteNoteCtrl.dispose();
    _qualExpCtrl.dispose();
    _applyTimeCtrl.dispose();
    _refuseCtrl.dispose();
    _slotDateCtrl.dispose();
    _slotTimeCtrl.dispose();
    _dishNameCtrl.dispose();
    _dishPriceCtrl.dispose();
    _dishDescCtrl.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    final String path = switch (widget.section) {
      PortalSection.staffMealOrders ||
      PortalSection.staffCourierDeliveries => '/staff/meals/orders?page=1',
      PortalSection.restaurantMenu => '/staff/meals/menu',
      PortalSection.staffPlanChanges => '/staff/plan-changes',
      PortalSection.staffRepairDispatches => '/staff/repairs?page=1',
      PortalSection.staffCarerTasks => '/staff/pets?page=1',
      _ => '/workbench',
    };
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson(path),
    );
    if (mounted && data != null) {
      setState(() => _listData = data);
    }
  }

  Future<void> _openDetail(int id) async {
    final String path = switch (widget.section) {
      PortalSection.staffMealOrders ||
      PortalSection.staffCourierDeliveries => '/staff/meals/orders/$id',
      PortalSection.staffRepairDispatches => '/staff/repairs/$id',
      PortalSection.staffCarerTasks => '/staff/pets/$id',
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
      setState(() => _detailData = data);
    }
  }

  Future<void> _postDetail(String path, Map<String, Object?> body, String notice) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(path, body),
      successNotice: notice,
    );
    if (mounted && res != null) {
      _noteCtrl.clear();
      setState(() => _detailData = res);
    }
  }

  Future<void> _pickPhoto() async {
    final XFile? file = await _picker.pickImage(
      source: ImageSource.gallery,
      maxWidth: 1920,
      maxHeight: 1920,
      imageQuality: 84,
    );
    if (file == null || !mounted) {
      return;
    }
    final Uint8List bytes = await file.readAsBytes();
    if (mounted) {
      setState(() => _pickedBytes = bytes);
    }
  }

  Future<void> _submitRepairResult() async {
    if (_pickedBytes != null) {
      final Map<String, Object?>? res = await widget.module.runWrite(
        () => widget.app.api.postMultipart(
          path: '/staff/repairs/$_selectedId/result-photo',
          fields: <String, String>{'note': _noteCtrl.text.trim()},
          fileField: 'photo',
          filename: 'repair-result.jpg',
          fileBytes: _pickedBytes,
        ),
        successNotice: '已提交处理结果与完工照片。',
      );
      if (mounted && res != null) {
        _noteCtrl.clear();
        setState(() {
          _pickedBytes = null;
          _detailData = res;
        });
      }
    } else {
      await _postDetail('/staff/repairs/$_selectedId/result', <String, Object?>{
        'note': _noteCtrl.text.trim(),
      }, '已提交处理结果。');
    }
  }

  Future<void> _submitCarerLeave() async {
    final String note = _noteCtrl.text.trim();
    if (note.isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postMultipart(
        path: '/staff/pets/$_selectedId/leave',
        fields: <String, String>{'doors': '$_doorsOk', 'petSafe': '$_petOk', 'note': note},
        fileField: _pickedBytes != null ? 'photo' : null,
        filename: 'visit-leave.jpg',
        fileBytes: _pickedBytes,
      ),
      successNotice: '已提交离场回执。',
    );
    if (mounted && res != null) {
      _noteCtrl.clear();
      setState(() {
        _pickedBytes = null;
        _detailData = res;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final bool inDetail = _selectedId > 0 && _detailData != null;
    return PortalPageSwitcher(
      forward: inDetail,
      child: KeyedSubtree(
        key: ValueKey<String>(
          inDetail ? 'staff-${widget.section.name}-$_selectedId' : 'staff-${widget.section.name}',
        ),
        child: _buildBody(context),
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_selectedId > 0 && _detailData != null) {
      return _buildDetailView(context, theme, palette);
    }

    if (widget.section == PortalSection.restaurantMenu) {
      return _buildRestaurantMenuView(context, theme, palette);
    }

    if (widget.section == PortalSection.staffPlanChanges) {
      final List<Map<String, Object?>> rows = asJsonMapList(_listData?['requests']);
      return RefreshIndicator(
        onRefresh: _load,
        child: ListView(
          padding: const EdgeInsets.all(20),
          children: <Widget>[
            Row(
              children: <Widget>[
                Expanded(child: Text(widget.section.title, style: theme.textTheme.headlineSmall)),
                OutlinedButton(onPressed: _load, child: const Text('刷新')),
              ],
            ),
            const SizedBox(height: 12),
            PortalNoticeBanner(message: widget.module.error, isError: true),
            PortalNoticeBanner(message: widget.module.notice),
            if (rows.isEmpty) const PlanCard(title: '变更审批', child: Text('暂无待确认的周期变更申请。')),
            ...rows.map((Map<String, Object?> r) {
              final int id = jsonInt(r, 'id');
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: PlanCard(
                  title: '变更 #$id · ${jsonString(r, 'kindLabel')}',
                  description:
                      '原时段：${jsonString(r, 'oldDate')} ${jsonString(r, 'oldStart')}-${jsonString(r, 'oldEnd')}',
                  badge: const PortalStatusPill(label: '待确认', tone: PortalStatusTone.warning),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      if (jsonString(r, 'newDate').isNotEmpty)
                        Text(
                          '申请改约：${jsonString(r, 'newDate')} ${jsonString(r, 'newStart')}-${jsonString(r, 'newEnd')}',
                        ),
                      Text('原因：${jsonString(r, 'reason')}'),
                      const SizedBox(height: 10),
                      Row(
                        children: <Widget>[
                          Expanded(
                            child: FilledButton(
                              onPressed: widget.module.saving
                                  ? null
                                  : () => unawaited(() async {
                                      final Map<String, Object?>? res = await widget.module
                                          .runWrite(
                                            () => widget.app.api.postJson(
                                              '/staff/plan-changes/$id',
                                              const <String, Object?>{'approve': true},
                                            ),
                                            successNotice: '已同意变更 #$id。',
                                          );
                                      if (mounted && res != null) {
                                        setState(() => _listData = res);
                                      }
                                    }()),
                              child: const Text('同意'),
                            ),
                          ),
                          const SizedBox(width: 8),
                          Expanded(
                            child: OutlinedButton(
                              onPressed: widget.module.saving
                                  ? null
                                  : () => unawaited(() async {
                                      final Map<String, Object?>? res = await widget.module
                                          .runWrite(
                                            () => widget.app.api.postJson(
                                              '/staff/plan-changes/$id',
                                              const <String, Object?>{'approve': false},
                                            ),
                                            successNotice: '已拒绝变更 #$id。',
                                          );
                                      if (mounted && res != null) {
                                        setState(() => _listData = res);
                                      }
                                    }()),
                              child: const Text('拒绝'),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              );
            }),
          ],
        ),
      );
    }

    final List<Map<String, Object?>> entries = asJsonMapList(_listData?['entries']);
    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text(widget.section.title, style: theme.textTheme.headlineSmall)),
              OutlinedButton(onPressed: _load, child: const Text('刷新')),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (widget.section == PortalSection.staffCarerTasks) ...<Widget>[
            PlanCard(
              title: '照护接单资格申请',
              collapsible: true,
              initiallyExpanded: false,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  DropdownButtonFormField<String>(
                    initialValue: _qualKind,
                    decoration: const InputDecoration(labelText: '宠物类别'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'CAT', child: Text('猫')),
                      DropdownMenuItem<String>(value: 'DOG', child: Text('狗')),
                      DropdownMenuItem<String>(value: 'OTHER', child: Text('其他小宠')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _qualKind = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _qualExpCtrl,
                    decoration: const InputDecoration(labelText: '照护经验与申请理由'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(() async {
                      final Map<String, Object?>? res = await widget.module.runWrite(
                        () =>
                            widget.app.api.postJson('/staff/pets/qualification', <String, Object?>{
                              'kind': _qualKind,
                              'experience': _qualExpCtrl.text.trim(),
                            }),
                        successNotice: '照护资格申请已提交管理员审核。',
                      );
                      if (res != null && mounted) {
                        _qualExpCtrl.clear();
                      }
                    }()),
                    child: const Text('提交资格申请'),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
          ],
          if (entries.isEmpty)
            PlanCard(title: widget.section.title, child: const Text('当前暂无待办队列条目。')),
          ...entries.map((Map<String, Object?> row) {
            final int id = jsonInt(row, 'id');
            final String status = jsonString(row, 'statusLabel', jsonString(row, 'status'));
            final String title = switch (widget.section) {
              PortalSection.staffMealOrders || PortalSection.staffCourierDeliveries =>
                '订单 #$id · ${jsonString(row, 'restaurantName')}',
              PortalSection.staffRepairDispatches => '工单 #$id · ${jsonString(row, 'category')}',
              PortalSection.staffCarerTasks => '照护 #$id · ${jsonString(row, 'kind')}',
              _ => '任务 #$id',
            };
            final String sub = switch (widget.section) {
              PortalSection.staffMealOrders || PortalSection.staffCourierDeliveries =>
                '${jsonString(row, 'dishes')} · ${jsonString(row, 'time')}',
              PortalSection.staffRepairDispatches => jsonString(row, 'location'),
              PortalSection.staffCarerTasks =>
                '${jsonString(row, 'start')} - ${jsonString(row, 'end')} · ¥${jsonString(row, 'fee')}',
              _ => '',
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
                        PortalStatusPill(label: status, tone: PortalStatusPill.inferTone(status)),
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

  Widget _buildDetailView(BuildContext context, ThemeData theme, PortalPalette palette) {
    final Map<String, Object?> d = _detailData!;
    return ListView(
      padding: const EdgeInsets.all(20),
      children: <Widget>[
        Row(
          children: <Widget>[
            OutlinedButton.icon(
              onPressed: () {
                setState(() {
                  _selectedId = 0;
                  _detailData = null;
                });
                unawaited(_load());
              },
              icon: const Icon(Icons.arrow_back, size: 17),
              label: const Text('返回队列列表'),
            ),
          ],
        ),
        const SizedBox(height: 12),
        PortalNoticeBanner(message: widget.module.error, isError: true),
        PortalNoticeBanner(message: widget.module.notice),
        if (widget.section == PortalSection.staffMealOrders ||
            widget.section == PortalSection.staffCourierDeliveries) ...<Widget>[
          PlanCard(
            title: '订单 #$_selectedId · ${jsonString(d, 'restaurantName')}',
            description: '${jsonString(d, 'time')} · ${jsonString(d, 'modeLabel')}',
            badge: PortalStatusPill(label: jsonString(d, 'statusLabel')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text('就餐人：${jsonString(d, 'dinerName')}'),
                Text('联系人：${jsonString(d, 'contactName')} · ${jsonString(d, 'contactPhone')}'),
                Text('地址：${jsonString(d, 'deliveryAddress')}'),
                if (jsonString(d, 'preparationBlock').isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: PortalNoticeBanner(
                      message: jsonString(d, 'preparationBlock'),
                      isError: true,
                    ),
                  ),
                if (jsonString(d, 'nextStatus').isNotEmpty) ...<Widget>[
                  const SizedBox(height: 12),
                  FilledButton(
                    onPressed: () => unawaited(
                      _postDetail('/staff/meals/orders/$_selectedId/advance', <String, Object?>{
                        'status': jsonString(d, 'nextStatus'),
                      }, '已推进订单状态。'),
                    ),
                    child: Text('推进至：${jsonString(d, 'nextLabel')}'),
                  ),
                ],
                if (asJsonMapList(d['couriers']).isNotEmpty) ...<Widget>[
                  const Divider(height: 24),
                  DropdownButtonFormField<String>(
                    initialValue: _selectedCourier.isEmpty ? null : _selectedCourier,
                    decoration: const InputDecoration(labelText: '指派配送员'),
                    items: asJsonMapList(d['couriers'])
                        .map(
                          (Map<String, Object?> c) => DropdownMenuItem<String>(
                            value: jsonString(c, 'id'),
                            child: Text(jsonString(c, 'name')),
                          ),
                        )
                        .toList(),
                    onChanged: (String? v) => setState(() => _selectedCourier = v ?? ''),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: _selectedCourier.isEmpty
                        ? null
                        : () => unawaited(
                            _postDetail(
                              '/staff/meals/orders/$_selectedId/assign',
                              <String, Object?>{'courierId': int.tryParse(_selectedCourier)},
                              '已分配配送员。',
                            ),
                          ),
                    child: const Text('确认分配配送员'),
                  ),
                ],
              ],
            ),
          ),
        ] else if (widget.section == PortalSection.staffRepairDispatches) ...<Widget>[
          PlanCard(
            title: '工单 #$_selectedId · ${jsonString(d, 'category')}',
            description: jsonString(d, 'location'),
            badge: PortalStatusPill(label: jsonString(d, 'statusLabel')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text(jsonString(d, 'description')),
                const SizedBox(height: 12),
                if (jsonBool(d, 'canStart'))
                  FilledButton(
                    onPressed: () => unawaited(
                      _postDetail(
                        '/staff/repairs/$_selectedId/begin',
                        const <String, Object?>{},
                        '已登记开始处理。',
                      ),
                    ),
                    child: const Text('开始处理'),
                  ),
                if (jsonBool(d, 'canSubmitResult')) ...<Widget>[
                  const SizedBox(height: 10),
                  TextField(
                    controller: _noteCtrl,
                    maxLines: 2,
                    decoration: const InputDecoration(labelText: '处理说明 / 完工备注'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () => unawaited(_pickPhoto()),
                    child: Text(_pickedBytes == null ? '选择完工照片（可选）' : '已选照片 · 点击重选'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(_submitRepairResult()),
                    child: const Text('提交处理结果'),
                  ),
                ],
                if (jsonBool(d, 'canQuote')) ...<Widget>[
                  const Divider(height: 24),
                  Text('提交便民报价', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 8),
                  DropdownButtonFormField<String>(
                    initialValue: _quoteKind,
                    decoration: const InputDecoration(labelText: '费用类型'),
                    items: const <DropdownMenuItem<String>>[
                      DropdownMenuItem<String>(value: 'WATER', child: Text('送水总价')),
                      DropdownMenuItem<String>(value: 'ONSITE', child: Text('现场疏通报价')),
                      DropdownMenuItem<String>(value: 'EXTRA', child: Text('追加费用')),
                    ],
                    onChanged: (String? v) {
                      if (v != null) {
                        setState(() => _quoteKind = v);
                      }
                    },
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _quoteAmountCtrl,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(labelText: '报价金额（元）'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _quoteNoteCtrl,
                    decoration: const InputDecoration(labelText: '报价说明'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () {
                      final double? amt = double.tryParse(_quoteAmountCtrl.text.trim());
                      if (amt == null) {
                        return;
                      }
                      unawaited(
                        _postDetail('/staff/repairs/$_selectedId/quote', <String, Object?>{
                          'kind': _quoteKind,
                          'amount': amt,
                          'note': _quoteNoteCtrl.text.trim(),
                        }, '报价已提交。'),
                      );
                    },
                    child: const Text('提交报价'),
                  ),
                ],
              ],
            ),
          ),
        ] else if (widget.section == PortalSection.staffCarerTasks) ...<Widget>[
          PlanCard(
            title: '照护任务 #$_selectedId · ${jsonString(d, 'petName')}',
            description: '${jsonString(d, 'address')} · ${jsonString(d, 'contact')}',
            badge: PortalStatusPill(label: jsonString(asJsonMap(d['task']), 'status')),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (jsonBool(d, 'canApply')) ...<Widget>[
                  TextField(
                    controller: _applyTimeCtrl,
                    decoration: const InputDecoration(labelText: '可上门时间（HH:mm）'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _noteCtrl,
                    decoration: const InputDecoration(labelText: '接单说明'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(
                      _postDetail('/staff/pets/$_selectedId/apply', <String, Object?>{
                        'startTime': _applyTimeCtrl.text.trim(),
                        'note': _noteCtrl.text.trim(),
                      }, '已提交接单申请。'),
                    ),
                    child: const Text('申请接单'),
                  ),
                ],
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: <Widget>[
                    if (jsonBool(d, 'canArrive'))
                      FilledButton(
                        onPressed: () => unawaited(
                          _postDetail(
                            '/staff/pets/$_selectedId/arrive',
                            const <String, Object?>{},
                            '已登记到达。',
                          ),
                        ),
                        child: const Text('登记到达'),
                      ),
                    if (jsonBool(d, 'canReceiveKey'))
                      OutlinedButton(
                        onPressed: () => unawaited(
                          _postDetail(
                            '/staff/pets/$_selectedId/keys/RECEIVE',
                            const <String, Object?>{},
                            '已确认领取实体钥匙。',
                          ),
                        ),
                        child: const Text('领取钥匙'),
                      ),
                    if (jsonBool(d, 'canReturnKey'))
                      OutlinedButton(
                        onPressed: () => unawaited(
                          _postDetail(
                            '/staff/pets/$_selectedId/keys/RETURN',
                            const <String, Object?>{},
                            '已确认归还钥匙。',
                          ),
                        ),
                        child: const Text('归还钥匙'),
                      ),
                  ],
                ),
                if (asJsonMapList(d['checklist']).isNotEmpty) ...<Widget>[
                  const Divider(height: 24),
                  Text('照护清单', style: theme.textTheme.titleSmall),
                  ...asJsonMapList(d['checklist']).map((Map<String, Object?> item) {
                    final String cid = jsonString(item, 'id');
                    final bool done = jsonString(item, 'doneAt').isNotEmpty;
                    return ListTile(
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      title: Text(jsonString(item, 'label')),
                      trailing: done
                          ? const PortalStatusPill(label: '已完成', tone: PortalStatusTone.success)
                          : (jsonBool(d, 'canCheck')
                                ? OutlinedButton(
                                    onPressed: () => unawaited(
                                      _postDetail(
                                        '/staff/pets/$_selectedId/checklist/$cid',
                                        const <String, Object?>{},
                                        '已完成照护清单项。',
                                      ),
                                    ),
                                    child: const Text('完成'),
                                  )
                                : const PortalStatusPill(label: '待完成')),
                    );
                  }),
                ],
                if (jsonBool(d, 'canLeave')) ...<Widget>[
                  const Divider(height: 24),
                  Text('提交离场回执', style: theme.textTheme.titleSmall),
                  SwitchListTile(
                    value: _doorsOk,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('已确认门窗锁好'),
                    onChanged: (bool v) => setState(() => _doorsOk = v),
                  ),
                  SwitchListTile(
                    value: _petOk,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('已确认宠物安全'),
                    onChanged: (bool v) => setState(() => _petOk = v),
                  ),
                  TextField(
                    controller: _noteCtrl,
                    decoration: const InputDecoration(labelText: '离场回执说明（必填）'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () => unawaited(_pickPhoto()),
                    child: Text(_pickedBytes == null ? '选择回执现场照片（可选）' : '已选回执照片'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(_submitCarerLeave()),
                    child: const Text('提交离场回执'),
                  ),
                ],
                if (jsonBool(d, 'canRefuse')) ...<Widget>[
                  const Divider(height: 24),
                  TextField(
                    controller: _refuseCtrl,
                    decoration: const InputDecoration(labelText: '拒绝派单原因'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () => unawaited(
                      _postDetail('/staff/pets/$_selectedId/refusals', <String, Object?>{
                        'reason': _refuseCtrl.text.trim(),
                      }, '拒绝派单申请已提交管理员审核。'),
                    ),
                    child: const Text('申请拒绝派单'),
                  ),
                ],
              ],
            ),
          ),
        ],
      ],
    );
  }

  Widget _buildRestaurantMenuView(BuildContext context, ThemeData theme, PortalPalette palette) {
    final List<Map<String, Object?>> restaurants = asJsonMapList(_listData?['restaurants']);
    final Map<String, Object?>? rest = restaurants.isNotEmpty ? restaurants.first : null;
    final int restId = jsonInt(rest ?? const <String, Object?>{}, 'restaurantId');
    final int activeSlotId = jsonInt(rest ?? const <String, Object?>{}, 'activeSlotId');
    final List<Map<String, Object?>> dishes = asJsonMapList(rest?['dishes']);

    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text('菜单与供餐维护', style: theme.textTheme.headlineSmall)),
              OutlinedButton(onPressed: _load, child: const Text('刷新')),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (rest == null)
            const PlanCard(title: '餐厅信息', child: Text('当前账号暂未分配餐厅。'))
          else ...<Widget>[
            PlanCard(
              title: jsonString(rest, 'name'),
              description: '当前时段：${jsonString(rest, 'activeSlotLabel', '未设置')}',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  TextField(
                    controller: _slotDateCtrl,
                    decoration: const InputDecoration(labelText: '新增供餐日期（YYYY-MM-DD）'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _slotTimeCtrl,
                    decoration: const InputDecoration(labelText: '时段描述（如 11:30-13:00）'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () => unawaited(() async {
                      final Map<String, Object?>? res = await widget.module.runWrite(
                        () => widget.app.api.postJson(
                          '/staff/meals/menu/$restId/slots',
                          <String, Object?>{
                            'date': _slotDateCtrl.text.trim(),
                            'timeRange': _slotTimeCtrl.text.trim(),
                          },
                        ),
                        successNotice: '供餐时段已保存。',
                      );
                      if (mounted && res != null) {
                        setState(() => _listData = res);
                      }
                    }()),
                    child: const Text('新增供餐时段'),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
            PlanCard(
              title: '新增菜品（${dishes.length} 道已有）',
              collapsible: true,
              initiallyExpanded: false,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  TextField(
                    controller: _dishNameCtrl,
                    decoration: const InputDecoration(labelText: '菜品名称'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _dishPriceCtrl,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(labelText: '单价（元）'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _dishDescCtrl,
                    decoration: const InputDecoration(labelText: '菜品介绍'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(() async {
                      final Map<String, Object?>? res = await widget.module.runWrite(
                        () => widget.app.api.postMultipart(
                          path: '/staff/meals/menu/$restId/dishes',
                          fields: <String, String>{
                            if (activeSlotId > 0) 'slotId': '$activeSlotId',
                            'name': _dishNameCtrl.text.trim(),
                            'price': _dishPriceCtrl.text.trim(),
                            'description': _dishDescCtrl.text.trim(),
                          },
                        ),
                        successNotice: '新菜品已保存。',
                      );
                      if (mounted && res != null) {
                        _dishNameCtrl.clear();
                        _dishDescCtrl.clear();
                        setState(() => _listData = res);
                      }
                    }()),
                    child: const Text('保存新菜品'),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
            ...dishes.map((Map<String, Object?> dish) {
              final int did = jsonInt(dish, 'id');
              return Padding(
                padding: const EdgeInsets.only(bottom: 8),
                child: Container(
                  padding: const EdgeInsets.all(12),
                  decoration: BoxDecoration(
                    color: palette.surface,
                    border: Border.all(color: palette.border),
                  ),
                  child: Row(
                    children: <Widget>[
                      Expanded(
                        child: Text(jsonString(dish, 'name'), style: theme.textTheme.titleSmall),
                      ),
                      TextButton(
                        onPressed: () => unawaited(() async {
                          final Map<String, Object?>? res = await widget.module.runWrite(
                            () => widget.app.api.postJson(
                              '/staff/meals/menu/$restId/manage/DISH/$did',
                              const <String, Object?>{'operation': 'DELETE'},
                            ),
                            successNotice: '已删除菜品。',
                          );
                          if (mounted && res != null) {
                            setState(() => _listData = res);
                          }
                        }()),
                        child: const Text('删除'),
                      ),
                    ],
                  ),
                ),
              );
            }),
          ],
        ],
      ),
    );
  }
}
