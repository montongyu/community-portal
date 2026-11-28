import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../models/portal_models.dart';
import '../../state/app_controller.dart';
import '../../state/module_controller.dart';
import '../theme/portal_theme.dart';
import '../widgets/plan_card.dart';
import '../widgets/portal_motion.dart';

/// Monthly family calendar with server-synced month navigation, weekday grid, agenda switcher, and memo CRUD.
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
  bool _monthForward = true;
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

  Future<void> _load({String? month, String? date, bool forward = true}) async {
    final List<String> params = <String>[];
    final String m = month ?? _month;
    final String d = date ?? _selectedDate;
    if (m.isNotEmpty) {
      params.add('month=${Uri.encodeQueryComponent(m)}');
    }
    if (d.isNotEmpty) {
      params.add('date=${Uri.encodeQueryComponent(d)}');
    }
    if (_category.isNotEmpty) {
      params.add('category=${Uri.encodeQueryComponent(_category)}');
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
      _monthForward = forward;
      _month = jsonString(data, 'month', m);
      final String returnedDate = jsonString(data, 'date');
      if (returnedDate.isNotEmpty) {
        _selectedDate = returnedDate;
      } else {
        final List<Map<String, Object?>> days = asJsonMapList(data['days']);
        final Map<String, Object?> firstInMonth = days.firstWhere(
          (Map<String, Object?> day) => day['inMonth'] != false,
          orElse: () => days.isNotEmpty ? days.first : const <String, Object?>{},
        );
        final String fallbackDate = jsonString(firstInMonth, 'date');
        if (fallbackDate.isNotEmpty) {
          _selectedDate = fallbackDate;
        }
      }
    });
  }

  String _computeAdjacentMonth(int delta) {
    final String base = _month.isNotEmpty
        ? _month
        : DateTime.now().toIso8601String().substring(0, 7);
    final List<String> parts = base.split('-');
    if (parts.length == 2) {
      final int? y = int.tryParse(parts[0]);
      final int? m = int.tryParse(parts[1]);
      if (y != null && m != null) {
        final DateTime shifted = DateTime(y, m + delta);
        return '${shifted.year}-${shifted.month.toString().padLeft(2, '0')}';
      }
    }
    return '';
  }

  void _goPreviousMonth() {
    final String prev = jsonString(_view ?? const <String, Object?>{}, 'previous');
    final String target = prev.isNotEmpty ? prev : _computeAdjacentMonth(-1);
    if (target.isNotEmpty) {
      unawaited(_load(month: target, date: '', forward: false));
    }
  }

  void _goNextMonth() {
    final String next = jsonString(_view ?? const <String, Object?>{}, 'next');
    final String target = next.isNotEmpty ? next : _computeAdjacentMonth(1);
    if (target.isNotEmpty) {
      unawaited(_load(month: target, date: ''));
    }
  }

  void _goCurrentMonth() {
    final String today = jsonString(_view ?? const <String, Object?>{}, 'today');
    final String month = today.length >= 7
        ? today.substring(0, 7)
        : DateTime.now().toIso8601String().substring(0, 7);
    unawaited(_load(month: month, date: today, forward: month.compareTo(_month) >= 0));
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

  List<Map<String, Object?>> _extractDayAgenda(List<Map<String, Object?>> days) {
    for (final Map<String, Object?> day in days) {
      if (jsonString(day, 'date') == _selectedDate) {
        final List<Map<String, Object?>> nested = asJsonMapList(day['entries']);
        if (nested.isNotEmpty) {
          return nested;
        }
      }
    }
    return asJsonMapList(_view?['entries'] ?? _view?['items']);
  }

  String _formatMonthHeading() {
    if (_month.isEmpty) {
      return '家庭日历';
    }
    final List<String> parts = _month.split('-');
    if (parts.length == 2) {
      final int? m = int.tryParse(parts[1]);
      if (m != null) {
        return '${parts[0]} 年 $m 月';
      }
    }
    return '$_month 家庭日历';
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final PortalPalette palette = portalPaletteOf(context);
    final List<Map<String, Object?>> days = asJsonMapList(_view?['days']);
    final List<Map<String, Object?>> categories = asJsonMapList(_view?['categories']);
    final List<Map<String, Object?>> agenda = _extractDayAgenda(days);
    final String today = jsonString(_view ?? const <String, Object?>{}, 'today');
    final int monthCount = jsonInt(_view ?? const <String, Object?>{}, 'count');

    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(_formatMonthHeading(), style: theme.textTheme.headlineSmall),
                    if (_view != null)
                      Text('本月共 $monthCount 项安排', style: theme.textTheme.bodySmall),
                  ],
                ),
              ),
              FilledButton(
                onPressed: _selectedDate.isEmpty
                    ? null
                    : () {
                        _memoTitleCtrl.clear();
                        _memoBodyCtrl.clear();
                        setState(() {
                          _editingMemoId = null;
                          _memoSheetOpen = !_memoSheetOpen;
                        });
                      },
                child: Text(_memoSheetOpen ? '收起备忘' : '＋ 备忘录'),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
            decoration: BoxDecoration(
              color: palette.surface,
              border: Border.all(color: palette.border),
            ),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                OutlinedButton(
                  onPressed: widget.module.loading ? null : _goPreviousMonth,
                  child: const Text('‹ 上月'),
                ),
                TextButton(
                  onPressed: widget.module.loading ? null : _goCurrentMonth,
                  child: const Text('回到本月'),
                ),
                OutlinedButton(
                  onPressed: widget.module.loading ? null : _goNextMonth,
                  child: const Text('下月 ›'),
                ),
              ],
            ),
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
                      PortalActionButton(
                        label: '保存备忘',
                        loading: widget.module.saving,
                        onPressed: () => unawaited(_saveMemo()),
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
                  (categories.isNotEmpty
                          ? <(String, String)>[
                              ('', '全部'),
                              ...categories.map(
                                (Map<String, Object?> c) =>
                                    (jsonString(c, 'id'), jsonString(c, 'label')),
                              ),
                            ]
                          : const <(String, String)>[
                              ('', '全部'),
                              ('MEAL', '助餐'),
                              ('PET', '照护'),
                              ('REPAIR', '报修'),
                              ('BILL', '账单'),
                              ('MEMO', '备忘录'),
                            ])
                      .map(((String, String) entry) {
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
                      })
                      .toList(),
            ),
          ),
          const SizedBox(height: 10),
          if (days.isNotEmpty) ...<Widget>[
            Row(
              children: const <String>['一', '二', '三', '四', '五', '六', '日']
                  .map(
                    (String d) => Expanded(
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 4),
                        child: Center(child: Text('周$d', style: theme.textTheme.labelMedium)),
                      ),
                    ),
                  )
                  .toList(),
            ),
            PortalPageSwitcher(
              forward: _monthForward,
              child: GridView.builder(
                key: ValueKey<String>('grid-$_month'),
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: 7,
                  mainAxisSpacing: 4,
                  crossAxisSpacing: 4,
                  childAspectRatio: 1.08,
                ),
                itemCount: days.length,
                itemBuilder: (BuildContext context, int index) {
                  final Map<String, Object?> day = days[index];
                  final bool inMonth = day['inMonth'] != false;
                  if (!inMonth) {
                    return const SizedBox.shrink();
                  }
                  final String date = jsonString(day, 'date');
                  final List<Map<String, Object?>> nested = asJsonMapList(day['entries']);
                  final int count = nested.isNotEmpty ? nested.length : jsonInt(day, 'count');
                  final bool active = date == _selectedDate;
                  final bool isToday = today.isNotEmpty && date == today;
                  final String label = date.length >= 10
                      ? '${int.tryParse(date.substring(8, 10)) ?? date.substring(8, 10)}'
                      : date;
                  return InkWell(
                    onTap: () => setState(() => _selectedDate = date),
                    child: AnimatedContainer(
                      duration: const Duration(milliseconds: 160),
                      curve: Curves.easeOutCubic,
                      decoration: BoxDecoration(
                        color: active ? palette.accent : palette.surface,
                        border: Border.all(
                          color: (active || isToday) ? palette.accent : palette.border,
                          width: isToday && !active ? 1.5 : 1,
                        ),
                      ),
                      alignment: Alignment.center,
                      child: Column(
                        mainAxisAlignment: MainAxisAlignment.center,
                        children: <Widget>[
                          Text(
                            label,
                            style: theme.textTheme.labelMedium?.copyWith(
                              color: active ? palette.onAccent : palette.ink,
                              fontWeight: (active || isToday) ? FontWeight.w700 : FontWeight.w500,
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
            ),
            const SizedBox(height: 12),
          ],
          PortalFadeSwitcher(
            child: PlanCard(
              key: ValueKey<String>('agenda-$_month-$_selectedDate'),
              title: '$_selectedDate 当日安排',
              badge: PortalStatusPill(label: '${agenda.length} 项'),
              child: agenda.isEmpty
                  ? const Text('当日暂无符合条件的事项。')
                  : Column(
                      children: agenda.map((Map<String, Object?> row) {
                        final Map<String, Object?> subject = asJsonMap(row['subject']);
                        final String subjectLabel = jsonString(subject, 'label');
                        final String timeLabel = jsonString(
                          row,
                          'timeLabel',
                          jsonString(row, 'time'),
                        );
                        final String status = jsonString(
                          row,
                          'statusLabel',
                          jsonString(row, 'status', '查看'),
                        );
                        return PortalPressable(
                          onTap: () => unawaited(_openItem(row)),
                          padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 4),
                          border: Border(bottom: BorderSide(color: palette.border)),
                          child: Row(
                            children: <Widget>[
                              Expanded(
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: <Widget>[
                                    Text(
                                      jsonString(row, 'title'),
                                      style: theme.textTheme.titleSmall,
                                    ),
                                    Text(
                                      <String>[
                                        if (jsonString(row, 'categoryLabel').isNotEmpty)
                                          jsonString(row, 'categoryLabel'),
                                        if (timeLabel.isNotEmpty) timeLabel,
                                        if (subjectLabel.isNotEmpty) subjectLabel,
                                      ].join(' · '),
                                      style: theme.textTheme.bodySmall,
                                    ),
                                    if (jsonString(row, 'nextStep').isNotEmpty)
                                      Text(
                                        jsonString(row, 'nextStep'),
                                        style: theme.textTheme.bodySmall,
                                      ),
                                  ],
                                ),
                              ),
                              PortalStatusPill(
                                label: status,
                                tone: PortalStatusPill.inferTone(status),
                              ),
                            ],
                          ),
                        );
                      }).toList(),
                    ),
            ),
          ),
        ],
      ),
    );
  }
}
