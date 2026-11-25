# 安卓第三步 · 居民公共报修

开发分支为 `codex/android-phase-1`，起点为第二步提交 `16e85bc`。公共报修与网页共用工单、流程、附件、时间线和站内消息。安卓端办理居民提交、读取、照片及报修消息，社区受理、派单、维修结果和公共验收继续在原网页完成。

## 构建与运行

在安卓工作区根目录，用 Java 21 运行 `.\mvnw.cmd verify`。18090 使用原测试项目 `community-portal-campus-test`，沿用私有配置和两个命名卷。

```powershell
$envFile = 'C:/Users/10762/Desktop/work/One-stop service platform for the community/secrets/campus-test/compose.env'
docker compose --env-file $envFile -p community-portal-campus-test config -q
docker compose --env-file $envFile -p community-portal-campus-test up -d --wait db
docker compose --env-file $envFile -p community-portal-campus-test up --build -d --wait --no-deps app
curl.exe -fsS http://127.0.0.1:18090/health
```

在同一工作区的 `android/` 目录，用 Android Studio JBR 和 SDK 构建：

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.community.portal.android/.MainActivity
```

调试 APK 相对工程路径为 `app/build/outputs/apk/debug/app-debug.apk`。Android 模拟器连接 `http://10.0.2.2:18090`，网页连接 `http://127.0.0.1:18090/login`。登录及服务器配置见[第二步](PHASE-2.md)。

## 接口

以下路径均以 `/api/mobile/v1` 为前缀。读取使用登录后的会话 Cookie，写入另带 `GET /csrf` 返回的请求头和令牌。会话、角色和社区由服务端确定。列表每页 20 条，返回 `entries`、`page`、`lastPage`。

| 方法和路径 | 内容 |
| --- | --- |
| GET /repairs?page=1 | 按网页权限查询居民可见的工单，返回编号、类别、公开位置、状态和更新时间等 |
| POST /repairs | multipart 包含 UUID `submissionId`、`location`、`description`、`photo`。服务端指定普通公共报修，无需设施 ID。返回 201 和实际工单编号、状态 |
| GET /repairs/{id} | 有详细资料权限的居民才能获取问题描述、处理时间线和照片编号 |
| GET /repairs/{id}/public | 沿用网页公共进度的可见范围，返回公开位置和公开进度 |
| GET /repairs/{id}/photos/{photoId} | 按工单详情权限及照片归属鉴权后返回原图片，响应禁止缓存 |
| GET /repair-messages?filter=ALL&page=1 | 当前居民的报修消息，支持 ALL、UNREAD、READ |
| GET /repair-messages/{id} | 读取属于当前居民且仍有权进入对应工单的消息，目标为经校验的工单编号及视图类型 |
| POST /repair-messages/{id}/read | 标记该条为已读，重复操作保留首次阅读时间，网页可查同一结果 |

没有登录、缺少 CSRF、角色错误、无权读取或字段校验失败均返回移动 JSON 错误。V40 在单个事务中按社区、账号和提交 UUID 约束重复。使用同一 UUID 和相同内容重试返回原工单，改用不同内容则返回 409。超时或未知结果时，先回列表刷新，再决定是否从同一表单重试。照片沿用已有上传卷及 JPG／PNG、5 MB 和像素校验。

## 手动复做

1. 用居民登录 App，从「报修与便民 → 我的报修 → 提交公共报修」填写公共位置和描述，拍照或选择一张 JPG／PNG。查看预览后提交，记下工单编号。
2. 用本社区管理员网页登录，从报修列表打开同一工单，填写受理说明并选择可派的合作人员。用合作人员网页登录，填处理结果。管理员再验收。
3. App 刷新原工单，核对状态、时间线和照片。由「站内消息」打开工单进度通知、标为已读，再进入对应工单。用同一居民在网页核对已读状态。
4. 用其他社区居民校验工单详情、公共进度、照片及消息不能读取。用同社区无关居民核对公共进度及详细资料的边界。

