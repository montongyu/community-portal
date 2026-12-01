import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';

/// Monthly family calendar with schedule grid, business deep navigation, and personal memo CRUD.
class CalendarScreen extends StatefulWidget {
  /// Creates a [CalendarScreen].
  const CalendarScreen({required this.app, required this.module, super.key});

  /// Root application controller.
  final AppController app;

  /// Shared module controller.
  final ModuleController module;

  @override
  State<CalendarScreen> createState() => _CalendarScreenState();
}

class _CalendarScreenState extends State<CalendarScreen> {
  final TextEditingController _memoTitleCtrl = TextEditingController();
  final TextEditingController _memoBodyCtrl = TextEditingController();

  String _month = '';
  String _selectedDate = '';
  String _category = '';
  Map<String, Object?>? _view;
  int? _editingMemoId;
  bool _memoSheetOpen = false;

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
    _memoTitleCtrl.dispose();
    _memoBodyCtrl.dispose();
    super.dispose();
  }

  Future<void> _load({String? month, String? date}) async {
    final List<String> params = <String>[];
    final String m = month ?? _month;
    final String d = date ?? _selectedDate;
    if (m.isNotEmpty) {
      params.add('month=$m');
    }
    if (d.isNotEmpty) {
      params.add('date=$d');
    }
    if (_category.isNotEmpty) {
      params.add('category=$_category');
    }
    final String query = params.isEmpty ? '/calendar' : '/calendar?${params.join('&')}';
    final Map<String, Object?>? data = await widget.module.runRead(
      () => widget.app.api.getJson(query),
    );
    if (!mounted || data == null) {
      return;
    }
    setState(() {
      _view = data;
      _month = jsonString(data, 'month');
      _selectedDate = jsonString(data, 'date');
    });
  }

  void _shiftMonth(int delta) {
    final List<String> parts = _month.split('-');
    if (parts.length != 2) {
      return;
    }
    final int? y = int.tryParse(parts[0]);
    final int? m = int.tryParse(parts[1]);
    if (y == null || m == null) {
      return;
    }
    final DateTime shifted = DateTime(y, m + delta);
    final String nextMonth = '${shifted.year}-${shifted.month.toString().padLeft(2, '0')}';
    unawaited(_load(month: nextMonth, date: '$nextMonth-01'));
  }

  Future<void> _saveMemo() async {
    final String title = _memoTitleCtrl.text.trim();
    if (title.isEmpty || _selectedDate.isEmpty) {
      return;
    }
    final Map<String, Object?> payload = <String, Object?>{
      'date': _selectedDate,
      'title': title,
      'body': _memoBodyCtrl.text.trim(),
    };
    final int? memoId = _editingMemoId;
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => memoId == null
          ? widget.app.api.postJson('/calendar/memos', payload)
          : widget.app.api.putJson('/calendar/memos/$memoId', payload),
      successNotice: '家庭备忘录已保存。',
    );
    if (res != null && mounted) {
      _memoTitleCtrl.clear();
      _memoBodyCtrl.clear();
      setState(() {
        _editingMemoId = null;
        _memoSheetOpen = false;
      });
      await _load();
    }
  }

  Future<void> _deleteMemo(int memoId) async {
    final Map<String, Object?>? res = await widget.module.runWrite(
      () => widget.app.api.deleteJson('/calendar/memos/$memoId'),
      successNotice: '备忘录已删除。',
    );
    if (res != null && mounted) {
      _memoTitleCtrl.clear();
      _memoBodyCtrl.clear();
      setState(() {
        _editingMemoId = null;
        _memoSheetOpen = false;
      });
      await _load();
    }
  }

  Future<void> _openItem(Map<String, Object?> row) async {
    final Map<String, Object?> dest = asJsonMap(row['destination']);
    final String cat = jsonString(dest, 'category', jsonString(row, 'category'));
    final int id = jsonInt(dest, 'id', jsonInt(row, 'id'));
    switch (cat) {
      case 'MEAL':
        widget.app.selectSection(PortalSection.meals);
      case 'PET':
        widget.app.selectSection(PortalSection.pets);
      case 'REPAIR':
        widget.app.selectSection(PortalSection.repairs);
      case 'BILL':
        widget.app.selectSection(PortalSection.bills);
      case 'MEMO':
        if (id > 0) {
          final Map<String, Object?>? rec = await widget.module.runRead(
            () => widget.app.api.getJson('/calendar/memos/$id'),
          );
          if (mounted && rec != null) {
            _memoTitleCtrl.text = jsonString(rec, 'title');
            _memoBodyCtrl.text = jsonString(rec, 'body');
            setState(() {
              _editingMemoId = id;
              _memoSheetOpen = true;
            });
          }
        }
    }
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);
    final List<Map<String, Object?>> days = asJsonMapList(_view?['days']);
    final List<Map<String, Object?>> items = asJsonMapList(_view?['entries'] ?? _view?['items']);

    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                child: Text(
                  _month.isEmpty ? '家庭日历' : '$_month 家庭日历',
                  style: theme.textTheme.headlineSmall,
                ),
              ),
              IconButton(
                tooltip: '上个月',
                onPressed: () => _shiftMonth(-1),
                icon: const Icon(Icons.chevron_left),
              ),
              IconButton(
                tooltip: '下个月',
                onPressed: () => _shiftMonth(1),
                icon: const Icon(Icons.chevron_right),
              ),
              FilledButton(
                onPressed: () {
                  _memoTitleCtrl.clear();
                  _memoBodyCtrl.clear();
                  setState(() {
                    _editingMemoId = null;
                    _memoSheetOpen = !_memoSheetOpen;
                  });
                },
                child: Text(_memoSheetOpen ? '收起备忘' : '＋ 新增备忘'),
              ),
            ],
          ),
          const SizedBox(height: 10),
          PortalNoticeBanner(message: widget.module.error, isError: true),
          PortalNoticeBanner(message: widget.module.notice),
          if (_memoSheetOpen) ...<Widget>[
            PlanCard(
              title: _editingMemoId == null ? '新增备忘录（$_selectedDate）' : '编辑备忘录 #$_editingMemoId',
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: <Widget>[
                  TextField(
                    controller: _memoTitleCtrl,
                    decoration: const InputDecoration(labelText: '标题'),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: _memoBodyCtrl,
                    maxLines: 3,
                    decoration: const InputDecoration(labelText: '内容说明'),
                  ),
                  const SizedBox(height: 10),
                  Row(
                    children: <Widget>[
                      FilledButton(
                        onPressed: widget.module.saving ? null : () => unawaited(_saveMemo()),
                        child: const Text('保存备忘'),
                      ),
                      if (_editingMemoId != null) ...<Widget>[
                        const SizedBox(width: 8),
                        OutlinedButton(
                          onPressed: widget.module.saving
                              ? null
                              : () => unawaited(_deleteMemo(_editingMemoId!)),
                          child: const Text('删除备忘'),
                        ),
                      ],
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(height: 12),
          ],
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: Row(
              children:
                  const <(String, String)>[
                    ('', '全部'),
                    ('MEAL', '助餐'),
                    ('PET', '照护'),
                    ('REPAIR', '报修'),
                    ('BILL', '账单'),
                    ('MEMO', '备忘录'),
                  ].map(((String, String) entry) {
                    final bool selected = _category == entry.$1;
                    return Padding(
                      padding: const EdgeInsets.only(right: 6),
                      child: FilterChip(
                        label: Text(entry.$2),
                        selected: selected,
                        onSelected: (_) {
                          setState(() => _category = entry.$1);
                          unawaited(_load());
                        },
                      ),
                    );
                  }).toList(),
            ),
          ),
          const SizedBox(height: 10),
          if (days.isNotEmpty) ...<Widget>[
            GridView.builder(
              shrinkWrap: true,
              physics: const NeverScrollableScrollPhysics(),
              gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: 7,
                mainAxisSpacing: 4,
                crossAxisSpacing: 4,
                childAspectRatio: 1.15,
              ),
              itemCount: days.length,
              itemBuilder: (BuildContext context, int index) {
                final Map<String, Object?> day = days[index];
                final String date = jsonString(day, 'date');
                final int count = jsonInt(day, 'count');
                final bool active = date == _selectedDate;
                final String label = date.length >= 10 ? date.substring(8, 10) : date;
                return InkWell(
                  onTap: () => unawaited(_load(date: date)),
                  child: Container(
                    decoration: BoxDecoration(
                      color: active ? palette.accent : palette.surface,
                      border: Border.all(color: active ? palette.accent : palette.border),
                    ),
                    alignment: Alignment.center,
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: <Widget>[
                        Text(
                          label,
                          style: theme.textTheme.labelMedium?.copyWith(
                            color: active ? palette.onAccent : palette.ink,
                          ),
                        ),
                        if (count > 0)
                          Text(
                            '$count 项',
                            style: theme.textTheme.labelSmall?.copyWith(
                              color: active ? palette.onAccent : palette.muted,
                              fontSize: 10,
                            ),
                          ),
                      ],
                    ),
                  ),
                );
              },
            ),
            const SizedBox(height: 12),
          ],
          PlanCard(
            title: '$_selectedDate 当日安排',
            badge: PortalStatusPill(label: '${items.length} 项'),
            child: items.isEmpty
                ? const Text('当日暂无日历安排。')
                : Column(
                    children: items.map((Map<String, Object?> row) {
                      return ListTile(
                        dense: true,
                        contentPadding: EdgeInsets.zero,
                        title: Text(jsonString(row, 'title')),
                        subtitle: Text(
                          '${jsonString(row, 'categoryLabel')} · ${jsonString(row, 'time')}',
                        ),
                        trailing: PortalStatusPill(
                          label: jsonString(row, 'statusLabel', '查看'),
                          tone: PortalStatusPill.inferTone(jsonString(row, 'statusLabel')),
                        ),
                        onTap: () => unawaited(_openItem(row)),
                      );
                    }).toList(),
                  ),
          ),
        ],
      ),
    );
  }
}
