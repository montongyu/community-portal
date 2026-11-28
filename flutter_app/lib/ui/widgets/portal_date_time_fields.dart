import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../theme/portal_theme.dart';

/// Parses an ISO date prefix (`YYYY-MM-DD`) cleanly, returning `null` if invalid.
DateTime? _parseIsoDate(String raw) {
  final Match? match = RegExp(r'^(\d{4})-(\d{2})-(\d{2})').firstMatch(raw.trim());
  if (match == null) {
    return null;
  }
  final int? y = int.tryParse(match.group(1)!);
  final int? m = int.tryParse(match.group(2)!);
  final int? d = int.tryParse(match.group(3)!);
  if (y == null || m == null || d == null || m < 1 || m > 12 || d < 1 || d > 31) {
    return null;
  }
  return DateTime(y, m, d);
}

/// Formats a [DateTime] into `YYYY-MM-DD`.
String _formatIsoDate(DateTime date) {
  final String y = date.year.toString().padLeft(4, '0');
  final String m = date.month.toString().padLeft(2, '0');
  final String d = date.day.toString().padLeft(2, '0');
  return '$y-$m-$d';
}

/// Normalizes a time expression (`HH:mm` or `HH:mm:ss`) to `HH:mm`, returning empty when invalid.
String _normalizeHm(String raw) {
  final Match? match = RegExp(r'^(\d{1,2}):(\d{2})').firstMatch(raw.trim());
  if (match == null) {
    return '';
  }
  final int? h = int.tryParse(match.group(1)!);
  final int? m = int.tryParse(match.group(2)!);
  if (h == null || m == null || h < 0 || h > 23 || m < 0 || m > 59) {
    return '';
  }
  return '${h.toString().padLeft(2, '0')}:${m.toString().padLeft(2, '0')}';
}

/// Generates sorted `HH:mm` choices, preserving [extraTime] when custom.
List<String> _buildTimeChoices({
  int stepMinutes = 30,
  int startHour = 0,
  int endHour = 23,
  String extraTime = '',
}) {
  final Set<String> items = <String>{};
  for (int h = startHour; h <= endHour; h++) {
    for (int m = 0; m < 60; m += stepMinutes) {
      items.add('${h.toString().padLeft(2, '0')}:${m.toString().padLeft(2, '0')}');
    }
  }
  final String normalized = _normalizeHm(extraTime);
  if (normalized.isNotEmpty) {
    items.add(normalized);
  }
  final List<String> sorted = items.toList()..sort();
  return sorted;
}

/// Interactive calendar date picker field storing `YYYY-MM-DD` in [controller].
class PortalDateField extends StatelessWidget {
  /// Creates a [PortalDateField].
  const PortalDateField({
    required this.controller,
    required this.label,
    this.placeholder = '请选择日期',
    this.allowClear = false,
    this.enabled = true,
    this.onChanged,
    super.key,
  });

  /// Backing text controller storing `YYYY-MM-DD`.
  final TextEditingController controller;

  /// Input decorator label text.
  final String label;

  /// Placeholder text displayed when empty.
  final String placeholder;

  /// Whether users can clear the date back to an empty string.
  final bool allowClear;

  /// Whether the picker can be interacted with.
  final bool enabled;

  /// Optional callback invoked when the selected date changes.
  final ValueChanged<String>? onChanged;

