# 安卓第二步 · 账号与会话

网页业务基线为 `b09228c`，安卓第一步提交为 `89c9d16`。六种角色及后续业务映射见 [工程说明](README.md)。安卓用账号和密码登录，社区和角色由服务器确定。居民可直接注册，工作人员由所属社区在网页审核，管理员注册需要该社区发放的一次性邀请。

## Windows 构建和运行

在安卓工作区的仓库根目录，用 Java 21 执行：

```powershell
.\mvnw.cmd verify
```

江南大学测试实例沿用 `community-portal-campus-test` 项目。从安卓工作区根目录使用原工作区内的私有配置，仅重建应用。保留数据库与上传卷。

```powershell
$envFile = 'C:/Users/10762/Desktop/work/One-stop service platform for the community/secrets/campus-test/compose.env'
docker compose --env-file $envFile -p community-portal-campus-test up --build -d --wait --no-deps app
curl.exe -fsS http://127.0.0.1:18090/health
```

需预先启动同一 Compose 项目的数据库。网页入口为 `http://127.0.0.1:18090/login`。无需新增迁移。

从工作区的 `android/` 目录执行，JAVA_HOME 指向 Android Studio 的 JBR，ANDROID_HOME 指向 Android SDK：

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.community.portal.android/.MainActivity
```

调试地址默认 `http://10.0.2.2:18090`，可在忽略的 `local.properties` 配置 `portal.debugBaseUrl`。发布环境用 `portal.releaseBaseUrl=https://你的服务域名`，启用 HTTPS，并让 Spring Boot 将会话 Cookie 标记为 Secure。若经可信代理终止 TLS，部署时须正确传递并处理转发协议。客户端不会把会话跨服务器转发，也不会保存密码。会话令牌按服务器地址分开，由 Android Keystore 加密保存。头像上传与网页共用存储，退出和改密码后回到登录页。

## 版本化账号接口

以下路径均以 `/api/mobile/v1` 为前缀。服务端使用 Spring Security 会话 Cookie。所有写操作应先 GET `/csrf` 为当前会话取得令牌，再用返回的请求头名和令牌提交，登录轮换会话后重新取得令牌。登录沿用 Spring Security 的表单编码，其他结构化请求及响应使用 JSON，文件上传除外。

| 方法和路径 | 合约 |
| --- | --- |
| GET /csrf | 返回 header 与 token |
| POST /login | 发送 username、password，成功 204，采用新会话 Cookie |
| POST /logout | 204，结束当前会话 |
| GET /session、GET /profile | 服务器根据会话返回本人账号、社区、身份、联系方式、头像选项 |
| GET /registration/options | 可选角色与社区 |
| POST /register | 提交 identity、communityId、username、displayName、password、confirmPassword，管理员另带 invitation。201 返回 ENABLED 或 PENDING |
| PUT /profile | 提交 displayName、phone、email，返回最新资料 |
| PUT /profile/avatar | 提交预设 avatarId，initial 恢复首字 |
| POST /profile/avatar | multipart 字段 image，复用网页的文件校验与存储 |
| GET /profile/avatar | 返回当前登录者自己的上传头像，预设头像随 App 提供 |
| POST /profile/password | 提交 currentPassword、newPassword、confirmPassword。204，当前和既有会话凭据失效 |
| GET /workspaces/{communityId}/{role} | 同时校验社区和角色，返回工作台标题与网页入口 |

错误响应包含 `code` 和 `message`。典型状态为 400（校验）、401（错误凭据或会话失效）、403（越权、缺少 CSRF 或账号尚未启用）。


## 2026-11-24 验收记录

江南大学隔离实例 `community-portal-campus-test` 保留原 PostgreSQL 和上传卷，仅更新 `app`，使用 `127.0.0.1:18090`。Compose 的 `app` 和 `db` 均为 healthy，Flyway V39 无待应用迁移，`/health` 返回 `ready`，原网页 `/login` 返回 HTTP 200。模拟器使用 `10.0.2.2:18090`。日常 8080 实例未参与部署。

- Windows Maven 和 Docker 镜像内的 Maven `verify` 通过，17 个测试无失败，Spotless 通过。
- Windows Gradle `:app:assembleDebug` 通过，调试 APK 安装至 Android 17 模拟器 `emulator-5554`。APK 的 SHA-256 为 `574e7008c965b9ac99ee2a9111d0fc98c067d711c67ed5cdfdadfc18a48a31ca`。
- 对重建后的 Spring Boot 实例实测六种身份的账号登录、会话轮换、退出、错误凭据、角色及跨社区拒绝、CSRF 拒绝。用独立临时账号验证居民注册、工作人员待审与网页批准后的登录，以及无效、跨社区、有效和重复使用的管理员邀请。
- 同一临时账号通过移动接口与网页交叉核对资料，并验证预设头像、上传头像、恢复首字和跨社区头像读取限制。使用临时账号改密，验证其他移动会话及网页会话失效。共享测试账号的密码保持原值。

### 模拟器工作台与会话

| 身份 | 实际工作台 | 登录和退出 |
| --- | --- | --- |
| 居民 | 居民服务区 | 通过 |
| 社区管理员 | 社区管理后台 | 通过 |
| 社区合作人员 | 合作人员工作台 | 通过 |
| 餐厅人员 | 餐厅工作台 | 通过 |
| 配送人员 | 配送工作台 | 通过 |
| 宠物照护者 | 照护者工作台 | 通过 |

居民登录后强制停止 App 并重开，恢复到居民工作台，可进入个人信息。退出后按返回键并重新打开，仍需登录。登录空表单、错误密码、不可用地址及重试均有对应反馈。真机和发布环境 HTTPS 尚待验证。

补充模拟器实测：居民注册成功并可登录，管理员邀请输入框随注册身份切换，密码确认不一致时显示原因并保留已有输入。临时账号在 App 保存姓名和预设头像后，网页显示同一更新。通过另一个会话修改临时账号密码后，再启动 App 会收到会话失效提示并回到登录。文件头像上传走真实移动接口和网页复查，模拟器系统选图器待补测。
