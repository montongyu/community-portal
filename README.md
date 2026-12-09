# 社区一站式服务平台

软件工程课程项目，提供桌面网页端和 Kotlin + Jetpack Compose 原生 Android App。居民可以办理社区服务，社区管理员与服务人员可以通过各自的工作台协同处理。两端使用同一服务端和数据库。

## 使用入口

- [在线网页](http://223.4.32.126:8080/login) · [居民工作台](http://223.4.32.126:8080/resident)（登录后进入）
- [GitHub 发行版](https://github.com/montongyu/community-portal/releases)用于查看已有安装包与发行记录。要构建与当前源码对应的 Android APK，请按下文操作。

## 功能概览

| 模块 | 主要操作 |
| --- | --- |
| 家庭档案与授权 | 邀请家庭成员、维护宠物档案、按业务授予和撤回权限 |
| 社区助餐 | 维护菜品与供餐时段，预约到店或配送，跟进订单 |
| 报修与便民 | 提交公共报修、预约送水和住户疏通、派单、确认报价和验收 |
| 宠物照护 | 发布需求、申请接单、确认到访、提交回执和验收 |
| 水电管理 | 关联户号、查询账单、提交缴费凭证、核对和提醒 |
| 家庭日程与健康 | 家庭日历、个人备忘录、周期计划、用药计划与记录 |
| 邻里广场 | 帖子审核、点赞与回复、活动报名、邻里互助及愿望清单 |
| 消息与异常 | 站内提醒、业务进度通知、异常登记和跟进 |

系统有居民、社区管理员、社区合作人员、餐厅人员、配送人员和宠物照护者六种身份。水电费在原有渠道缴纳，平台记录账单和缴费反馈。

## 本地部署

在项目根目录打开 Windows PowerShell，并启动 Docker Desktop 的 Linux 容器引擎。

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
notepad .env
```

在 `.env` 中填写自选的 `POSTGRES_PASSWORD`。网页默认使用 `8080`，端口冲突时修改 `APP_PORT`。已有 PostgreSQL 数据卷时使用它对应的密码。

```powershell
docker compose config -q
docker compose up --build -d --wait
docker compose ps
```

当 `app` 和 `db` 均为 `healthy` 后，打开[本地网页](http://127.0.0.1:8080/login)。排查启动问题可运行 `docker compose logs --tail 100 db app`。

### 创建社区与首位管理员

空库会自动执行 Flyway 迁移。首次使用时，在本机私有目录 `secrets/` 创建 UTF-8 编码的 `bootstrap.properties`，将下列内容替换为你的实际值。

```properties
community.code=your-community
community.name=社区名称
admin.username=your-admin
admin.display-name=管理员姓名
admin.password=自行设置至少8个字符的密码
```

```powershell
$bootstrapFile = (Resolve-Path .\secrets\bootstrap.properties).Path
docker compose run --rm --no-deps -T -v "${bootstrapFile}:/run/portal-bootstrap.properties:ro" app --bootstrap-community /run/portal-bootstrap.properties
```

使用刚建立的管理员登录。居民可选择该社区注册，工作人员注册后由管理员审核。后续管理员通过一次性邀请注册。日常停止使用 `docker compose down`，它会保留数据库和上传卷。恢复前可查阅[备份与恢复步骤](docs/质量完善与恢复验收.md)。

## 构建 Android APK

用 Android Studio 配置 Android SDK API 37 和 Gradle 所需的 JDK。打开 `android/` 工程，在该目录执行：

```powershell
.\gradlew.bat :app:assembleDebug
```

APK 位于 `android/app/build/outputs/apk/debug/app-debug.apk`，最低支持 Android 8.0。安装后在 App 的服务器设置中填写后端地址：

- 在线演示使用 `http://223.4.32.126:8080`。
- Android Studio 模拟器连接本机 Compose 时，调试版可填 `http://10.0.2.2:8080`。
- 真机连接本机 Compose 时，调试版可填 `http://电脑局域网IP:8080`，手机需与电脑在同一网络。端口随 `APP_PORT` 调整。

正式包用 `.\gradlew.bat :app:assembleRelease` 构建，发行前在本地配置签名。自托管发布建议使用 HTTPS。需要内置地址时，可在 `android/local.properties` 设置 `portal.releaseBaseUrl`。 [安卓构建与验收资料](android/README.md)

## 技术与文档

- 网页端使用 Spring Boot、Thymeleaf 和 JavaScript。Android 使用 Kotlin、Jetpack Compose 和 Material 3，经 `/api/mobile/v1` 调用同一后端。
- 服务端使用 Java 21、Spring Boot 3、Spring Security、PostgreSQL 和 Flyway。Docker Compose 管理应用、数据库和持久化卷。
- Windows 上配置 Java 21 后，可运行 `.\mvnw.cmd verify` 执行服务端测试和格式检查。
- [需求文档](docs/需求文档-V1.0.md) · [用户手册](docs/用户手册.md) · [课堂演示](docs/课堂演示脚本.md) · [技术交付](docs/技术交付.md) · [验收记录](docs/验收记录.md) · [历史逐项操作说明](https://github.com/montongyu/community-portal/blob/448751aea1ad4ad5856f95d9d03f32c2f6349f12/README.md)