  Future<void> _openDialog(BuildContext context) async {
    final DateTime? picked =
        await showDialog<_CalendarDialogResult>(
          context: context,
          builder: (BuildContext dlgContext) => _PortalCalendarDialog(
            title: label,
            initialDate: _parseIsoDate(controller.text),
            allowClear: allowClear,
          ),
        ).then((_CalendarDialogResult? res) {
          if (res == null) {
            return null;
          }
          if (res.cleared) {
            controller.text = '';
            onChanged?.call('');
            return null;
          }
          return res.date;
        });
    if (picked != null) {
      final String formatted = _formatIsoDate(picked);
      controller.text = formatted;
      onChanged?.call(formatted);
    }
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: controller,
      builder: (BuildContext context, TextEditingValue value, _) {
        final String text = value.text.trim();
        final String display = text.isEmpty ? placeholder : text;
        return InkWell(
          onTap: enabled ? () => unawaited(_openDialog(context)) : null,
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: label,
              enabled: enabled,
              suffixIcon: Row(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  if (allowClear && text.isNotEmpty && enabled)
                    IconButton(
                      tooltip: '清除日期',
                      onPressed: () {
                        controller.text = '';
                        onChanged?.call('');
                      },
                      constraints: const BoxConstraints(minWidth: 32, minHeight: 32),
                      padding: EdgeInsets.zero,
                      icon: Icon(Icons.close, size: 16, color: palette.muted),
                    ),
                  Padding(
                    padding: const EdgeInsets.only(right: 10),
                    child: Icon(Icons.calendar_today_outlined, size: 17, color: palette.muted),
                  ),
                ],
              ),
            ),
            child: Text(
              display,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: text.isEmpty ? palette.muted : palette.ink,
              ),
              overflow: TextOverflow.ellipsis,
            ),
          ),
        );
      },
    );
  }
}

/// Interactive dropdown time picker storing `HH:mm` in [controller].
class PortalTimeDropdown extends StatelessWidget {
  /// Creates a [PortalTimeDropdown].
  const PortalTimeDropdown({
    required this.controller,
    required this.label,
    this.stepMinutes = 30,
    this.startHour = 0,
    this.endHour = 23,
    this.allowClear = false,
    this.enabled = true,
    this.onChanged,
    super.key,
  });

  /// Backing text controller storing `HH:mm`.
  final TextEditingController controller;

  /// Input decorator label text.
  final String label;

  /// Interval in minutes between consecutive dropdown items.
  final int stepMinutes;

  /// Inclusive starting hour (`0..23`).
  final int startHour;

  /// Inclusive ending hour (`0..23`).
  final int endHour;

  /// Whether an empty `未选择` option is included.
  final bool allowClear;

  /// Whether the dropdown is interactive.
  final bool enabled;

  /// Optional callback invoked when a time option is selected.
  final ValueChanged<String>? onChanged;

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: controller,
      builder: (BuildContext context, TextEditingValue value, _) {
        final String current = _normalizeHm(value.text);
        final List<String> choices = _buildTimeChoices(
          stepMinutes: stepMinutes,
          startHour: startHour,
          endHour: endHour,
          extraTime: current,
        );
        final String? selected = current.isNotEmpty ? current : (allowClear ? '' : null);

        return DropdownButtonFormField<String>(
          key: ValueKey<String>('time-$label-${selected ?? ''}'),
          initialValue: selected,
          isExpanded: true,
          decoration: InputDecoration(labelText: label, enabled: enabled),
          hint: const Text('选时间', overflow: TextOverflow.ellipsis),
          items: <DropdownMenuItem<String>>[
            if (allowClear)
              const DropdownMenuItem<String>(
                value: '',
                child: Text('未选择', overflow: TextOverflow.ellipsis),
              ),
            ...choices.map(
              (String t) => DropdownMenuItem<String>(
                value: t,
                child: Text(t, overflow: TextOverflow.ellipsis),
              ),
            ),
          ],
          onChanged: enabled
              ? (String? next) {
                  if (next == null) {
                    return;
                  }
                  controller.text = next;
                  onChanged?.call(next);
                }
              : null,
        );
      },
    );
  }
}

/// Interactive calendar date + dropdown time picker storing `YYYY-MM-DDTHH:mm:ss` in [controller].
class PortalDateTimeField extends StatelessWidget {
  /// Creates a [PortalDateTimeField].
  const PortalDateTimeField({
    required this.controller,
    required this.label,
    this.allowClear = false,
    this.enabled = true,
    this.onChanged,
    super.key,
  });

  /// Backing text controller storing `YYYY-MM-DDTHH:mm:ss`.
  final TextEditingController controller;

  /// Group label rendered above the date and time pickers.
  final String label;

  /// Whether users can clear both date and time together.
  final bool allowClear;

  /// Whether the controls are interactive.
  final bool enabled;

  /// Optional callback invoked whenever the combined timestamp updates.
  final ValueChanged<String>? onChanged;

