import 'dart:async';
import 'dart:typed_data';

import 'package:image_picker/image_picker.dart';
import 'package:material_ui/material_ui.dart';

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

enum _BillTab { bills, links }

/// Resident utility bills screen supporting filtering, payment receipt feedback, issue reporting, and link requests.
class BillScreen extends StatefulWidget {
  /// Creates a [BillScreen].
  const BillScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<BillScreen> createState() => _BillScreenState();
}

class _BillScreenState extends State<BillScreen> {
  final TextEditingController _monthCtrl = TextEditingController();
  final TextEditingController _paidAtCtrl = TextEditingController();
  final TextEditingController _amountCtrl = TextEditingController();
  final TextEditingController _noteCtrl = TextEditingController();
  final TextEditingController _issueNoteCtrl = TextEditingController();
  final TextEditingController _linkNumCtrl = TextEditingController();
  final TextEditingController _linkAddrCtrl = TextEditingController();
  final TextEditingController _linkNoteCtrl = TextEditingController();
  final ImagePicker _picker = ImagePicker();

  _BillTab _tab = _BillTab.bills;
  List<Map<String, Object?>> _kinds = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _statuses = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _bills = const <Map<String, Object?>>[];
  Map<String, Object?>? _detail;
  List<Map<String, Object?>> _linkHouseholds = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _links = const <Map<String, Object?>>[];

  String _kindFilter = '';
  String _statusFilter = '';
  int _page = 1;
  int _lastPage = 1;
  int _selectedBillId = 0;
  bool _payingMode = false;
  bool _issueMode = false;
  int _version = 0;
  int _previousFeedback = 0;
  bool _staleBill = false;
  Uint8List? _receiptBytes;

