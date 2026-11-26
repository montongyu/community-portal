# 安卓第四步 · 居民水电账单

便民稳定版先发布到 [GitHub 独立分支](https://github.com/montongyu/community-portal/tree/codex/android-convenience-milestone)，远端提交为 `f51c0af9ee8e414dcc651304538e8107263c2c61`。水电在该提交新建的 `codex/android-utility-bills` 上开发。稳定版 APK 保存在本机忽略目录 `.verify/android-milestones/android-convenience-f51c0af.apk`，SHA-256 为 `1FAEA1D0F5CBAAC84D989999EEDD8BFEA2B5E21F75448BF71734CF6C74472F8B`。

## 本轮使用方式

居民工作台打开「水电账单」。可按费用类型、获准户号、账期月份和状态组合筛选。详情显示应缴金额、账单版本、截止日、资料来源、更正原因、缴费反馈、凭证和社区核对。有截止日且逾期未核对时使用「缴费情况待确认」，没有日期则显示「未提供」。

有反馈权限的居民可选择「我已缴费」或「补充缴费反馈」，填写原渠道的时间、金额及选填说明，通过系统选图器预览并提交 JPG／PNG 凭证（最大 5 MB）。提交与网页共用版本和上一条反馈校验。发生并发更新时可查看当前账单并重新核对，已填资料继续保留。「反馈账单信息有误」可查看对应版本和获准查看的社区处置状态与结果。

从「户号关联申请与历史」查看自己的申请。家庭负责人可以选择所属家庭、填写户号与服务地址，并可在驳回后修改重提。社区通过后，按原规则关联户号，已有账单和新账单才按家庭及授权范围显示。

管理员继续在网页审批户号、录入账单、退回、核对、更正及处理异常。缴费使用原渠道。本轮移动端通过主动刷新查看这些变化。水电提醒和完整消息、家庭授权管理及异常工作台在后续阶段；既有网页提醒投递和已读权限继续生效。

## 移动接口

路径前缀为 `/api/mobile/v1`。读取套用现有身份认证，写入使用本会话的 CSRF 请求头。账单查看按 `VIEW_BILL`，反馈须另有 `PAYMENT_FEEDBACK`。网页提醒继续使用独立的 `RECEIVE_BILL`。

| 方法及路径 | 作用 |
| --- | --- |
| GET /bills/options | 当前可见户号、费用类型与状态筛选选项 |
| GET /bills | `kind`、`accountId`、`month=YYYY-MM`、`status`、`page` |
| GET /bills/{id} | 账单当前版、可办理动作、历史版本、附权限的异常状态和结果 |
| POST /bills/{id}/payments | multipart `version`、`previousFeedback`、`paidAt`（项目本地时间）、`amount`、`note`，可选 `receipt` |
| POST /bills/{id}/issues | JSON `version` 与 `note` |
| GET /bills/{id}/receipts/{feedbackId} | 按当前账单查看权限下载凭证 |
| GET /bills/link-requests、GET /bills/link-requests/{id} | 获准办理的家庭、本人申请和审核情况 |
| POST /bills/link-requests | JSON `household`、`kind`、`number`、`address`、`note`，驳回后重提带 `previous` |

写入复用网页规则、数据库约束和事务锁。旧版本或原反馈已发生变化时返回 HTTP 409。相同版本、同一操作者的重复问题说明由已有唯一约束去重。本轮沿用 V42，无新增迁移。

## Windows 构建

在安卓工作区根目录执行。

```powershell
.\mvnw.cmd verify
$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait --no-deps app
curl.exe -fsS http://127.0.0.1:18101/health
```

在 `android/` 目录使用本机 Android Studio JBR 与 SDK。

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:18101
```

应用使用现有私有测试账号。网页入口为 [18101 登录页](http://127.0.0.1:18101/login)。调试 APK 在 `android/app/build/outputs/apk/debug/app-debug.apk`。

## 隔离环境验收 · 2026-11-25 至 26

Windows、Chrome 和 Android 17 模拟器，使用 18101 的 `community-portal-android-meals` 和原 PostgreSQL／上传卷。功能提交为 `93fb509`，项目时区与金额显示修正为 `7092455`。水电核验用虚拟校园地址、户号及照片。

| 用例 | 操作与核对结果 |
| --- | --- |
| 户号关联 #1、#2 | 居民在 App 选家庭并提交水费和电费户号。待审核时在 App 申请历史可查，但对应户号尚未进入账单可见选项。管理员通过网页审批后，授权户号才出现在列表。 |
| 水费账单 #1 | 网页录入 ¥28.60。居民用系统选图器查看凭证预览并提交反馈 #1，管理员在网页退回。居民补交反馈 #2 及图片，社区确认核对，再将账单更正为第 2 版 ¥30.15。App 实际打开旧版凭证。旧版保存原金额、退回及核对依据。录入、更正和社区核对时间统一使用项目时区。 |
| 电费账单 #2 | 截止日期显示「未提供」。居民从 App 提交信息反馈 #1，管理员在网页转为异常 #1，分派并登记解决结果。App 刷新后显示「已解决」及居民可见的处理说明。 |
| 权限与旧请求 | 只接收提醒的家属无法查看账单。只有查看授权时能读账单和凭证，不能提交缴费和账单问题。撤销授权后，同一会话的列表、详情、凭证、写入均收回。跨社区、错误角色及非家庭负责人访问适用入口被拦截。更正后的第 1 版缴费和问题请求返回冲突。 |
| 筛选与校验 | 模拟器实测类型、户号、账期和状态组合，返回列表后可继续使用原筛选。真实移动接口覆盖无结果、截止日未提供、逾期未核对、凭证格式与 5 MB、CSRF。重复旧反馈提交只留下原反馈。 |
| 原业务回归 | 18101 六角色移动会话及工作台、助餐 #3/#4、宠物 #2 与回执、公共报修 #1 与消息 #7／照片、便民送水 #3 和住户疏通 #8 仍可读。18090 保留旧报修 #3 和已读消息 #907。 |

Maven 20 项测试、Spotless、Compose 配置和镜像构建、Gradle `:app:assembleDebug` 均通过。18101 保卷部署后 app、db 健康，Flyway V42，新旧账单与凭证仍可读。调试 APK 已安装于模拟器，SHA-256 为 `B2D4C37CE397C5656FB03CEB60FDFA7560F1A785A1C9EF95631A063C04FFA0B1`。

### 复做顺序

1. 居民进入 App 的「水电账单 → 户号关联申请与历史」，为自己的家庭申请一个水费或电费户号。确认申请显示待审核，户号尚不可查看。管理员在网页的水电管理中打开关联申请并批准，再用该户号录入账单。
2. 居民在 App 刷新并用费用类型、户号、月份和状态筛选。进入水费账单，填原渠道的缴费时间、金额及说明，选择虚拟 JPG 或 PNG 预览后提交。
3. 管理员在网页账单详情查看凭证，填写理由并退回补充。居民回 App 刷新，打开「补充缴费反馈」，提交另一份反馈。管理员确认核对，并另存一版更正。App 刷新后打开当前版及旧版，核对金额、退回理由、核对依据和原凭证。
4. 居民对电费账单提交「账单信息有误」。管理员从网页该反馈进入异常处理。居民刷新账单后，从时间线查看有权查看的结果。领取查看权限的家属可查看，提交需独立反馈权限。撤销后用同一会话复查旧地址和凭证。

### 实拍证据

- 户号申请：[App 待审核](docs/phase-4-utility-bills/app-link-pending-electric.png) · [网页批准水费关联](docs/phase-4-utility-bills/web-approved-water.png)
- 水费 #1：[App 选图预览](docs/phase-4-utility-bills/app-receipt-preview.png) · [网页退回](docs/phase-4-utility-bills/web-returned.png) · [网页核对](docs/phase-4-utility-bills/web-confirmed.png) · [App 第 2 版](docs/phase-4-utility-bills/app-corrected.png) · [App 查看第 1 版凭证](docs/phase-4-utility-bills/app-history-receipt.png)
- 电费 #2：[App 提交问题](docs/phase-4-utility-bills/app-electric-issue.png) · [网页异常处理](docs/phase-4-utility-bills/web-bill-dispute.png) · [App 查看处理结果](docs/phase-4-utility-bills/app-electric-resolved.png)

实体手机与发布 HTTPS 尚待实测。下一轮接居民家庭档案与授权。
