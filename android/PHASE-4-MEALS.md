# 安卓第四步 · 居民助餐

## 分支和迁移

- 网页业务从 `471ee9e` 开始。独立分支为 `codex/android-meal-integration`，原安卓分支 `codex/android-phase-1` 保留在 `0ba1d19`。
- 安卓四个原提交 `89c9d16`、`16e85bc`、`c97783d`、`0ba1d19` 在集成分支中分别为 `a6cb784`、`590f3c5`、`91300c4`、`15a156b`。核对 `RepairService`、`ResidentInbox`、`PageAdvice` 相对于网页基线的差异，保留新版网页的工单阶段和待办、消息读写与 HTML 错误回显。移动端增加授权后的公共进度、报修消息业务过滤以及超限 JSON 响应。
- 网页 `V40__utility_reminder_batch_draft.sql` 保持原编号及文件内容。原安卓报修去重表在集成版为 `V41__mobile_repair_submissions.sql`，助餐复用现有表、核对凭证和订单去重。
- **18090 继续运行旧安卓后端**。它的 V40 与集成库的 V40 内容不同。集成版的 Compose 操作只使用 18101 和空库验证的 18102。旧安卓库升级未执行，旧客户端与集成客户端使用各自的本机地址。旧 APK 留存于安卓工作区的 `.verify/legacy-android/app-debug.apk`，原分支亦可复建。旧库如需另做升级，须先备份并在副本验证兼容，尤其注意 V40 历史冲突，保留原实例作为回退版本。

## 运行和构建

在安卓工作区根目录用 Java 21 执行。18101 的磁盘路径和项目名按下面命令，私有配置留在 `.verify`。

```powershell
.\mvnw.cmd verify
$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait
curl.exe -fsS http://127.0.0.1:18101/health
```

若没有私有配置，先在 `.verify/meal-integration/private/compose.env` 设置 `APP_PORT=18101` 和自行生成的 `POSTGRES_PASSWORD`。已有验收库的密码配置应继续沿用。18101 网页入口为 `http://127.0.0.1:18101/login`。测试账号位于同目录的 `accounts.json`。

在 `android/` 目录使用 Android Studio JBR 和本机 SDK 构建安装：

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`，集成分支调试版默认连接 `http://10.0.2.2:18101`。可用本地调试参数覆盖。发布仍使用第二步的 HTTPS 配置。

## 移动接口

统一使用 `/api/mobile/v1` 前缀、原账号会话和 CSRF。所有助餐端点要求居民身份，具体餐厅、家庭和订单权限由现有服务校验。

| 方法及路径 | 行为 |
| --- | --- |
| GET /meals | 读取本社区可用餐厅、可代订就餐人和本人的联系人默认值 |
| GET /meals/diners/{id} | 校验代订授权后返回偏好、忌口、地址及联系资料 |
| GET /meals/restaurants/{id}/menu | 可选 `slotId` 和 `dinerId`，返回供餐时段、规格、当前份数余量、价格及同餐厅同时段提示 |
| GET /meals/restaurants/{id}/dishes/{dish}/photo | 按原菜品图片权限读取缩略图 |
| POST /meals/restaurants/{id}/review | 接收 `itemId`、`slotId`、`mode`、`bookingKind`、联系人、电话、送餐地址和 `quantities` 规格份数映射。返回真实金额、核对内容及会话令牌 |
| POST /meals/reserve | 按核对令牌提交。同一个令牌重复或并发提交返回原单号。若只有代订权限，回显成功编号并返回可查看的列表 |
| GET /meals/orders | 按权限分页读取订单 |
| GET /meals/orders/{id} | 查看该订单的保存内容、进度及是否可确认收餐 |
| POST /meals/orders/{id}/confirm | 由原角色、授权与状态规则确认已送达的订单 |

已核对 [界面效率与辅助功能](../docs/界面效率与辅助功能核验.md) 及实际 `meal-booking.js`、`MealController`、`MealCheckout`、`MealOrders`。相同就餐人、时段和餐厅的可见订单只提示核对，居民仍可提交另一个新订单。网络结果未知可先查订单，再用原核对令牌重试。餐厅仍可从新版待接单队列直接接单并保留筛选，备餐、取餐、派送、送达均用原网页操作。订单进度实时读取，助餐通知仍由原网页触发器和站内消息处理，移动端其余消息计划随后接入。

## 实测

实现提交为 `ae758fe`。2026-11-25 在 18101 的 Chrome、Android 17 模拟器和真实 PostgreSQL 上验收。

