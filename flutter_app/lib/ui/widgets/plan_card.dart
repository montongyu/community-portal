import 'package:material_ui/material_ui.dart';

import '../theme/portal_theme.dart';

/// Right-angle bordered status pill pairing color tone with explicit text and icon semantics.
class PortalStatusPill extends StatelessWidget {
  /// Creates a [PortalStatusPill].
  const PortalStatusPill({required this.label, this.tone = PortalStatusTone.neutral, super.key});

  /// Status label displayed inside the pill.
  final String label;

  /// Semantic visual tone.
  final PortalStatusTone tone;

  /// Derives a semantic tone from common Chinese status text.
  static PortalStatusTone inferTone(String label) {
    if (label.contains('拒绝') ||
        label.contains('失败') ||
        label.contains('异常') ||
        label.contains('逾期') ||
        label.contains('退回') ||
        label.contains('终止')) {
      return PortalStatusTone.danger;
    }
    if (label.contains('待') || label.contains('审核') || label.contains('处理')) {
      return PortalStatusTone.warning;
    }
    if (label.contains('完成') ||
        label.contains('通过') ||
        label.contains('生效') ||
        label.contains('送达') ||
        label.contains('确认')) {
      return PortalStatusTone.success;
    }
    return PortalStatusTone.neutral;
  }

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final (Color bg, Color fg, IconData? icon) = switch (tone) {
      PortalStatusTone.success => (
        palette.successBg,
        palette.successInk,
        Icons.check_circle_outline,
      ),
      PortalStatusTone.warning => (palette.warningBg, palette.warningInk, Icons.schedule),
      PortalStatusTone.danger => (palette.errorBg, palette.errorBorder, Icons.error_outline),
      PortalStatusTone.neutral => (palette.surfaceSoft, palette.subtleInk, null),
    };
    return DecoratedBox(
      decoration: BoxDecoration(
        color: bg,
        border: Border.all(color: fg.withValues(alpha: 0.28)),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 3),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            if (icon != null) ...<Widget>[
              Icon(icon, size: 13, color: fg),
              const SizedBox(width: 4),
            ],
            Text(label, style: Theme.of(context).textTheme.labelMedium?.copyWith(color: fg)),
          ],
        ),
      ),
    );
  }
}

/// Semantic tones for [PortalStatusPill].
enum PortalStatusTone { neutral, success, warning, danger }

/// AI Elements Plan-inspired structured, collapsible card with sharp right angles.
class PlanCard extends StatefulWidget {
  /// Creates a [PlanCard] matching `elements.ai-sdk.dev/components/plan` and web `.panel`.
  const PlanCard({
    required this.title,
    required this.child,
    this.description = '',
    this.badge,
    this.collapsible = false,
    this.initiallyExpanded = true,
    this.headerColor,
    super.key,
  });

  /// Header title shown in the structured top strip.
  final String title;

  /// Optional subtitle below [title].
  final String description;

  /// Optional trailing status pill or action widget in the header.
  final Widget? badge;

  /// Whether users can collapse/expand [child].
  final bool collapsible;

  /// Whether [child] starts expanded when [collapsible] is true.
  final bool initiallyExpanded;

  /// Optional custom header strip color.
  final Color? headerColor;

  /// Card body content.
  final Widget child;

  @override
  State<PlanCard> createState() => _PlanCardState();
}

class _PlanCardState extends State<PlanCard> {
  late bool _expanded = widget.initiallyExpanded;

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);

    return DecoratedBox(
      decoration: BoxDecoration(
        color: palette.surface,
        border: Border.all(color: palette.border),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Material(
            color: widget.headerColor ?? palette.surfaceSoft.withValues(alpha: 0.72),
            child: InkWell(
              onTap: widget.collapsible ? () => setState(() => _expanded = !_expanded) : null,
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
                child: Row(
                  children: <Widget>[
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Text(widget.title, style: theme.textTheme.titleMedium),
                          if (widget.description.isNotEmpty) ...<Widget>[
                            const SizedBox(height: 2),
                            Text(widget.description, style: theme.textTheme.bodySmall),
                          ],
                        ],
                      ),
                    ),
                    if (widget.badge != null) ...<Widget>[const SizedBox(width: 8), widget.badge!],
                    if (widget.collapsible) ...<Widget>[
                      const SizedBox(width: 8),
                      Icon(
                        _expanded ? Icons.unfold_less : Icons.unfold_more,
                        size: 18,
                        color: palette.muted,
                      ),
                    ],
                  ],
                ),
              ),
            ),
          ),
          Divider(height: 1, thickness: 1, color: palette.border),
          AnimatedCrossFade(
            firstChild: Material(
              type: MaterialType.transparency,
              child: Padding(padding: const EdgeInsets.all(16), child: widget.child),
            ),
            secondChild: const SizedBox(width: double.infinity, height: 0),
            crossFadeState: _expanded ? CrossFadeState.showFirst : CrossFadeState.showSecond,
            duration: const Duration(milliseconds: 160),
          ),
        ],
      ),
    );
  }
}

/// Web-aligned notice or error alert banner with sharp border and semantic icon.
class PortalNoticeBanner extends StatelessWidget {
  /// Creates a [PortalNoticeBanner].
  const PortalNoticeBanner({required this.message, this.isError = false, super.key});

  /// Banner message text; nothing renders when blank.
  final String message;

  /// Whether to style as an error banner with alert icon.
  final bool isError;

  @override
  Widget build(BuildContext context) {
    if (message.trim().isEmpty) {
      return const SizedBox.shrink();
    }
    final PortalPalette palette = portalPaletteOf(context);
    final Color edgeColor = isError ? palette.errorBorder : palette.accent;
    final Color bgColor = isError ? palette.errorBg : palette.surfaceSoft;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: bgColor,
        border: Border(
          top: BorderSide(color: palette.border),
          right: BorderSide(color: palette.border),
          bottom: BorderSide(color: palette.border),
          left: BorderSide(color: edgeColor, width: 3),
        ),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
        child: Row(
          children: <Widget>[
            Icon(
              isError ? Icons.error_outline : Icons.info_outline,
              size: 18,
              color: isError ? palette.errorBorder : palette.subtleInk,
            ),
            const SizedBox(width: 8),
            Expanded(
              child: Text(
                message,
                style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                  color: isError ? palette.errorBorder : palette.ink,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
