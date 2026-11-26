# 第七步：跨端验收、缺陷修复与课程演示版交付记录

更新于 2026-11-26，分支 `codex/android-staff-roles`（基于 `e31611b89d55fed3fa709dbe2a8c0a8902672efa`）。

## 1. 验收环境与设备

- **后端环境**：`http://127.0.0.1:18101`（Compose 项目 `community-portal-android-meals`，PostgreSQL 16 + Flyway **V42**，保留原有数据卷与上传卷；未改动旧 `18090`）。
- **模拟器设备**：`emulator-5554`（`sdk_gphone64_x86_64` / `emu64xa`，Android 模拟器默认连接 `http://10.0.2.2:18101`）。本机未连接实体安卓真机。
- **测试账号来源**：本机私有目录 `.verify/meal-integration/private/accounts.json`、`household-accounts.json`、`pet-alternative.json`（本文与仓库不记录密码）。

## 2. 本轮发现并修复的问题

1. **照护者端缺少实体钥匙交接接口与操作入口（已修复）**
   - **现象**：核对 `PetCare.key(...)` 发现实体钥匙领取（`RECEIVE`）与归还（`RETURN`）需居民与照护者双方确认后方可推进验收；原居民端 `MobilePetController` 已有 `/pets/{id}/keys/{step}`，但照护者端 `MobileStaffPetController` 缺少对应接口与 `canReceiveKey`/`canReturnKey` 字段，导致双方无法纯移动端走通实体钥匙交接。
   - **修复**：在 [MobileStaffPetController.java](../src/main/java/com/community/portal/pet/MobileStaffPetController.java) 新增 `POST /api/mobile/v1/staff/pets/{id}/keys/{step}` 并透出 `d.keyProgress().canReceive()` / `canReturn()`；在 [StaffWorkScreens.kt](app/src/main/java/com/community/portal/android/StaffWorkScreens.kt) 照护任务详情页增加「确认领取实体钥匙」与「确认归还实体钥匙」按钮。
   - **修正后表现**：居民与照护者双方完成 `RECEIVE` 后可进入归还环节；归还前居民验收被 `409` 拦截；双方完成 `RETURN` 后居民验收返回 `204` 并进入「已验收」。
2. **宠物举报/争议触发条件核对说明（遵循现有网页规则）**
   - 经核对 `PetCaseRecords.eligible(task)`，现行网页规则要求 `owner_confirmed_at != null && carer_confirmed_at != null`。单次直接同意路径仅写入 `owner_confirmed_at`，而经双方确认生效的换人流程会同时写入双方确认时间。本轮不破坏现有网页规则，在任务 **#7** 走通换人确认后，完整验证了评价、举报/争议、补充材料、申诉与管理员复核闭环。

## 3. 验收测试记录（区分 UI 实测、API+网页交叉验证与未覆盖项）

### 3.1 宠物全流程跨端验收（任务 #7，服务日期 2026-12-11）

| 场景 | 参与角色 | 关键记录编号 | 方式 | 预期与实际结果 |
| --- | --- | --- | --- | --- |
| 发布与双方申请 | 居民、原照护者、备用照护者 | 任务 **#7** | API | 居民发布带实体钥匙说明的任务 #7，林雨桐与备用照护者分别申请并入选林雨桐；入选后林雨桐可见地址/交接，未入选者不可见 |
| 换人撤回 | 居民 | 换人 **#1** | API | 居民发起换人 #1 后撤回，`withdrawnAt` 非空、`pending=false`，原约定继续有效 |
| 换人确认、撤权隔离与交接 | 居民、原照护者、新照护者 | 换人 **#2** | API + 网页 | 发起换人 #2 并由新照护者确认生效；**原照护者既有会话**再查 #7 时住址与交接已返回空；新照护者可见完整私密信息；居民登记交接记录，网页 `/resident/pets/7` 同步展示 |
| 实体钥匙领取与归还门禁 | 居民、新照护者 | 任务 **#7** | API | 双方确认 `RECEIVE` → 到达/打卡/离场上传 PNG 回执 → 归还前居民提前验收被 `409` 拦截 → 双方确认 `RETURN` → 居民验收成功进入 `VERIFIED` |
| 评价、举报、补充材料、申诉与复核 | 居民、新照护者、管理员 | 举报 **#1** / 异常 **#2** / 申诉 **#3** | API + 网页 | 居民提交 5 分评价 → 提交争议 #1（附 PNG，自动建异常 #2）→ 新照护者提交补充材料（附 PNG）→ 管理员受理并解决异常 #2 → 新照护者提交申诉 #3 → 管理员登记复核结论；网页 `/resident/pets/7/records` 与 `/admin/incidents/2/pet-records` 均返回 `200` 且内容一致 |
| 模拟器原生页面实测 | 居民 | 任务 **#7** | **模拟器 UI** | `emulator-5554` 登录 `campus_resident` → 点进「宠物照护」→ 点开 `#7` → 切换「改约与历史」→ 滚动核验「照护换人办理 / 服务验收评价 / 举报、争议与申诉」区块正常渲染 |

