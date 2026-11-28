import 'package:flutter/foundation.dart';

import '../config/portal_config.dart';

/// Safely decodes a dynamic JSON value into a typed `Map<String, Object?>`.
Map<String, Object?> asJsonMap(Object? value) {
  if (value is Map<Object?, Object?>) {
    final Map<String, Object?> result = <String, Object?>{};
    value.forEach((Object? key, Object? entryValue) {
      if (key != null) {
        result[key.toString()] = entryValue;
      }
    });
    return result;
  }
  return <String, Object?>{};
}

/// Safely decodes a dynamic JSON list into a list of typed maps.
List<Map<String, Object?>> asJsonMapList(Object? value) {
  if (value is List<Object?>) {
    return value.map(asJsonMap).where((Map<String, Object?> item) => item.isNotEmpty).toList();
  }
  return const <Map<String, Object?>>[];
}

/// Safely extracts a string list from a JSON map without dynamic calls.
List<String> jsonStringList(Map<String, Object?> map, String key) {
  final Object? raw = map[key];
  if (raw is List<Object?>) {
    return raw.where((Object? e) => e != null).map((Object? e) => e.toString()).toList();
  }
  return const <String>[];
}

/// Safely extracts a string from a JSON map without dynamic calls.
String jsonString(Map<String, Object?> map, String key, [String fallback = '']) {
  final Object? raw = map[key];
  if (raw == null) {
    return fallback;
  }
  return raw.toString();
}

/// Safely extracts an integer from a JSON map.
int jsonInt(Map<String, Object?> map, String key, [int fallback = 0]) {
  final Object? raw = map[key];
  if (raw is int) {
    return raw;
  }
  if (raw is num) {
    return raw.toInt();
  }
  if (raw is String) {
    return int.tryParse(raw) ?? fallback;
  }
  return fallback;
}

/// Safely extracts a boolean from a JSON map.
bool jsonBool(Map<String, Object?> map, String key, [bool fallback = false]) {
  final Object? raw = map[key];
  if (raw is bool) {
    return raw;
  }
  if (raw is String) {
    if (raw.toLowerCase() == 'true') {
      return true;
    }
    if (raw.toLowerCase() == 'false') {
      return false;
    }
  }
  return fallback;
}

/// Portal user roles mirroring the Spring Boot backend `IdentityRole`.
enum PortalRole {
  resident('RESIDENT', '居民'),
  admin('ADMIN', '社区管理员'),
  partner('PARTNER', '合作人员'),
  restaurant('RESTAURANT', '餐厅人员'),
  courier('COURIER', '配送员'),
  carer('CARER', '宠物照护者');

  /// Creates a portal role definition.
  const PortalRole(this.apiName, this.identityName);

  /// Backend role identifier string.
  final String apiName;

  /// Human-readable role title.
  final String identityName;

  /// Parses a role name returned by `/api/mobile/v1/session`.
  static PortalRole fromApi(String? raw) {
    for (final PortalRole role in PortalRole.values) {
      if (role.apiName == raw) {
        return role;
      }
    }
    return PortalRole.resident;
  }
}