  (String, String) _splitParts(String raw) {
    final String trimmed = raw.trim();
    final Match? match = RegExp(
      r'^(\d{4}-\d{2}-\d{2})(?:[T ](\d{1,2}:\d{2}))?',
    ).firstMatch(trimmed);
    if (match == null) {
      return ('', '');
    }
    final String datePart = match.group(1) ?? '';
    final String timePart = _normalizeHm(match.group(2) ?? '');
    return (datePart, timePart);
  }

  void _updateCombined(String nextDate, String nextTime) {
    final String date = nextDate.isNotEmpty ? nextDate : _formatIsoDate(DateTime.now());
    final String time = nextTime.isNotEmpty ? nextTime : '09:00';
    final String formatted = '${date}T$time:00';
    controller.text = formatted;
    onChanged?.call(formatted);
  }

  Future<void> _pickDate(BuildContext context, String currentDate, String currentTime) async {
    final _CalendarDialogResult? res = await showDialog<_CalendarDialogResult>(
      context: context,
      builder: (BuildContext dlgContext) => _PortalCalendarDialog(
        title: '$label · 选择日期',
        initialDate: _parseIsoDate(currentDate),
        allowClear: allowClear,
      ),
    );
    if (res == null) {
      return;
    }
    if (res.cleared) {
      controller.text = '';
      onChanged?.call('');
      return;
    }
    if (res.date != null) {
      _updateCombined(_formatIsoDate(res.date!), currentTime);
    }
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: controller,
      builder: (BuildContext context, TextEditingValue value, _) {
        final (String datePart, String timePart) = _splitParts(value.text);
        final List<String> timeChoices = _buildTimeChoices(extraTime: timePart);
        final String? selectedTime = timePart.isNotEmpty ? timePart : null;

        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: <Widget>[
            Row(
              children: <Widget>[
                Expanded(child: Text(label, style: theme.textTheme.labelMedium)),
                if (allowClear && value.text.trim().isNotEmpty && enabled)
                  TextButton(
                    onPressed: () {
                      controller.text = '';
                      onChanged?.call('');
                    },
                    child: const Text('清除'),
                  ),
              ],
            ),
            const SizedBox(height: 6),
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Expanded(
                  flex: 6,
                  child: InkWell(
                    onTap: enabled ? () => unawaited(_pickDate(context, datePart, timePart)) : null,
                    child: InputDecorator(
                      decoration: InputDecoration(
                        labelText: '日期',
                        enabled: enabled,
                        contentPadding: const EdgeInsets.symmetric(horizontal: 10, vertical: 12),
                        suffixIcon: Icon(
                          Icons.calendar_today_outlined,
                          size: 16,
                          color: palette.muted,
                        ),
                      ),
                      child: Text(
                        datePart.isEmpty ? '请选择日期' : datePart,
                        style: theme.textTheme.bodyMedium?.copyWith(
                          color: datePart.isEmpty ? palette.muted : palette.ink,
                        ),
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  flex: 5,
                  child: DropdownButtonFormField<String>(
                    key: ValueKey<String>('dt-time-$label-${selectedTime ?? ''}'),
                    initialValue: selectedTime,
                    isExpanded: true,
                    decoration: InputDecoration(
                      labelText: '时间',
                      enabled: enabled,
                      contentPadding: const EdgeInsets.symmetric(horizontal: 10, vertical: 12),
                    ),
                    hint: const Text('选时间', overflow: TextOverflow.ellipsis),
                    items: timeChoices
                        .map(
                          (String t) => DropdownMenuItem<String>(
                            value: t,
                            child: Text(t, overflow: TextOverflow.ellipsis),
                          ),
                        )
                        .toList(),
                    onChanged: enabled
                        ? (String? next) {
                            if (next != null) {
                              _updateCombined(datePart, next);
                            }
                          }
                        : null,
                  ),
                ),
              ],
            ),
          ],
        );
      },
    );
  }
}

/// Interactive year-month picker field storing `YYYY-MM` in [controller].
class PortalMonthField extends StatelessWidget {
  /// Creates a [PortalMonthField].
  const PortalMonthField({
    required this.controller,
    required this.label,
    this.placeholder = '请选择月份',
    this.allowClear = true,
    this.enabled = true,
    this.onChanged,
    super.key,
  });

  /// Backing text controller storing `YYYY-MM`.
  final TextEditingController controller;

