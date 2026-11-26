# 安卓第四步 · 家庭日历和个人备忘录

从家庭验收 `994ae65` 建立本地分支 `codex/android-calendar`，功能提交 `fe08d5c`，备忘录编辑取消修正 `be1f89a`。沿用 18101 的 `community-portal-android-meals`、PostgreSQL、上传卷和 Flyway V42。原 18090 验收环境单独保留，本轮没有新增迁移。

## App 入口与范围

居民工作台进入「家庭日历」。周一到周日显示整月，日期格仅显示日期和事项数，当日用描边标识，选中日有底色。点击日期在月历下方查看全天或具体时段的完整议程。支持上月、本月、下月以及按指定年月、类别、对象和状态组合筛选。日期切换使用当前月已加载的日期数据。空月份与空筛选结果保留整月网格。

月历直接复用网页的业务来源和排序。会跨越月界的预约在每个相关月份仅占一项，进入第二个月时列在该月第一天。账单使用当前版本的截止日，未知时不占日期。业务事项使用服务端的类别和 ID 打开 App 原详情，详情接口按当前权限验证。返回时保留月份、日期、筛选和滚动状态，再刷新可见事项。

月历顶部的「添加备忘录」以当前所选日期为默认值。议程中的现有备忘录可查看、编辑、移日或确认删除。保存后定位到对应月份并保留适用的分类及对象筛选。每个账号仅可访问自己的全天备忘录。App 提交时禁止连点，请求结果未知时提醒先刷新核对。周期计划管理继续使用现有网页入口。

## 移动接口

路径前缀 `/api/mobile/v1`。沿用既有会话，写入由同一会话的 CSRF 保护。

| 方法及路径 | 作用 |
| --- | --- |
| GET /calendar | `month=YYYY-MM`、`date=YYYY-MM-DD`、`category`、`subject`、`status` 均可选。返回项目日期、前后月份、完整日期格、可选筛选和按原规则排序的事项。 |
| GET /calendar/memos/{id} | 读取本账号的备忘录。 |
| POST /calendar/memos | JSON `date`、`title`、可选 `body`。HTTP 201 返回备忘录 ID 和日期。 |
| PUT /calendar/memos/{id} | 使用相同字段编辑本人的备忘录，返回 ID 和保存后的日期。 |
| DELETE /calendar/memos/{id} | 仅删除自己的备忘录，返回 ID 和原日期用于恢复议程位置。 |

类别为 `MEAL`、`PET`、`REPAIR`、`BILL`、`MEMO`。查询选项及事项只来自当前账号可见的业务和备忘录。旧备忘录地址、业务详情和照片继续由各自现有权限控制。

## Windows 构建与安装

在安卓工作区根目录运行以下命令。

```powershell
.\mvnw.cmd verify
$envFile = '.verify/meal-integration/private/compose.env'
docker compose --env-file $envFile -p community-portal-android-meals config -q
docker compose --env-file $envFile -p community-portal-android-meals up --build -d --wait
curl.exe -fsS http://127.0.0.1:18101/health
```

下面的 APK 构建和安装命令在 `android/` 目录运行，使用当前 Android Studio JBR 与 Android SDK。

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:18101
```

网页入口为 [18101 登录](http://127.0.0.1:18101/login)。调试 APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`，SHA-256 为 `67E1998FE46733DC712F7871B03A57AF34501F29BA7D77B76AFE50792FE55E3F`。使用既有 18101 私有测试账号列表。

## 18101 跨端验收 · 2026-11-26

