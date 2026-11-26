# 第六步：其余五类角色业务端与全量跨端回归

更新于 2026-11-26，对应分支 `codex/android-staff-roles`。

## 1. 实现范围

### 后端移动端接口（全部纳入 `MobileErrors` 统一错误处理）
- **餐厅 / 配送员餐食履约**：`src/main/java/com/community/portal/meal/MobileStaffMealController.java`（`/api/mobile/v1/staff/meals`），支持订单分页查看、详情、分配配送员及状态推进；仅限 `RESTAURANT` / `COURIER`。
- **周期计划变更审批**：`src/main/java/com/community/portal/recurring/MobileStaffRecurringController.java`（`/api/mobile/v1/staff/plan-changes`），支持查看待审核变更并批准或拒绝；仅限 `RESTAURANT` / `CARER`。
- **合作人员 / 管理员维修派单**：`src/main/java/com/community/portal/repair/MobileStaffRepairController.java`（`/api/mobile/v1/staff/repairs`），支持工单列表、详情、受理/派单/开工/提交结果/验收；仅限 `PARTNER` / `ADMIN`。
- **照护者宠物任务**：`src/main/java/com/community/portal/pet/MobileStaffPetController.java`（`/api/mobile/v1/staff/pets`），支持照护任务列表、详情、到场打卡与清单逐项完成；仅限 `CARER`。
- **社区管理员后台**：`src/main/java/com/community/portal/web/MobileAdminController.java`（`/api/mobile/v1/admin`），支持注册审核、邻里广场发帖审核、愿望清单进度更新与社区活动查看/取消；仅限 `ADMIN`。

### Android 端页面
- `android/app/src/main/java/com/community/portal/android/StaffWorkScreens.kt`：实现 10 个员工与管理员业务页面（餐厅订单、配送任务、周期计划变更审批、维修派单、宠物照护、管理员维修/注册审核/发帖审核/愿望清单/活动管理），沿用 `PortalTheme` 视觉规范与交互动画。
- `android/app/src/main/java/com/community/portal/android/AccountScreen.kt`：五类非居民角色工作台全部接入原生业务入口。

## 2. 自动化测试与构建验证

- **Maven 后端测试与格式**：`.\mvnw.cmd spotless:apply verify` 通过，共 **48/48** 项单元测试通过（覆盖全部员工、管理端及宠物换人/评价/举报/申诉控制器），Spotless 检查 163 个 Java 文件全部洁净。
- **18101 联调环境**：保卷重建 `community-portal-android-meals-app-1` 后 `/health` 返回 `ready`，Flyway 保持 **V42**，历史数据库卷与上传卷完整保留。
- **Android 调试包**：`.\gradlew.bat :app:assembleDebug` 构建通过，最新 APK SHA-256 为 `D49C437141352251CA5982C63DD668CDB4C2667D264D896C0AE5538646E72F5B`，已安装启动至模拟器。
- **全角色工作台核对与补齐**：
  - 管理员全部 14 个入口（含水电缴费审核枚举修正、活动发布、检查费/设施登记、户号关联审批、合作状态调整、居民宠物核验、宠物异常申诉复核）均已接通；
  - 餐厅端新增独立 [RestaurantMenuScreen.kt](app/src/main/java/com/community/portal/android/RestaurantMenuScreen.kt)，补齐新菜品上架与照片上传、照片预览与更换、菜品编辑与上下架、时段管理、库存设置与规格管理；
  - 宠物照护者与居民端补齐宠物换人（发起/确认/撤回/交接）、服务评价、举报/争议、补充材料与申诉（[PetCaseScreens.kt](app/src/main/java/com/community/portal/android/PetCaseScreens.kt)），照护者另补齐接单申请、离场回执与照片上传、拒绝派单申请、照护资格申请；合作人员补齐 5 类便民报价与完工照片上传。
- **仍待验收边界**：真机、发布 HTTPS、签名打包、断网提交复现与实体钥匙全流程实机复验仍待完成，详见 [交接文档](HANDOFF.md)。

## 3. 全量跨端回归记录（18101）

1. **六角色登录、权限隔离与退出**：`RESIDENT`、`PARTNER`、`RESTAURANT`、`COURIER`、`CARER`、`ADMIN` 全部完成登录、本角色接口 `200`、越权接口 `403`、退出登录及退出后 `/session` 返回 `401` 验证。
2. **管理员与居民跨端闭环**：管理员通过 `/api/mobile/v1/admin/square/reviews/1` 审核通过帖子 `#1`，居民端 `/api/mobile/v1/square/posts` 即时可见。
3. **历史基线回归**：
   - 公共报修 `#1`、完整站内消息列表（20 条）可访问；
   - 助餐订单 `#3` / `#4`、宠物任务 `#2`、水电账单 `#1` / `#2` 均可正常读取；
   - 家庭日历 `2026-11` 与 `2026-12`、周期计划（4 条）、异常中心、邻里广场（帖子/活动/愿望）及家庭专用账号数据全部正常；
   - 外社区账号访问本社区报修 `#1`、宠物 `#2`、水电 `#1` 均返回 `403/404`。