  /// Input decorator label text.
  final String label;

  /// Placeholder text displayed when blank.
  final String placeholder;

  /// Whether users can clear the selected month.
  final bool allowClear;

  /// Whether the picker can be tapped.
  final bool enabled;

  /// Optional callback invoked when the month updates.
  final ValueChanged<String>? onChanged;

  Future<void> _openMonthDialog(BuildContext context) async {
    final Match? match = RegExp(r'^(\d{4})-(\d{2})').firstMatch(controller.text.trim());
    final int nowYear = DateTime.now().year;
    final int? initYear = match != null ? int.tryParse(match.group(1)!) : null;
    final int? initMonth = match != null ? int.tryParse(match.group(2)!) : null;

    final String? result = await showDialog<String>(
      context: context,
      builder: (BuildContext dlgContext) => _PortalMonthDialog(
        title: label,
        initialYear: initYear ?? nowYear,
        selectedYear: initYear,
        selectedMonth: initMonth,
        allowClear: allowClear,
      ),
    );
    if (result != null) {
      controller.text = result;
      onChanged?.call(result);
    }
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: controller,
      builder: (BuildContext context, TextEditingValue value, _) {
        final String text = value.text.trim();
        return InkWell(
          onTap: enabled ? () => unawaited(_openMonthDialog(context)) : null,
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: label,
              enabled: enabled,
              suffixIcon: Row(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  if (allowClear && text.isNotEmpty && enabled)
                    IconButton(
                      tooltip: '清除月份',
                      onPressed: () {
                        controller.text = '';
                        onChanged?.call('');
                      },
                      constraints: const BoxConstraints(minWidth: 32, minHeight: 32),
                      padding: EdgeInsets.zero,
                      icon: Icon(Icons.close, size: 16, color: palette.muted),
                    ),
                  Padding(
                    padding: const EdgeInsets.only(right: 10),
                    child: Icon(Icons.calendar_month_outlined, size: 17, color: palette.muted),
                  ),
                ],
              ),
            ),
            child: Text(
              text.isEmpty ? placeholder : text,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: text.isEmpty ? palette.muted : palette.ink,
              ),
              overflow: TextOverflow.ellipsis,
            ),
          ),
        );
      },
    );
  }
}

/// Interactive start/end time dropdown pair storing `HH:mm-HH:mm` in [controller].
class PortalTimeRangeField extends StatelessWidget {
  /// Creates a [PortalTimeRangeField].
  const PortalTimeRangeField({
    required this.controller,
    this.startLabel = '开始时间',
    this.endLabel = '结束时间',
    this.enabled = true,
    this.onChanged,
    super.key,
  });

  /// Backing text controller storing `HH:mm-HH:mm`.
  final TextEditingController controller;

  /// Label for the start-time dropdown.
  final String startLabel;

  /// Label for the end-time dropdown.
  final String endLabel;

  /// Whether the dropdowns are interactive.
  final bool enabled;

  /// Optional callback invoked when the formatted range updates.
  final ValueChanged<String>? onChanged;