  String _linkHouseholdId = '';
  String _linkKind = 'WATER';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_loadBills());
      }
    });
  }

  @override
  void dispose() {
    _monthCtrl.dispose();
    _paidAtCtrl.dispose();
    _amountCtrl.dispose();
    _noteCtrl.dispose();
    _issueNoteCtrl.dispose();
    _linkNumCtrl.dispose();
    _linkAddrCtrl.dispose();
    _linkNoteCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadBills() async {
    final Map<String, Object?>? opts = await widget.module.runRead(
      () => widget.app.api.getJson('/bills/options'),
    );
    final List<String> qParts = <String>['page=$_page'];
    if (_kindFilter.isNotEmpty) {
      qParts.add('kind=$_kindFilter');
    }
    if (_statusFilter.isNotEmpty) {
      qParts.add('status=$_statusFilter');
    }
    if (_monthCtrl.text.trim().isNotEmpty) {
      qParts.add('month=${Uri.encodeQueryComponent(_monthCtrl.text.trim())}');
    }
    final Map<String, Object?>? list = await widget.module.runRead(
      () => widget.app.api.getJson('/bills?${qParts.join('&')}'),
    );
    if (!mounted) {
      return;
    }
    setState(() {
      if (opts != null) {
        _kinds = asJsonMapList(opts['kinds']);
        _statuses = asJsonMapList(opts['statuses']);
      }
      if (list != null) {
        _bills = asJsonMapList(list['entries']);
        _lastPage = jsonInt(list, 'lastPage', 1).clamp(1, 9999);
      }
    });
  }

  Future<void> _openBill(int id) async {
    setState(() {
      _selectedBillId = id;
      _payingMode = false;
      _issueMode = false;
    });
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/bills/$id'),
    );
    if (mounted && data != null) {
      final Map<String, Object?> current = asJsonMap(data['current']);
      final Map<String, Object?> bill = asJsonMap(current['bill']);
      setState(() {
        _detail = data;
        _version = jsonInt(bill, 'versionNo');
        _previousFeedback = jsonInt(data, 'previousFeedback');
        _staleBill = false;
        _paidAtCtrl.text = jsonString(data, 'localTime');
        _amountCtrl.text = jsonString(bill, 'amountDue');
      });
    }
  }

  Future<void> _pickReceipt() async {
    final XFile? file = await _picker.pickImage(
      source: ImageSource.gallery,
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
    setState(() => _receiptBytes = bytes);
  }

  Future<void> _submitPayment() async {
    try {
      await widget.app.api.postMultipart(
        path: '/bills/$_selectedBillId/payments',
        fields: <String, String>{
          'version': '$_version',
          'previousFeedback': '$_previousFeedback',
          'paidAt': _paidAtCtrl.text.trim(),
          'amount': _amountCtrl.text.trim(),
          'note': _noteCtrl.text.trim(),
        },
        fileField: _receiptBytes != null ? 'receipt' : null,
        filename: 'payment-receipt.jpg',
        fileBytes: _receiptBytes,
      );
      if (!mounted) {
        return;
      }
      _noteCtrl.clear();
      setState(() {
        _payingMode = false;
        _receiptBytes = null;
      });
      await _openBill(_selectedBillId);
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await widget.app.handleSessionExpired();
        return;
      }
      if (!mounted) {
        return;
      }
      setState(() => _staleBill = failure.statusCode == 409);
      await widget.module.runRead(() => Future<Map<String, Object?>>.error(failure));
    }
  }

  Future<void> _submitIssue() async {
    final String note = _issueNoteCtrl.text.trim();
    if (note.isEmpty) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/bills/$_selectedBillId/issues', <String, Object?>{
        'version': _version,
        'note': note,
      }),
      successNotice: '账单问题已反馈。',
    );
    if (res != null && mounted) {
      _issueNoteCtrl.clear();
      setState(() => _issueMode = false);
      await _openBill(_selectedBillId);
    }
  }

  Future<void> _loadLinks() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/bills/link-requests'),
    );
    if (!mounted || data == null) {
      return;
    }
    final List<Map<String, Object?>> homes = asJsonMapList(data['households']);
    setState(() {
      _linkHouseholds = homes;
      _links = asJsonMapList(data['entries']);
      if (_linkHouseholdId.isEmpty && homes.isNotEmpty) {
        _linkHouseholdId = jsonString(homes.first, 'id');
      }
    });
  }

  Future<void> _submitLink() async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/bills/link-requests', <String, Object?>{
        'household': int.tryParse(_linkHouseholdId),
        'kind': _linkKind,
        'number': _linkNumCtrl.text.trim(),
        'address': _linkAddrCtrl.text.trim(),
        'note': _linkNoteCtrl.text.trim(),
      }),
      successNotice: '户号关联申请已提交审核。',
    );
    if (res != null && mounted) {
      _linkNumCtrl.clear();
      _linkAddrCtrl.clear();
      _linkNoteCtrl.clear();
      await _loadLinks();
    }
  }

  @override
  Widget build(BuildContext context) {
    final bool inDetail = _selectedBillId > 0 && _detail != null;
    return PortalPageSwitcher(
      forward: inDetail,
      child: KeyedSubtree(
        key: ValueKey<String>(inDetail ? 'bill-$_selectedBillId' : 'list-${_tab.name}'),
        child: _buildBody(context),
      ),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);

    if (_selectedBillId > 0 && _detail != null) {
      final Map<String, Object?> current = asJsonMap(_detail!['current']);
      final Map<String, Object?> bill = asJsonMap(current['bill']);
      final bool canPay = jsonBool(_detail!, 'canPay');
      final bool canFeedback = jsonBool(_detail!, 'canFeedback');
      final List<Map<String, Object?>> feedbacks = asJsonMapList(_detail!['feedbacks']);

      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () {
                  setState(() {
                    _selectedBillId = 0;
                    _detail = null;
                    _payingMode = false;
                    _issueMode = false;
                  });
                  unawaited(_loadBills());
                },
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回账单列表'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          PlanCard(
            title: '账单 #$_selectedBillId · ${jsonString(current, 'kindLabel')}',
            description:
                '户号 ${jsonString(bill, 'accountNumber')} · 第 ${jsonInt(bill, 'versionNo')} 版',
            badge: PortalStatusPill(
              label: jsonString(current, 'statusLabel'),
              tone: PortalStatusPill.inferTone(jsonString(current, 'statusLabel')),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text('应缴金额：¥${jsonString(bill, 'amountDue')}', style: theme.textTheme.titleMedium),
                Text(
                  '账期：${jsonString(bill, 'periodStart')} 至 ${jsonString(bill, 'periodEnd')}',
                  style: theme.textTheme.bodySmall,
                ),
                const SizedBox(height: 12),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: <Widget>[
                    if (canPay)
                      FilledButton(
                        onPressed: () => setState(() {
                          _payingMode = !_payingMode;
                          _issueMode = false;
                        }),
                        child: Text(_payingMode ? '收起缴费反馈' : '提交缴费反馈'),
                      ),
                    if (canFeedback)
                      OutlinedButton(
                        onPressed: () => setState(() {
                          _issueMode = !_issueMode;
                          _payingMode = false;
                        }),
                        child: Text(_issueMode ? '收起问题反馈' : '反馈账单问题'),
                      ),
                  ],
                ),
                if (_payingMode) ...<Widget>[
                  const Divider(height: 24),
                  PortalDateTimeField(controller: _paidAtCtrl, label: '原渠道缴费时间'),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _amountCtrl,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(labelText: '实际缴费金额'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _noteCtrl,
                    decoration: const InputDecoration(labelText: '缴费说明（可选）'),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () => unawaited(_pickReceipt()),
                    child: Text(_receiptBytes == null ? '选择缴费凭证图片（可选）' : '已选凭证图片 · 点击重选'),
                  ),
                  if (_staleBill)
                    TextButton(
                      onPressed: () => unawaited(_openBill(_selectedBillId)),
                      child: const Text('账单已更新，点此刷新最新版后再提交'),
                    ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: () => unawaited(_submitPayment()),
                    child: const Text('确认提交缴费反馈'),
                  ),
                ],
                if (_issueMode) ...<Widget>[
                  const Divider(height: 24),
                  TextField(
                    controller: _issueNoteCtrl,
                    maxLines: 3,
                    decoration: const InputDecoration(labelText: '账单疑问或错误说明'),
                  ),
                  const SizedBox(height: 8),
                  FilledButton(
                    onPressed: widget.module.saving ? null : () => unawaited(_submitIssue()),
                    child: const Text('提交问题说明'),
                  ),
                ],
                if (feedbacks.isNotEmpty) ...<Widget>[
                  const Divider(height: 24),
                  Text('缴费反馈记录', style: theme.textTheme.titleSmall),
                  const SizedBox(height: 8),
                  ...feedbacks.map((Map<String, Object?> f) {
                    final int fid = jsonInt(f, 'id');
                    return Padding(
                      padding: const EdgeInsets.only(bottom: 10),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Text(
                            '反馈 #$fid · ${jsonString(f, 'statusLabel')} · ¥${jsonString(f, 'amount')}',
                          ),
                          if (jsonBool(f, 'hasReceipt')) ...<Widget>[
                            const SizedBox(height: 6),
                            AuthPhotoView(
                              api: widget.app.api,
                              path: '/bills/$_selectedBillId/receipts/$fid',
                              height: 160,
                            ),
                          ],
                        ],
                      ),
                    );
                  }),
                ],
              ],
            ),
          ),
        ],
      );
    }

    return RefreshIndicator(
      onRefresh: _tab == _BillTab.bills ? _loadBills : _loadLinks,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text('水电账单', style: theme.textTheme.headlineSmall)),
              PortalSegmentedTabs<_BillTab>(
                options: const <PortalTabOption<_BillTab>>[
                  PortalTabOption<_BillTab>(value: _BillTab.bills, label: '我的账单'),
                  PortalTabOption<_BillTab>(value: _BillTab.links, label: '户号关联'),
                ],
                selected: _tab,
                onSelected: (_BillTab next) {
                  setState(() => _tab = next);
                  if (next == _BillTab.links) {
                    unawaited(_loadLinks());
                  }
                },
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_tab == _BillTab.bills) ...<Widget>[
            PlanCard(
              title: '筛选条件',
              collapsible: true,
              initiallyExpanded: false,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  if (_kinds.isNotEmpty)
                    DropdownButtonFormField<String>(
                      initialValue: _kindFilter,
                      isExpanded: true,
                      decoration: const InputDecoration(labelText: '账单类型'),
                      items: <DropdownMenuItem<String>>[
                        const DropdownMenuItem<String>(value: '', child: Text('全部类型')),
                        ..._kinds.map(
                          (Map<String, Object?> k) => DropdownMenuItem<String>(
                            value: jsonString(k, 'id'),
                            child: Text(jsonString(k, 'label'), overflow: TextOverflow.ellipsis),
                          ),
                        ),
                      ],
                      onChanged: (String? v) => setState(() => _kindFilter = v ?? ''),
                    ),
                  const SizedBox(height: 8),
                  if (_statuses.isNotEmpty)
                    DropdownButtonFormField<String>(
                      initialValue: _statusFilter,
                      isExpanded: true,
                      decoration: const InputDecoration(labelText: '账单状态'),
                      items: <DropdownMenuItem<String>>[
                        const DropdownMenuItem<String>(value: '', child: Text('全部状态')),
                        ..._statuses.map(
                          (Map<String, Object?> s) => DropdownMenuItem<String>(
                            value: jsonString(s, 'id'),
                            child: Text(jsonString(s, 'label'), overflow: TextOverflow.ellipsis),
                          ),
                        ),
                      ],
                      onChanged: (String? v) => setState(() => _statusFilter = v ?? ''),
                    ),
                  const SizedBox(height: 8),
                  PortalMonthField(
                    key: const ValueKey<String>('bill-filter-month'),
                    controller: _monthCtrl,
                    label: '账期月份',
                  ),
                  const SizedBox(height: 10),
                  FilledButton(
                    onPressed: () {
                      setState(() => _page = 1);
                      unawaited(_loadBills());
                    },
                    child: const Text('应用筛选'),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
            if (_bills.isEmpty) const PlanCard(title: '水电账单', child: Text('暂无符合条件的账单记录。')),
            ..._bills.map((Map<String, Object?> row) {
              final Map<String, Object?> bill = asJsonMap(row['bill']);
              final int id = jsonInt(bill, 'id');
              final String statusLabel = jsonString(row, 'statusLabel');
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: Material(
                  color: palette.surface,
                  child: InkWell(
                    onTap: () => unawaited(_openBill(id)),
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
                                  '账单 #$id · ${jsonString(row, 'kindLabel')}',
                                  style: theme.textTheme.titleSmall,
                                ),
                                Text(
                                  '户号 ${jsonString(bill, 'accountNumber')} · '
                                  '${jsonString(bill, 'periodStart')} 至 ${jsonString(bill, 'periodEnd')}',
                                  style: theme.textTheme.bodySmall,
                                ),
                                Text(
                                  '应缴：¥${jsonString(bill, 'amountDue')}',
                                  style: theme.textTheme.bodyMedium,
                                ),
                              ],
                            ),
                          ),
                          PortalStatusPill(
                            label: statusLabel,
                            tone: PortalStatusPill.inferTone(statusLabel),
                          ),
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
                            unawaited(_loadBills());
                          }
                        : null,
                    child: const Text('上一页'),
                  ),
                  Text('$_page / $_lastPage'),
                  TextButton(
                    onPressed: _page < _lastPage
                        ? () {
                            setState(() => _page++);
                            unawaited(_loadBills());
                          }
                        : null,
                    child: const Text('下一页'),
                  ),
                ],
              ),
          ] else ...<Widget>[
            if (_linkHouseholds.isNotEmpty)
              PlanCard(
                title: '申请关联水电户号',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    DropdownButtonFormField<String>(
                      initialValue: _linkHouseholdId,
                      decoration: const InputDecoration(labelText: '所属家庭'),
                      items: _linkHouseholds
                          .map(
                            (Map<String, Object?> h) => DropdownMenuItem<String>(
                              value: jsonString(h, 'id'),
                              child: Text(jsonString(h, 'name')),
                            ),
                          )
                          .toList(),
                      onChanged: (String? v) {
                        if (v != null) {
                          setState(() => _linkHouseholdId = v);
                        }
                      },
                    ),
                    const SizedBox(height: 8),
                    DropdownButtonFormField<String>(
                      initialValue: _linkKind,
                      decoration: const InputDecoration(labelText: '户号类型'),
                      items: const <DropdownMenuItem<String>>[
                        DropdownMenuItem<String>(value: 'WATER', child: Text('水费')),
                        DropdownMenuItem<String>(value: 'ELECTRICITY', child: Text('电费')),
                      ],
                      onChanged: (String? v) {
                        if (v != null) {
                          setState(() => _linkKind = v);
                        }
                      },
                    ),
                    const SizedBox(height: 8),
                    TextField(
                      controller: _linkNumCtrl,
                      decoration: const InputDecoration(labelText: '水电户号'),
                    ),
                    const SizedBox(height: 8),
                    TextField(
                      controller: _linkAddrCtrl,
                      decoration: const InputDecoration(labelText: '服务地址'),
                    ),
                    const SizedBox(height: 8),
                    TextField(
                      controller: _linkNoteCtrl,
                      decoration: const InputDecoration(labelText: '说明（可选）'),
                    ),
                    const SizedBox(height: 12),
                    FilledButton(
                      onPressed: widget.module.saving ? null : () => unawaited(_submitLink()),
                      child: const Text('提交关联申请'),
                    ),
                  ],
                ),
              ),
            const SizedBox(height: 12),
            ..._links.map(
              (Map<String, Object?> l) => Padding(
                padding: const EdgeInsets.only(bottom: 8),
                child: PlanCard(
                  title: '申请 #${jsonInt(l, 'id')} · ${jsonString(l, 'accountNumber')}',
                  description: '${jsonString(l, 'kindLabel')} · ${jsonString(l, 'householdName')}',
                  badge: PortalStatusPill(
                    label: jsonString(l, 'statusLabel'),
                    tone: PortalStatusPill.inferTone(jsonString(l, 'statusLabel')),
                  ),
                  child: Text(jsonString(l, 'address')),
                ),
              ),
            ),
          ],
        ],
      ),
    );
  }
}