| 用例 | 实测 |
| --- | --- |
| 当月与跨业务议程 | Chrome 和移动 API 对照 2026 年 11 月。11 月 26 日显示便民 #3/#8 和宠物照护 #2。11 月 29 日显示助餐 #3/#4。日期格、计数、议程排序与详情 ID 一致。 |
| 组合筛选和详情返回 | 在模拟器从 11 月 24 日打开水费 #1 再返回；按「社区助餐／李沐阳／到店确认」筛选，11 月 29 日打开助餐 #3 并返回。议程仍落在原日期，筛选仍生效。 |
| 空月和闰年 | 网页与 API 在 2031 年 4 月空月及 2028 年 2 月无事项时仍显示完整月份。闰年 2 月有 29 个本月日期格，首尾按周一到周日补齐。模拟器实际选中 2 月 29 日并看到空议程。 |
| 跨月预约和账单更正 | 按原业务流程确认宠物 #3 的改约 #2（11 月 30 日 23:45 至 12 月 1 日 00:15），在两个相关月份各显示一次。独立水费 #4 更正后从 11 月 25 日移到 12 月 2 日，原日期没有账单 #4。原电费 #2 截止日期未提供，两个相关月份均无事项。 |
| 个人备忘录 #1 | 模拟器在 2028 年 2 月 29 日创建，网页查看并移到 3 月 2 日。App 查询新月份看到网页改过的内容并删除，网页确认旧链接失效。同家庭另一成员和外社区居民均无法查看该备忘录，移动编辑与删除也被拦截；空标题、无效日期及缺 CSRF 的写入被拒。最终 APK 另实测空标题保留输入、取消新增不落库、App 编辑日期、取消编辑丢弃未保存修改以及取消删除保留原备忘录。 |
| 旧业务回归 | 18101 原家庭 #3、宠物档案 #8、交接 #2、助餐 #3/#4、报修 #1、便民 #3/#8、水费 #1 和电费 #2 可查。18090 保留原工单 #3 和已读消息 #907，六种角色会话入口可用。 |

Maven 20 项测试、Spotless、Compose 配置和镜像、Gradle `:app:assembleDebug` 均通过。家庭日历调试 APK 已安装到 Android 模拟器，18101 双服务健康，Flyway 仍为 V42。

### 复做顺序

1. 用原居民账号进入 App「家庭日历」，在 2026 年 11 月选择 24 日打开水费 #1，在 29 日按「社区助餐／李沐阳／到店确认」进入助餐 #3。返回后检查月份、日期和筛选。用网页指定相同日历参数检查计数和详情。
2. 查 11 月 30 日及 12 月 1 日的宠物 #3，并到 12 月 2 日查水费 #4。输入 2031 年 4 月查看空月，输入 2028 年 2 月查看闰年 29 日。
3. 在闰年 2 月 29 日使用顶部入口创建一条虚拟备忘录，从网页详情编辑到 3 月 2 日。App 切到 3 月核对新日期和内容，再在 App 确认删除。用同家庭不同账号和外社区账号试旧地址。
4. 用家庭 #3 测试负责人给予成员水费 #3 的查看权限。成员先在 App 打开日历及账单详情，再由负责人撤销。成员保持原会话刷新详情，再返回日历确认事项消失。

本轮实测使用 Android 模拟器、Chrome 与真实隔离服务。实体手机、发布版 HTTPS 留待实测。下一轮接周期计划。

### 撤权与个人隔离

家庭 #3 的顾时安获准查看水费 #3 后，在 App 月历中打开同一账单。负责人撤销后，成员保持原会话刷新，账单详情返回不可访问，返回日历后对应事项消失。原浏览器会话也在撤销后失去详情权限。个人备忘录不向同家庭成员开放。

### 实拍证据

- [App 当月完整月历](docs/phase-4-calendar/app-current.png) · [网页同月](docs/phase-4-calendar/web-current.png)
- [App 过滤后进入助餐再返回](docs/phase-4-calendar/app-returned.png) · [App 闰年空日](docs/phase-4-calendar/app-leap.png) · [网页闰年空月](docs/phase-4-calendar/web-leap.png)
- [App 新备忘录](docs/phase-4-calendar/app-memo-saved.png) · [网页跨月修改](docs/phase-4-calendar/web-memo-moved.png) · [App 读取网页修改](docs/phase-4-calendar/app-memo-moved.png)
- [App 查看更正账单](docs/phase-4-calendar/app-corrected-bill.png) · [App 跨月宠物任务](docs/phase-4-calendar/app-cross-pet.png) · [网页跨月次月](docs/phase-4-calendar/web-cross_end.png)
- [App 获授权时的账单](docs/phase-4-calendar/app-member-granted.png) · [App 撤权后的空议程](docs/phase-4-calendar/app-member-revoked.png)
