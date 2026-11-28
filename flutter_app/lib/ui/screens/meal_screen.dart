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
  String _accountName = '';
  String _accountPhone = '';
  String _localError = '';
  int _selectedOrderId = 0;
  int _orderPage = 1;
  int _lastOrderPage = 1;
  bool _uncertainReserve = false;
  bool _submittingReserve = false;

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

  String _textOr(Map<String, Object?> map, String key, String fallback, {String? altKey}) {
    final String primary = jsonString(map, key).trim();
    if (primary.isNotEmpty) {
      return primary;
    }
    if (altKey != null) {
      final String alt = jsonString(map, altKey).trim();
      if (alt.isNotEmpty) {
        return alt;
      }
    }
    return fallback;
  }

  String? _safeDropdownValue(String current, Iterable<String> allowedIds) {
    if (current.isEmpty) {
      return null;
    }
    return allowedIds.contains(current) ? current : null;
  }

  List<Map<String, Object?>> _dishOptions(Map<String, Object?> dish) {
    final List<Map<String, Object?>> options = asJsonMapList(dish['options']);
    if (options.isNotEmpty) {
      return options;
    }
    return asJsonMapList(dish['variants']);
  }

  String _optionLabel(Map<String, Object?> opt) {
    final String portion = jsonString(opt, 'portion').trim();
    final String texture = jsonString(opt, 'texture').trim();
    final List<String> parts = <String>[
      if (portion.isNotEmpty) portion,
      if (texture.isNotEmpty) texture,
    ];
    if (parts.isNotEmpty) {
      return parts.join(' · ');
    }
    return _textOr(opt, 'label', '标准份');
  }

  double _parsePrice(Object? raw) => double.tryParse(raw?.toString() ?? '') ?? 0;

  Future<void> _loadChoices() async {
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson('/meals'),
    );
    if (!mounted || data == null) {
      return;
    }
    final List<Map<String, Object?>> rests = asJsonMapList(data['restaurants']);
    final List<Map<String, Object?>> diners = asJsonMapList(data['diners']);
    final String nextRest =
        _restaurantId.isNotEmpty &&
            rests.any((Map<String, Object?> r) => jsonString(r, 'id') == _restaurantId)
        ? _restaurantId
        : (rests.isNotEmpty ? jsonString(rests.first, 'id') : '');
    final String nextDiner =
        _dinerId.isNotEmpty &&
            diners.any((Map<String, Object?> d) => jsonString(d, 'id') == _dinerId)
        ? _dinerId
        : (diners.isNotEmpty ? jsonString(diners.first, 'id') : '');
    final String accName = jsonString(data, 'accountName').trim();
    final String accPhone = jsonString(data, 'accountPhone').trim();
    setState(() {
      _localError = '';
      _restaurants = rests;
      _diners = diners;
      _restaurantId = nextRest;
      _dinerId = nextDiner;
      _accountName = accName;
      _accountPhone = accPhone;
      if (_contactCtrl.text.trim().isEmpty && accName.isNotEmpty) {
        _contactCtrl.text = accName;
      }
      if (_phoneCtrl.text.trim().isEmpty && accPhone.isNotEmpty) {
        _phoneCtrl.text = accPhone;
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
      if (_contactCtrl.text.trim().isEmpty && _accountName.isNotEmpty) {
        _contactCtrl.text = _accountName;
      }
      if (_phoneCtrl.text.trim().isEmpty) {
        final String fallbackPhone = _accountPhone.isNotEmpty
            ? _accountPhone
            : jsonString(info, 'contact').trim();
        if (fallbackPhone.isNotEmpty) {
          _phoneCtrl.text = fallbackPhone;
        }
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
    final List<Map<String, Object?>> slots = asJsonMapList(data['slots']);
    final String serverSelected = jsonString(data, 'selectedSlot');
    final String nextSlot = slots.any((Map<String, Object?> s) => jsonString(s, 'id') == _slotId)
        ? _slotId
        : (slots.any((Map<String, Object?> s) => jsonString(s, 'id') == serverSelected)
              ? serverSelected
              : (slots.isNotEmpty ? jsonString(slots.first, 'id') : ''));
    setState(() {
      _menu = data;
      _slotId = nextSlot;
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
    _quantities.forEach((int optionId, int qty) {
      if (qty > 0) {
        selectedQty['$optionId'] = qty;
      }
    });
    if (_dinerId.isEmpty) {
      setState(() => _localError = '暂无可代订的就餐人，请核对家庭档案及授权。');
      return;
    }
    if (slotTiming.isEmpty || selectedQty.isEmpty) {
      setState(() => _localError = '请选择可订时段并至少选择 1 份菜品。');
      return;
    }
    if (_contactCtrl.text.trim().isEmpty || _phoneCtrl.text.trim().isEmpty) {
      setState(() => _localError = '请填写完整的联系人和联系电话。');
      return;
    }
    if (_mode == 'DELIVERY' && _addressCtrl.text.trim().isEmpty) {
      setState(() => _localError = '送餐到家需要填写本次送餐地址。');
      return;
    }
    setState(() => _localError = '');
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
    setState(() {
      _uncertainReserve = false;
      _quote = quote;
    });
  }

  Future<void> _reserveOrder() async {
    final String token = jsonString(_quote ?? const <String, Object?>{}, 'token');
    if (token.isEmpty || _submittingReserve) {
      return;
    }
    setState(() {
      _submittingReserve = true;
      _localError = '';
    });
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
        _submittingReserve = false;
        _uncertainReserve = false;
        _quantities.clear();
        _quote = null;
        _tab = _MealTab.orders;
        _selectedOrderId = jsonBool(res, 'canView') ? orderId : 0;
        _orderDetail = null;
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
      setState(() {
        _submittingReserve = false;
        _uncertainReserve = failure.isUnknownOutcome;
        if (!failure.isUnknownOutcome) {
          _localError = failure.message;
        }
      });
    } catch (_) {
      if (mounted) {
        setState(() {
          _submittingReserve = false;
          _uncertainReserve = true;
        });
      }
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

  Future<void> _confirmReceiptWithPrompt(int orderId) async {
    final bool? confirmed = await showDialog<bool>(
      context: context,
      builder: (BuildContext dlgContext) => AlertDialog(
        title: const Text('确认收餐'),
        content: const Text('确认后将登记本单已收餐。'),
        actions: <Widget>[
          TextButton(onPressed: () => Navigator.of(dlgContext).pop(false), child: const Text('取消')),
          FilledButton(
            onPressed: () => Navigator.of(dlgContext).pop(true),
            child: const Text('确认收餐'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) {
      return;
    }
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.postJson('/meals/orders/$orderId/confirm', const <String, Object?>{}),
      successNotice: '已确认收餐。',
    );
    if (res != null && mounted) {
      await _openOrderDetail(orderId);
      await _loadOrders();
    }
  }

  Future<void> _showProofDialog(
    BuildContext context,
    int? restId,
    Map<String, Object?> dish,
  ) async {
    final int dishId = jsonInt(dish, 'id');
    final String name = jsonString(dish, 'name', '菜品');
    final String proofNote = jsonString(dish, 'proofNote').trim();
    final bool hasProof = jsonBool(dish, 'hasProof');
    await showDialog<void>(
      context: context,
      builder: (BuildContext dlgContext) => AlertDialog(
        title: Text('$name · 食材快照与证明'),
        content: SizedBox(
          width: 400,
          child: SingleChildScrollView(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                if (proofNote.isNotEmpty) ...<Widget>[Text(proofNote), const SizedBox(height: 12)],
                if (restId != null && hasProof)
                  AuthPhotoView(
                    api: widget.app.api,
                    path: '/meals/restaurants/$restId/dishes/$dishId/proof',
                    height: 220,
                  )
                else if (proofNote.isEmpty)
                  const Text('暂无更多食材证明图片。'),
              ],
            ),
          ),
        ),
        actions: <Widget>[
          TextButton(onPressed: () => Navigator.of(dlgContext).pop(), child: const Text('关闭')),
        ],
      ),
    );
  }

  Future<void> _showDishDetailDialog(
    BuildContext context,
    int? restId,
    Map<String, Object?> dish,
  ) async {
    final int dishId = jsonInt(dish, 'id');
    final String name = jsonString(dish, 'name', '菜品详情');
    final String desc = jsonString(dish, 'description').trim();
    final String ingredients = jsonString(dish, 'ingredients').trim();
    final String proofNote = jsonString(dish, 'proofNote').trim();
    final String unavailable = jsonString(dish, 'unavailable').trim();
    final Object? rawRemaining = dish['remaining'];
    final int? remaining = rawRemaining is num ? rawRemaining.toInt() : null;
    final bool hasPhoto = jsonBool(dish, 'hasPhoto');
    final bool hasProof = jsonBool(dish, 'hasProof');
    final List<Map<String, Object?>> options = _dishOptions(dish);
    final String restrictions = _dinerInfo == null
        ? ''
        : jsonString(_dinerInfo!, 'restrictions').trim();

    await showDialog<void>(
      context: context,
      builder: (BuildContext dlgContext) => AlertDialog(
        title: Text(name),
        content: SizedBox(
          width: 420,
          child: SingleChildScrollView(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                if (restId != null && hasPhoto) ...<Widget>[
                  AuthPhotoView(
                    api: widget.app.api,
                    path: '/meals/restaurants/$restId/dishes/$dishId/photo',
                    height: 180,
                  ),
                  const SizedBox(height: 10),
                ],
                if (desc.isNotEmpty) ...<Widget>[Text(desc), const SizedBox(height: 8)],
                if (ingredients.isNotEmpty) _infoPair('主要食材', ingredients),
                if (restrictions.isNotEmpty) _infoPair('就餐人忌口', restrictions),
                if (remaining != null) _infoPair('时段余量', '$remaining 份'),
                if (unavailable.isNotEmpty) _infoPair('供应提示', unavailable),
                if (options.isNotEmpty) ...<Widget>[
                  const Divider(height: 20),
                  Text('规格与价格', style: Theme.of(dlgContext).textTheme.titleSmall),
                  const SizedBox(height: 6),
                  ...options.map((Map<String, Object?> opt) {
                    final String supply = jsonString(opt, 'supply').trim();
                    final String price = jsonString(opt, 'price', '0.00');
                    return Padding(
                      padding: const EdgeInsets.only(bottom: 4),
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: <Widget>[
                          Expanded(child: Text(_optionLabel(opt))),
                          Text('¥$price${supply.isNotEmpty ? ' · $supply' : ''}'),
                        ],
                      ),
                    );
                  }),
                ],
                if (proofNote.isNotEmpty || (restId != null && hasProof)) ...<Widget>[
                  const Divider(height: 20),
                  Text('食材快照与证明', style: Theme.of(dlgContext).textTheme.titleSmall),
                  if (proofNote.isNotEmpty) ...<Widget>[const SizedBox(height: 4), Text(proofNote)],
                  if (restId != null && hasProof) ...<Widget>[
                    const SizedBox(height: 8),
                    AuthPhotoView(
                      api: widget.app.api,
                      path: '/meals/restaurants/$restId/dishes/$dishId/proof',
                      height: 180,
                    ),
                  ],
                ],
              ],
            ),
          ),
        ),
        actions: <Widget>[
          TextButton(onPressed: () => Navigator.of(dlgContext).pop(), child: const Text('关闭')),
        ],
      ),
    );
  }

  Widget _infoPair(String label, String value) {
    if (value.trim().isEmpty) {
      return const SizedBox.shrink();
    }
    return Padding(
      padding: const EdgeInsets.only(bottom: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          SizedBox(width: 82, child: Text(label, style: Theme.of(context).textTheme.bodySmall)),
          Expanded(child: Text(value)),
        ],
      ),
    );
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
    final List<Map<String, Object?>> dishes = asJsonMapList(_menu?['dishes']);
    final List<Map<String, Object?>> slots = asJsonMapList(_menu?['slots']);
    final Map<String, Object?> activeRestaurant = asJsonMap(_menu?['restaurant']);
    final String restaurantAddress = _textOr(activeRestaurant, 'address', '');
    final int? restIdInt = int.tryParse(_restaurantId);

    int totalCount = 0;
    double estimatedTotal = 0;
    final List<String> selectedSummaries = <String>[];
    for (final Map<String, Object?> dish in dishes) {
      final String dishName = jsonString(dish, 'name');
      for (final Map<String, Object?> opt in _dishOptions(dish)) {
        final int optId = jsonInt(opt, 'id');
        final int qty = _quantities[optId] ?? 0;
        if (qty > 0) {
          totalCount += qty;
          final double linePrice = _parsePrice(opt['price']) * qty;
          estimatedTotal += linePrice;
          selectedSummaries.add(
            '$dishName（${_optionLabel(opt)}）× $qty · ¥${linePrice.toStringAsFixed(2)}',
          );
        }
      }
    }

    if (_quote != null) {
      return _buildQuoteView(context, theme);
    }

    if (_tab == _MealTab.orders && _selectedOrderId > 0 && _orderDetail != null) {
      return _buildOrderDetailView(context, theme, palette);
    }

    final bool similarBooking = jsonBool(_menu ?? const <String, Object?>{}, 'similarBooking');
    final List<String> restIds = _restaurants
        .map((Map<String, Object?> r) => jsonString(r, 'id'))
        .toList();
    final List<String> dinerIds = _diners
        .map((Map<String, Object?> d) => jsonString(d, 'id'))
        .toList();
    final List<String> slotIds = slots
        .map((Map<String, Object?> s) => jsonString(s, 'id'))
        .toList();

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
                    _localError = '';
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
          PortalNoticeBanner(message: _localError, isError: true),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_tab == _MealTab.menu) ...<Widget>[
            PlanCard(
              title: '选择餐厅与就餐人',
              description: restaurantAddress.isNotEmpty ? '到店地址：$restaurantAddress' : '',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  if (_restaurants.isEmpty)
                    const Text('本社区暂无开放餐厅。')
                  else
                    DropdownButtonFormField<String>(
                      key: ValueKey<String>('rest-$_restaurantId-${_restaurants.length}'),
                      initialValue: _safeDropdownValue(_restaurantId, restIds),
                      isExpanded: true,
                      decoration: const InputDecoration(labelText: '餐厅'),
                      items: _restaurants
                          .map(
                            (Map<String, Object?> r) => DropdownMenuItem<String>(
                              value: jsonString(r, 'id'),
                              child: Text(jsonString(r, 'name'), overflow: TextOverflow.ellipsis),
                            ),
                          )
                          .toList(),
                      onChanged: (String? val) {
                        if (val != null && val != _restaurantId) {
                          setState(() {
                            _restaurantId = val;
                            _slotId = '';
                            _quantities.clear();
                            _quote = null;
                            _localError = '';
                          });
                          unawaited(_loadMenu());
                        }
                      },
                    ),
                  const SizedBox(height: 10),
                  if (_diners.isEmpty)
                    const Text('暂无可代订的就餐人，请核对家庭档案及授权。')
                  else
                    DropdownButtonFormField<String>(
                      key: ValueKey<String>('diner-$_dinerId-${_diners.length}'),
                      initialValue: _safeDropdownValue(_dinerId, dinerIds),
                      isExpanded: true,
                      decoration: const InputDecoration(labelText: '就餐人'),
                      items: _diners
                          .map(
                            (Map<String, Object?> d) => DropdownMenuItem<String>(
                              value: jsonString(d, 'id'),
                              child: Text(jsonString(d, 'name'), overflow: TextOverflow.ellipsis),
                            ),
                          )
                          .toList(),
                      onChanged: (String? val) {
                        if (val != null && val != _dinerId) {
                          setState(() {
                            _dinerId = val;
                            _localError = '';
                          });
                          unawaited(_loadDiner(val));
                          unawaited(_loadMenu());
                        }
                      },
                    ),
                  if (_dinerInfo != null) ...<Widget>[
                    const SizedBox(height: 8),
                    Text(
                      '偏好：${_textOr(_dinerInfo!, 'preferences', '未填写')} · '
                      '忌口：${_textOr(_dinerInfo!, 'restrictions', '未填写')}',
                      style: theme.textTheme.bodySmall,
                    ),
                  ],
                  const SizedBox(height: 10),
                  if (slots.isEmpty)
                    if (_menu != null) const Text('暂无可订供餐时段。') else const SizedBox.shrink()
                  else
                    DropdownButtonFormField<String>(
                      key: ValueKey<String>('slot-$_restaurantId-$_slotId-${slots.length}'),
                      initialValue: _safeDropdownValue(_slotId, slotIds),
                      isExpanded: true,
                      decoration: const InputDecoration(labelText: '供餐时段'),
                      items: slots
                          .map(
                            (Map<String, Object?> s) => DropdownMenuItem<String>(
                              value: jsonString(s, 'id'),
                              child: Text(
                                '${jsonString(s, 'time')} · '
                                '${jsonString(s, 'timing') == 'IMMEDIATE' ? '供餐中' : '可预约'}',
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          )
                          .toList(),
                      onChanged: (String? val) {
                        if (val != null && val != _slotId) {
                          setState(() {
                            _slotId = val;
                            _quantities.clear();
                            _quote = null;
                            _localError = '';
                          });
                          unawaited(_loadMenu());
                        }
                      },
                    ),
                  if (similarBooking) ...<Widget>[
                    const SizedBox(height: 10),
                    const PortalNoticeBanner(message: '该就餐人在同一餐厅同时段已有可见订单，请核对后再决定是否继续。'),
                  ],
                ],
              ),
            ),
            const SizedBox(height: 12),
            if (_menu != null && dishes.isEmpty && _slotId.isNotEmpty)
              const PlanCard(title: '今日菜单', child: Text('当前供餐时段暂无可订菜品。')),
            ...dishes.map((Map<String, Object?> dish) {
              return _buildDishCard(context, theme, palette, restIdInt, dish);
            }),
            if (dishes.isNotEmpty && _dinerId.isNotEmpty) ...<Widget>[
              const SizedBox(height: 8),
              PlanCard(
                title: '取餐与联系信息',
                description: restaurantAddress.isNotEmpty && _mode == 'DINE_IN'
                    ? '到店地址：$restaurantAddress'
                    : '',
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    if (selectedSummaries.isNotEmpty) ...<Widget>[
                      Container(
                        padding: const EdgeInsets.all(10),
                        decoration: BoxDecoration(
                          color: palette.surfaceSoft,
                          border: Border.all(color: palette.border),
                        ),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Row(
                              children: <Widget>[
                                Expanded(
                                  child: Text(
                                    '已选 $totalCount 份 · 预计 ¥${estimatedTotal.toStringAsFixed(2)}',
                                    style: theme.textTheme.titleSmall,
                                    overflow: TextOverflow.ellipsis,
                                  ),
                                ),
                                TextButton(
                                  onPressed: () => setState(_quantities.clear),
                                  child: const Text('清空已选'),
                                ),
                              ],
                            ),
                            ...selectedSummaries.map(
                              (String line) => Text(line, style: theme.textTheme.bodySmall),
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 10),
                    ],
                    DropdownButtonFormField<String>(
                      initialValue: _mode,
                      isExpanded: true,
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
                      keyboardType: TextInputType.phone,
                      decoration: const InputDecoration(labelText: '联系电话'),
                    ),
                    if (_mode == 'DELIVERY') ...<Widget>[
                      const SizedBox(height: 10),
                      TextField(
                        controller: _addressCtrl,
                        decoration: const InputDecoration(labelText: '本次送餐地址'),
                      ),
                    ],
                    const SizedBox(height: 14),
                    FilledButton(
                      key: const ValueKey<String>('meal-review-btn'),
                      onPressed: totalCount > 0 && !widget.module.saving
                          ? () => unawaited(_reviewOrder())
                          : null,
                      child: Text(
                        totalCount > 0
                            ? '核对订单（已选 $totalCount 份 · ¥${estimatedTotal.toStringAsFixed(2)}）'
                            : '请先选择菜品与份数',
                      ),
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
              final bool canConfirm = jsonBool(row, 'canConfirm');
              final String restName = _textOr(row, 'name', '', altKey: 'restaurantName');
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
                                Text('订单 #$id · $restName', style: theme.textTheme.titleSmall),
                                Text(
                                  '${jsonString(row, 'time')} · ${jsonString(row, 'modeLabel')}',
                                  style: theme.textTheme.bodySmall,
                                ),
                                if (jsonString(row, 'dishes').isNotEmpty)
                                  Text(jsonString(row, 'dishes'), style: theme.textTheme.bodySmall),
                              ],
                            ),
                          ),
                          Column(
                            crossAxisAlignment: CrossAxisAlignment.end,
                            children: <Widget>[
                              PortalStatusPill(
                                label: statusLabel,
                                tone: PortalStatusPill.inferTone(statusLabel),
                              ),
                              if (canConfirm) ...<Widget>[
                                const SizedBox(height: 4),
                                const PortalStatusPill(
                                  label: '可确认收餐',
                                  tone: PortalStatusTone.warning,
                                ),
                              ],
                            ],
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

  Widget _buildDishCard(
    BuildContext context,
    ThemeData theme,
    PortalPalette palette,
    int? restIdInt,
    Map<String, Object?> dish,
  ) {
    final int dishId = jsonInt(dish, 'id');
    final List<Map<String, Object?>> options = _dishOptions(dish);
    final String description = jsonString(dish, 'description').trim();
    final String ingredients = jsonString(dish, 'ingredients').trim();
    final String proofNote = jsonString(dish, 'proofNote').trim();
    final String unavailable = jsonString(dish, 'unavailable').trim();
    final bool hasPhoto = jsonBool(dish, 'hasPhoto');
    final bool hasProof = jsonBool(dish, 'hasProof');
    final bool soldOut = jsonBool(dish, 'soldOut') || unavailable.contains('售罄');
    final Object? rawRemaining = dish['remaining'];
    final int? remaining = rawRemaining is num ? rawRemaining.toInt() : null;
    final int maxQty = remaining != null && remaining > 0 ? remaining.clamp(1, 99) : 99;

    Widget? badge;
    if (soldOut) {
      badge = const PortalStatusPill(label: '已售罄', tone: PortalStatusTone.danger);
    } else if (unavailable.isNotEmpty) {
      badge = const PortalStatusPill(label: '暂不可订', tone: PortalStatusTone.warning);
    } else if (remaining != null) {
      badge = PortalStatusPill(
        label: '余 $remaining 份',
        tone: remaining <= 3 ? PortalStatusTone.warning : PortalStatusTone.neutral,
      );
    }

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
            Row(
              children: <Widget>[
                Expanded(
                  child: InkWell(
                    onTap: () => unawaited(_showDishDetailDialog(context, restIdInt, dish)),
                    child: Text(jsonString(dish, 'name'), style: theme.textTheme.titleSmall),
                  ),
                ),
                ?badge,
              ],
            ),
            if (restIdInt != null && hasPhoto) ...<Widget>[
              const SizedBox(height: 8),
              InkWell(
                onTap: () => unawaited(_showDishDetailDialog(context, restIdInt, dish)),
                child: AuthPhotoView(
                  api: widget.app.api,
                  path: '/meals/restaurants/$restIdInt/dishes/$dishId/photo',
                  height: 150,
                ),
              ),
            ],
            if (description.isNotEmpty) ...<Widget>[
              const SizedBox(height: 6),
              Text(description, style: theme.textTheme.bodySmall),
            ],
            if (ingredients.isNotEmpty) ...<Widget>[
              const SizedBox(height: 4),
              Text('主要食材：$ingredients', style: theme.textTheme.bodySmall),
            ],
            if (!soldOut && unavailable.isNotEmpty) ...<Widget>[
              const SizedBox(height: 4),
              Text(
                unavailable,
                style: theme.textTheme.bodySmall?.copyWith(color: palette.errorBorder),
              ),
            ],
            const SizedBox(height: 8),
            Wrap(
              spacing: 8,
              runSpacing: 6,
              children: <Widget>[
                OutlinedButton.icon(
                  onPressed: () => unawaited(_showDishDetailDialog(context, restIdInt, dish)),
                  style: OutlinedButton.styleFrom(
                    minimumSize: const Size(0, 34),
                    padding: const EdgeInsets.symmetric(horizontal: 10),
                  ),
                  icon: const Icon(Icons.info_outline, size: 15),
                  label: const Text('菜品详情'),
                ),
                if (hasProof || proofNote.isNotEmpty)
                  OutlinedButton.icon(
                    onPressed: () => unawaited(_showProofDialog(context, restIdInt, dish)),
                    style: OutlinedButton.styleFrom(
                      minimumSize: const Size(0, 34),
                      padding: const EdgeInsets.symmetric(horizontal: 10),
                    ),
                    icon: const Icon(Icons.verified_outlined, size: 15),
                    label: const Text('食材快照与证明'),
                  ),
              ],
            ),
            if (options.isEmpty) ...<Widget>[
              const SizedBox(height: 8),
              Text('暂无可订规格', style: theme.textTheme.bodySmall),
            ] else ...<Widget>[
              const Divider(height: 18),
              ...options.map((Map<String, Object?> opt) {
                final int optId = jsonInt(opt, 'id');
                final int qty = _quantities[optId] ?? 0;
                final bool optAvailable = jsonBool(opt, 'available', true);
                final bool canBook = !soldOut && unavailable.isEmpty && optAvailable;
                final String supply = jsonString(opt, 'supply').trim();
                final String priceStr = jsonString(opt, 'price', '0.00');
                final double unitPrice = _parsePrice(opt['price']);
                return Padding(
                  padding: const EdgeInsets.only(bottom: 6),
                  child: Row(
                    children: <Widget>[
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Text('${_optionLabel(opt)} · ¥$priceStr'),
                            if (!canBook && supply.isNotEmpty)
                              Text(
                                supply,
                                style: theme.textTheme.bodySmall?.copyWith(color: palette.muted),
                              )
                            else if (qty > 0)
                              Text(
                                '小计 ¥${(unitPrice * qty).toStringAsFixed(2)}',
                                style: theme.textTheme.bodySmall?.copyWith(color: palette.accent),
                              ),
                          ],
                        ),
                      ),
                      DecoratedBox(
                        decoration: BoxDecoration(border: Border.all(color: palette.border)),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: <Widget>[
                            IconButton(
                              tooltip: '减少份数',
                              onPressed: qty > 0 && !widget.module.saving
                                  ? () => setState(() => _quantities[optId] = qty - 1)
                                  : null,
                              constraints: const BoxConstraints(minWidth: 36, minHeight: 36),
                              padding: EdgeInsets.zero,
                              icon: const Icon(Icons.remove, size: 16),
                            ),
                            Padding(
                              padding: const EdgeInsets.symmetric(horizontal: 10),
                              child: Text('$qty', style: theme.textTheme.titleSmall),
                            ),
                            IconButton(
                              tooltip: '增加份数',
                              onPressed: canBook && qty < maxQty && !widget.module.saving
                                  ? () => setState(() => _quantities[optId] = qty + 1)
                                  : null,
                              constraints: const BoxConstraints(minWidth: 36, minHeight: 36),
                              padding: EdgeInsets.zero,
                              icon: const Icon(Icons.add, size: 16),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                );
              }),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildQuoteView(BuildContext context, ThemeData theme) {
    final Map<String, Object?> quote = _quote!;
    final List<Map<String, Object?>> lines = asJsonMapList(quote['lines'] ?? quote['items']);
    final bool similarBooking = jsonBool(quote, 'similarBooking');
    final String restName = _textOr(quote, 'restaurant', '', altKey: 'restaurantName');
    final String dinerName = _textOr(quote, 'diner', '', altKey: 'dinerName');
    final String modeLabel = _textOr(quote, 'modeLabel', _mode == 'DELIVERY' ? '送餐到家' : '到店取餐');
    final String timingLabel = _textOr(quote, 'timingLabel', '');
    final String address = _textOr(quote, 'address', _addressCtrl.text.trim());
    final String contact = _textOr(quote, 'contact', _contactCtrl.text.trim());
    final String phone = _textOr(quote, 'phone', _phoneCtrl.text.trim());
    final String total = jsonString(quote, 'total', '0.00');

    return ListView(
      padding: const EdgeInsets.all(20),
      children: <Widget>[
        Row(
          children: <Widget>[
            OutlinedButton.icon(
              onPressed: _submittingReserve ? null : () => setState(() => _quote = null),
              icon: const Icon(Icons.arrow_back, size: 17),
              label: const Text('返回菜单修改'),
            ),
            if (_uncertainReserve) ...<Widget>[
              const SizedBox(width: 8),
              TextButton(
                onPressed: () {
                  setState(() {
                    _quote = null;
                    _tab = _MealTab.orders;
                  });
                  unawaited(_loadOrders());
                },
                child: const Text('查看我的订单'),
              ),
            ],
          ],
        ),
        const SizedBox(height: 12),
        PortalNoticeBanner(message: _localError, isError: true),
        if (_uncertainReserve)
          const Padding(
            padding: EdgeInsets.only(bottom: 10),
            child: PortalNoticeBanner(message: '提交结果未确认，可点击「查看我的订单」核对或使用本次核对重试提交。', isError: true),
          ),
        if (similarBooking)
          const Padding(
            padding: EdgeInsets.only(bottom: 10),
            child: PortalNoticeBanner(message: '该就餐人在同一餐厅同时段已有订单，请核对后确认是否继续。'),
          ),
        PlanCard(
          title: '核对助餐订单',
          description: '$restName · ${jsonString(quote, 'time')}',
          badge: PortalStatusPill(label: '¥$total'),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              _infoPair('餐厅', restName),
              _infoPair('就餐人', dinerName),
              _infoPair('饮食偏好', _textOr(quote, 'preferences', '未填写')),
              _infoPair('饮食忌口', _textOr(quote, 'restrictions', '未填写')),
              _infoPair('取餐方式', modeLabel),
              if (timingLabel.isNotEmpty) _infoPair('预约类型', timingLabel),
              _infoPair('地址', address),
              _infoPair('联系人', '$contact${phone.isNotEmpty ? ' · $phone' : ''}'),
              const Divider(height: 22),
              Text('菜品明细', style: theme.textTheme.titleSmall),
              const SizedBox(height: 8),
              ...lines.map((Map<String, Object?> line) {
                final String dishName = _textOr(line, 'dishName', '', altKey: 'name');
                final String spec = <String>[
                  if (jsonString(line, 'portion').trim().isNotEmpty) jsonString(line, 'portion'),
                  if (jsonString(line, 'texture').trim().isNotEmpty) jsonString(line, 'texture'),
                ].join(' · ');
                final int qty = jsonInt(line, 'quantity', 1);
                final String unitPrice = jsonString(line, 'unitPrice');
                final String lineTotal = _textOr(line, 'total', '', altKey: 'subtotal');
                final String ingredients = jsonString(line, 'ingredients').trim();
                return Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: <Widget>[
                          Expanded(
                            child: Text('$dishName × $qty', style: theme.textTheme.titleSmall),
                          ),
                          Text('¥$lineTotal', style: theme.textTheme.titleSmall),
                        ],
                      ),
                      if (spec.isNotEmpty || unitPrice.isNotEmpty)
                        Text(
                          '${spec.isNotEmpty ? '$spec · ' : ''}$qty 份${unitPrice.isNotEmpty ? ' × ¥$unitPrice' : ''}',
                          style: theme.textTheme.bodySmall,
                        ),
                      if (ingredients.isNotEmpty)
                        Text('主要食材：$ingredients', style: theme.textTheme.bodySmall),
                    ],
                  ),
                );
              }),
              const Divider(height: 22),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  Text('订单合计', style: theme.textTheme.titleSmall),
                  Text('¥$total', style: theme.textTheme.titleLarge),
                ],
              ),
              const SizedBox(height: 14),
              FilledButton(
                key: const ValueKey<String>('meal-reserve-btn'),
                onPressed: _submittingReserve ? null : () => unawaited(_reserveOrder()),
                child: Text(_uncertainReserve ? '使用本次核对重试提交' : '确认提交订单'),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildOrderDetailView(BuildContext context, ThemeData theme, PortalPalette palette) {
    final Map<String, Object?> order = _orderDetail!;
    final bool canConfirm = jsonBool(order, 'canConfirm');
    final String restName = _textOr(order, 'restaurant', '', altKey: 'restaurantName');
    final String dinerName = _textOr(order, 'diner', '', altKey: 'dinerName');
    final String statusLabel = jsonString(order, 'statusLabel');
    final String contact = _textOr(order, 'contact', '', altKey: 'contactName');
    final String phone = _textOr(order, 'phone', '', altKey: 'contactPhone');
    final String address = _textOr(order, 'address', '', altKey: 'deliveryAddress');
    final String timingLabel = _textOr(order, 'timingLabel', '');
    final String total = jsonString(order, 'total', '0.00');
    final List<Map<String, Object?>> lines = asJsonMapList(order['lines']);
    final List<Map<String, Object?>> events = asJsonMapList(order['events']);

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
          title: '助餐订单 #$_selectedOrderId · $restName',
          description: '${jsonString(order, 'time')} · ${jsonString(order, 'modeLabel')}',
          badge: PortalStatusPill(
            label: statusLabel,
            tone: PortalStatusPill.inferTone(statusLabel),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              _infoPair('就餐人', dinerName),
              _infoPair('饮食偏好', _textOr(order, 'preferences', '未填写')),
              _infoPair('饮食忌口', _textOr(order, 'restrictions', '未填写')),
              if (timingLabel.isNotEmpty) _infoPair('预约类型', timingLabel),
              if (address.isNotEmpty) _infoPair('地址', address),
              if (contact.isNotEmpty || phone.isNotEmpty)
                _infoPair('联系人', '$contact${phone.isNotEmpty ? ' · $phone' : ''}'),
              if (canConfirm) ...<Widget>[
                const SizedBox(height: 12),
                FilledButton(
                  key: const ValueKey<String>('meal-confirm-btn'),
                  onPressed: widget.module.saving
                      ? null
                      : () => unawaited(_confirmReceiptWithPrompt(_selectedOrderId)),
                  child: const Text('确认收餐'),
                ),
              ],
            ],
          ),
        ),
        if (lines.isNotEmpty) ...<Widget>[
          const SizedBox(height: 12),
          PlanCard(
            title: '菜品明细',
            badge: PortalStatusPill(label: '¥$total'),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: <Widget>[
                ...lines.map((Map<String, Object?> line) {
                  final String dishName = _textOr(line, 'dishName', '', altKey: 'name');
                  final String spec = <String>[
                    if (jsonString(line, 'portion').trim().isNotEmpty) jsonString(line, 'portion'),
                    if (jsonString(line, 'texture').trim().isNotEmpty) jsonString(line, 'texture'),
                  ].join(' · ');
                  final int qty = jsonInt(line, 'quantity', 1);
                  final String unitPrice = jsonString(line, 'unitPrice');
                  final String lineTotal = _textOr(line, 'total', '', altKey: 'subtotal');
                  final String ingredients = jsonString(line, 'ingredients').trim();
                  return Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Row(
                          mainAxisAlignment: MainAxisAlignment.spaceBetween,
                          children: <Widget>[
                            Expanded(child: Text(dishName, style: theme.textTheme.titleSmall)),
                            Text('¥$lineTotal', style: theme.textTheme.titleSmall),
                          ],
                        ),
                        Text(
                          '${spec.isNotEmpty ? '$spec · ' : ''}$qty 份${unitPrice.isNotEmpty ? ' × ¥$unitPrice' : ''}',
                          style: theme.textTheme.bodySmall,
                        ),
                        if (ingredients.isNotEmpty)
                          Text('主要食材：$ingredients', style: theme.textTheme.bodySmall),
                      ],
                    ),
                  );
                }),
                const Divider(height: 16),
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: <Widget>[
                    Text('合计金额', style: theme.textTheme.titleSmall),
                    Text('¥$total', style: theme.textTheme.titleMedium),
                  ],
                ),
              ],
            ),
          ),
        ],
        if (events.isNotEmpty) ...<Widget>[
          const SizedBox(height: 12),
          PlanCard(
            title: '办理进度',
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: events.map((Map<String, Object?> event) {
                final String occurredRaw = jsonString(event, 'occurredAt').replaceAll('T', ' ');
                final String occurred = occurredRaw.length > 16
                    ? occurredRaw.substring(0, 16)
                    : occurredRaw;
                final String operatorName = jsonString(event, 'operator').trim();
                final String note = jsonString(event, 'note').trim();
                return Container(
                  margin: const EdgeInsets.only(bottom: 8),
                  padding: const EdgeInsets.all(10),
                  decoration: BoxDecoration(
                    color: palette.surfaceSoft,
                    border: Border.all(color: palette.border),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Row(
                        mainAxisAlignment: MainAxisAlignment.spaceBetween,
                        children: <Widget>[
                          Text(jsonString(event, 'statusLabel'), style: theme.textTheme.titleSmall),
                          Text(occurred, style: theme.textTheme.bodySmall),
                        ],
                      ),
                      if (operatorName.isNotEmpty)
                        Text(operatorName, style: theme.textTheme.bodySmall),
                      if (note.isNotEmpty) Text(note, style: theme.textTheme.bodySmall),
                    ],
                  ),
                );
              }).toList(),
            ),
          ),
        ],
      ],
    );
  }
}
