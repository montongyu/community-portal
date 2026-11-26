# 安卓第四步 · 家庭档案与授权

从水电验收 `0ee81d9` 建立本地分支 `codex/android-households`。18101 沿用 `community-portal-android-meals`、原 PostgreSQL 与上传卷以及 Flyway V42。本轮没有新迁移。便民稳定分支仍对应 `f51c0af`。

## 页面和规则

- 居民从「个人信息 → 家庭档案与授权」进入。无有效归属时可创建家庭，也可接受收到的邀请。负责人可按同社区居民账号发邀请或取消待处理邀请。受邀者自行接受或拒绝，加入后各业务授权单独管理。
- 家庭详情按照网页规则展示成员、就餐和宠物档案、可见水电户号及业务授权。负责人可添加宠物或维护已有档案。已关联居民可维护自己的档案。户号关联继续用水电模块的原生申请、历史和同一社区审批。
- 各业务及对象组合由服务器提供。负责人可分开授予和撤回查看、创建服务、改约、取消、接收提醒、费用或变更确认等权限。水电查看、接收提醒和反馈是分别管理的动作。负责人可查看历史授权、授权人及撤销情况。移除前从服务器获取当前成员关系版本。
- 撤权交接显示原业务、原处理人、接收人、处理说明及完成记录。负责人可以接手并填写完成情况。归档前显示仍在处理的业务、成员、有效授权和待处理邀请。原单入口使用现有网页，由网页会话独立验证权限；户号申请继续在 App 中完成。

## 移动 API

前缀 `/api/mobile/v1/households`。所有接口使用既有会话；POST 使用同一会话的 CSRF。页面根据最新的权限和状态展示操作，之前打开的页面遇到成员版本或状态变化时提示刷新。浏览器与 App 共用关系、邀请、授权、撤销、归档和交接服务。

| 方法及相对路径 | 作用 |
| --- | --- |
| GET、POST（根路径） | 列出当前归属和待处理邀请；以 `name` 创建家庭 |
| GET /{id} | 当前身份、可见成员、档案、户号、授权和角色可办理的数据 |
| POST /{id}/invitations | `username`、`relationship` 发邀请 |
| POST /{home}/invitations/{id}/cancel | 取消待处理邀请 |
| POST /invitations/{id}/respond | `decision` 为 `ACCEPTED` 或 `DECLINED` |
| GET、POST /{id}/members/{account}/remove | 获取目标、按 `membershipVersion` 移除 |
| POST /{id}/items | 无 `itemId` 时添加宠物，有 `itemId` 时保存允许修改的档案 |
| POST /{id}/grants | `accountId`、`targetId`、`area`、`action` 授权 |
| POST /{home}/grants/{grant}/revoke | 撤销尚生效的授权 |
| GET、POST /{id}/archive | 查看归档预览。以 `confirmed: true` 确认，返回是否归档及仍在办的业务 |
| GET /{id}/handoffs，POST /{home}/handoffs/{id} | 查交接，使用 `complete` 区分接手和登记完成。完成须填写 `result` |

## 构建、部署和入口

安卓工作区根目录执行以下命令。

```powershell
.\mvnw.cmd verify
$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait
curl.exe -fsS http://127.0.0.1:18101/health
```

在 `android/` 目录配置现有 JBR 与 Android SDK 后执行。

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:18101
```

[18101 网页登录](http://127.0.0.1:18101/login)。APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`。家庭专用居民测试凭据留在 `.verify/meal-integration/private/household-accounts.json`，管理员、合作人员和对照社区沿用原私有测试配置。

## 验收环境 · 2026-11-26

Windows、Chrome 和 Android 模拟器。功能提交 `ea00d13`。独立测试居民为沈清越（负责人）、顾时安和许宁秋（受邀成员）、季文舟（同社区无关居民及独立归档用例）。对照社区居民用于边界验证。