/// Top-level modules accessible in the unified Shadcn sidebar shell.
enum PortalSection {
  workbench('/workbench', '工作台', '工作台概览'),
  inbox('/messages', '站内消息', '消息'),
  square('/resident/square', '邻里广场', '邻里广场'),
  meals('/resident/meals', '社区助餐', '社区服务'),
  pets('/resident/pets', '宠物照护', '社区服务'),
  repairs('/resident/repairs', '报修与便民', '社区服务'),
  bills('/resident/bills', '水电账单', '社区服务'),
  calendar('/resident/calendar', '家庭日历', '社区服务'),
  plans('/resident/plans', '周期计划', '社区服务'),
  households('/resident/households', '家庭档案与授权', '账号与家庭'),
  incidents('/incidents', '异常中心', '社区服务'),
  staffMealOrders('/staff/meals', '助餐订单', '助餐业务'),
  restaurantMenu('/staff/meals/menu', '菜单和供餐', '助餐业务'),
  staffCourierDeliveries('/staff/courier', '我的配送', '配送业务'),
  staffPlanChanges('/staff/plan-changes', '周期变更审批', '周期审批'),
  staffRepairDispatches('/staff/repairs', '我的派单', '工单办理'),
  staffCarerTasks('/staff/pets', '照护需求与任务', '照护业务'),
  adminRegistrations('/admin/registrations', '账号审核', '社区治理'),
  adminRepairs('/admin/repairs', '报修与便民管理', '工单与账单'),
  adminBills('/admin/bills', '水电管理', '工单与账单'),
  adminReminders('/admin/utility-reminders', '人工提醒', '工单与账单'),
  adminIncidents('/admin/incidents', '异常中心', '社区治理'),
  adminPostReviews('/admin/square/reviews', '帖子审核', '广场管理'),
  adminWishes('/admin/square/wishes', '愿望清单管理', '广场管理'),
  adminEvents('/admin/square/events', '活动管理', '广场管理'),
  adminReports('/admin/square/reports', '处理举报', '广场管理'),
  adminPetQualifications('/admin/pets/qualifications', '宠物照护审核', '专项审核'),
  adminPetRefusals('/admin/pets/refusals', '拒绝派单申请', '专项审核'),
  adminCatalog('/admin/catalog', '社区基础资料', '基础配置'),
  adminPartners('/admin/partners', '合作人员', '基础配置'),
  adminUtilityLinks('/admin/households/utility-links', '户号关联', '家庭与户号'),
  adminHandoffs('/admin/households/handoffs', '家庭业务交接', '家庭与户号'),
  adminHouseholdAudit('/admin/households/audit', '家庭归属核对', '家庭与户号'),
  profile('/account/profile', '个人信息', '账号设置');

  /// Creates a navigation section descriptor.
  const PortalSection(this.routePath, this.title, this.groupTitle);

  /// Logical web route equivalent.
  final String routePath;

  /// Display title shown in sidebar and header breadcrumb.
  final String title;

  /// Group label rendered in the sidebar.
  final String groupTitle;

  /// Concise label shown in the mobile bottom navigation bar.
  String get shortTitle => switch (this) {
    PortalSection.workbench => '工作台',
    PortalSection.inbox => '消息',
    PortalSection.square => '广场',
    PortalSection.meals => '助餐',
    PortalSection.pets => '宠物',
    PortalSection.repairs => '报修',
    PortalSection.bills => '账单',
    PortalSection.calendar => '日历',
    PortalSection.plans => '计划',
    PortalSection.households => '家庭',
    PortalSection.incidents => '异常',
    PortalSection.staffMealOrders => '订单',
    PortalSection.restaurantMenu => '菜单',
    PortalSection.staffCourierDeliveries => '配送',
    PortalSection.staffPlanChanges => '变更',
    PortalSection.staffRepairDispatches => '派单',
    PortalSection.staffCarerTasks => '照护',
    PortalSection.adminRegistrations => '审核',
    PortalSection.adminRepairs => '报修',
    PortalSection.adminBills => '水电',
    PortalSection.adminReminders => '提醒',
    PortalSection.adminIncidents => '异常',
    PortalSection.adminPostReviews => '审帖',
    PortalSection.adminWishes => '愿望',
    PortalSection.adminEvents => '活动',
    PortalSection.adminReports => '举报',
    PortalSection.adminPetQualifications => '资质',
    PortalSection.adminPetRefusals => '拒单',
    PortalSection.adminCatalog => '资料',
    PortalSection.adminPartners => '合作',
    PortalSection.adminUtilityLinks => '户号',
    PortalSection.adminHandoffs => '交接',
    PortalSection.adminHouseholdAudit => '核对',
    PortalSection.profile => '我的',
  };
}

/// Authenticated actor profile returned by `/api/mobile/v1/session`.
@immutable
class UserProfile {
  /// Creates an immutable authenticated user profile.
  const UserProfile({
    required this.accountId,
    required this.username,
    required this.displayName,
    required this.role,
    required this.communityId,
    required this.communityName,
    required this.avatarId,
    required this.phone,
    required this.email,
    required this.appearanceMode,
    required this.themeHue,
  });