| 场景 | 实测结果 |
| --- | --- |
| 网页 V40 原库升级 | 先用 `471ee9e` 运行 18101，按新版网页注册、审核、挂靠餐厅、创建供餐时段、上传菜品图及报修附件。再保卷重建 app，由 Flyway 仅应用 V41，`app`、`db` 均 healthy，原附件仍可读取 |
| 新安装 | 独立项目 `community-portal-android-meals-fresh`、回环端口 18102、独立的 PostgreSQL 及上传卷。从空库完成 V1–V41，成功记录 41 条，双服务均 healthy，`/health` 返回 `ready` |
| 旧 18090 | 继续使用旧 APK 和旧数据库，实测工单 **#3** 已验收、照片 **#3** 原始 JPEG 10521 字节、消息 **#907** 仍为已读。旧库未执行新迁移 |
| 到店预约 | 模拟器选桂雨食堂、李沐阳、桂香南瓜饭小份软食两份，核对后生成 **#3**。餐厅在 Chrome 的待接单队列接单并保留筛选，继续制作、完成和登记到店，App 刷新显示「到店确认」 |
| 配送预约 | 模拟器在相同餐厅和时段看到重复预约提示，核对一份配送单后生成 **#4**。餐厅接单、备餐和分配配送员，配送员在原网页登记取餐、配送中和送达。居民回模拟器确认收餐，App 显示「用户确认」 |
| 立即点餐与地址 | 用本社区餐厅管理网页新增当下供餐时段。实测立即取餐和立即配送核对，空配送地址被拒绝，核对使用本次自填地址，立即时段不能冒充未来预约 |
| 库存和权限 | 售罄和不足份数均在核对被拦截，后者提示实测可订份数。未获代订授权的同社区账号被拒，新社区账号无法读取餐厅、缩略图及订单。缺 CSRF、伪造核对令牌、未送达直接确认均被拒绝 |
| 订单去重 | 在同一会话的两个请求中并发重放同一核对令牌，均返回集成库订单 **#2**，只创建一单。再次核对相同就餐人、餐厅、时段得到提醒 |
| 报修与网页 | Chrome 登录运营概览和工单待办，受理集成库工单 **#1**。移动消息 **#7** 的目标指向同工单，读取和已读成功，其他社区不能拿到消息或附件。集成库另一报修测试 **#2** 验证重试去重、文件校验与公开进度隔离 |
| 六角色与 App 报修 | Android 17 模拟器中，居民、社区管理员、合作人员、餐厅人员、配送人员、照护者均通过登录、进入各自工作台和退出。居民 App 从消息 #7 跳到报修 #1，并显示已受理 |
| 构建 | Windows Maven `verify` 共 20 项通过且 Spotless 通过，Compose 配置与标准镜像构建通过，Android Gradle 构建和调试 APK 安装成功。SHA-256 为 `134ee2601d2239929e9867c62142bfccc148089d69b57d55519ac1bac6da4fd5` |

### 复做顺序

1. 需要从网页基线复做时，把 `471ee9e` 的源码导出到另一目录，用独立 Compose 项目与新卷启动，确认 Flyway V40。在网页通过初始化工具建社区和管理账号，注册、审批本社区员工。居民建家庭与就餐人，填写饮食资料。
2. 在社区基础资料建餐厅并挂靠餐厅人员。在菜单维护新增未来时段。新增菜品时上传虚构 JPG 或 PNG，并填写首次时段、总份数和规格。为其他时段开启相同规格，另选一时段标为售罄。保留一笔含附件的网页报修。
3. 将该独立项目的 app 用集成分支重建，数据库与上传卷沿用。查询 Flyway 记录、打开旧附件，再按上表复做两笔订单。跨社区账号可从另一个独立的虚构社区注册。
4. 当前 18101 已准备好资料，可用 `campus_resident` 在 App 进入「社区助餐」。用 `campus_kitchen` 网页接单和备餐，用 `campus_courier` 登记配送。各账号密码见私有 `accounts.json`，无需使用 18090 密码。

### 网页和模拟器截图

| 订单 | App | 网页 |
| --- | --- | --- |
| #3 到店 | [核对](docs/phase-4/app-meal-review-pickup.png) · [提交](docs/phase-4/app-meal-placed-pickup.png) · [到店确认](docs/phase-4/app-meal-pickup-completed.png) | [餐厅登记到店](docs/phase-4/android-meals-web-pickup.png) |
| #4 配送 | [核对及重复提示](docs/phase-4/app-meal-review-delivery.png) · [提交](docs/phase-4/app-meal-placed-delivery.png) · [居民确认收餐](docs/phase-4/app-meal-delivery-confirmed.png) | [配送员登记送达](docs/phase-4/android-meals-web-delivery.png) |

实体机、发布 HTTPS 以及旧安卓 V40 库在备份副本上的迁移仍待验证。第四步其余模块依次为宠物、便民、水电、家庭与日历、周期计划、消息与异常。