  (String, String) _splitRange(String raw) {
    final List<String> parts = raw.trim().split(RegExp(r'[-–—]'));
    final String start = parts.isNotEmpty ? _normalizeHm(parts.first) : '';
    final String end = parts.length > 1 ? _normalizeHm(parts[1]) : '';
    return (start, end);
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: controller,
      builder: (BuildContext context, TextEditingValue value, _) {
        final (String startPart, String endPart) = _splitRange(value.text);
        final List<String> startChoices = _buildTimeChoices(extraTime: startPart);
        final List<String> endChoices = _buildTimeChoices(extraTime: endPart);
        final String effectiveStart = startPart.isNotEmpty ? startPart : '11:30';
        final String effectiveEnd = endPart.isNotEmpty ? endPart : '13:00';

        return Row(
          children: <Widget>[
            Expanded(
              child: DropdownButtonFormField<String>(
                key: ValueKey<String>('range-start-$effectiveStart'),
                initialValue: startChoices.contains(effectiveStart) ? effectiveStart : null,
                isExpanded: true,
                decoration: InputDecoration(labelText: startLabel, enabled: enabled),
                items: startChoices
                    .map(
                      (String t) => DropdownMenuItem<String>(
                        value: t,
                        child: Text(t, overflow: TextOverflow.ellipsis),
                      ),
                    )
                    .toList(),
                onChanged: enabled
                    ? (String? next) {
                        if (next == null) {
                          return;
                        }
                        final String combined = '$next-$effectiveEnd';
                        controller.text = combined;
                        onChanged?.call(combined);
                      }
                    : null,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: DropdownButtonFormField<String>(
                key: ValueKey<String>('range-end-$effectiveEnd'),
                initialValue: endChoices.contains(effectiveEnd) ? effectiveEnd : null,
                isExpanded: true,
                decoration: InputDecoration(labelText: endLabel, enabled: enabled),
                items: endChoices
                    .map(
                      (String t) => DropdownMenuItem<String>(
                        value: t,
                        child: Text(t, overflow: TextOverflow.ellipsis),
                      ),
                    )
                    .toList(),
                onChanged: enabled
                    ? (String? next) {
                        if (next == null) {
                          return;
                        }
                        final String combined = '$effectiveStart-$next';
                        controller.text = combined;
                        onChanged?.call(combined);
                      }
                    : null,
              ),
            ),
          ],
        );
      },
    );
  }
}

class _CalendarDialogResult {
  const _CalendarDialogResult({this.date, this.cleared = false});

  final DateTime? date;
  final bool cleared;
}

class _PortalCalendarDialog extends StatefulWidget {
  const _PortalCalendarDialog({
    required this.title,
    required this.initialDate,
    required this.allowClear,
  });

  final String title;
  final DateTime? initialDate;
  final bool allowClear;

  @override
  State<_PortalCalendarDialog> createState() => _PortalCalendarDialogState();
}

class _PortalCalendarDialogState extends State<_PortalCalendarDialog> {
  static const List<String> _weekdays = <String>['一', '二', '三', '四', '五', '六', '日'];

  late int _year;
  late int _month;

  @override
  void initState() {
    super.initState();
    final DateTime anchor = widget.initialDate ?? DateTime.now();
    _year = anchor.year;
    _month = anchor.month;
  }

  void _shiftMonth(int delta) {
    final DateTime shifted = DateTime(_year, _month + delta);
    setState(() {
      _year = shifted.year;
      _month = shifted.month;
    });
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    final DateTime now = DateTime.now();
    final DateTime firstDay = DateTime(_year, _month);
    final int leadingEmpty = firstDay.weekday - 1;
    final int daysInMonth = DateTime(_year, _month + 1, 0).day;
    final List<DateTime?> cells = <DateTime?>[
      for (int i = 0; i < leadingEmpty; i++) null,
      for (int day = 1; day <= daysInMonth; day++) DateTime(_year, _month, day),
    ];
    while (cells.length % 7 != 0) {
      cells.add(null);
    }

    return AlertDialog(
      title: Text(widget.title),
      content: SizedBox(
        width: 340,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  IconButton(
                    tooltip: '上个月',
                    onPressed: () => _shiftMonth(-1),
                    icon: const Icon(Icons.chevron_left),
                  ),
                  Text(
                    '$_year 年 ${_month.toString().padLeft(2, '0')} 月',
                    style: theme.textTheme.titleSmall,
                  ),
                  IconButton(
                    tooltip: '下个月',
                    onPressed: () => _shiftMonth(1),
                    icon: const Icon(Icons.chevron_right),
                  ),
                ],
              ),
              const SizedBox(height: 6),
              Row(
                children: _weekdays
                    .map(
                      (String label) => Expanded(
                        child: Center(child: Text(label, style: theme.textTheme.labelMedium)),
                      ),
                    )
                    .toList(),
              ),
              const SizedBox(height: 6),
              for (int offset = 0; offset < cells.length; offset += 7)
                Padding(
                  padding: const EdgeInsets.only(bottom: 4),
                  child: Row(
                    children: List<Widget>.generate(7, (int col) {
                      final DateTime? cell = cells[offset + col];
                      if (cell == null) {
                        return const Expanded(child: SizedBox(height: 36));
                      }
                      final bool selected =
                          widget.initialDate != null &&
                          widget.initialDate!.year == cell.year &&
                          widget.initialDate!.month == cell.month &&
                          widget.initialDate!.day == cell.day;
                      final bool isToday =
                          now.year == cell.year && now.month == cell.month && now.day == cell.day;
                      return Expanded(
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 2),
                          child: InkWell(
                            onTap: () =>
                                Navigator.of(context).pop(_CalendarDialogResult(date: cell)),
                            child: Container(
                              height: 36,
                              decoration: BoxDecoration(
                                color: selected ? palette.accent : palette.surface,
                                border: Border.all(
                                  color: selected || isToday ? palette.accent : palette.border,
                                ),
                              ),
                              alignment: Alignment.center,
                              child: Text(
                                '${cell.day}',
                                style: theme.textTheme.bodyMedium?.copyWith(
                                  fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
                                  color: selected ? palette.onAccent : palette.ink,
                                ),
                              ),
                            ),
                          ),
                        ),
                      );
                    }),
                  ),
                ),
            ],
          ),
        ),
      ),
      actions: <Widget>[
        if (widget.allowClear)
          TextButton(
            onPressed: () => Navigator.of(context).pop(const _CalendarDialogResult(cleared: true)),
            child: const Text('清除'),
          ),
        TextButton(
          onPressed: () => Navigator.of(
            context,
          ).pop(_CalendarDialogResult(date: DateTime(now.year, now.month, now.day))),
          child: const Text('今天'),
        ),
        TextButton(onPressed: () => Navigator.of(context).pop(), child: const Text('关闭')),
      ],
    );
  }
}

