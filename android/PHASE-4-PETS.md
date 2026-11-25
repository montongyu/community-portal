# 安卓第四步 · 居民宠物照护

工作区分支为 `codex/android-meal-integration`，接续 `1f23851`。网页业务基线为 `471ee9e`，安卓助餐为 `ae758fe`。本轮办理单次宠物照护。

## 网页行为核对

- 核对 `PetController`、`PetCare`、`PetDossier`、`PetProgress`、`PetDetailTab`、`PetRescheduling`，以及 `pet/publish.html`、`pet/detail.html`、`pet/detail-sections.html`、`pet/visit.html` 和改约表单。居民通过住户核验后，为有代办权限的家庭宠物发布。照护者申请后可分线程沟通，雇主同意即建立预约并确认，随后照护者登记到达、完项、提交离开检查及回执，雇主验收。
- 历史会面、试照护和双向确认按已有记录展示。历史 `SELECTED` 状态显示待核对说明。居民 App 的详情按照护与约定、申请与沟通、回执与验收、改约与历史分区。
- 仍开放的单次任务允许有取消权限的居民填写原因、明确确认取消或终止。仅未开始的已确认单次预约可提改约；待另一方处理时原约定继续有效。居民可按自身权限确认、拒绝对方提案，或撤回原提案。验收须先到「待主人验收」，有实体钥匙记录时须符合双方交接规则。
- 接通居民发布、列表、详情、沟通、同意申请、改约及其结果、取消或终止、领取及归还钥匙、回执及照片、验收。模拟报酬沿用网页含义。换人、评价、举报、申诉及周期照护沿用原网页入口，本轮 App 仅保留相应状态和历史的可见部分。周期任务的改约、取消回网页周期计划。住户核验、照护者资格、申请、接单后的到访和回执上传仍由网页办理。

## 移动接口

前缀为 `/api/mobile/v1`，载入当前 Spring Security 会话，写请求带既有 CSRF。以下接口均要求居民身份。列表与详情遵守当前社区、记录所属及家庭授权。

| 方法与路径 | 作用 |
| --- | --- |
| GET /pets?page=1 | 分页查看可见照护任务、阶段、时段及模拟报酬 |
| GET /pets/options | 住户核验、可代办宠物、宠物类型、照护项目、计费方式、联系方式和项目时区当前日期 |
| POST /pets | JSON `requestId` 及 `form`，字段与网页发布表单一致。同一请求标识重试返回原任务号和当前查看权限 |
| GET /pets/{id} | 返回经服务端权限裁剪的详情、各申请独立沟通、照护约定、变更、回执和可用操作 |
| GET /pets/{id}/photo | 复用原照片授权并禁止缓存 |
| POST /pets/{id}/applications/{candidate}/message | `requestId`、`note`，复用任务沟通和线程授权 |
| POST /pets/{id}/applications/{candidate}/select | 复用选择申请、资格及预约重叠校验 |
| POST /pets/{id}/keys/{step} | `RECEIVE`／`RETURN` |
| POST /pets/{id}/reschedule | `start`、`end` 为本地日期时间，附 `reason`，在提交时沿用原状态、权限和时段重叠校验 |
| POST /pets/{id}/reschedule/{change} | `decision` 和 `note`，沿用原提案与参与者校验 |
| POST /pets/{id}/cancel | `note` 和明确的 `confirmed: true` |
| POST /pets/{id}/verify | `note`，沿用原验收和钥匙交接约束 |

入户资料只序列化 `PetCare.Detail.access` 的授权结果，回执独立用原照片权限读取。按当前网页规则，公开阶段有资格的照护者可看联系雇主的联系方式，精确地址和交接只向有权限的雇主和履约阶段的入选者开放。照护结束关闭临时入户访问，原参与者仍可按权限读取历史和回执。

## 运行和构建

沿用 18101 的 `community-portal-android-meals`、私有 Compose 配置及 PostgreSQL / 上传卷。新迁移 `V42__mobile_pet_submissions.sql` 只登记 App 发布及任务沟通的请求去重，存储请求散列和结果任务号，不存储住址、联系方式或沟通正文。旧 18090 独立保留。

在安卓工作区根目录执行：

```powershell
.\mvnw.cmd verify
$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait --no-deps app
curl.exe -fsS http://127.0.0.1:18101/health
```

在 `android/` 目录用 Android Studio JBR 及 SDK 执行 `.\gradlew.bat :app:assembleDebug`，用 `adb install -r .\app\build\outputs\apk\debug\app-debug.apk` 安装。APK 的工程内位置为 `android/app/build/outputs/apk/debug/app-debug.apk`。模拟器默认连接 `http://10.0.2.2:18101`。网页入口为 `http://127.0.0.1:18101/login`。账号密码取自原测试私有 `accounts.json`。