  /// Constructs a [UserProfile] from backend JSON.
  factory UserProfile.fromJson(Map<String, Object?> map) {
    final Object? rawHue = map['themeHue'];
    final int? parsedHue = rawHue is num
        ? rawHue.toInt()
        : (rawHue is String ? int.tryParse(rawHue) : null);
    return UserProfile(
      accountId: jsonInt(map, 'accountId'),
      username: jsonString(map, 'username'),
      displayName: jsonString(map, 'displayName', jsonString(map, 'username')),
      role: PortalRole.fromApi(jsonString(map, 'role')),
      communityId: jsonInt(map, 'communityId', 1),
      communityName: jsonString(map, 'communityName', '默认社区'),
      avatarId: jsonString(map, 'avatarId', 'initial'),
      phone: jsonString(map, 'phone'),
      email: jsonString(map, 'email'),
      appearanceMode: PortalThemeMode.fromApi(jsonString(map, 'appearanceMode')),
      themeHue: parsedHue,
    );
  }

  /// Numeric account primary key.
  final int accountId;

  /// Unique login username.
  final String username;

  /// User display name.
  final String displayName;

  /// Active identity role.
  final PortalRole role;

  /// Bound community ID.
  final int communityId;

  /// Localized community name.
  final String communityName;

  /// Avatar identifier (`initial`, preset SVG id, or `upload-...`).
  final String avatarId;

  /// Contact phone number.
  final String phone;

  /// Contact email address.
  final String email;

  /// Persisted display mode.
  final PortalThemeMode appearanceMode;

  /// Optional custom HSL hue (`0..360`).
  final int? themeHue;

  /// First character used inside initial avatars.
  String get initialLetter => displayName.trim().isEmpty ? '邻' : displayName.trim().substring(0, 1);

  /// Returns the ordered list of sidebar navigation sections for this user's [role].
  List<PortalSection> get allowedSections => switch (role) {
    PortalRole.resident => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.square,
      PortalSection.inbox,
      PortalSection.meals,
      PortalSection.pets,
      PortalSection.repairs,
      PortalSection.bills,
      PortalSection.calendar,
      PortalSection.plans,
      PortalSection.households,
      PortalSection.incidents,
      PortalSection.profile,
    ],
    PortalRole.admin => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.inbox,
      PortalSection.adminRegistrations,
      PortalSection.adminRepairs,
      PortalSection.adminBills,
      PortalSection.adminReminders,
      PortalSection.adminIncidents,
      PortalSection.adminPostReviews,
      PortalSection.adminWishes,
      PortalSection.adminEvents,
      PortalSection.adminReports,
      PortalSection.adminPetQualifications,
      PortalSection.adminPetRefusals,
      PortalSection.adminCatalog,
      PortalSection.adminPartners,
      PortalSection.adminUtilityLinks,
      PortalSection.adminHandoffs,
      PortalSection.adminHouseholdAudit,
      PortalSection.profile,
    ],
    PortalRole.restaurant => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.inbox,
      PortalSection.staffMealOrders,
      PortalSection.restaurantMenu,
      PortalSection.staffPlanChanges,
      PortalSection.profile,
    ],
    PortalRole.courier => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.inbox,
      PortalSection.staffCourierDeliveries,
      PortalSection.profile,
    ],
    PortalRole.partner => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.inbox,
      PortalSection.staffRepairDispatches,
      PortalSection.profile,
    ],
    PortalRole.carer => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.inbox,
      PortalSection.staffCarerTasks,
      PortalSection.staffPlanChanges,
      PortalSection.profile,
    ],
  };

  /// Returns the primary quick-select modules shown in the mobile bottom navigation bar.
  List<PortalSection> get bottomNavSections => switch (role) {
    PortalRole.resident => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.square,
      PortalSection.meals,
      PortalSection.repairs,
      PortalSection.bills,
    ],
    PortalRole.admin => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.adminRepairs,
      PortalSection.adminBills,
      PortalSection.adminIncidents,
      PortalSection.adminRegistrations,
    ],
    PortalRole.restaurant => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.staffMealOrders,
      PortalSection.restaurantMenu,
      PortalSection.staffPlanChanges,
    ],
    PortalRole.courier => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.staffCourierDeliveries,
      PortalSection.inbox,
      PortalSection.profile,
    ],
    PortalRole.partner => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.staffRepairDispatches,
      PortalSection.inbox,
      PortalSection.profile,
    ],
    PortalRole.carer => const <PortalSection>[
      PortalSection.workbench,
      PortalSection.staffCarerTasks,
      PortalSection.staffPlanChanges,
      PortalSection.profile,
    ],
  };
}

