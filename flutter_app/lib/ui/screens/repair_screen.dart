import 'dart:async';
import 'dart:typed_data';

import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';
import 'package:uuid/uuid.dart';

import '../../models/portal_models.dart';
import '../../services/portal_api_client.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/auth_photo_view.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_date_time_fields.dart';
import '../widgets/portal_motion.dart';
import '../widgets/portal_tabs.dart';

enum _RepairMode { orders, publicRepair, waterDelivery, privateDrainage }

/// Public repair & convenience booking module with quote decisions, inspection, and retry safety.
class RepairScreen extends StatefulWidget {
  /// Creates a [RepairScreen].
  const RepairScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<RepairScreen> createState() => _RepairScreenState();
}

class _RepairScreenState extends State<RepairScreen> {
  final TextEditingController _locationController = TextEditingController();
  final TextEditingController _descriptionController = TextEditingController();
  final TextEditingController _bookingAddressCtrl = TextEditingController();
  final TextEditingController _bookingDayCtrl = TextEditingController();
  final TextEditingController _bookingStartCtrl = TextEditingController(text: '09:00');
  final TextEditingController _bookingEndCtrl = TextEditingController(text: '11:00');
  final TextEditingController _waterSpecCtrl = TextEditingController();
  final TextEditingController _waterQtyCtrl = TextEditingController(text: '1');
  final TextEditingController _obstructionCtrl = TextEditingController();
  final TextEditingController _symptomsCtrl = TextEditingController();
  final TextEditingController _inspectNoteCtrl = TextEditingController();

  final ImagePicker _picker = ImagePicker();
  final Uuid _uuid = const Uuid();

  _RepairMode _mode = _RepairMode.orders;
  List<Map<String, Object?>> _orders = const <Map<String, Object?>>[];
  Map<String, Object?>? _detail;
  int _selectedOrderId = 0;
  bool _loaded = false;
  Uint8List? _pickedBytes;

