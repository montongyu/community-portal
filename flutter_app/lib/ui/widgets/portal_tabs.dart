import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../theme/portal_theme.dart';

/// Descriptor for a single segment inside [PortalSegmentedTabs].
@immutable
class PortalTabOption<T> {
  /// Creates a [PortalTabOption].
  const PortalTabOption({required this.value, required this.label});

  /// Tab identifier value.
  final T value;

  /// Human-readable label shown inside the segment.
  final String label;
}

/// Web-aligned sharp-cornered Shadcn segmented tab bar.
class PortalSegmentedTabs<T> extends StatelessWidget {
  /// Creates a [PortalSegmentedTabs] bar.
  const PortalSegmentedTabs({
    required this.options,
    required this.selected,
    required this.onSelected,
    super.key,
  });

  /// Ordered tab options.
  final List<PortalTabOption<T>> options;

  /// Currently selected value.
  final T selected;

  /// Callback invoked when the user taps another option.
  final ValueChanged<T> onSelected;

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    return DecoratedBox(
      decoration: BoxDecoration(
        color: palette.surfaceSoft,
        border: Border.all(color: palette.border),
      ),
      child: Padding(
        padding: const EdgeInsets.all(3),
        child: SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: options.map((PortalTabOption<T> option) {
              final bool isSelected = option.value == selected;
              return Padding(
                padding: const EdgeInsets.only(right: 2),
                child: AnimatedContainer(
                  duration: const Duration(milliseconds: 160),
                  curve: Curves.easeOutCubic,
                  color: isSelected ? palette.surface : Colors.transparent,
                  child: Material(
                    type: MaterialType.transparency,
                    child: InkWell(
                      onTap: () => onSelected(option.value),
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(minHeight: 36),
                        child: Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
                          child: Center(
                            child: AnimatedDefaultTextStyle(
                              duration: const Duration(milliseconds: 160),
                              curve: Curves.easeOutCubic,
                              style: (Theme.of(context).textTheme.labelLarge ?? const TextStyle())
                                  .copyWith(
                                    color: isSelected ? palette.ink : palette.muted,
                                    fontWeight: isSelected ? FontWeight.w600 : FontWeight.w500,
                                  ),
                              child: Text(option.label),
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              );
            }).toList(),
          ),
        ),
      ),
    );
  }
}

/// Fixed-height progress slot with 160ms debounce preventing fast-query vertical jitter or flicker.
class PortalProgressSlot extends StatefulWidget {
  /// Creates a [PortalProgressSlot].
  const PortalProgressSlot({required this.busy, super.key});

  /// Whether background work is active.
  final bool busy;

  @override
  State<PortalProgressSlot> createState() => _PortalProgressSlotState();
}

class _PortalProgressSlotState extends State<PortalProgressSlot> {
  Timer? _timer;
  bool _visible = false;

  @override
  void initState() {
    super.initState();
    _syncTimer();
  }

  @override
  void didUpdateWidget(PortalProgressSlot oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.busy != widget.busy) {
      _syncTimer();
    }
  }

  void _syncTimer() {
    _timer?.cancel();
    if (!widget.busy) {
      _visible = false;
      return;
    }
    _timer = Timer(const Duration(milliseconds: 160), () {
      if (mounted && widget.busy) {
        setState(() => _visible = true);
      }
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    return SizedBox(
      height: 3,
      child: _visible
          ? LinearProgressIndicator(
              minHeight: 3,
              backgroundColor: palette.border,
              color: palette.accent,
            )
          : DecoratedBox(decoration: BoxDecoration(color: palette.border)),
    );
  }
}