| 用例 | 实测记录 |
| --- | --- |
| 家庭 #3、邀请 #3 | 从 App 创建并邀请顾时安。受邀者在接受前无法访问家庭详情，随后从网页接受，App 刷新显示成员关系。重复创建与重复接受均被拒绝。 |
| 反向邀请 #4、#5 及取消 #6 | 网页向许宁秋先后发起邀请，App 分别拒绝与接受。两次相同的待处理邀请归并为 #6，取消后收件人不可再接受。 |
| 档案与访问 | App 添加宠物档案 #8。顾时安能编辑自己的就餐档案，修改负责人档案被拒。无关居民和跨社区居民无法借旧地址访问，跨社区邀请被拒；直接写入缺 CSRF 被拒。 |
| 水电和交接 #2 | App 分开授予水费 #3 的查看和缴费反馈。只读时写入被拒，获授权后提交反馈 #3 和 JPG。负责人在 App 撤销缴费反馈，原成员会话仍能查看账单和凭证，反馈被拒。负责人在 App 接手交接 #2 并登记完成。 |
| 便民费用权限 | 顾时安代办便民 #10，收到报价 #7 的消息 #237。撤销确认权限后，同一会话仍可访问原工单，费用确认、报价消息读取和提示均收回。原工单继续阻断家庭归档。 |
| 成员移除和重邀 | 负责人在 App 预览并移除顾时安，旧家庭地址、账单和凭证均失去权限。顾时安可新建家庭 #5 并归档。随后网页重邀 #9，重新加入后成员版本增加，旧移除版本被拒，业务授权没有恢复。 |
| 归档阻断 | 家庭 #3 在 App 显示在办便民工单 #10 和处理入口。服务器也拒绝归档。许宁秋已归属 #3，无法接受家庭 #4 的邀请 #8。季文舟随后在 App 归档 #4，旧家庭地址不可访问，邀请 #8 作废，其他家庭原业务仍可查。 |
| 原业务回归 | 18101 六角色移动会话、助餐 #3/#4、宠物 #2 及原回执、公共报修 #1 与消息 #7、便民 #3/#8、水费 #1 旧版凭证和电费 #2 异常结论通过。18090 工单 #3、消息 #907 继续可查。 |

Maven 20 项测试、Spotless、Compose 配置和镜像、Gradle `:app:assembleDebug` 均通过。18101 的 app、db 健康。模拟器使用的最终 APK SHA-256 为 `EBF34F993F08C55825F147D47BC8FE734BBBDFE630A073CEA1D23371A9625DA2`。

### 复做顺序

重复演练创建和邀请时可使用尚无家庭的独立测试账号。原业务网页入口按浏览器的登录身份校验。

1. 沈清越进入「个人信息 → 家庭档案与授权」创建家庭，邀请顾时安。顾时安在网页的家庭列表接受。用许宁秋在 App 复做反向邀请。建立成员关系后，打开自己的就餐档案修改允许编辑的资料。
2. 用管理员网页为测试家庭关联虚构户号并录入水费账单。负责人在 App 的家庭详情分别授予查看与反馈，保留另外一个成员的独立权限状态。以被授权成员提交测试凭证，负责人只撤销反馈，再用原会话检查账单及凭证读取。
3. 在负责人 App 的「撤权交接」查看关联原单并接手，按网页规则填写完成结果。对有在办便民预约的家庭打开归档预览，可从阻断提示进入原业务网页。另用季文舟的独立家庭复做允许归档的情形。
4. 负责人在家庭详情移除成员。原成员复查旧家庭地址、账单及凭证。重邀并重新加入后，旧成员版本与旧授权仍不可用，按需重新授予。

### 浏览器和模拟器实拍

- 家庭 #3：[App 创建家庭](docs/phase-4-households/app-created.png) · [网页接受邀请](docs/phase-4-households/web-accepted.png) · [App 拒绝反向邀请](docs/phase-4-households/app-invitation-no.png) · [App 接受反向邀请](docs/phase-4-households/app-invitation-yes.png) · [成员和宠物](docs/phase-4-households/app-member-pet.png)
- 授权与交接：[网页水费 #3](docs/phase-4-households/web-bill.png) · [App 完成交接 #2](docs/phase-4-households/app-handoff.png)
- 归档：[App 在办阻断](docs/phase-4-households/app-archive-blocked.png) · [App 归档独立家庭](docs/phase-4-households/app-archived.png)

实体手机和发布 HTTPS 保留待验证。下一轮接家庭日历和个人备忘录。
