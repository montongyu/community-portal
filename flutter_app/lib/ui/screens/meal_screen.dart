import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../services/portal_api_client.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/auth_photo_view.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';
import '../widgets/portal_tabs.dart';

enum _MealTab { menu, orders }

/// Resident community meal ordering, quote review, order history, and receipt confirmation screen.
class MealScreen extends StatefulWidget {
  /// Creates a [MealScreen].
  const MealScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<MealScreen> createState() => _MealScreenState();
}

class _MealScreenState extends State<MealScreen> {
  final TextEditingController _contactCtrl = TextEditingController();
  final TextEditingController _phoneCtrl = TextEditingController();
  final TextEditingController _addressCtrl = TextEditingController();
  final Map<int, int> _quantities = <int, int>{};

  _MealTab _tab = _MealTab.menu;
  List<Map<String, Object?>> _restaurants = const <Map<String, Object?>>[];
  List<Map<String, Object?>> _diners = const <Map<String, Object?>>[];
  Map<String, Object?>? _dinerInfo;
  Map<String, Object?>? _menu;
  Map<String, Object?>? _quote;
  List<Map<String, Object?>> _orders = const <Map<String, Object?>>[];
  Map<String, Object?>? _orderDetail;

  String _restaurantId = '';
  String _dinerId = '';
  String _slotId = '';
  String _mode = 'DINE_IN';
  int _selectedOrderId = 0;
  int _orderPage = 1;
  int _lastOrderPage = 1;
  bool _uncertainReserve = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        unawaited(_loadChoices());
      }
    });
  }

  @override
  void dispose() {
    _contactCtrl.dispose();
    _phoneCtrl.dispose();
    _addressCtrl.dispose();
    super.dispose();
  }

  Future<void> _loadChoices() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/meals'),
    );
    if (!mounted || data == null) {
      return;
    }
    final List<Map<String, Object?>> rests = asJsonMapList(data['restaurants']);
    final List<Map<String, Object?>> diners = asJsonMapList(data['diners']);
    final String nextRest = _restaurantId.isNotEmpty
        ? _restaurantId
        : (rests.isNotEmpty ? jsonString(rests.first, 'id') : '');
    final String nextDiner = _dinerId.isNotEmpty
        ? _dinerId
        : (diners.isNotEmpty ? jsonString(diners.first, 'id') : '');
    setState(() {
      _restaurants = rests;
      _diners = diners;
      _restaurantId = nextRest;
      _dinerId = nextDiner;
      if (_contactCtrl.text.isEmpty) {
        _contactCtrl.text = jsonString(data, 'accountName');
      }
      if (_phoneCtrl.text.isEmpty) {
        _phoneCtrl.text = jsonString(data, 'accountPhone');
      }
    });
    if (nextDiner.isNotEmpty) {
      await _loadDiner(nextDiner);
    }
    if (nextRest.isNotEmpty) {
      await _loadMenu();
    }
  }

  Future<void> _loadDiner(String id) async {
    final Map<String, Object?>? info = await widget.module.runRead(
      () => widget.app.api.getJson('/meals/diners/$id'),
    );
    if (!mounted || info == null) {
      return;
    }
    setState(() {
      _dinerInfo = info;
      _addressCtrl.text = jsonString(info, 'address');
      if (_phoneCtrl.text.isEmpty) {
        _phoneCtrl.text = jsonString(info, 'contact');
      }
    });
  }

  Future<void> _loadMenu() async {
    if (_restaurantId.isEmpty) {
      return;
    }
    final StringBuffer q = StringBuffer('/meals/restaurants/$_restaurantId/menu?x=1');
    if (_slotId.isNotEmpty) {
      q.write('&slotId=$_slotId');
    }
    if (_dinerId.isNotEmpty) {
      q.write('&dinerId=$_dinerId');
    }
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson(q.toString()),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _menu = data;
      if (_slotId.isEmpty) {
        _slotId = jsonString(data, 'selectedSlot');
      }
    });
  }

  Future<void> _reviewOrder() async {
    final List<Map<String, Object?>> slots = asJsonMapList(_menu?['slots']);
    String slotTiming = '';
    for (final Map<String, Object?> slot in slots) {
      if (jsonString(slot, 'id') == _slotId) {
        slotTiming = jsonString(slot, 'timing');
        break;
      }
    }
    final Map<String, Object?> selectedQty = <String, Object?>{};
    _quantities.forEach((int variantId, int qty) {
      if (qty > 0) {
        selectedQty['$variantId'] = qty;
      }
    });
    if (slotTiming.isEmpty || selectedQty.isEmpty) {
      return;
    }
    final Map<String, Object?>? quote = await widget.module.runWrite(
      () => widget.app.api.postJson('/meals/restaurants/$_restaurantId/review', <String, Object?>{
        'itemId': int.tryParse(_dinerId),
        'slotId': int.tryParse(_slotId),
        'mode': _mode,
        'bookingKind': '${_mode == 'DELIVERY' ? 'DELIVERY_' : 'PICKUP_'}$slotTiming',
        'contactName': _contactCtrl.text.trim(),
        'contactPhone': _phoneCtrl.text.trim(),
        'deliveryAddress': _addressCtrl.text.trim(),
        'quantities': selectedQty,
      }),
    );
    if (!mounted || quote == null) {
      return;
    }
    setState(() => _quote = quote);
  }

  Future<void> _reserveOrder() async {
    final String token = jsonString(_quote ?? const <String, Object?>{}, 'token');
    if (token.isEmpty) {
      return;
    }
    try {
      final Map<String, Object?> res = await widget.app.api.postJson(
        '/meals/reserve',
        <String, Object?>{'token': token},
      );
      if (!mounted) {
        return;
      }
      final int orderId = jsonInt(res, 'id');
      setState(() {
        _uncertainReserve = false;
        _quantities.clear();
        _quote = null;
        _tab = _MealTab.orders;
        _selectedOrderId = jsonBool(res, 'canView') ? orderId : 0;
      });
      await _loadOrders();
      if (_selectedOrderId > 0) {
        await _openOrderDetail(_selectedOrderId);
      }
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await widget.app.handleSessionExpired();
        return;
      }
      if (!mounted) {
        return;
      }
      setState(() => _uncertainReserve = failure.isUnknownOutcome);
    }
  }

  Future<void> _loadOrders() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/meals/orders?page=$_orderPage'),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _orders = asJsonMapList(data['entries']);
      _lastOrderPage = jsonInt(data, 'lastPage', 1).clamp(1, 9999);
    });
  }

  Future<void> _openOrderDetail(int orderId) async {
    setState(() => _selectedOrderId = orderId);
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/meals/orders/$orderId'),
    );
    if (mounted && data != null) {
      setState(() => _orderDetail = data);
    }
  }

  Future<void> _confirmReceipt(int orderId) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/meals/orders/$orderId/confirm', const <String, Object?>{}),
      successNotice: '已确认收餐。',
    );
    if (res != null && mounted) {
      await _openOrderDetail(orderId);
    }
  }

  @override
  Widget build(BuildContext context) {
    final bool inDetail =
        _quote != null || (_tab == _MealTab.orders && _selectedOrderId > 0 && _orderDetail != null);
    final String keyId = _quote != null
        ? 'quote'
        : (_tab == _MealTab.orders && _selectedOrderId > 0
              ? 'order-$_selectedOrderId'
              : 'tab-${_tab.name}');
    return PortalPageSwitcher(
      forward: inDetail,
      child: KeyedSubtree(key: ValueKey<String>(keyId), child: _buildBody(context)),
    );
  }

  Widget _buildBody(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);
    final int totalCount = _quantities.values.fold<int>(0, (int sum, int item) => sum + item);

    if (_quote != null) {
      final List<Map<String, Object?>> lines = asJsonMapList(_quote!['items'] ?? _quote!['lines']);
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => setState(() => _quote = null),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('修改菜品'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          if (_uncertainReserve)
            const Padding(
              padding: EdgeInsets.only(bottom: 10),
              child: PortalNoticeBanner(message: '下单结果未确认，请先切换到「我的订单」核对或点击重试提交。', isError: true),
            ),
          PlanCard(
            title: '核对助餐订单',
            description:
                '${jsonString(_quote!, 'restaurantName')} · ${jsonString(_quote!, 'time')}',
            badge: PortalStatusPill(label: '¥${jsonString(_quote!, 'total', '0.00')}'),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                ...lines.map(
                  (Map<String, Object?> line) => Padding(
                    padding: const EdgeInsets.only(bottom: 6),
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: <Widget>[
                        Expanded(
                          child: Text(
                            '${jsonString(line, 'dishName', jsonString(line, 'name'))} × ${jsonInt(line, 'quantity', 1)}',
                          ),
                        ),
                        Text('¥${jsonString(line, 'subtotal', jsonString(line, 'price'))}'),
                      ],
                    ),
                  ),
                ),
                const Divider(height: 24),
                Text('就餐人：${jsonString(_quote!, 'dinerName')}'),
                Text('方式：${_mode == 'DELIVERY' ? '送餐到家' : '到店取餐'}'),
                if (_mode == 'DELIVERY') Text('送餐地址：${_addressCtrl.text.trim()}'),
                const SizedBox(height: 14),
                FilledButton(
                  onPressed: () => unawaited(_reserveOrder()),
                  child: Text(_uncertainReserve ? '使用本次核对重试提交' : '确认下单'),
                ),
              ],
            ),
          ),
        ],
      );
    }

    if (_tab == _MealTab.orders && _selectedOrderId > 0 && _orderDetail != null) {
      final Map<String, Object?> order = _orderDetail!;
      final bool canConfirm = jsonBool(order, 'canConfirm');
      return ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: () => setState(() {
                  _selectedOrderId = 0;
                  _orderDetail = null;
                }),
                icon: const Icon(Icons.arrow_back, size: 17),
                label: const Text('返回订单列表'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          PlanCard(
            title: '订单 #$_selectedOrderId · ${jsonString(order, 'restaurantName')}',
            description: '${jsonString(order, 'time')} · ${jsonString(order, 'modeLabel')}',
            badge: PortalStatusPill(
              label: jsonString(order, 'statusLabel'),
              tone: PortalStatusPill.inferTone(jsonString(order, 'statusLabel')),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                Text('就餐人：${jsonString(order, 'dinerName')}'),
                Text(
                  '联系人：${jsonString(order, 'contactName')} · ${jsonString(order, 'contactPhone')}',
                ),
                if (jsonString(order, 'deliveryAddress').isNotEmpty)
                  Text('送餐地址：${jsonString(order, 'deliveryAddress')}'),
                if (jsonString(order, 'total').isNotEmpty)
                  Text('合计：¥${jsonString(order, 'total')}', style: theme.textTheme.titleSmall),
                if (canConfirm) ...<Widget>[
                  const SizedBox(height: 12),
                  FilledButton(
                    onPressed: widget.module.saving
                        ? null
                        : () => unawaited(_confirmReceipt(_selectedOrderId)),
                    child: const Text('确认收餐'),
                  ),
                ],
              ],
            ),
          ),
        ],
      );
    }

    final List<Map<String, Object?>> slots = asJsonMapList(_menu?['slots']);
    final List<Map<String, Object?>> dishes = asJsonMapList(_menu?['dishes']);
    final int? restIdInt = int.tryParse(_restaurantId);

    return RefreshIndicator(
      onRefresh: _tab == _MealTab.menu ? _loadChoices : _loadOrders,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: Text('社区助餐', style: theme.textTheme.headlineSmall)),
              PortalSegmentedTabs<_MealTab>(
                options: const <PortalTabOption<_MealTab>>[
                  PortalTabOption<_MealTab>(value: _MealTab.menu, label: '点餐菜单'),
                  PortalTabOption<_MealTab>(value: _MealTab.orders, label: '我的订单'),
                ],
                selected: _tab,
                onSelected: (_MealTab next) {
                  setState(() {
                    _tab = next;
                    _selectedOrderId = 0;
                    _orderDetail = null;
                  });
                  if (next == _MealTab.orders) {
                    unawaited(_loadOrders());
                  }
                },
              ),
            ],
          ),
          const SizedBox(height: 12),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_tab == _MealTab.menu) ...<Widget>[
            PlanCard(
              title: '选择餐厅与就餐人',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  if (_restaurants.isNotEmpty)
                    DropdownButtonFormField<String>(
                      initialValue: _restaurantId,
                      decoration: const InputDecoration(labelText: '餐厅'),
                      items: _restaurants
                          .map(
                            (Map<String, Object?> r) => DropdownMenuItem<String>(
                              value: jsonString(r, 'id'),
                              child: Text(jsonString(r, 'name')),
                            ),
                          )
                          .toList(),
                      onChanged: (String? val) {
                        if (val != null && val != _restaurantId) {
                          setState(() {
                            _restaurantId = val;
                            _slotId = '';
                            _quantities.clear();
                          });
                          unawaited(_loadMenu());
                        }
                      },
                    ),
                  const SizedBox(height: 10),
                  if (_diners.isNotEmpty)
                    DropdownButtonFormField<String>(
                      initialValue: _dinerId,
                      decoration: const InputDecoration(labelText: '就餐人'),
                      items: _diners
                          .map(
                            (Map<String, Object?> d) => DropdownMenuItem<String>(
                              value: jsonString(d, 'id'),
                              child: Text(jsonString(d, 'name')),
                            ),
                          )
                          .toList(),
                      onChanged: (String? val) {
                        if (val != null && val != _dinerId) {
                          setState(() => _dinerId = val);
                          unawaited(_loadDiner(val));
                        }
                      },
                    ),
                  if (_dinerInfo != null) ...<Widget>[
                    const SizedBox(height: 8),
                    Text(
                      '偏好：${jsonString(_dinerInfo!, 'preferences', '无')} · '
                      '忌口：${jsonString(_dinerInfo!, 'restrictions', '无')}',
                      style: theme.textTheme.bodySmall,
                    ),
                  ],
                  if (slots.isNotEmpty) ...<Widget>[
                    const SizedBox(height: 10),
                    DropdownButtonFormField<String>(
                      initialValue: _slotId,
                      decoration: const InputDecoration(labelText: '供餐时段'),
                      items: slots
                          .map(
                            (Map<String, Object?> s) => DropdownMenuItem<String>(
                              value: jsonString(s, 'id'),
                              child: Text(
                                '${jsonString(s, 'time')} · '
                                '${jsonString(s, 'timing') == 'IMMEDIATE' ? '供餐中' : '可预约'}',
                              ),
                            ),
                          )
                          .toList(),
                      onChanged: (String? val) {
                        if (val != null && val != _slotId) {
                          setState(() {
                            _slotId = val;
                            _quantities.clear();
                          });
                          unawaited(_loadMenu());
                        }
                      },
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(height: 12),
            ...dishes.map((Map<String, Object?> dish) {
              final int dishId = jsonInt(dish, 'id');
              final List<Map<String, Object?>> variants = asJsonMapList(dish['variants']);
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: Container(
                  padding: const EdgeInsets.all(14),
                  decoration: BoxDecoration(
                    color: palette.surface,
                    border: Border.all(color: palette.border),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(jsonString(dish, 'name'), style: theme.textTheme.titleSmall),
                      if (jsonString(dish, 'description').isNotEmpty)
                        Text(jsonString(dish, 'description'), style: theme.textTheme.bodySmall),
                      if (restIdInt != null && jsonBool(dish, 'hasPhoto')) ...<Widget>[
                        const SizedBox(height: 8),
                        AuthPhotoView(
                          api: widget.app.api,
                          path: '/meals/restaurants/$restIdInt/dishes/$dishId/photo',
                          height: 140,
                        ),
                      ],
                      const SizedBox(height: 8),
                      ...variants.map((Map<String, Object?> v) {
                        final int vid = jsonInt(v, 'id');
                        final int qty = _quantities[vid] ?? 0;
                        return Row(
                          children: <Widget>[
                            Expanded(
                              child: Text(
                                '${jsonString(v, 'label', '标准份')} · ¥${jsonString(v, 'price')}',
                              ),
                            ),
                            IconButton(
                              tooltip: '减少份数',
                              onPressed: qty > 0
                                  ? () => setState(() => _quantities[vid] = qty - 1)
                                  : null,
                              icon: const Icon(Icons.remove, size: 18),
                            ),
                            Text('$qty', style: theme.textTheme.titleSmall),
                            IconButton(
                              tooltip: '增加份数',
                              onPressed: () => setState(() => _quantities[vid] = qty + 1),
                              icon: const Icon(Icons.add, size: 18),
                            ),
                          ],
                        );
                      }),
                    ],
                  ),
                ),
              );
            }),
            if (dishes.isNotEmpty) ...<Widget>[
              const SizedBox(height: 8),
              PlanCard(
                title: '取餐与联系信息',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    DropdownButtonFormField<String>(
                      initialValue: _mode,
                      decoration: const InputDecoration(labelText: '取餐方式'),
                      items: const <DropdownMenuItem<String>>[
                        DropdownMenuItem<String>(value: 'DINE_IN', child: Text('到店取餐')),
                        DropdownMenuItem<String>(value: 'DELIVERY', child: Text('送餐到家')),
                      ],
                      onChanged: (String? val) {
                        if (val != null) {
                          setState(() => _mode = val);
                        }
                      },
                    ),
                    const SizedBox(height: 10),
                    TextField(
                      controller: _contactCtrl,
                      decoration: const InputDecoration(labelText: '联系人'),
                    ),
                    const SizedBox(height: 10),
                    TextField(
                      controller: _phoneCtrl,
                      decoration: const InputDecoration(labelText: '联系电话'),
                    ),
                    if (_mode == 'DELIVERY') ...<Widget>[
                      const SizedBox(height: 10),
                      TextField(
                        controller: _addressCtrl,
                        decoration: const InputDecoration(labelText: '送餐地址'),
                      ),
                    ],
                    const SizedBox(height: 14),
                    FilledButton(
                      onPressed: totalCount > 0 && !widget.module.saving
                          ? () => unawaited(_reviewOrder())
                          : null,
                      child: Text(totalCount > 0 ? '核对订单（已选 $totalCount 份）' : '请先选择菜品'),
                    ),
                  ],
                ),
              ),
            ],
          ] else ...<Widget>[
            if (_orders.isEmpty) const PlanCard(title: '助餐订单', child: Text('暂无助餐订单。')),
            ..._orders.map((Map<String, Object?> row) {
              final int id = jsonInt(row, 'id');
              final String statusLabel = jsonString(row, 'statusLabel');
              return Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: Material(
                  color: palette.surface,
                  child: InkWell(
                    onTap: () => unawaited(_openOrderDetail(id)),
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
                                  '订单 #$id · ${jsonString(row, 'restaurantName')}',
                                  style: theme.textTheme.titleSmall,
                                ),
                                Text(
                                  '${jsonString(row, 'time')} · ${jsonString(row, 'modeLabel')}',
                                  style: theme.textTheme.bodySmall,
                                ),
                                if (jsonString(row, 'dishes').isNotEmpty)
                                  Text(jsonString(row, 'dishes'), style: theme.textTheme.bodySmall),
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
            if (_lastOrderPage > 1)
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  TextButton(
                    onPressed: _orderPage > 1
                        ? () {
                            setState(() => _orderPage--);
                            unawaited(_loadOrders());
                          }
                        : null,
                    child: const Text('上一页'),
                  ),
                  Text('$_orderPage / $_lastOrderPage'),
                  TextButton(
                    onPressed: _orderPage < _lastOrderPage
                        ? () {
                            setState(() => _orderPage++);
                            unawaited(_loadOrders());
                          }
                        : null,
                    child: const Text('下一页'),
                  ),
                ],
              ),
          ],
        ],
      ),
    );
  }
}