  Map<String, Object?>? _bookingOptions;
  String _selectedSubject = '';
  bool _exchangeBucket = false;
  bool _feeReviewed = false;
  String? _expectedCheckFee;
  String? _bookingRetryToken;
  String _bookingFeedback = '';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_loadOrders());
      }
    });
  }

  @override
  void dispose() {
    _locationController.dispose();
    _descriptionController.dispose();
    _bookingAddressCtrl.dispose();
    _bookingDayCtrl.dispose();
    _bookingStartCtrl.dispose();
    _bookingEndCtrl.dispose();
    _waterSpecCtrl.dispose();
    _waterQtyCtrl.dispose();
    _obstructionCtrl.dispose();
    _symptomsCtrl.dispose();
    _inspectNoteCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadOrders() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/repairs?page=1'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _orders = asJsonMapList(data['entries'] ?? data['orders']);
      _loaded = true;
    });
  }

  Future<void> _loadBookingOptions() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/repairs/bookings/options'),
    );
    if (!mounted || data == null) {
      return;
    }
    final String today = jsonString(data, 'today');
    String defaultDay = today;
    if (today.isNotEmpty) {
      final DateTime? parsed = DateTime.tryParse(today);
      if (parsed != null) {
        defaultDay = parsed.add(const Duration(days: 1)).toIso8601String().substring(0, 10);
      }
    }
    setState(() {
      _bookingOptions = data;
      _expectedCheckFee = jsonString(data, 'checkFee').isEmpty
          ? null
          : jsonString(data, 'checkFee');
      if (_bookingDayCtrl.text.isEmpty && defaultDay.isNotEmpty) {
        _bookingDayCtrl.text = defaultDay;
      }
      _feeReviewed = false;
      _bookingFeedback = '';
    });
  }

  Future<void> _openDetail(int id) async {
    setState(() {
      _selectedOrderId = id;
      _mode = _RepairMode.orders;
    });
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/repairs/$id'),
    );
    if (mounted && data != null) {
      setState(() => _detail = data);
    }
  }

  Future<void> _pickPhoto(ImageSource source) async {
    final XFile? file = await _picker.pickImage(
      source: source,
      maxWidth: 2048,
      maxHeight: 2048,
      imageQuality: 85,
    );
    if (file == null || !mounted) {
      return;
    }
    final Uint8List bytes = await file.readAsBytes();
    if (!mounted) {
      return;
    }
    setState(() => _pickedBytes = bytes);
  }

  Future<void> _submitRepair() async {
    final Uint8List? bytes = _pickedBytes;
    if (_locationController.text.trim().isEmpty ||
        _descriptionController.text.trim().isEmpty ||
        bytes == null) {
      return;
    }
    final int? orderId = await widget.module.submitRepairOrder(
      location: _locationController.text,
      description: _descriptionController.text,
      photoBytes: bytes,
    );
    if (!mounted || orderId == null) {
      return;
    }
    _locationController.clear();
    _descriptionController.clear();
    setState(() => _pickedBytes = null);
    await _openDetail(orderId);
  }

  Future<void> _submitBooking(bool isWater) async {
    final String day = _bookingDayCtrl.text.trim();
    final String start = _bookingStartCtrl.text.trim();
    final String end = _bookingEndCtrl.text.trim();
    if (day.isEmpty || start.isEmpty || end.isEmpty || _bookingAddressCtrl.text.trim().isEmpty) {
      setState(() => _bookingFeedback = '请完整填写服务地址、预约日期和时段。');
      return;
    }
    if (!isWater && !_feeReviewed) {
      setState(() => _bookingFeedback = '请先勾选确认上门检查费。');
      return;
    }
    final String token = _bookingRetryToken ?? _uuid.v4();
    final String typeName = isWater ? 'WATER_DELIVERY' : 'PRIVATE_DRAINAGE';
    final Map<String, Object?> payload = <String, Object?>{
      'submissionId': token,
      'expectedCheckFee': isWater ? null : _expectedCheckFee,
      'form': <String, Object?>{
        'itemId': int.tryParse(_selectedSubject),
        'address': _bookingAddressCtrl.text.trim(),
        'startsAt': '${day}T$start:00',
        'endsAt': '${day}T$end:00',
        'spec': _waterSpecCtrl.text.trim(),
        'quantity': int.tryParse(_waterQtyCtrl.text.trim()),
        'exchangeBucket': _exchangeBucket,
        'obstruction': _obstructionCtrl.text.trim(),
        'symptoms': _symptomsCtrl.text.trim(),
      },
    };
    setState(() => _bookingFeedback = '');
    try {
      final Map<String, Object?> res = await widget.app.api.postJson(
        '/repairs/bookings/$typeName',
        payload,
      );
      if (!mounted) {
        return;
      }
      final int createdId = jsonInt(res, 'id');
      final bool canView = jsonBool(res, 'canView');
      setState(() {
        _bookingRetryToken = null;
        _bookingFeedback = '';
        _waterSpecCtrl.clear();
        _obstructionCtrl.clear();
        _symptomsCtrl.clear();
        _feeReviewed = false;
      });
      if (canView && createdId > 0) {
        await _openDetail(createdId);
      } else {
        setState(() => _mode = _RepairMode.orders);
        await _loadOrders();
      }
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await widget.app.handleSessionExpired();
        return;
      }
      if (!mounted) {
        return;
      }
      if (failure.code == 'CHECK_FEE_CHANGED') {
        final String currentFee = jsonString(failure.payload, 'currentCheckFee');
        setState(() {
          _expectedCheckFee = currentFee.isEmpty ? null : currentFee;
          _feeReviewed = false;
          _bookingRetryToken = null;
          _bookingFeedback = '上门检查费已更新为 ¥$currentFee，请重新核对勾选后提交。';
        });
      } else if (failure.isUnknownOutcome) {
        setState(() {
          _bookingRetryToken = token;
          _bookingFeedback = '提交结果未知。请先刷新列表核对；若未生成可点原预约重试。';
        });
      } else {
        setState(() {
          _bookingRetryToken = null;
          _bookingFeedback = failure.message;
        });
      }
    }
  }

  Future<void> _decideQuote(int quoteId, String decision) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson(
        '/repairs/$_selectedOrderId/quotes/$quoteId/decide',
        <String, Object?>{'decision': decision},
      ),
      successNotice: decision == 'APPROVED' ? '已确认该报价。' : '已拒绝该报价。',
    );
    if (res != null && mounted) {
      await _openDetail(_selectedOrderId);
    }
  }

  Future<void> _inspectOrder() async {
    final String note = _inspectNoteCtrl.text.trim();
    if (note.isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/repairs/$_selectedOrderId/inspect', <String, Object?>{
        'note': note,
      }),
      successNotice: '已提交服务验收。',
    );
    if (res != null && mounted) {
      _inspectNoteCtrl.clear();
      await _openDetail(_selectedOrderId);
    }
  }

  Widget _buildModeBar() => PortalSegmentedTabs<_RepairMode>(
    options: const <PortalTabOption<_RepairMode>>[
      PortalTabOption<_RepairMode>(value: _RepairMode.orders, label: '工单列表'),
      PortalTabOption<_RepairMode>(value: _RepairMode.publicRepair, label: '公共报修'),
      PortalTabOption<_RepairMode>(value: _RepairMode.waterDelivery, label: '预约送水'),
      PortalTabOption<_RepairMode>(value: _RepairMode.privateDrainage, label: '住户疏通'),
    ],
    selected: _mode,
    onSelected: (_RepairMode next) {
      setState(() {
        _mode = next;
        _selectedOrderId = 0;
        _detail = null;
        _bookingFeedback = '';
      });
      if ((next == _RepairMode.waterDelivery || next == _RepairMode.privateDrainage) &&
          _bookingOptions == null) {
        unawaited(_loadBookingOptions());
      }
    },
  );

  @override
  Widget build(BuildContext context) {
    final bool isSubPage = _mode != _RepairMode.orders || (_selectedOrderId > 0 && _detail != null);
    final String keyId = _selectedOrderId > 0 ? 'detail-$_selectedOrderId' : 'mode-${_mode.name}';
    return PortalPageSwitcher(
      forward: isSubPage,
      child: KeyedSubtree(key: ValueKey<String>(keyId), child: _buildBody(context)),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_mode == _RepairMode.publicRepair) {
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          _buildModeBar(),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          const SizedBox(height: 10),
          PlanCard(
            title: '提交公共报修',
            description: '支持相机实拍或相册选图（自动压缩至 2048px 以内）。提交结果未知时保留原单与幂等标识。',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                TextField(
                  controller: _locationController,
                  enabled: !widget.module.saving,
                  decoration: const InputDecoration(labelText: '具体位置'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: _descriptionController,
                  enabled: !widget.module.saving,
                  maxLines: 4,
                  decoration: const InputDecoration(labelText: '问题描述'),
                ),
                const SizedBox(height: 14),
                Row(
                  children: <Widget>[
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: widget.module.saving
                            ? null
                            : () => unawaited(_pickPhoto(ImageSource.camera)),
                        icon: const Icon(Icons.camera_alt_outlined, size: 18),
                        label: const Text('拍照'),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: widget.module.saving
                            ? null
                            : () => unawaited(_pickPhoto(ImageSource.gallery)),
                        icon: const Icon(Icons.photo_library_outlined, size: 18),
                        label: const Text('选择照片'),
                      ),
                    ),
                  ],
                ),
                if (_pickedBytes != null) ...<Widget>[
                  const SizedBox(height: 12),
                  Container(
                    height: 180,
                    decoration: BoxDecoration(border: Border.all(color: palette.border)),
                    child: Image.memory(_pickedBytes!, fit: BoxFit.contain),
                  ),
                  Align(
                    alignment: Alignment.centerRight,
                    child: TextButton(
                      onPressed: widget.module.saving || widget.module.unknownSubmitOutcome
                          ? null
                          : () => setState(() => _pickedBytes = null),
                      child: const Text('移除照片'),
                    ),
                  ),
                ],
                const SizedBox(height: 16),
                FilledButton(
                  onPressed: widget.module.saving ? null : () => unawaited(_submitRepair()),
                  child: Text(widget.module.unknownSubmitOutcome ? '重试同一笔提交' : '提交报修'),
                ),
              ],
            ),
          ),
        ],
      );
    }

    if (_mode == _RepairMode.waterDelivery || _mode == _RepairMode.privateDrainage) {
      final bool isWater = _mode == _RepairMode.waterDelivery;
      final List<Map<String, Object?>> subjects = asJsonMapList(_bookingOptions?['subjects']);
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          _buildModeBar(),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: _bookingFeedback, isError: true),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          const SizedBox(height: 10),
          PlanCard(
            title: isWater ? '预约送桶装水' : '预约住户下水疏通',
            description: isWater ? '派单后会展示本次送水总价，确认后方可履约。' : '适用于住户室内下水堵塞：先确认上门检查费，现场报价另行确认。',
            child: !isWater && _bookingOptions != null && _expectedCheckFee == null
                ? const Text('社区暂未开通住户下水疏通检查费配置，请联系社区管理员。')
                : Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                      DropdownButtonFormField<String>(
                        initialValue: _selectedSubject,
                        isExpanded: true,
                        decoration: const InputDecoration(labelText: '服务对象'),
                        items: <DropdownMenuItem<String>>[
                          const DropdownMenuItem<String>(value: '', child: Text('我本人')),
                          ...subjects.map(
                            (Map<String, Object?> item) => DropdownMenuItem<String>(
                              value: jsonString(item, 'itemId'),
                              child: Text(
                                '${jsonString(item, 'householdName')} · ${jsonString(item, 'name')}',
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          ),
                        ],
                        onChanged: (String? value) {
                          if (value != null) {
                            setState(() => _selectedSubject = value);
                          }
                        },
                      ),
                      const SizedBox(height: 10),
                      TextField(
                        controller: _bookingAddressCtrl,
                        decoration: const InputDecoration(labelText: '服务地址'),
                      ),
                      const SizedBox(height: 10),
                      PortalDateField(
                        key: const ValueKey<String>('repair-booking-date'),
                        controller: _bookingDayCtrl,
                        label: '预约日期',
                      ),
                      const SizedBox(height: 10),
                      Row(
                        children: <Widget>[
                          Expanded(
                            child: PortalTimeDropdown(
                              key: const ValueKey<String>('repair-booking-start'),
                              controller: _bookingStartCtrl,
                              label: '开始时间',
                            ),
                          ),
                          const SizedBox(width: 8),
                          Expanded(
                            child: PortalTimeDropdown(
                              key: const ValueKey<String>('repair-booking-end'),
                              controller: _bookingEndCtrl,
                              label: '结束时间',
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 10),
                      if (isWater) ...<Widget>[
                        TextField(
                          controller: _waterSpecCtrl,
                          decoration: const InputDecoration(labelText: '品牌和规格'),
                        ),
                        const SizedBox(height: 10),
                        TextField(
                          controller: _waterQtyCtrl,
                          keyboardType: TextInputType.number,
                          decoration: const InputDecoration(labelText: '数量（桶）'),
                        ),
                        const SizedBox(height: 6),
                        CheckboxListTile(
                          value: _exchangeBucket,
                          contentPadding: EdgeInsets.zero,
                          title: const Text('需要换空桶'),
                          onChanged: (bool? v) => setState(() => _exchangeBucket = v ?? false),
                        ),
                      ] else ...<Widget>[
                        TextField(
                          controller: _obstructionCtrl,
                          decoration: const InputDecoration(labelText: '住户堵塞位置'),
                        ),
                        const SizedBox(height: 10),
                        TextField(
                          controller: _symptomsCtrl,
                          maxLines: 3,
                          decoration: const InputDecoration(labelText: '堵塞现象说明'),
                        ),
                        const SizedBox(height: 8),
                        if (_expectedCheckFee != null)
                          Text(
                            '上门检查费 ¥$_expectedCheckFee，现场报价另行确认。',
                            style: theme.textTheme.bodyMedium,
                          ),
                        CheckboxListTile(
                          value: _feeReviewed,
                          contentPadding: EdgeInsets.zero,
                          title: const Text('我已核对上门检查费'),
                          onChanged: (bool? v) => setState(() => _feeReviewed = v ?? false),
                        ),
                      ],
                      const SizedBox(height: 14),
                      FilledButton(
                        onPressed: () => unawaited(_submitBooking(isWater)),
                        child: Text(_bookingRetryToken == null ? '提交预约' : '使用原预约重试'),
                      ),
                    ],
                  ),
          ),
        ],
      );
    }

    final Map<String, Object?>? detail = _detail;
    if (_selectedOrderId > 0 && detail != null) {
      final List<Map<String, Object?>> photos = asJsonMapList(detail['photos']);
      final List<Map<String, Object?>> history = asJsonMapList(detail['history']);
      final List<Map<String, Object?>> quotes = asJsonMapList(detail['quotes']);
      final Map<String, Object?> booking = asJsonMap(detail['booking']);
      final bool canInspect = jsonBool(detail, 'canInspect');
      final String statusLabel = jsonString(detail, 'statusLabel', jsonString(detail, 'status'));
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () {
                  setState(() {
                    _selectedOrderId = 0;
                    _detail = null;
                  });
                  unawaited(_loadOrders());
                },
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回工单列表'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          const SizedBox(height: 8),
          PlanCard(
            title: '工单 #$_selectedOrderId · ${jsonString(detail, 'category', '报修工单')}',
            description: jsonString(detail, 'location'),
            badge: PortalStatusPill(
              label: statusLabel,
              tone: PortalStatusPill.inferTone(statusLabel),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                if (jsonString(detail, 'description').isNotEmpty)
                  Text(jsonString(detail, 'description')),
                if (booking.isNotEmpty) ...<Widget>[
                  const SizedBox(height: 8),
                  Text('服务地址：${jsonString(booking, 'address')}', style: theme.textTheme.bodySmall),
                  Text(
                    '预约时段：${jsonString(booking, 'startsAt').replaceAll('T', ' ')} 至 '
                    '${jsonString(booking, 'endsAt').replaceAll('T', ' ')}',
                    style: theme.textTheme.bodySmall,
                  ),
                  if (jsonString(booking, 'waterSpec').isNotEmpty)
                    Text(
                      '送水规格：${jsonString(booking, 'waterSpec')} · '
                      '${jsonInt(booking, 'waterQuantity')} 桶'
                      '${jsonBool(booking, 'exchangeBucket') ? '（换空桶）' : ''}',
                      style: theme.textTheme.bodySmall,
                    ),
                ],
                ...photos.map((Map<String, Object?> p) {
                  final int photoId = jsonInt(p, 'id');
                  return Padding(
                    padding: const EdgeInsets.only(top: 12),
                    child: AuthPhotoView(
                      api: widget.app.api,
                      path: '/repairs/$_selectedOrderId/photos/$photoId',
                    ),
                  );
                }),
                if (quotes.isNotEmpty) ...<Widget>[
                  Divider(height: 28, color: palette.border),
                  Text('费用确认与报价', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 8),
                  ...quotes.map((Map<String, Object?> q) {
                    final int qId = jsonInt(q, 'id');
                    final bool actionable = jsonBool(q, 'actionable');
                    return Container(
                      margin: const EdgeInsets.only(bottom: 8),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(border: Border.all(color: palette.border)),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Row(
                            mainAxisAlignment: MainAxisAlignment.spaceBetween,
                            children: <Widget>[
                              Text(
                                '#$qId · ${jsonString(q, 'label')} ¥${jsonString(q, 'amount')}',
                                style: theme.textTheme.titleSmall,
                              ),
                              PortalStatusPill(
                                label: jsonString(q, 'status'),
                                tone: PortalStatusPill.inferTone(jsonString(q, 'status')),
                              ),
                            ],
                          ),
                          if (jsonString(q, 'note').isNotEmpty)
                            Text(jsonString(q, 'note'), style: theme.textTheme.bodySmall),
                          if (actionable) ...<Widget>[
                            const SizedBox(height: 8),
                            Row(
                              children: <Widget>[
                                FilledButton(
                                  onPressed: widget.module.saving
                                      ? null
                                      : () => unawaited(_decideQuote(qId, 'APPROVED')),
                                  child: const Text('确认费用'),
                                ),
                                const SizedBox(width: 8),
                                OutlinedButton(
                                  onPressed: widget.module.saving
                                      ? null
                                      : () => unawaited(_decideQuote(qId, 'REJECTED')),
                                  child: const Text('拒绝报价'),
                                ),
                              ],
                            ),
                          ],
                        ],
                      ),
                    );
                  }),
                ],
                if (canInspect) ...<Widget>[
                  Divider(height: 28, color: palette.border),
                  Text('居民验收服务', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _inspectNoteCtrl,
                    maxLines: 2,
                    decoration: const InputDecoration(labelText: '验收说明'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_inspectOrder()),
                    child: const Text('验收通过'),
                  ),
                ],
                if (history.isNotEmpty) ...<Widget>[
                  Divider(height: 28, color: palette.border),
                  Text('处理时间线', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 8),
                  ...history.map(
                    (Map<String, Object?> h) => Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(
                        '${jsonString(h, 'operator')} · ${jsonString(h, 'statusLabel')} · '
                        '${jsonString(h, 'note')}',
                        style: theme.textTheme.bodySmall,
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      );
    }

    return RefreshIndicator(
      onRefresh: _loadOrders,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text('报修与便民', style: theme.textTheme.headlineSmall)),
              OutlinedButton(onPressed: _loadOrders, child: const Text('刷新')),
            ],
          ),
          const SizedBox(height: 10),
          _buildModeBar(),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_loaded && _orders.isEmpty)
            const PlanCard(title: '报修与便民工单', child: Text('暂无可查看的报修工单，可切换上方标签发起公共报修或便民预约。')),
          ..._orders.map((Map<String, Object?> row) {
            final int id = jsonInt(row, 'id');
            final String statusLabel = jsonString(row, 'statusLabel', jsonString(row, 'status'));
            return Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Material(
                color: palette.surface,
                child: InkWell(
                  onTap: () => unawaited(_openDetail(id)),
                  child: Container(
                    padding: const EdgeInsets.all(14),
                    decoration: BoxDecoration(border: Border.all(color: palette.border)),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Row(
                          children: <Widget>[
                            Expanded(
                              child: Text(
                                '工单 #$id · ${jsonString(row, 'location', '报修工单')}',
                                style: theme.textTheme.titleSmall,
                              ),
                            ),
                            PortalStatusPill(
                              label: statusLabel,
                              tone: PortalStatusPill.inferTone(statusLabel),
                            ),
                          ],
                        ),
                        if (jsonString(row, 'description').isNotEmpty) ...<Widget>[
                          const SizedBox(height: 6),
                          Text(jsonString(row, 'description'), style: theme.textTheme.bodyMedium),
                        ],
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
