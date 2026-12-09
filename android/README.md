# 安卓构建与历史验收

> 当前在线入口和自托管地址见[项目主页](../README.md)。本文的阶段、实例、账号与记录编号属于历史验收。

网页基线为 b09228cbed8f27c4507fd4611bee5113f61d9c49。本地 main、origin/main 与 GitHub 主线一致。页面以该提交的 Role.java、portal-nav.html、各角色工作台和业务 Controller 为准，参考根目录 README、验收记录和功能缺口清单。登录页提交账号与密码，身份由服务器判断，注册仍按网页流程选身份。18090 的 /health 返回 HTTP 200 和 ready，/login 返回 HTTP 200，Flyway V39。

| 角色及网页入口 | 关键操作及数据来源 | 安卓阶段 |
| --- | --- | --- |
| 居民 /resident | 工作台聚合本人和家庭可见业务；个人信息 /resident/profile 读取账号，家庭档案及授权 /resident/households 读取家庭与授权 | 2（账号与导航）、4（家庭） |
| 居民 /resident/repairs、/resident/messages | 手填地点、现场照片、工单进度、站内消息；报修服务、上传卷、消息记录 | 3 先闭环，4 补便民与完整消息 |
| 居民 /resident/meals、/resident/pets、/resident/bills | 查菜单及预约、照护申请与改约、查账和反馈凭证；助餐订单、照护任务、账单版本及附件 | 4 |
| 居民 /resident/calendar、/resident/plans、/resident/incidents | 查月历与备忘录、生成及变更周期、查异常；月历聚合业务、个人备忘录、周期和异常记录 | 4 |
| 居民 /resident/square | 话题、我的社区、活动、愿望；发帖审核、点赞回复、举报、活动报名与限额由广场服务处理 | 5 |
| 社区管理员 /admin | 账号与资质审核，基础资料、合作人员、家庭交接与归属，水电，受理派单、异常和广场治理；各领域服务及审计记录 | 2 角色落地；3 网页派单；6 安卓业务 |
| 社区合作人员 /partner | 我的派单 /partner/repairs，报价、处理记录和工单状态；已分配工单与报价服务 | 2、6 |
| 餐厅人员 /staff/restaurant | 菜单和供餐、订单接单与备餐、替换和派送、周期订单变更；餐厅、餐单、时段和周期服务 | 2、6 |
| 配送人员 /staff/courier | 我的配送 /staff/courier/meals/orders，推进本人配送状态；已派送餐单与时间线 | 2、6 |
| 宠物照护者 /staff/carer | 申请照护、任务内沟通、回执及周期到访变更；照护任务、资格、回执及授权 | 2、6 |

## Windows 构建

在本目录运行 ` .\gradlew.bat :app:assembleDebug `，APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。本机使用 Android Studio 2026.2.2 的 JBR 25、SDK API 37、Build Tools 36.0.0、Gradle 9.7.1、AGP 9.2.0 与 Kotlin/Compose 编译器 2.2.10。SDK 可通过 Android Studio 生成的 local.properties 或 ANDROID_HOME 指定。

从仓库构建时，可在 App 的服务器设置填写地址，也可在本目录的 local.properties 设置 portal.debugBaseUrl 后构建。模拟器连接本机时使用 10.0.2.2，真机使用电脑局域网 IP，端口以实际部署为准。ADB 地址覆盖仅用于调试版。发布构建默认使用 HTTPS，可通过 portal.releaseBaseUrl 配置内置地址。

```powershell
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -S -n com.community.portal.android/.MainActivity
adb shell am start -S -n com.community.portal.android/.MainActivity --es portal_endpoint http://10.0.2.2:1
adb shell am start -S -n com.community.portal.android/.MainActivity
```

## 实测记录

2026-11-24 在 Windows 执行 gradlew.bat :app:assembleDebug，构建成功。通过 ADB 将 APK 安装至 Android 17 的 Medium Phone 模拟器。默认地址显示「连接成功」，使用端口 1 显示「连接失败」，恢复默认地址再次显示「连接成功」。验证后网页 /health 仍返回 ready，/login 返回 HTTP 200。实体手机暂未连接。

调试 APK SHA-256 为 4287BB635C4833A076FD705FBFB9B5E115D9E78C473B70F561EDDEB8460D5CD2。

第二步的 APK 构建、账号接口和验收结果见 [安卓第二步](PHASE-2.md)。

第三步的居民公共报修、消息接口和跨端验收见 [安卓第三步](PHASE-3.md)。

当前网页集成分支、18101 测试实例、APK 及居民助餐验收见 [安卓第四步 · 居民助餐](PHASE-4-MEALS.md)。前三步记录继续对应原安卓基线。

本轮居民宠物照护的接口、V42 和跨端验收见 [安卓第四步 · 居民宠物照护](PHASE-4-PETS.md)。

居民送桶装水与住户疏通的接口、复做步骤和实测见 [安卓第四步 · 居民便民预约](PHASE-4-CONVENIENCE.md)。

居民水电账单的接口、复做步骤和验收见 [安卓第四步 · 居民水电账单](PHASE-4-UTILITY-BILLS.md)。

居民家庭档案、邀请、授权和归档的接口与验收见 [安卓第四步 · 家庭档案与授权](PHASE-4-HOUSEHOLDS.md)。

居民家庭日历、业务详情和个人备忘录的接口与验收见 [安卓第四步 · 家庭日历和个人备忘录](PHASE-4-CALENDAR.md)。
