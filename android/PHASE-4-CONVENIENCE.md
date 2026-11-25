# 安卓第四步 · 居民便民预约

接续 `codex/android-meal-integration` 的 `434ece7`，网页规则沿用 `471ee9e` 集成基线。18101 使用原 PostgreSQL 和上传卷。本轮复用 V41 的移动工单去重登记，Flyway 仍为 V42。18090 的旧 APK 验收环境单独保留。

## 可办理的事项

- 居民从「报修与便民 → 我的报修」选择「预约送桶装水」或「预约住户下水疏通」。预约可用本人或已获代办授权的家庭对象。时段由项目时区解释，要求在未来且起止在同一天。
- 送水填服务地址、品牌规格、桶数和是否换空桶。疏通填服务地址、堵塞位置和现象，提交前核对社区配置的上门检查费。社区未配置时提示联系社区。发生改价时保留原表单，重新核对再提交。已经建单的检查费使用工单记录的原金额。
- 管理员受理并派单，合作人员在网页录入适用的报价、登记开始履约及上传处理结果。居民在 App 分别确认或拒绝送水总价、上门检查费、现场报价及追加费用，按原网页规则控制可以履约的阶段。处理完成后由有权居民在 App 填写验收说明并验收。
- 工单详情展示预约资料、状态、时间线、各轮费用及有权访问的图片。站内消息显示便民报价和进度，报价通知跳转到具体报价记录。已处理和旧轮次显示实际状态，撤权后重新校验可见性。
- 服务完成后的评价、投诉和重新处理沿用原网页。评价与重开按原工单提交人和状态校验，投诉适用在办或已验收工单。App 保留工单号与历史，相关写入范围留在网页。

## 移动接口

前缀为 `/api/mobile/v1`。使用既有登录 Cookie。POST 通过 `GET /csrf` 取得并提交同会话的 CSRF 请求头。

| 方法与路径 | 作用 |
| --- | --- |
| GET /repairs/bookings/options | 返回当前可代办对象、社区检查费和项目时区的本地日期 |
| POST /repairs/bookings/{category} | 类别为 `WATER_DELIVERY` 或 `PRIVATE_DRAINAGE`。请求包括 `submissionId`、预约 `form` 和疏通的 `expectedCheckFee`，返回实际 `id` 及 `canView` |
| GET /repairs、GET /repairs/{id} | 原列表和详情可同时查看已获授权的公共报修及便民预约。详情附预约、逐笔报价和可用操作 |
| POST /repairs/{id}/quotes/{quote}/decide | `decision` 为 `APPROVED` 或 `REJECTED` |
| POST /repairs/{id}/inspect | `note` 为居民验收说明 |
| GET /repairs/{id}/photos/{photoId} | 沿用原工单附件权限 |
| GET /repair-messages、GET /repair-messages/{id}、POST /repair-messages/{id}/read | 查看工单进度与便民报价通知、读取通知的工单和报价标识、同步站内已读 |

预约表单与网页使用相同字段。日期与时间采用 ISO 本地格式。检查费不一致返回 HTTP 409、`CHECK_FEE_CHANGED` 及 `currentCheckFee`，其中 `null` 表示未开通。提交响应不明确时，App 提示先刷新列表。使用同一提交标识与原预约资料重试可取回同一工单，复用标识提交不同内容返回冲突。

## Windows 运行与安装

在安卓工作区根目录运行以下命令。使用原 18101 的私有环境文件和项目名。

```powershell
.\mvnw.cmd verify
$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait --no-deps app
curl.exe -fsS http://127.0.0.1:18101/health
```

在 `android/` 目录设置 Android Studio JBR 与 SDK 后运行。

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:18101
```

网页入口为 [18101 登录页](http://127.0.0.1:18101/login)。账号取自现有私有测试配置。APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`。


## 验收记录 · 2026-11-25

环境为 Windows、Chrome 和 Android 17 模拟器，后端为 18101 的 `community-portal-android-meals`。本地实现提交为 `552b859`。用原居民、社区管理员和合作人员测试账号，地址及图片为课程虚拟资料。