/// Complete client appearance state including web-parity background and font settings.
@immutable
class AppearanceState {
  /// Creates an immutable appearance configuration.
  const AppearanceState({
    this.mode = PortalThemeMode.light,
    this.themeHue,
    this.fontStyle = PortalFontStyle.sans,
    this.backgroundBase64 = '',
    this.backgroundOpacity = kDefaultBgOpacity,
    this.sidebarCollapsed = false,
  });

  /// Active theme mode (`light`, `dark`, or `system`).
  final PortalThemeMode mode;

  /// Optional theme accent hue (`0..360`).
  final int? themeHue;

  /// Active font preset (`sans`, `mono`, `tech`, `serif`, `kai`, `round`).
  final PortalFontStyle fontStyle;

  /// Base64-encoded JPEG/PNG custom background image, or empty when disabled.
  final String backgroundBase64;

  /// Background opacity percentage (`5..100`).
  final int backgroundOpacity;

  /// Whether the wide-mode sidebar is collapsed to its compact icon rail.
  final bool sidebarCollapsed;

  /// Whether a custom background image is active.
  bool get hasCustomBackground => backgroundBase64.isNotEmpty;

  /// Creates an updated copy with specified fields overridden.
  AppearanceState copyWith({
    PortalThemeMode? mode,
    int? themeHue,
    bool clearThemeHue = false,
    PortalFontStyle? fontStyle,
    String? backgroundBase64,
    int? backgroundOpacity,
    bool? sidebarCollapsed,
  }) => AppearanceState(
    mode: mode ?? this.mode,
    themeHue: clearThemeHue ? null : (themeHue ?? this.themeHue),
    fontStyle: fontStyle ?? this.fontStyle,
    backgroundBase64: backgroundBase64 ?? this.backgroundBase64,
    backgroundOpacity: (backgroundOpacity ?? this.backgroundOpacity).clamp(5, 100),
    sidebarCollapsed: sidebarCollapsed ?? this.sidebarCollapsed,
  );
}

/// Workbench group matching AI Elements Plan compound cards on the home screen.
@immutable
class WorkbenchGroup {
  /// Creates a workbench task group.
  const WorkbenchGroup({required this.label, required this.items});

  /// Parses a workbench group returned by `/workspaces/{cid}/{role}`.
  factory WorkbenchGroup.fromJson(Map<String, Object?> map) => WorkbenchGroup(
    label: jsonString(map, 'label'),
    items: asJsonMapList(map['active'] ?? map['items']).map(WorkbenchItem.fromJson).toList(),
  );

  /// Group heading.
  final String label;

  /// Active items inside this group.
  final List<WorkbenchItem> items;
}

/// Individual todo/entry inside a [WorkbenchGroup].
@immutable
class WorkbenchItem {
  /// Creates a workbench entry.
  const WorkbenchItem({
    required this.label,
    required this.target,
    required this.count,
    required this.contextText,
    required this.isRisk,
    this.href = '',
  });

  /// Parses an entry from backend JSON.
  factory WorkbenchItem.fromJson(Map<String, Object?> map) => WorkbenchItem(
    label: jsonString(map, 'label'),
    target: jsonString(map, 'target', jsonString(map, 'href')),
    href: jsonString(map, 'href', jsonString(map, 'target')),
    count: jsonInt(map, 'count'),
    contextText: jsonString(map, 'context'),
    isRisk: jsonBool(map, 'risk'),
  );

  /// Display title.
  final String label;

  /// Target route path.
  final String target;

  /// Concrete link href returned by `/workbench`.
  final String href;

  /// Numeric badge count.
  final int count;

  /// Optional subtitle or deadline context.
  final String contextText;

  /// Whether the item represents an overdue or alert condition.
  final bool isRisk;
}
