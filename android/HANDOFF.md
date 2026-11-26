# 安卓日历稳定版交接

更新于 2026-11-26。接手者先读本文，再按模块查验收记录和实际源码。

## 代码基线

- 仓库为 [montongyu/community-portal](https://github.com/montongyu/community-portal)。本机工作区为 `C:/Users/10762/Desktop/work/Software Engineering/community-portal-android`。
- 本次交付分支为 `codex/android-calendar-milestone`，从开发分支 `codex/android-calendar` 的验收提交 `59222782e444562e861e77bf58c522ea6115c9d2` 建立。交付分支头包含本交接文档。日历实现为 `fe08d5c`，取消备忘录编辑修正为 `be1f89a`。
- 网页业务基线为 `471ee9e`。Spring Boot、Thymeleaf 网页与 Kotlin／Jetpack Compose App 共用业务服务、账号、PostgreSQL 和上传文件。移动 JSON 接口位于 `/api/mobile/v1`，复用 Spring Security 会话、Cookie、CSRF 和后端权限校验。
- 便民稳定分支 `codex/android-convenience-milestone` 对应 `f51c0af9ee8e414dcc651304538e8107263c2c61`。本次交付包含从网页基线至日历的完整安卓提交链。团队主线按既有协作流程管理。

新电脑取得代码后，可按以下命令建立自己的后续分支。目录由操作者自行选择。

```powershell
git clone --branch codex/android-calendar-milestone https://github.com/montongyu/community-portal.git community-portal-android
Set-Location community-portal-android
git status --short --branch
git log -4 --oneline
git switch -c codex/android-recurring
```

同一电脑已存在工作区时先检查未提交修改，保留后再切分支。网页主线和旧安卓分支的历史说明须结合下面的环境差异阅读。

## 环境、私有配置和迁移

| 用途 | 连接与状态 |
| --- | --- |
| 当前集成验收环境 | 网页 `http://127.0.0.1:18101/login`，健康检查 `http://127.0.0.1:18101/health` |
| Android 模拟器默认后端 | `http://10.0.2.2:18101`。该地址指向运行模拟器的电脑 |
| Compose | 项目 `community-portal-android-meals`，服务 `app`、`db`，数据库 `community`，数据库用户 `community` |
| PostgreSQL 命名卷 | `community-portal-android-meals_postgres-data` 挂载 `/var/lib/postgresql/data` |
| 上传命名卷 | `community-portal-android-meals_repair-uploads` 挂载应用 `/app/uploads` |
| 18101 Flyway | V42。V40 为网页 `V40__utility_reminder_batch_draft.sql`，V41 为 `V41__mobile_repair_submissions.sql`，V42 为 `V42__mobile_pet_submissions.sql` |
| 旧安卓环境 | 18090，项目 `community-portal-campus-test`，旧安卓 V40，用于旧 APK、工单 #3、消息 #907 回查 |
| 日常网页 | 8080 属于日常环境，开发与验收优先使用上述隔离项目 |

2026-11-26 本轮交接检查时，18101 的 app、db 均 healthy，`/health` 返回 `ready`，`/login` 为 HTTP 200。直接查 Flyway 历史，V40/V41/V42 均成功。18090 的 `/health` 同样返回 `ready`。

**旧 18090 的安卓 V40 与网页 V40 内容不同。** 当前集成分支保留网页 V40 原编号和原内容，把安卓报修去重放入 V41，宠物请求去重放入 V42。旧安卓 V40 库升级到集成版的副本迁移仍待验证。恢复旧数据前先确认来源 Git、Flyway 历史与上传卷，在备份副本验证升级和回退。原 18090 是历史回查环境。已有集成 V42 快照则使用本分支及匹配的上传文件在隔离卷恢复。

以下位置留在本机，通过私下方式向接手者提供所需内容。

- `.verify/meal-integration/private/compose.env` 保存 18101 的端口与数据库凭据，沿用现值。现有数据库的密码和卷名需匹配。
- 同目录 `accounts.json` 为原跨端测试账号，`household-accounts.json` 为家庭专用居民，`pet-alternative.json` 为额外照护者。本文与 Git 仓库不保存密码。
- `.verify/` 包含临时验收脚本、数据编号、日志和私有准备状态。准备脚本 `scripts/campus_test/prepare.py` 已入库，但准备实例时先按 [助餐集成记录](PHASE-4-MEALS.md) 核对其项目、私有目录和证据目录，避免默认落入旧环境。
- `android/local.properties` 保存本机 SDK 路径或调试地址。签名文件、数据库快照、上传文件和构建缓存各自在本机保存。
- 全新电脑仅克隆代码时，没有当前验收库和附件。空库通过 Flyway 建表，再按根 README 的无示例初始化和注册审核流程准备数据。若要继续当前编号和测试进度，需要私下传输匹配的数据库快照、上传文件与私有配置。

## Windows 构建和保卷运行

后端使用 Java 21、Spring Boot、PostgreSQL 16、Flyway 和 Maven Wrapper。平时 Compose 启动由 Dockerfile 构建 Java 应用。单独跑 Maven 检查时，本机需要 Java 21。

在本机安卓工作区根目录执行以下命令。新电脑将第一行换成自己的克隆目录，并准备匹配的私有配置。

```powershell
Set-Location 'C:/Users/10762/Desktop/work/Software Engineering/community-portal-android'
$envFile = '.verify/meal-integration/private/compose.env'
docker info
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait
docker compose --env-file $envFile -p community-portal-android-meals ps
docker compose --env-file $envFile -p community-portal-android-meals logs --tail 100 db app
curl.exe -fsS http://127.0.0.1:18101/health
```

普通停止和恢复保留命名卷。

```powershell
docker compose --env-file $envFile -p community-portal-android-meals down
docker compose --env-file $envFile -p community-portal-android-meals up -d --wait
```

恢复当前验收数据时使用原项目名和环境文件。删除命名卷的操作会丢失数据库或上传文件，需要另行核对备份及授权。已有配置中的数据库密码继续沿用。新建独立空库时使用自己生成的数据库密码，标准启动维持无内置示例。

本机 Java 与 Android SDK 路径可从以下命令取得。其他电脑按实际安装目录调整。

```powershell
$env:JAVA_HOME = 'C:/Program Files/Java/jdk-21'
$env:Path = "$env:JAVA_HOME/bin;$env:Path"
.\mvnw.cmd verify

$env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
$env:ANDROID_HOME = 'C:/Users/10762/AppData/Local/Android/Sdk'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
Set-Location android
.\gradlew.bat :app:assembleDebug
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
& $adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:18101
```

已验证工具链为 Android Studio JBR 25、SDK API 37、Gradle Wrapper 9.7.1、AGP 9.2.0、Kotlin／Compose 编译器 2.2.10，依赖以工程文件为准。签名和发布部署留在后续验收。调试地址可由本机 `local.properties` 的 `portal.debugBaseUrl` 或 Gradle 属性覆盖，ADB `portal_endpoint` 仅供调试版；发布地址使用 `portal.releaseBaseUrl` 并要求 HTTPS。真机访问开发电脑需要可达的网络地址与端口配置，回环绑定的当前 Compose 地址只适用于本机及模拟器。

## APK 交付

验收 APK 在本机 `android/app/build/outputs/apk/debug/app-debug.apk`，SHA-256 为：

```text
67E1998FE46733DC712F7871B03A57AF34501F29BA7D77B76AFE50792FE55E3F
```

本轮重新计算结果与日历验收记录一致，另在本机忽略目录 `.verify/android-milestones/android-calendar-5922278.apk` 保存同一 APK，便于后续开发后回查。APK 构建输出被 Git 忽略。接手者若要安装这一份验收二进制，需要通过私下渠道单独传 APK；也可从本分支构建。不同本机的调试签名和构建环境可能产生不同文件哈希。若替换 APK 时出现签名不一致，先保存所需设备端状态，再按实际情况处理安装。

## 已交付范围与文档索引

下面均已有模块级跨端验收，具体场景、已测权限和截图见对应文档。旧文档的端口、迁移编号和 APK 哈希对应当轮基线，本次整体运行基线以本文为准。

| 已完成模块 | 接续文档 |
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
| 周期计划（助餐/宠物周重复、单次调整/暂停/取消/重试）及全端主题、矢量图标与动画升级 | [周期计划](PHASE-4-RECURRING.md) |
| 完整站内消息、异常中心及邻里广场（话题、活动、愿望清单） | [消息异常与广场](PHASE-5-SQUARE-AND-INBOX.md) |
| 其余五类角色业务端（合作人员、餐厅、配送员、照护者、社区管理员）及全量回归 | [员工与管理端](PHASE-6-STAFF-ROLES.md) |

六类角色的全部移动端业务（含管理员全部 14 项及餐厅菜单和供餐）已全部接通原生 Jetpack Compose 界面，Maven 46 项测试、Spotless、18101 保卷重建与六角色全量回归均已通过，最新调试包 SHA-256 为 `387E7D49B1EB196DB3E77D3268D4B7650A6DEC7FF82B0C604852E9413D88A3EF`。

Maven 20 项测试、Spotless、Compose 和 Gradle 在前轮日历验收通过，APK 实际安装在 Android 模拟器。此次交接只新增交接资料及忽略规则，并做仓库、APK、容器和迁移的只读核对。

## 已知待验证与限制

- 实体安卓手机、发布 HTTPS、签名发布和最终安装包交付仍待验证。
- 提交成功但响应丢失的完整断网复现仍待验证。已有部分接口完成相同标识、并发和重试去重，逐项见各文档。
- 宠物实体钥匙领取归还全流程尚未完整验收。App 入口和服务校验已有，接手时按真实网页状态复验。
- 宠物换人、评价、举报与申诉的原生办理仍待接入。网页当前 `PetCaseRecords` 对举报／争议有历史双向确认条件，而新预约路径由雇主同意直接确认，任务 #2 曾显示评价入口但无举报入口。先核对当前服务和 [宠物限制记录](PHASE-4-PETS.md)，业务口径需确认。
- 旧安卓 V40 库升级到当前 V42 集成版的副本迁移尚未通过验收，须保留原历史依据。
- 完整站内消息与异常、居民广场／活动／愿望、其余角色业务端及全量 APK 回归继续分阶段交付。

## 下一轮从周期计划开始

从本交付分支新建 `codex/android-recurring`。先核对当前网页 `RecurringController`、`RecurringPlans`、`recurring/` 模板及助餐、宠物的调用位置，再定义移动 API。按现有业务逐项确认生成窗口、每周重复、单日暂停、取消、改约、后续计划规则调整、已接单或确认记录的变更确认、失败原因与重试，以及家庭权限撤销。

计划与每次发生分别管理，复用原发生标识、数据库去重和业务创建流程。单次调整只影响本次，已确认的业务安排按原规则变更。生成后让真实订单／已确认任务出现在本轮日历；暂停、失败或未确认的发生记录在计划详情显示。先复验重复／并发生成及失败后重试，再扩展其余分支。

之后顺序为完整消息与异常、邻里广场及活动、其余角色业务端。主需求及根 README 用于范围对照，实际页面、服务和权限判断是业务适配依据。

每轮回归至少检查以下记录及边界。编号仅属于现有 18101，另建空库时按实际创建结果记载。

- 六角色登录、CSRF、退出、跨社区、撤权后原会话、照片与凭证的服务端权限。
- 原公共报修 #1、进度消息 #7；助餐 #3/#4；宠物已验收 #2 和回执。
- 便民 #3/#8 的验收和报价历史，水费 #1 的旧版凭证、电费 #2 的未知截止日。
- 家庭 #3、宠物档案 #8、已完成交接 #2；重邀后旧授权不恢复。
- 日历更正账单 #4 在 2026-12-02，跨月宠物 #3 在 2026-11-30／12-01。备忘录 #1 已在验收中删除，复做须创建新记录。
- 真正的未来预约按当前项目日期重建，历史验收日期只用于回查。普通保卷重建后再查新数据和上传内容。