| 用例 | 操作和预期结果 | 实测 |
| --- | --- | --- |
| 送桶装水 #3 | 居民从 App 选择本人并预约，填品牌、桶数和换空桶。管理员在网页受理、派单。合作人员在网页提交报价并在获得确认后履约、上传照片。居民在 App 验收。 | 报价 #2 ¥24 被拒，拒绝记录保留。报价 #3 ¥28 由居民确认，工单已验收。 |
| 住户疏通 #8 | 管理员在网页配置检查费。居民在 App 选择获准家庭对象，填服务地址和堵塞情况。网页受理、派单，合作人员提交现场报价、开始履约、提出追加费及上传结果。居民在 App 分别确认费用并验收。 | 原核对 ¥25、提交前改为 ¥31。App 保留输入并要求重核。检查费 #1 ¥31、现场报价 #4 ¥82、追加费 #5 ¥15 均已确认，工单已验收。当前检查费再改到 ¥33 后，#8 仍保存 ¥31，验收后恢复测试环境原设置 ¥25。 |
| 费用门槛 | 在对应费用未确认时，合作账号提交开始履约或处理结果。 | 送水总价、上门检查费、现场报价和追加费用均触发后端拦截。 |
| 消息与撤权 | 从 App 费用消息打开对应报价、标记已读并查看网页。为家属临时授予查看和费用确认，等待入站后只撤销费用确认。 | 消息 #65、#76、#85 的已读状态在 App 和网页一致。#65 保留已拒绝结论。家属消息 #77 在同一会话中从列表及详情收回，标为已读与确认费用均被拒，原工单只读访问仍有效。重开独立工单 #6 后，消息 #99 标注报价 #6 已过轮次，该报价不能继续办理。 |
| 权限与校验 | 在隔离对照社区测试未配置检查费及跨社区查看。在主社区用未授权及仅有查看权限的家属办理；测试时段跨日、缺 CSRF、错误角色与重复预约。 | 对应提交被拦截。两份并发请求只产生工单 #6，相同标识换内容返回冲突。 |
| 原业务回归 | 核对账号、助餐、报修、宠物和旧环境。 | 18101 六种身份的模拟器登录、退出和工作台落地及会话接口、助餐 #3/#4、公共报修 #1 及消息 #7、宠物任务 #2 的已验收状态及回执照片通过。App 实查助餐 #4 和报修 #1。新公共报修 #9 的照片请求重放后只生成一张工单。18090 的工单 #3 和消息 #907 仍可读。 |

Maven 共 20 项测试通过，Spotless、Compose 配置、应用镜像构建、18101 双服务健康，以及 Gradle `:app:assembleDebug` 通过。普通保卷重建后 app、db 均健康，Flyway 仍为 V42。工单 #3、#8、报价、照片及消息 #65、#76、#85 的已读结果仍可读取。调试 APK 已通过 ADB 安装，SHA-256 为 `1FAEA1D0F5CBAAC84D989999EEDD8BFEA2B5E21F75448BF71734CF6C74472F8B`。


### 复做顺序

1. 用居民账号登录 App，进入「报修与便民」，分别从「预约送桶装水」和「预约住户下水疏通」创建记录。预约日期选明天，时段可填 09:00 至 11:00。送水可填「18.9 L 饮用水」、2 桶并选换空桶。疏通可填「厨房水槽」和「使用后排水慢」。使用虚拟地址。检查费从社区管理员的「社区基础资料 → 便民服务设置」配置。
2. 管理员在网页工单中受理并指派具备对应服务类别且时段可用的合作人员。合作人员在网页进入「我的派单」，在该工单登记报价。疏通先等居民确认预约时的检查费，再登记现场报价。
3. 居民从 App 站内消息或工单详情进入费用区，确认或拒绝当前报价。拒绝送水报价后，合作人员从同一工单提交新报价。居民通过后，合作人员登记开始履约，疏通如需追加费则另提并请居民确认，再上传处理照片。
4. 居民在 App 工单详情选择「验收服务」并填写说明。管理员或合作人员刷新网页核对同一编号和状态。按浏览器与 App 两端的工单权限核对原照片及报价历史。

### 截图

- 送水 #3：[App 验收详情](docs/phase-4-convenience/app-accepted-water.png) · [网页验收详情](docs/phase-4-convenience/web-accepted-water.png)
- 疏通 #8：[改价重新核对](docs/phase-4-convenience/app-price-change.png) · [消息定位追加报价](docs/phase-4-convenience/app-notice-quote.png) · [App 验收详情](docs/phase-4-convenience/app-accepted-drain.png) · [网页验收详情](docs/phase-4-convenience/web-accepted-drain.png)

实体手机、发布版 HTTPS 和实际断网导致的提交结果未知场景保留待验证。同标识并发和重复提交已通过真实服务回归。下一步为居民水电账单。
