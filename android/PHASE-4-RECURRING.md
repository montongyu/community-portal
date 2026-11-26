# 安卓第四步 · 周期计划

从日历交付分支 `codex/android-calendar-milestone`（`4ed3201`）建立开发分支 `codex/android-recurring`。18101 沿用 `community-portal-android-meals`、原 PostgreSQL 与上传卷以及 Flyway V42，本轮未新增数据库迁移。旧 18090 环境单独保留。

## App 入口与范围

- 居民工作台「社区服务 → 周期计划」进入，支持查看可见周期计划列表、新建助餐周期计划、新建宠物照护周期计划。
- 计划详情展示当前生效规则、可折叠历史规则、当前生成窗口（默认 14 天）以及每次安排（原定日期、状态标签、服务时段、双方约定到访时间、失败原因及发生编号、已从后续规则移除提示、待业务确认提示）。
- 关联真实业务记录（助餐订单／宠物任务）直接跳转 App 原助餐订单详情或宠物任务详情，返回后自动刷新。
- 按服务端权限位开放「生成近期安排」「重试这一天」「暂停或取消本次」「改约本次」「修改后续计划」。
- 修改后续计划复用网页 `preview → revise` 流程：先展示自生效日起的新旧规则影响与保留项（含跳转已关联记录），再按会话 `token` 确认生效。宠物计划在无 `CONFIRM` 权限时由服务端裁剪精确地址、联系方式与交接说明（`hidePrivate: true`）。
- 已接单助餐订单或双方已确认宠物任务的单次变更自动进入 `PENDING`（待业务确认），餐厅／照护者审批队列继续沿用网页 `/staff/restaurant/plan-changes` 与 `/staff/carer/plan-changes`。

## 移动接口

路径前缀 `/api/mobile/v1/plans`，统一要求居民身份、既有会话与 CSRF，注册在 `MobileErrors` 返回标准 JSON 错误。

| 方法及路径 | 作用 |
| --- | --- |
| GET /plans | 列出当前账号可见的周期计划 |
| GET /plans/options?business=MEAL\|PET | 返回可用家庭对象、项目日期、生成窗口天数、星期列表及对应业务选项 |
| POST /plans | 新建助餐或宠物周期计划，HTTP 201 返回计划 ID |
| GET /plans/{id} | 返回规则版本、生成窗口、每次安排、权限位（`canRetry`/`canPauseOrCancel`/`canReschedule`）及单次变更记录 |
| GET /plans/{id}/edit | 校验 `RESCHEDULE` 权限并返回当前规则回显与选项；无 `CONFIRM` 权限时裁剪宠物私密字段 |
| POST /plans/{id}/preview | 预览后续规则影响，在会话保存 `Draft` 并返回 `token`、新版本及影响列表 |
| POST /plans/{id}/revise | 校验会话 `token` 与版本一致性后保存新规则并返回最新详情 |
| POST /plans/{id}/generate | 空体按生成窗口批量生成；传 `{"date":"YYYY-MM-DD"}` 单日重试，返回最新详情 |
| POST /plans/{id}/days/{date}/change | 提交单日 `PAUSE`、`CANCEL` 或 `RESCHEDULE`，返回最新详情 |

## 构建、部署与安装

在安卓工作区根目录执行：

```powershell
$env:JAVA_HOME = 'C:/Program Files/Java/jdk-21'
$env:Path = "$env:JAVA_HOME/bin;$env:Path"
.\mvnw.cmd spotless:apply verify

$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait --no-deps app
curl.exe -fsS http://127.0.0.1:18101/health
```

在 `android/` 目录使用 Android Studio JBR 与本机 SDK 构建并安装到模拟器：

```powershell
$env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
$env:ANDROID_HOME = 'C:/Users/10762/AppData/Local/Android/Sdk'
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:18101
```

调试 APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`，本次最终构建（含全量 UI 视觉、线性矢量图标与交互动画升级）SHA-256 为：

```text
5D2EB99117E3C5C46E62531EB8CA79D3515C121B7B24D8FCD109D11525177A51
```

## 18101 跨端验收 · 2026-11-26

| 用例 | 实测结果 |
| --- | --- |
| 助餐周期计划 #1（失败、重试、单日取消与改规则） | 创建未来助餐周期计划 #1；2026-11-29 执行单日 `CANCEL` 立即生效；2026-12-01/06/08 因无匹配开放时段记录 `FAILED` 及原因并可单日重试；实测 `edit → preview → 无效 token 409 拦截 → 正确 token revise`，规则升至 2 个版本且保留既有记录。 |
| 助餐周期计划 #5（并发生成、日历联动与餐厅审批） | 匹配 2026-11-29 11:00–12:00 开放时段；并发 2 路 `generate` 及重复生成仅产生 1 笔助餐订单 **#5**。订单 #5 出现在 `GET /calendar?month=2026-11&date=2026-11-29`。餐厅网页接单后，居民发起单次 `PAUSE` 进入 `PENDING`（变更 **#3**），餐厅在 `/staff/restaurant/plan-changes/3` 同意后状态变为 `PAUSED`、订单状态更新为「已取消预约」。 |
| 宠物周期计划 #6（生成与改约） | 为云团创建 2026-12-01 周期计划 #6，生成宠物任务 **#4**；未确认的 `OPEN` 任务不占日历、仅在计划详情显示；单日 `RESCHEDULE` 立即生效，时段调整为 15:00–16:00。 |
| 家庭授权、私密字段与撤权（家庭 #3、计划 #4） | 未授权成员被拒；仅授予 `VIEW_RECORD` + `RESCHEDULE`（无 `CONFIRM`）时，`GET /plans/4/edit` 返回 `hidePrivate: true` 且 `address`/`contact`/`handover` 均为 `null`；负责人撤销授权后，成员原会话访问 `/plans/4` 立即返回 `404`。 |
| 角色、跨社区、CSRF 与旧业务回归 | 餐厅与照护者访问 `/plans` 返回 `403`，跨社区居民访问返回 `404`，缺 CSRF 的 `POST` 返回 `403`。六角色登录与退出通过；报修 #1、助餐 #3/#4、宠物 #2、水电 #1/#2、日历 2026-11/2026-12 回归全部通过。 |
| 构建与模拟器 | Maven 26 项测试与 Spotless 通过；18101 `app`/`db` 保卷重建后均 `healthy`（Flyway V42）；Gradle `:app:assembleDebug` 通过并已安装启动于 `Medium_Phone_API_37.0` 模拟器。 |

实体手机、发布 HTTPS 仍留待后续统一验证。下一步按交接顺序推进完整站内消息与异常中心。
