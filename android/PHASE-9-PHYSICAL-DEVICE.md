# 第九步：实体安卓真机专项验收报告（HUAWEI ADY-AL00）

日期：2026-11-26  
分支：`codex/android-staff-roles`（基线 `86194422d5723ca7ec5281a7e44958318fbb607e`）  
验收环境：`community-portal-android-meals`（`18101`，Flyway V42，局域网地址 `http://192.168.43.223:18101`，数据卷与上传卷保卷沿用）  
实测真机：
- 序列号：`2MH0224516013796`（全程使用 `adb -s 2MH0224516013796` 指定）
- 机型 / 厂商：`HUAWEI ADY-AL00`
- 系统版本：Android `12`（API `31`）
- 局域网连通：手机热点网段 `192.168.43.1/24`（`wlan0`）直连电脑 `192.168.43.223:18101`（`/health` 返回 `ready`）

---

## 一、权限模型与真机实测表现核对

经核对 `AndroidManifest.xml` 与 `RepairScreen.kt` 源码及 `ADY-AL00` 实机行为：

| 能力 | 实际实现与权限模型 | 真机实测表现 |
| --- | --- | --- |
| 拍照上传 | App 仅声明 `INTERNET` 权限，**未声明** `CAMERA` 权限；通过 `ActivityResultContracts.TakePicture()` + `FileProvider`（`${applicationId}.repair-camera`）委派给系统相机。 | 点击 `拍照` 后直接拉起华为系统相机 `com.huawei.camera/.ThirdCamera`，**App 自身不弹相机权限弹窗**（相机权限由系统相机应用管理）。在相机页按返回键取消后，平稳回到报修表单，已填地点与描述完整保留，表单仍可继续操作。 |
| 相册选图 | App **未声明** `READ_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES` 权限；通过 `ActivityResultContracts.PickVisualMedia()` 拉起系统选图器。 | 点击 `选择照片` 后直接拉起系统文档选图器 `com.android.documentsui/.picker.PickActivity`，**无存储权限弹窗**，仅在用户选中单张图片后授予一次性 URI 读取权限。取消返回后原表单内容完整保留。 |

---

## 二、真机公共报修两次实测上传与跨端回读

均使用居民测试账号 `campus_resident`（李沐阳）在 `ADY-AL00` 实机操作，使用无个人信息素材：

| 序号 | 场景 | 工单编号 | 实测步骤与结果 | App 与网页附件核对 |
| --- | --- | --- | --- | --- |
| 1 | 手机后置相机实拍上传 | **#15**（附件 `#10`） | 填写 `Phase9CamGate` / `Phase9RearCamAutoCompress` → 实测系统相机取消返回（表单保留）→ 再次打开相机切后置拍摄并确认 → **发现并修复真机高像素照片超 `5 MB` 拒收问题** → 复测自动压缩并预览成功 → 提交进入 `工单 #15 · 公共报修` 详情页显示 `现场照片`。 | 移动端 `/api/mobile/v1/repairs/15/photos/10` 与网页端 `/resident/repairs/15/photos/10` 均返回 `HTTP 200`，`Content-Type=image/jpeg`，压缩后大小 `535,570` 字节，字节内容完全一致。 |
| 2 | 系统相册取消与重新选图上传 | **#16**（附件 `#11`） | 填写 `Phase9GalleryGate` / `Phase9GalleryCancelRePick` → 点击 `选择照片` 拉起 `com.android.documentsui/.picker.PickActivity` → 按返回键取消，确认表单内容完整保留 → 重新点击 `选择照片` 选取无个人信息测试图 `phase9_test_sample.png`（74 B）→ 预览显示 `移除照片` → 提交进入 `工单 #16 · 公共报修` 详情页显示 `现场照片`。 | 移动端 `/api/mobile/v1/repairs/16/photos/11` 与网页端 `/resident/repairs/16/photos/11` 均返回 `HTTP 200`，`Content-Type=image/png`，大小 `74` 字节，字节内容完全一致。 |

---

## 三、本轮真机实测发现的问题与修复

### 缺陷：真机高像素主摄直出照片超过 5 MB 导致报修拍照无法上传
- **复现现象**：在 `HUAWEI ADY-AL00` 公共报修表单点击 `拍照` 并使用后置主摄确认拍摄后，因手机主摄直出 JPEG 体积大于 `5 MB`，原 `RepairScreen.kt` 的 `loadPicture` 直接抛出 `照片不得超过 5 MB。`，用户无法提交刚拍好的现场照片。
- **修复方案**（[RepairScreen.kt](file:///C:/Users/10762/Desktop/work/Software%20Engineering/community-portal-android/android/app/src/main/java/com/community/portal/android/RepairScreen.kt)）：
  - 改为先以 `inJustDecodeBounds = true` 读取图片尺寸与 MIME（保持 JPG/PNG 校验）；
  - 未超 `5 MB` 且未超 `1600 万像素` 的图片直接原样返回；
  - 超过 `5 MB` 或 `1600 万像素` 的高像素照片，自动按比例下采样至长边 `≤ 2048px` 并分级压缩为 `≤ 5 MB` JPEG（质量 `86 → 76 → 65`），同时安全回收中间 `Bitmap`。
- **真机复测结果**：重新编译并使用 `adb -s 2MH0224516013796 install -r` 保留数据覆盖安装后，在 `ADY-AL00` 复测后置实拍上传，自动压缩至 `535,570` 字节并成功创建工单 **#15**，App 与网页回读正常。

---

## 四、真机回归与产物核对

- **真机回归**：在 `ADY-AL00` 完成居民登录态保持、工单 `#15` / `#16` 列表与详情照片查看，以及 `工作台 ↔ 报修与便民 ↔ 站内消息 ↔ 邻里广场` 页面切换回归，全部正常。
- **测试素材清理**：已清理推送到真机的临时测试文件 `/sdcard/Pictures/phase9_test_sample.png` 与 `/sdcard/ui_p9.xml`。
- **最新调试 APK 路径**：`android/app/build/outputs/apk/debug/app-debug.apk`
- **最新调试 APK SHA-256**：

```text
D570A11C4DF45B6CB6127AACC6BC3077B4A775279105CEF7E2602AC34045A298
```

---

## 五、待验证项

| 项目 | 状态与说明 |
| --- | --- |
| 真机断网 / 切蜂窝网络与恢复 | **待验证**：本机通过 `ADY-AL00` 个人热点（`192.168.43.1`）联网，用户选择本轮暂不关闭热点以避免中断电脑网络；已在真机完成未提交草稿准备，待非热点环境补测断网与恢复。 |
| 发布 HTTPS 与 Release 签名包 | 留待后续具备 `portal.releaseBaseUrl` 与 Release keystore 后验收。 |
| 旧 `18090`（V40→V42）数据迁移 | 留待后续具备独立数据库备份副本后在隔离实例验收。 |
