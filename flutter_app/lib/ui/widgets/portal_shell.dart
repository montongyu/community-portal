import 'dart:async';
import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';

import '../../config/portal_config.dart';
import '../../models/portal_models.dart';
import '../../services/portal_api_client.dart';
import '../../state/app_controller.dart';
import '../theme/portal_theme.dart';
import 'appearance_sheet.dart';
import 'portal_avatar.dart';
import 'portal_motion.dart';
import 'portal_tabs.dart';

/// Unified responsive Shadcn Sidebar (`sidebar-07` / `sidebar-08`) + Inset application shell.
class PortalShell extends StatefulWidget {
  /// Creates a [PortalShell] wrapping [child] with sidebar navigation, top bar, and footer menu.
  const PortalShell({required this.controller, required this.busy, required this.child, super.key});

  /// Root application controller.
  final AppController controller;

  /// Whether a top-level progress indicator should be active.
  final bool busy;

  /// Active page body widget.
  final Widget child;

  @override
  State<PortalShell> createState() => _PortalShellState();
}

class _PortalShellState extends State<PortalShell> {
  final GlobalKey<ScaffoldState> _scaffoldKey = GlobalKey<ScaffoldState>();
  double _horizontalDragDelta = 0;

  @override
  Widget build(BuildContext context) {
    final UserProfile? profile = widget.controller.profile;
    if (profile == null) {
      return widget.child;
    }

    final PortalPalette palette = portalPaletteOf(context);
    final AppearanceState appearance = widget.controller.appearance;
    final Uint8List? bgBytes = widget.controller.backgroundBytes;

    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final bool isWide = constraints.maxWidth >= kWideBreakpoint;
        final bool collapsed = isWide && appearance.sidebarCollapsed;
        final Widget pageSwitcher = PortalPageSwitcher(
          child: KeyedSubtree(
            key: ValueKey<PortalSection>(widget.controller.section),
            child: widget.child,
          ),
        );

        return Stack(
          children: <Widget>[
            if (bgBytes != null)
              Positioned.fill(
                child: IgnorePointer(
                  child: Opacity(
                    opacity: appearance.backgroundOpacity / 100.0,
                    child: Image.memory(bgBytes, fit: BoxFit.cover),
                  ),
                ),
              ),
            Scaffold(
              key: _scaffoldKey,
              backgroundColor: bgBytes != null ? Colors.transparent : palette.sidebar,
              drawerEdgeDragWidth: isWide ? null : 80,
              drawer: isWide
                  ? null
                  : Drawer(
                      width: 276,
                      shape: const RoundedRectangleBorder(),
                      backgroundColor: palette.sidebar.withValues(
                        alpha: bgBytes != null ? 0.90 : 1.0,
                      ),
                      child: SafeArea(
                        child: _SidebarContent(
                          api: widget.controller.api,
                          profile: profile,
                          selected: widget.controller.section,
                          collapsed: false,
                          unreadCount: widget.controller.unreadCount,
                          onSelectSection: (PortalSection section) {
                            Navigator.of(context).pop();
                            widget.controller.selectSection(section);
                          },
                          onAccountAction: (String action) {
                            Navigator.of(context).pop();
                            unawaited(_handleAccountAction(context, widget.controller, action));
                          },
                        ),
                      ),
                    ),
              bottomNavigationBar: isWide
                  ? null
                  : _PortalBottomNavBar(
                      sections: profile.bottomNavSections,
                      selected: widget.controller.section,
                      unreadCount: widget.controller.unreadCount,
                      hasBackground: bgBytes != null,
                      onSelectSection: widget.controller.selectSection,
                    ),
              body: SafeArea(
                bottom: isWide,
                child: Row(
                  children: <Widget>[
                    if (isWide)
                      AnimatedContainer(
                        duration: const Duration(milliseconds: 180),
                        curve: Curves.easeOutCubic,
                        width: collapsed ? 64 : 276,
                        decoration: BoxDecoration(
                          color: palette.sidebar.withValues(alpha: bgBytes != null ? 0.72 : 1.0),
                          border: Border(right: BorderSide(color: palette.border)),
                        ),
                        child: _SidebarContent(
                          api: widget.controller.api,
                          profile: profile,
                          selected: widget.controller.section,
                          collapsed: collapsed,
                          unreadCount: widget.controller.unreadCount,
                          onSelectSection: widget.controller.selectSection,
                          onAccountAction: (String action) =>
                              unawaited(_handleAccountAction(context, widget.controller, action)),
                        ),
                      ),
                    Expanded(
                      child: ColoredBox(
                        color: bgBytes != null ? Colors.transparent : palette.surface,
                        child: Column(
                          children: <Widget>[
                            _InsetTopHeader(
                              profile: profile,
                              section: widget.controller.section,
                              unreadCount: widget.controller.unreadCount,
                              hasBackground: bgBytes != null,
                              onToggleSidebar: () {
                                if (isWide) {
                                  widget.controller.toggleSidebarCollapsed();
                                } else {
                                  _scaffoldKey.currentState?.openDrawer();
                                }
                              },
                              onOpenInbox: () =>
                                  widget.controller.selectSection(PortalSection.inbox),
                              onOpenPalette: () =>
                                  unawaited(showAppearanceSheet(context, widget.controller)),
                            ),
                            PortalProgressSlot(busy: widget.busy),
                            Expanded(
                              child: isWide
                                  ? pageSwitcher
                                  : GestureDetector(
                                      key: const ValueKey<String>('portal-body-gesture-area'),
                                      behavior: HitTestBehavior.translucent,
                                      onHorizontalDragStart: (_) => _horizontalDragDelta = 0,
                                      onHorizontalDragUpdate: (DragUpdateDetails details) {
                                        _horizontalDragDelta += details.delta.dx;
                                      },
                                      onHorizontalDragCancel: () => _horizontalDragDelta = 0,
                                      onHorizontalDragEnd: (DragEndDetails details) {
                                        final double dx = _horizontalDragDelta;
                                        final double velocity = details.primaryVelocity ?? 0;
                                        _horizontalDragDelta = 0;
                                        if (!(_scaffoldKey.currentState?.isDrawerOpen ?? false) &&
                                            ((dx.abs() >= 48 && velocity.abs() >= 280) ||
                                                dx.abs() >= 88)) {
                                          _scaffoldKey.currentState?.openDrawer();
                                        }
                                      },
                                      child: pageSwitcher,
                                    ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ],
        );
      },
    );
  }

  Future<void> _handleAccountAction(BuildContext context, AppController app, String action) async {
    switch (action) {
      case 'profile':
      case 'avatar':
        app.selectSection(PortalSection.profile);
      case 'find':
        app.selectSection(PortalSection.workbench);
      case 'help':
        if (context.mounted) {
          await showDialog<void>(
            context: context,
            builder: (BuildContext dlgContext) => AlertDialog(
              title: const Text('帮助与使用说明'),
              content: Text(
                '当前身份：${app.profile?.role.identityName ?? ''}\n'
                '当前服务端：${app.endpoint}\n'
                '手机端可左右滑动页面唤出完整左侧栏，或直接使用底部快捷导航栏切换核心功能；点击右上角调色盘可调整字体、色相与自定义背景图。',
              ),
              actions: <Widget>[
                TextButton(
                  onPressed: () => Navigator.of(dlgContext).pop(),
                  child: const Text('关闭'),
                ),
              ],
            ),
          );
        }
      case 'logout':
        await app.logout();
    }
  }
}

class _InsetTopHeader extends StatelessWidget {
  const _InsetTopHeader({
    required this.profile,
    required this.section,
    required this.unreadCount,
    required this.hasBackground,
    required this.onToggleSidebar,
    required this.onOpenInbox,
    required this.onOpenPalette,
  });

  final UserProfile profile;
  final PortalSection section;
  final int unreadCount;
  final bool hasBackground;
  final VoidCallback onToggleSidebar;
  final VoidCallback onOpenInbox;
  final VoidCallback onOpenPalette;

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    return Container(
      height: 54,
      padding: const EdgeInsets.symmetric(horizontal: 12),
      decoration: BoxDecoration(
        color: palette.surface.withValues(alpha: hasBackground ? 0.78 : 1.0),
        border: Border(bottom: BorderSide(color: palette.border)),
      ),
      child: Row(
        children: <Widget>[
          IconButton(
            tooltip: '展开或收起侧边栏',
            onPressed: onToggleSidebar,
            icon: const Icon(Icons.view_sidebar_outlined, size: 20),
          ),
          Container(width: 1, height: 18, color: palette.border),
          const SizedBox(width: 10),
          Expanded(
            child: Row(
              children: <Widget>[
                Flexible(
                  child: Text(
                    profile.role.identityName,
                    style: theme.textTheme.bodySmall,
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 6),
                  child: Text('/', style: theme.textTheme.bodySmall),
                ),
                Flexible(
                  flex: 2,
                  child: Text(
                    section.title,
                    style: theme.textTheme.titleSmall,
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
              ],
            ),
          ),
          Stack(
            clipBehavior: Clip.none,
            children: <Widget>[
              OutlinedButton.icon(
                onPressed: onOpenInbox,
                style: OutlinedButton.styleFrom(
                  minimumSize: const Size(48, 38),
                  padding: const EdgeInsets.symmetric(horizontal: 10),
                ),
                icon: const Icon(Icons.mail_outline, size: 17),
                label: const Text('消息'),
              ),
              if (unreadCount > 0)
                Positioned(
                  top: -3,
                  right: -3,
                  child: Container(width: 9, height: 9, color: const Color(0xFFED444C)),
                ),
            ],
          ),
          const SizedBox(width: 8),
          IconButton(
            tooltip: '调色盘与外观设置',
            onPressed: onOpenPalette,
            style: IconButton.styleFrom(
              minimumSize: const Size(44, 38),
              backgroundColor: palette.surfaceSoft,
              shape: const RoundedRectangleBorder(),
            ),
            icon: const Icon(Icons.palette_outlined, size: 19),
          ),
        ],
      ),
    );
  }
}

class _SidebarContent extends StatelessWidget {
  const _SidebarContent({
    required this.api,
    required this.profile,
    required this.selected,
    required this.collapsed,
    required this.unreadCount,
    required this.onSelectSection,
    required this.onAccountAction,
  });

  final PortalApiClient api;
  final UserProfile profile;
  final PortalSection selected;
  final bool collapsed;
  final int unreadCount;
  final ValueChanged<PortalSection> onSelectSection;
  final ValueChanged<String> onAccountAction;

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);
    final List<PortalSection> sections = profile.allowedSections;
    String lastGroup = '';

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(10, 12, 10, 8),
          child: Row(
            mainAxisAlignment: collapsed ? MainAxisAlignment.center : MainAxisAlignment.start,
            children: <Widget>[
              Container(
                width: 34,
                height: 34,
                color: palette.accent,
                child: Icon(Icons.home_outlined, color: palette.onAccent, size: 19),
              ),
              if (!collapsed) ...<Widget>[
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(
                        '社区一站式服务',
                        style: theme.textTheme.titleSmall,
                        overflow: TextOverflow.ellipsis,
                      ),
                      Text(
                        profile.communityName,
                        style: theme.textTheme.bodySmall,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ],
                  ),
                ),
              ],
            ],
          ),
        ),
        Expanded(
          child: ListView(
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
            children: sections.expand((PortalSection section) {
              final bool showGroup = !collapsed && section.groupTitle != lastGroup;
              lastGroup = section.groupTitle;
              final bool active = section == selected;
              return <Widget>[
                if (showGroup)
                  Padding(
                    padding: const EdgeInsets.fromLTRB(10, 14, 10, 4),
                    child: Text(
                      section.groupTitle,
                      style: theme.textTheme.labelMedium?.copyWith(color: palette.muted),
                    ),
                  ),
                Padding(
                  padding: const EdgeInsets.only(bottom: 2),
                  child: Material(
                    color: active ? palette.surfaceSoft : Colors.transparent,
                    child: InkWell(
                      onTap: () => onSelectSection(section),
                      child: Tooltip(
                        message: section.title,
                        child: ConstrainedBox(
                          constraints: const BoxConstraints(minHeight: 40),
                          child: Padding(
                            padding: EdgeInsets.symmetric(
                              horizontal: collapsed ? 0 : 10,
                              vertical: 8,
                            ),
                            child: Row(
                              mainAxisAlignment: collapsed
                                  ? MainAxisAlignment.center
                                  : MainAxisAlignment.start,
                              children: <Widget>[
                                Icon(
                                  _iconForSection(section),
                                  size: 18,
                                  color: active ? palette.ink : palette.muted,
                                ),
                                if (!collapsed) ...<Widget>[
                                  const SizedBox(width: 10),
                                  Expanded(
                                    child: Text(
                                      section.title,
                                      style: theme.textTheme.bodyMedium?.copyWith(
                                        fontWeight: active ? FontWeight.w600 : FontWeight.w500,
                                        color: active ? palette.ink : palette.subtleInk,
                                      ),
                                      overflow: TextOverflow.ellipsis,
                                    ),
                                  ),
                                  if (section == PortalSection.inbox && unreadCount > 0)
                                    Text('$unreadCount', style: theme.textTheme.labelMedium),
                                ],
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ];
            }).toList(),
          ),
        ),
        Divider(height: 1, thickness: 1, color: palette.border),
        Padding(
          padding: const EdgeInsets.all(8),
          child: PopupMenuButton<String>(
            tooltip: '${profile.displayName} · 账号菜单',
            offset: const Offset(0, -210),
            shape: RoundedRectangleBorder(side: BorderSide(color: palette.border)),
            color: palette.surface,
            onSelected: onAccountAction,
            itemBuilder: (BuildContext context) => const <PopupMenuEntry<String>>[
              PopupMenuItem<String>(value: 'find', child: Text('工作台概览')),
              PopupMenuItem<String>(value: 'help', child: Text('帮助')),
              PopupMenuItem<String>(value: 'profile', child: Text('个人信息')),
              PopupMenuItem<String>(value: 'avatar', child: Text('更换头像')),
              PopupMenuDivider(),
              PopupMenuItem<String>(value: 'logout', child: Text('退出登录')),
            ],
            child: ConstrainedBox(
              constraints: const BoxConstraints(minHeight: 48),
              child: Padding(
                padding: EdgeInsets.symmetric(horizontal: collapsed ? 0 : 8, vertical: 6),
                child: Row(
                  mainAxisAlignment: collapsed ? MainAxisAlignment.center : MainAxisAlignment.start,
                  children: <Widget>[
                    PortalAvatar(
                      api: api,
                      avatarId: profile.avatarId,
                      displayName: profile.displayName,
                      isSelf: true,
                    ),
                    if (!collapsed) ...<Widget>[
                      const SizedBox(width: 10),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: <Widget>[
                            Text(
                              profile.displayName,
                              style: theme.textTheme.titleSmall,
                              overflow: TextOverflow.ellipsis,
                            ),
                            Text(
                              profile.role.identityName,
                              style: theme.textTheme.bodySmall,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ],
                        ),
                      ),
                      Icon(Icons.unfold_more, size: 17, color: palette.muted),
                    ],
                  ],
                ),
              ),
            ),
          ),
        ),
      ],
    );
  }
}

IconData _iconForSection(PortalSection section) => switch (section) {
  PortalSection.workbench => Icons.home_outlined,
  PortalSection.inbox => Icons.mail_outline,
  PortalSection.square => Icons.forum_outlined,
  PortalSection.meals || PortalSection.staffMealOrders => Icons.restaurant_outlined,
  PortalSection.restaurantMenu => Icons.restaurant_menu_outlined,
  PortalSection.staffCourierDeliveries => Icons.local_shipping_outlined,
  PortalSection.pets || PortalSection.staffCarerTasks => Icons.pets_outlined,
  PortalSection.repairs ||
  PortalSection.staffRepairDispatches ||
  PortalSection.adminRepairs => Icons.build_outlined,
  PortalSection.bills || PortalSection.adminBills => Icons.receipt_long_outlined,
  PortalSection.calendar => Icons.calendar_month_outlined,
  PortalSection.plans || PortalSection.staffPlanChanges => Icons.repeat_outlined,
  PortalSection.households ||
  PortalSection.adminHandoffs ||
  PortalSection.adminHouseholdAudit => Icons.group_outlined,
  PortalSection.incidents || PortalSection.adminIncidents => Icons.report_problem_outlined,
  PortalSection.adminRegistrations => Icons.how_to_reg_outlined,
  PortalSection.adminReminders => Icons.notifications_active_outlined,
  PortalSection.adminPostReviews => Icons.rate_review_outlined,
  PortalSection.adminWishes => Icons.checklist_outlined,
  PortalSection.adminEvents => Icons.event_outlined,
  PortalSection.adminReports => Icons.flag_outlined,
  PortalSection.adminPetQualifications ||
  PortalSection.adminPetRefusals => Icons.verified_user_outlined,
  PortalSection.adminCatalog => Icons.storefront_outlined,
  PortalSection.adminPartners => Icons.handshake_outlined,
  PortalSection.adminUtilityLinks => Icons.electrical_services_outlined,
  PortalSection.profile => Icons.person_outline,
};

class _PortalBottomNavBar extends StatelessWidget {
  const _PortalBottomNavBar({
    required this.sections,
    required this.selected,
    required this.unreadCount,
    required this.hasBackground,
    required this.onSelectSection,
  });

  final List<PortalSection> sections;
  final PortalSection selected;
  final int unreadCount;
  final bool hasBackground;
  final ValueChanged<PortalSection> onSelectSection;

  @override
  Widget build(BuildContext context) {
    final PortalPalette palette = portalPaletteOf(context);
    final ThemeData theme = Theme.of(context);

    return DecoratedBox(
      key: const ValueKey<String>('portal-bottom-nav'),
      decoration: BoxDecoration(
        color: palette.surface.withValues(alpha: hasBackground ? 0.88 : 1.0),
        border: Border(top: BorderSide(color: palette.border)),
      ),
      child: SafeArea(
        top: false,
        child: SizedBox(
          height: 60,
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: sections.map((PortalSection section) {
              final bool active = section == selected;
              return Expanded(
                child: Material(
                  color: active ? palette.surfaceSoft : Colors.transparent,
                  child: InkWell(
                    key: ValueKey<String>('bottom-nav-${section.name}'),
                    onTap: () => onSelectSection(section),
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: <Widget>[
                        AnimatedContainer(
                          duration: const Duration(milliseconds: 180),
                          curve: Curves.easeOutCubic,
                          height: 2,
                          color: active ? palette.accent : Colors.transparent,
                        ),
                        Expanded(
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: <Widget>[
                              Stack(
                                clipBehavior: Clip.none,
                                children: <Widget>[
                                  AnimatedScale(
                                    scale: active ? 1.06 : 1.0,
                                    duration: const Duration(milliseconds: 160),
                                    curve: Curves.easeOutCubic,
                                    child: Icon(
                                      _iconForSection(section),
                                      size: 19,
                                      color: active ? palette.ink : palette.muted,
                                    ),
                                  ),
                                  if (section == PortalSection.inbox && unreadCount > 0)
                                    Positioned(
                                      top: -2,
                                      right: -5,
                                      child: Container(
                                        width: 7,
                                        height: 7,
                                        color: const Color(0xFFED444C),
                                      ),
                                    ),
                                ],
                              ),
                              const SizedBox(height: 3),
                              Text(
                                section.shortTitle,
                                style: theme.textTheme.labelMedium?.copyWith(
                                  fontSize: 11,
                                  fontWeight: active ? FontWeight.w600 : FontWeight.w500,
                                  color: active ? palette.ink : palette.muted,
                                ),
                                overflow: TextOverflow.ellipsis,
                              ),
                            ],
                          ),
                        ),
                      ],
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
