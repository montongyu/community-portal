# 18090 统一运行与安卓后端设置

当前仅保留 `community-portal-campus-test`，网页与安卓共用原 18090 数据库和上传卷。原安卓 V40 数据库在副本验证后升级到 V42，已应用的 V40 保持原内容和校验和。旧线的 V41 补齐网页迁移，V42 沿用标准宠物提交迁移。

## 手机与电脑连接

- 电脑网页打开 [18090 登录页](http://127.0.0.1:18090/login)。
- 安装当前 Debug APK。首次打开会进入「后端设置」。已经登录时，可从「个人信息 → 设置后端地址」修改。填写地址后点「检测并保存」，通过健康接口与移动接口检测后，App 会保存地址。
- 手机与电脑在同一局域网时填写 `http://192.168.43.223:18090`。如果电脑地址变化，填实际地址。模拟器用 `http://10.0.2.2:18090`。
- 手机与网页使用同一套 18090 账号。会话按后端地址隔离。Debug APK 支持局域网 HTTP；Release 构建要求 HTTPS。

## 唯一实例的启动方式

在安卓工作区根目录运行以下命令。继续使用原 18090 的私有环境文件，项目名对应现有两个卷。

```powershell
.\scripts\campus_test\prepare_legacy_migrations.ps1
$campusEnv = 'C:/Users/10762/Desktop/work/One-stop service platform for the community/secrets/campus-test/compose.env'
$env:APP_PORT = '18090'
$env:APP_BIND_HOST = '0.0.0.0'
$campusArgs = @('--env-file', $campusEnv, '-p', 'community-portal-campus-test', '-f', 'compose.yaml', '-f', 'compose.campus-legacy.yaml')
docker compose @campusArgs up -d --wait
curl.exe -fsS http://127.0.0.1:18090/health
```

应用源码更新时，启动命令加 `--build`。原 18090 数据库使用这里生成的迁移目录。新的空库可以使用标准迁移目录。原 V40 的本地升级前数据库备份在 `.verify/campus-18090/`。

其他社区平台部署及其数据卷已清理。历史验收文档的 18101 及其记录编号只用于查阅以前的验证结果。
