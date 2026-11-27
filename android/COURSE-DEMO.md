# 安卓课程演示与交付

> 当前运行和手机地址见 [18090 统一运行与安卓后端设置](CAMPUS-18090.md)。本文其余实例、账号与记录编号属于历史验收。

本次演示使用华为 ADY-AL00（Android 12 / API 31）、18101 联调环境（Flyway V42）和代码基线 `a86c49c`。网页和安卓 App 共用同一后端、数据库和上传卷。

## 课前准备

1. 启动 Docker Desktop，在安卓工作区根目录执行以下命令。已有 18101 数据时沿用项目名、私有环境文件及原卷。
   ```powershell
   $demoEnv = '.verify/meal-integration/private/compose.env'
   $env:APP_BIND_HOST = '0.0.0.0'
   docker compose --env-file $demoEnv -p community-portal-android-meals config -q
   docker compose --env-file $demoEnv -p community-portal-android-meals up --build -d --wait
   docker compose --env-file $demoEnv -p community-portal-android-meals ps
   curl.exe -fsS http://127.0.0.1:18101/health
   ```
2. 在电脑打开 [网页登录页](http://127.0.0.1:18101/login)，用两个浏览器配置文件分别登录管理员和合作人员；手机登录居民。测试角色见本机私有账号清单，使用时只展示姓名或账号，密码走组内约定渠道。
3. 手机连接能访问电脑的同一局域网。先在手机浏览器打开 `http://<电脑局域网地址>:18101/health`，看到 `ready` 后再打开 App。本次 APK 的默认地址是 `http://192.168.43.223:18101`，该地址对应本次演示电脑。

## 五分钟演示

| 时间 | 操作 | 观众看到的结果 |
| --- | --- | --- |
| 0:00–0:45 | 居民在手机进入「报修与便民 → 提交公共报修」，手填模拟地点和问题描述，拍一张测试照片并提交。 | App 显示新工单编号和照片。想缩短彩排，可直接展示已有工单 #15。 |
| 0:45–2:00 | 网页管理员打开同编号的报修详情，确认受理，再派给已配置公共报修类别的合作人员。 | 同一编号从「已提交」进入「已派单」。 |
| 2:00–3:15 | 合作人员在网页提交处理结果。管理员回到工单详情点击「验收通过」。 | 工单从「待验收」变为「已验收」，保留处理说明。 |
| 3:15–4:15 | 居民在 App 刷新工单，打开处理时间线、现场照片，再从站内消息点开「工单已验收」。 | 通知能返回同一工单。 |
| 4:15–5:00 | 从工作台打开「社区助餐 → 我的订单」和「家庭日历」。 | 查看真实助餐订单状态，切到有事项的月份查看议程。 |

## 换电脑与重新构建

- **有可用演示数据**：按 [交接文档](HANDOFF.md) 准备匹配的环境配置、数据库及上传文件。手机和电脑处在可互访的局域网；在手机确认新的健康地址后才启动 App。
- **只有源码**：按 [项目 README](../README.md) 在独立 Compose 项目和端口启动空库，初始化社区和首位管理员。注册一位居民和一位合作人员，从管理员页面审批并为合作人员配置可接单的报修类别。三种角色即可复做报修闭环。如需补助餐演示，再注册并审批餐厅人员，由管理员建立餐厅，再准备菜品、未来开放时段及供应。空库不会自动拥有 #15 或原助餐订单。
- **手机地址变化**：重建 APK 时通过 `portal.debugBaseUrl` 指定新的电脑地址和端口。一次性调试可以用 ADB 的 `portal_endpoint` 覆盖，新接手者直接点击桌面图标时使用 APK 内设地址。

在安卓工作区执行构建。下列 SDK 路径对应本次电脑，其他电脑按安装位置填写。

```powershell
$env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
$env:ANDROID_HOME = 'C:/Users/10762/AppData/Local/Android/Sdk'
$demoUrl = 'http://192.168.43.223:18101'
Set-Location android
.\gradlew.bat :app:assembleDebug "-Pportal.debugBaseUrl=$demoUrl"
$demoAdb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
& $demoAdb devices -l
$demoSerial = '<真机序列号>'
& $demoAdb -s $demoSerial install -r .\app\build\outputs\apk\debug\app-debug.apk
& $demoAdb -s $demoSerial shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint $demoUrl
```

## 本轮验收与产物

- 第九阶段在真机拍照提交的公共报修 **#15** 作为同一条演示记录继续办理。通过网页登录和相应表单完成受理、派单、完工和验收。真机显示「已验收」和五条时间线记录，现场照片可见，后端回读同一张 535,570 字节照片。点击真机通知中的「查看工单 #15」成功返回原详情。
- 同一真机打开了助餐订单 #3 和 #4 所在的列表（到店确认、用户确认），以及 2026 年 11 月家庭日历（7 项安排）。屏幕记录见本机 `.verify/course-demo-evidence/`。
- 最终 Debug APK 从 `a86c49c` 的应用源码构建，覆盖安装到本次真机成功。留档位置为 `.verify/android-milestones/community-portal-course-a86c49c.apk`。
- SHA-256 为 `D570A11C4DF45B6CB6127AACC6BC3077B4A775279105CEF7E2602AC34045A298`。重建后可使用 PowerShell 的 `Get-FileHash -Algorithm SHA256` 核对。APK、验收截图及私有配置按各自的交接渠道提供。
- 当前演示范围为局域网 Debug 版。发布 HTTPS、Release 签名和旧 18090 数据迁移列为后续部署事项。真机 Wi-Fi 与蜂窝网络切换及恢复已移出验收范围。
