# 安卓端开发与验收交接文档

更新于 2026-11-26。接手者先读本文，再按模块查验收记录和实际源码。

## 代码基线

- 仓库为 [montongyu/community-portal](https://github.com/montongyu/community-portal)。本机工作区为 `C:/Users/10762/Desktop/work/Software Engineering/community-portal-android`。
- 当前开发分支为 `codex/android-staff-roles`（基于原日历稳定版 `codex/android-calendar-milestone` 提交 `4ed3201` 顺序推进，历经 `codex/android-recurring` `6884f78`、`codex/android-incidents-square` `6da240c`，至当前员工与管理端提交链 `45b73bb` → `c2f838d` → `7cdad8e` → `c65fc77` → `250df14`）。
- **远端同步状态**：截至本轮文档更新，本地 `origin/codex/android-calendar-milestone` 仍指向 `4ed3201`，`codex/android-recurring`、`codex/android-incidents-square` 与 `codex/android-staff-roles` **尚未推送至 GitHub**，须由负责人确认后再执行推送。
- 网页业务基线为 `471ee9e`。Spring Boot、Thymeleaf 网页与 Kotlin／Jetpack Compose App 共用业务服务、账号、PostgreSQL 和上传文件。移动 JSON 接口位于 `/api/mobile/v1`，复用 Spring Security 会话、Cookie、CSRF 和后端权限校验。

## 环境、私有配置和迁移

| 用途 | 连接与状态 |
| --- | --- |
| 当前集成验收环境 | 网页 `http://127.0.0.1:18101/login`，健康检查 `http://127.0.0.1:18101/health` |
| Android 模拟器默认后端 | `http://10.0.2.2:18101`。该地址指向运行模拟器的电脑 |
| Compose | 项目 `community-portal-android-meals`，服务 `app`、`db`，数据库 `community`，数据库用户 `community` |
| PostgreSQL 命名卷 | `community-portal-android-meals_postgres-data` 挂载 `/var/lib/postgresql/data` |
| 上传命名卷 | `community-portal-android-meals_repair-uploads` 挂载应用 `/app/uploads` |
| 18101 Flyway | V42。V40 为网页 `V40__utility_reminder_batch_draft.sql`，V41 为 `V41__mobile_repair_submissions.sql`，V42 为 `V42__mobile_pet_submissions.sql`（本轮无新增迁移） |
| 旧安卓环境 | 18090，项目 `community-portal-campus-test`，旧安卓 V40，仅作历史回查，禁止改动 |
| 日常网页 | 8080 属于日常环境，开发与验收优先使用 18101 隔离项目 |

- `.verify/meal-integration/private/compose.env` 保存 18101 的端口与数据库凭据，沿用现值。
- 同目录 `accounts.json`、`household-accounts.json`、`pet-alternative.json` 保存本地联调测试账号。本文与 Git 仓库不保存密码。
- `android/local.properties`、签名文件、数据库快照、上传文件和构建缓存均仅留存在本机。

## Windows 构建和保卷运行

后端使用 Java 21、Spring Boot、PostgreSQL 16、Flyway 和 Maven Wrapper。Android 工具链为 Android Studio JBR 25、SDK API 37、Gradle Wrapper 9.7.1、AGP 9.2.0、Kotlin／Compose 编译器 2.2.10。

```powershell
Set-Location 'C:/Users/10762/Desktop/work/Software Engineering/community-portal-android'
$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait --no-deps app
curl.exe -fsS http://127.0.0.1:18101/health

$env:JAVA_HOME = 'C:/Program Files/Java/jdk-21'
$env:Path = "$env:JAVA_HOME/bin;$env:Path"
.\mvnw.cmd spotless:apply verify

$env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
$env:ANDROID_HOME = 'C:/Users/10762/AppData/Local/Android/Sdk'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
Set-Location android
.\gradlew.bat :app:assembleDebug
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
& $adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:18101
```

## 当前 APK 核对

- 最新调试包位置：`android/app/build/outputs/apk/debug/app-debug.apk`
- 当前实测 SHA-256（对应提交 `250df14`）：

```text
0ED9065FF5E2EF7DEA489B2C18CEC5C9B3DB9B3B9AED237F4C6DC16C3235244B
```

- 历史日历里程碑 `4ed3201` 的旧归档包仍保留在本机忽略目录 `.verify/android-milestones/android-calendar-5922278.apk`（SHA-256 `67E1998FE46733DC712F7871B03A57AF34501F29BA7D77B76AFE50792FE55E3F`），仅供回查。

## 已接入模块与文档索引

| 已接入模块 | 接续文档 |
| --- | --- |
| 工程、主题、连接检测、调试配置 | [第一步说明](README.md) |
| 登录、注册、会话、本人资料、头像、改密、六角色落地和导航 | [第二步](PHASE-2.md) |
| 公共报修、相机／选图、附件、工单进度及报修消息／已读 | [第三步](PHASE-3.md) |
| 居民助餐、菜单核对、到店与配送、订单和确认收餐；网页主线整合及迁移差异 | [助餐](PHASE-4-MEALS.md) |
| 单次宠物发布、申请沟通、同意预约、改约／取消、回执与验收 | [宠物](PHASE-4-PETS.md) |
| 送水、住户疏通、检查费改价、逐笔费用确认、履约及验收、报价消息 | [便民](PHASE-4-CONVENIENCE.md) |
| 水电筛选、反馈及凭证、退回补交、版本历史、问题反馈、户号申请 | [水电](PHASE-4-UTILITY-BILLS.md) |
| 单家庭归属、邀请、成员移除、档案、业务授权、撤权交接、家庭归档 | [家庭](PHASE-4-HOUSEHOLDS.md) |
| 完整月历、筛选、业务详情返回、跨月、备忘录跨端增改删和撤权 | [家庭日历](PHASE-4-CALENDAR.md) |
| 周期计划（助餐/宠物周重复、单次调整/暂停/取消/重试）及全局主题、矢量图标与交互动画 | [周期计划](PHASE-4-RECURRING.md) |
| 完整站内消息、异常中心及邻里广场（话题、活动、愿望清单） | [消息异常与广场](PHASE-5-SQUARE-AND-INBOX.md) |
| 六类角色业务端（含管理员全部 14 项、餐厅菜单/新菜上架与传图、照护者接单/离场回执、合作人员报价/完工传图） | [员工与管理端](PHASE-6-STAFF-ROLES.md) |

截至本轮，Maven **46/46** 项单元测试与 Spotless（161 个 Java 文件）、18101 保卷重建及六角色 API 回归脚本均已通过，最新 Debug APK 已安装至本地模拟器。

## 尚不能认定全部完成：待实现与待验收项

以下项目经对照源码与当前环境核实，**尚未完成或尚未验收**，须在后续阶段逐项闭环：

1. **宠物照护尚未接入原生的网页子流程**（已核对 `MobilePetController`、`PetController`、`PetCaseController` 源码）：
   - **宠物换人**：`/resident/pets/{id}/replacements`、撤回换人、交接确认尚未接入移动 API 与 App 页面。
   - **评价、举报与申诉**：`PetCaseController` 的居民评价（`/records/review`）、双方举报（`/records/report`）、补充说明/申诉（`/records/{report}`）及管理员复核（`/admin/incidents/{id}/pet-records/{appeal}/review`）尚未接入原生；且须先确认 `PetCaseRecords` 对举报／争议的业务口径。
   - **实体钥匙领取归还全流程**：移动端入口与后端校验已存在，但尚未按真实网页状态完成端到端实机复验。
2. **发布级与异常边界验收（均待实测）**：
   - 实体安卓真机安装、权限与相机/相册兼容性验收；
   - 发布 HTTPS 地址（`portal.releaseBaseUrl`）、Release 签名配置、混淆打包及最终发布安装包交付；
   - 「提交成功但响应丢失」的完整断网重发与幂等复现验证；
   - 旧安卓 `18090`（V40）数据库向当前集成版 V42 的副本升级与回退验证。
3. **远端仓库同步**：
   - 本地 `codex/android-staff-roles` 等新增分支尚未推送到 GitHub `origin`，须在确认代码与文档后推送并更新远端跟踪分支。

## 回归核对基线（18101）

每轮回归至少检查以下记录及边界（编号属于现有 18101 隔离库）：

- 六角色登录、CSRF、退出（退出后 `/session` 返回 `401`）、跨社区隔离、照片与凭证的服务端权限；
- 原公共报修 #1、站内消息列表；助餐 #3/#4；宠物已验收 #2 和回执；
- 水费 #1 与电费 #2 详情；家庭专用账号数据；
- 日历 2026-11 / 2026-12、周期计划、异常中心、邻里广场（帖子/活动/愿望）；
- 管理员全部 14 项入口、餐厅菜单与新菜上架/照片接口、照护者与合作人员业务接口的 `200` 放行与居民端 `403` 隔离。