测试使用原隔离账号。居民、管理员、合作人员分别为 `campus_resident`、`campus_admin`、`campus_repair`，同社区反例为 `campus_family`，跨社区反例为 `campus_outside`。请从现有测试凭据文件取用密码。

## 本轮实测


实现提交为 `c97783d`。2026-11-24 初验使用江南大学隔离实例 `community-portal-campus-test`、Chrome 和 Android 17 模拟器。V39 原库已增量升级至 V40，原 PostgreSQL 卷与上传卷继续使用。Compose 配置、镜像构建、`app` 与 `db` 健康检查通过，`/health` 返回 `ready`，网页 `/login` 返回 HTTP 200。8080 日常实例未参与。

| 用例 | 实测结果 |
| --- | --- |
| 安卓提交与网页处理 | 模拟器从系统选图器选取虚构 JPG，预览后提交公共报修 **#3**。本社区管理员在 Chrome 受理和派单，合作人员在网页提交维修结果，管理员验收。每个阶段在 App 刷新，核对状态和原工单号 |
| 真实照片和时间线 | #3 的现场照片记录 **#3**。网页可见原照片，移动下载字节与上传时完全一致。时间线依次显示已提交、已受理、已派单、待验收、已验收 |
| 消息已读和跳转 | App 中打开消息 **#907**「工单已验收」，标为已读再进入工单 #3。网页显示已读，重复标记保留首次已读时间 |
| 权限反例 | 外社区账号无法读取 #3 的详情、公共进度、照片或消息，也无法标记该消息。同社区非收件居民无法读取 #3 的详细资料、照片及消息；另以待处理的 #2 验证公开进度可以查看，返回内容不含私人描述和照片 |
| 校验与并发 | 未登录访问和提交、缺 CSRF 提交均被拒绝。空位置、无效照片、超 5 MB 有清楚报错；失败后复用同一 UUID 的两次并发提交只生成工单 **#2**。同一 UUID 改内容返回 409 |
| 构建和账户 | Windows 和 Docker 镜像内的 Maven `verify` 通过，17 项测试无失败，Spotless 通过。Gradle `:app:assembleDebug` 和模拟器安装通过。第二步六种身份在重建后的接口和 Android 17 模拟器中均通过登录、工作台落地和退出。六个工作台依次为居民服务区、社区管理后台、合作人员工作台、餐厅工作台、配送工作台和照护者工作台 |
| APK | SHA-256 为 `0d065e02e50862599251804176421b5ed28fd3cf8551ae435b3557e1a56e5d92`。本机位置为 `C:/Users/10762/Desktop/work/Software Engineering/community-portal-android/android/app/build/outputs/apk/debug/app-debug.apk` |

实拍证据：[App 提交后工单及照片](docs/phase-3/android-submitted.png) · [管理员网页验收](docs/phase-3/web-admin-inspected.png) · [App 已验收及完整时间线](docs/phase-3/android-completed.png) · [App 消息已读及工单入口](docs/phase-3/android-message-read.png) · [网页消息已读](docs/phase-3/web-message-read.png)。


2026-11-25 补验：按原项目名启动 18090 后，工单 #3 的状态、时间线、原照片，以及消息 #907 的首次已读时间均可复查，网页登录仍返回 HTTP 200。模拟器实际启动系统相机，拍摄虚拟场景，回填 App 预览并移除照片。[系统相机回填预览](docs/phase-3/android-camera-preview.png)。工单 #3 的上传使用系统选图器。

待验证：实体手机、发布环境 HTTPS，以及提交后响应丢失时的端到端断网复现。后者的服务端并发及同标识重试已通过。安卓对便民预约、费用确认和其他业务消息的完整操作留在第四步。

第四步建议按「助餐 → 宠物照护 → 便民预约 → 水电账单 → 家庭档案与授权 → 家庭日历及备忘录 → 周期计划 → 其余站内消息和异常」逐条接入，继续与网页共用数据并按角色交叉验收。