### 3.2 「服务端已写入但 App 未收到响应」幂等重试验收

| 场景 | 关键记录编号 | 方式 | 预期与实际结果 |
| --- | --- | --- | --- |
| 真实丢响应去重验证 | 报修 **#12** | 本地丢响应 TCP 代理 + API | 通过本地代理转发带唯一 `submissionId` 与 PNG 照片的 `POST /api/mobile/v1/repairs` 至 18101；代理确认上游返回 `HTTP/1.1 201`（服务端已落库并存图）后立即强制断开客户端连接不回传响应；客户端以同一 `submissionId` 重试直连 18101，返回 `201` 且为同一工单 **#12**，列表仅存 1 条记录，照片下载返回 `200` |

### 3.3 六角色业务回归、保卷重启与模拟器 UI 实测

| 角色 / 项目 | 关键记录与操作 | 方式 | 结果 |
| --- | --- | --- | --- |
| 餐厅（`campus_kitchen`） | 上架新菜 **#3**（带 PNG 照片）→ 读取菜品图 `200` → 停售清理；模拟器点进「菜单和供餐」核验 `+ 上架新菜` 与供餐时段渲染 | API + **模拟器 UI** | 通过 |
| 管理员（`campus_admin`） | 全部 14 个管理接口 `200`（居民越权 `403`）；异常 #2 受理/解决与申诉 #3 复核；模拟器登录核验「水电管理 / 异常中心 / 宠物照护审核」等全部活入口 | API + **模拟器 UI** | 通过 |
| 合作人员（`campus_repair`） | 维修派单列表与工单 **#10** 详情读取，越权管理端/餐食端返回 `403` | API | 通过 |
| 配送员（`campus_courier`） | 配送列表与订单 **#4** 详情读取，越权管理端返回 `403` | API | 通过 |
| 照护者（`campus_carer` / 备用） | 接单、换人确认、钥匙领取/归还、到达、打卡、离场传图、补充材料、申诉 | API | 通过 |
| 历史基线与保卷重启 | `docker compose down` + `up -d --wait` 后 `/health` 返回 `ready`；助餐 #3/#4、报修 #1、水电 #1/#2、日历 2026-11/12、站内消息、周期计划、邻里广场、家庭与跨社区 `403/404` 全部通过 | Docker + API | 通过 |

## 4. 构建命令、APK 路径与 SHA-256

```powershell
# 后端单测与格式检查（48/48 通过，Spotless 163 个 Java 文件洁净）
.\mvnw.cmd spotless:apply verify

# Android 调试包构建与安装
Set-Location android
.\gradlew.bat :app:assembleDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

- **APK 路径**：`android/app/build/outputs/apk/debug/app-debug.apk`
- **最终 SHA-256**：

```text
2729CF02B238723DC0A821BF63FCB551AA24C654D2912A7296A0EEBDEB33F02B
```

## 5. 仍待验收项（受当前环境条件限制）

- **实体安卓真机验收**：本机当前仅连接模拟器 `emulator-5554`，无真机，待补测真机安装、拍照、相册选图、拒绝权限与 Wi-Fi/蜂窝网络切换。
- **发布 HTTPS 与 Release 签名打包**：当前未提供公网 HTTPS 发布域名（`portal.releaseBaseUrl`）与正式签名 keystore，暂交付课程演示用 Debug APK。
- **旧 `18090`（V40）数据库副本迁移**：暂未执行旧安卓 V40 备份副本升级至 V42 与回退演练，原 `18090` 实例未改动。
