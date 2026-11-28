import 'package:material_ui/material_ui.dart';

/// Crisp directional slide+fade switcher for screen and sub-page transitions.
class PortalPageSwitcher extends StatelessWidget {
  /// Creates a [PortalPageSwitcher].
  const PortalPageSwitcher({
    required this.child,
    this.forward = true,
    this.duration = const Duration(milliseconds: 220),
    super.key,
  });

  /// Active keyed child subtree.
  final Widget child;

  /// Slide direction (`true` enters from right, `false` enters from left).
  final bool forward;

  /// Transition duration.
  final Duration duration;

  @override
  Widget build(BuildContext context) {
    final double dx = forward ? 0.05 : -0.05;
    return AnimatedSwitcher(
      duration: duration,
      switchInCurve: Curves.easeOutCubic,
      switchOutCurve: Curves.easeInCubic,
      layoutBuilder: (Widget? currentChild, List<Widget> previousChildren) => Stack(
        alignment: Alignment.topCenter,
        children: <Widget>[...previousChildren, ?currentChild],
      ),
      transitionBuilder: (Widget target, Animation<double> animation) {
        final Animation<Offset> offset = Tween<Offset>(
          begin: Offset(dx, 0),
          end: Offset.zero,
        ).animate(CurvedAnimation(parent: animation, curve: Curves.easeOutCubic));
        return FadeTransition(
          opacity: animation,
          child: SlideTransition(position: offset, child: target),
        );
      },
      child: child,
    );
  }
}

/// Subtle vertical fade+slide switcher for tabs, filters, and agenda panes.
class PortalFadeSwitcher extends StatelessWidget {
  /// Creates a [PortalFadeSwitcher].
  const PortalFadeSwitcher({
    required this.child,
    this.duration = const Duration(milliseconds: 170),
    super.key,
  });

  /// Active keyed child widget.
  final Widget child;

  /// Transition duration.
  final Duration duration;

  @override
  Widget build(BuildContext context) => AnimatedSwitcher(
    duration: duration,
    switchInCurve: Curves.easeOutCubic,
    switchOutCurve: Curves.easeInCubic,
    layoutBuilder: (Widget? currentChild, List<Widget> previousChildren) => Stack(
      alignment: Alignment.topCenter,
      children: <Widget>[...previousChildren, ?currentChild],
    ),
    transitionBuilder: (Widget target, Animation<double> animation) {
      final Animation<Offset> offset = Tween<Offset>(
        begin: const Offset(0, 0.015),
        end: Offset.zero,
      ).animate(CurvedAnimation(parent: animation, curve: Curves.easeOutCubic));
      return FadeTransition(
        opacity: animation,
        child: SlideTransition(position: offset, child: target),
      );
    },
    child: child,
  );
}

/// Tactile pressable container with `0px` right-angle border and subtle scale feedback.
class PortalPressable extends StatefulWidget {
  /// Creates a [PortalPressable].
  const PortalPressable({
    required this.child,
    this.onTap,
    this.color,
    this.border,
    this.padding,
    super.key,
  });

  /// Interior widget content.
  final Widget child;

  /// Optional tap callback; press animation activates only when provided.
  final VoidCallback? onTap;

  /// Surface background fill color.
  final Color? color;

  /// Optional sharp border.
  final BoxBorder? border;

  /// Optional interior padding.
  final EdgeInsetsGeometry? padding;

  @override
  State<PortalPressable> createState() => _PortalPressableState();
}

class _PortalPressableState extends State<PortalPressable> {
  bool _pressed = false;

  @override
  Widget build(BuildContext context) {
    Widget body = widget.child;
    if (widget.padding != null) {
      body = Padding(padding: widget.padding!, child: body);
    }
    return AnimatedScale(
      scale: (_pressed && widget.onTap != null) ? 0.98 : 1.0,
      duration: const Duration(milliseconds: 95),
      curve: Curves.easeOutCubic,
      child: DecoratedBox(
        decoration: BoxDecoration(color: widget.color, border: widget.border),
        child: Material(
          type: MaterialType.transparency,
          child: InkWell(
            onTap: widget.onTap,
            onHighlightChanged: widget.onTap == null
                ? null
                : (bool highlighted) => setState(() => _pressed = highlighted),
            child: body,
          ),
        ),
      ),
    );
  }
}

/// Tactile button with press scale feedback and smooth inline loading indicator swap.
class PortalActionButton extends StatefulWidget {
  /// Creates a [PortalActionButton].
  const PortalActionButton({
    required this.label,
    required this.onPressed,
    this.loading = false,
    this.filled = true,
    this.icon,
    super.key,
  });

  /// Button text label.
  final String label;

  /// Callback triggered when enabled and not loading.
  final VoidCallback? onPressed;

  /// Shows a compact spinner in place of the label when `true`.
  final bool loading;

  /// Uses [FilledButton] when `true`, [OutlinedButton] when `false`.
  final bool filled;

  /// Optional leading icon shown when idle.
  final IconData? icon;

  @override
  State<PortalActionButton> createState() => _PortalActionButtonState();
}

class _PortalActionButtonState extends State<PortalActionButton> {
  bool _pressed = false;

  @override
  Widget build(BuildContext context) {
    final bool interactive = !widget.loading && widget.onPressed != null;
    final Widget content = AnimatedSwitcher(
      duration: const Duration(milliseconds: 160),
      switchInCurve: Curves.easeOutCubic,
      child: widget.loading
          ? const SizedBox(
              key: ValueKey<String>('loading'),
              width: 16,
              height: 16,
              child: CircularProgressIndicator(strokeWidth: 2),
            )
          : Row(
              key: ValueKey<String>('idle-${widget.label}'),
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                if (widget.icon != null) ...<Widget>[
                  Icon(widget.icon, size: 17),
                  const SizedBox(width: 6),
                ],
                Text(widget.label),
              ],
            ),
    );

    final Widget button = widget.filled
        ? FilledButton(onPressed: interactive ? widget.onPressed : null, child: content)
        : OutlinedButton(onPressed: interactive ? widget.onPressed : null, child: content);

    return Listener(
      onPointerDown: interactive ? (_) => setState(() => _pressed = true) : null,
      onPointerUp: (_) {
        if (_pressed) {
          setState(() => _pressed = false);
        }
      },
      onPointerCancel: (_) {
        if (_pressed) {
          setState(() => _pressed = false);
        }
      },
      child: AnimatedScale(
        scale: (_pressed && interactive) ? 0.98 : 1.0,
        duration: const Duration(milliseconds: 95),
        curve: Curves.easeOutCubic,
        child: button,
      ),
    );
  }
}