class _PortalMonthDialog extends StatefulWidget {
  const _PortalMonthDialog({
    required this.title,
    required this.initialYear,
    required this.selectedYear,
    required this.selectedMonth,
    required this.allowClear,
  });

  final String title;
  final int initialYear;
  final int? selectedYear;
  final int? selectedMonth;
  final bool allowClear;

  @override
  State<_PortalMonthDialog> createState() => _PortalMonthDialogState();
}

class _PortalMonthDialogState extends State<_PortalMonthDialog> {
  late int _year;

  @override
  void initState() {
    super.initState();
    _year = widget.initialYear;
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    final DateTime now = DateTime.now();

    return AlertDialog(
      title: Text(widget.title),
      content: SizedBox(
        width: 320,
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  IconButton(
                    tooltip: '上一年',
                    onPressed: () => setState(() => _year--),
                    icon: const Icon(Icons.chevron_left),
                  ),
                  Text('$_year 年', style: theme.textTheme.titleSmall),
                  IconButton(
                    tooltip: '下一年',
                    onPressed: () => setState(() => _year++),
                    icon: const Icon(Icons.chevron_right),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              for (int row = 0; row < 4; row++)
                Padding(
                  padding: const EdgeInsets.only(bottom: 6),
                  child: Row(
                    children: List<Widget>.generate(3, (int col) {
                      final int month = row * 3 + col + 1;
                      final bool selected =
                          widget.selectedYear == _year && widget.selectedMonth == month;
                      final String formatted = '$_year-${month.toString().padLeft(2, '0')}';
                      return Expanded(
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 3),
                          child: InkWell(
                            onTap: () => Navigator.of(context).pop(formatted),
                            child: Container(
                              height: 40,
                              decoration: BoxDecoration(
                                color: selected ? palette.accent : palette.surface,
                                border: Border.all(
                                  color: selected ? palette.accent : palette.border,
                                ),
                              ),
                              alignment: Alignment.center,
                              child: Text(
                                '$month月',
                                style: theme.textTheme.bodyMedium?.copyWith(
                                  fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
                                  color: selected ? palette.onAccent : palette.ink,
                                ),
                              ),
                            ),
                          ),
                        ),
                      );
                    }),
                  ),
                ),
            ],
          ),
        ),
      ),
      actions: <Widget>[
        if (widget.allowClear)
          TextButton(onPressed: () => Navigator.of(context).pop(''), child: const Text('清除')),
        TextButton(
          onPressed: () =>
              Navigator.of(context).pop('${now.year}-${now.month.toString().padLeft(2, '0')}'),
          child: const Text('本月'),
        ),
        TextButton(onPressed: () => Navigator.of(context).pop(), child: const Text('关闭')),
      ],
    );
  }
}