## 实测记录

实现提交为 `2e9e63c`。2026-11-25 使用原 18101 实例、Chrome 和 Android 17 模拟器验收。项目的 `app`、`db` 均健康，Flyway 在原 V41 库应用 V42，保留已有数据及上传卷。旧 18090 工单 #3 和消息 #907 仍可以读取。

| 用例 | 实测 |
| --- | --- |
| 网页核验 | 管理员在网页核验 `campus_resident` 住户资料，审核 `campus_carer` 的猫类照护资格。另创建并审核一位虚构照护者用于未入选反例 |
| App 发布与沟通 | 居民用 App 为云团发布未来单次照护 **#2**，清单为添粮、换水。两位照护者在网页申请。居民在 App 给林雨桐发送消息并同意其申请，原网页照护者能收到并回复 |
| 单次改约 | 居民在 App 提出改约 **#1**，原约定保留。林雨桐在网页确认，新到访时段更新为当日 10:00，约定升到第 2 版 |
| 履约和验收 | 林雨桐在网页登记到达，完成添粮和换水，确认门锁与宠物安全并上传 JPG 回执。App 对照同一任务的清单、离开说明及照片，居民验收后显示「已验收」 |
| 入户与照片权限 | 两位申请者在申请前均看不到精确地址和交接说明，入选者在预约确认后可见，未入选者仍不可见。验收后原照护者网页显示临时入户访问已关闭，App 的入户资料返回空。未入选者、外社区及同社区无关居民的回执下载被拒。居民保留回执，下载与原 JPG 一致 |
| 发布权限和重复请求 | 未核验、缺少 CSRF 和已核验但无代办权限的账号被拒。两笔并发重放同一发布请求只生成 **#1**，同请求标识改正文被拒。提前验收及未明确确认的取消被拒。#1 通过接口明确取消后，入户资料返回空 |
| 旧模块 | 实测六角色在新版 APK 上登录、进入对应工作台和退出，并回归助餐 #4 和报修消息跳转到 #1。核对原助餐 #3／#4、报修 #1、消息 #7 和原照片均可读 |
| 构建 | Windows Maven 共 20 项测试通过，Spotless 通过，Compose 配置与镜像构建通过，APK 构建及安装成功。SHA-256 为 `5b831fa62fa6acc8f0806d3cc47299d09aa72252dcdf691902dd9aebdda51f88` |

### 截图

- App [发布表单](docs/phase-4-pets/app-publish.png)、[任务内沟通](docs/phase-4-pets/app-message.png)、[预约约定](docs/phase-4-pets/app-confirmed.png)、[发起改约](docs/phase-4-pets/app-reschedule.png)、[回执照片](docs/phase-4-pets/app-receipt.png)、[验收结果](docs/phase-4-pets/app-verified.png)。
- 网页 [入选照护者资料](docs/phase-4-pets/web-selected-carer.png)、[确认改约](docs/phase-4-pets/web-rescheduled.png)、[完成回执](docs/phase-4-pets/web-receipt.png)、[验收后关闭入户权限](docs/phase-4-pets/web-private-closed.png)。

### 保留的网页分支与限制

| 分支 | 当前网页入口及规则 | 本轮状态 |
| --- | --- | --- |
| 换人 | 原任务「换人」区，已确认或已到达时由有确认权限的雇主发起。需合资格候选人、无重叠、原窗口内到访，提案生效前原约定继续有效 | 网页保留，App 未办理 |
| 评价 | 原任务「评价、举报及争议」，有权限的雇主在验收后可评价一次 | 网页保留，App 未办理 |
| 举报、争议 | 同一网页记录入口，现有 `PetCaseRecords` 对新建举报或争议仍要求双方确认时间。当前雇主同意即确认的路径只写雇主确认时间，在本轮验收任务 #2 的网页记录页实测，评价表单存在，举报表单未开放 | 保留现行网页规则，判断口径待确认 |
| 申诉 | 原举报或争议记录已解决且有申诉资格时可提交；开放核查期间可补材料 | 网页保留，App 未办理 |
| 周期照护 | 网页周期计划；已确认的发生记录按原规则确认变更 | App 可查看原授权范围内的任务，周期管理在网页 |

真机、发布 HTTPS、实体钥匙完整领取归还及断网后丢失响应的端到端场景仍待验证。下一步接入居民便民预约，沿用网页费用核对、授权和状态流转。
