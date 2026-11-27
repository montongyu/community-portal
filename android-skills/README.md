# Android 工程规范与编译适配指南（基于 `flutter/` 技能迁移）

本目录将原 `flutter/` 中的三套 Flutter/Dart 工程技能按 1:1 对应关系完整适配为 **原生 Android（Kotlin 2.2.10 + Jetpack Compose + Coroutines + AGP 9.2.0 + Gradle 9.7.1）** 工程与编译规范，服务于 `community-portal-android/android`（包名 `com.community.portal.android`，`compileSdk = 37` / `targetSdk = 36` / `minSdk = 26`）。原 `flutter/` 目录保持原样不动作为参考。

## 技能对照表

| 原 Flutter 技能 | 适配后 Android 技能 | 核心覆盖范围 |
| --- | --- | --- |
| `flutter/dart-style-and-async-safety/SKILL.md` | [kotlin-style-and-coroutine-safety/SKILL.md](kotlin-style-and-coroutine-safety/SKILL.md) | Kotlin 2.2 官方代码风格、协程作用域与 `CancellationException` 传播、`Dispatchers.IO` 调度、媒体资源回收、幂等重试与 KDoc |
| `flutter/dart-style-and-async-safety/analysis_options.yaml` | [kotlin-style-and-coroutine-safety/lint.xml](kotlin-style-and-coroutine-safety/lint.xml) | 严格的 Android Lint 规则配置（API 兼容、权限、Compose/Coroutine 缺陷、资源释放与传输安全设为 `error`） |
| `flutter/参考flutter-architecture-and-state/SKILL.md` | [android-compose-architecture-and-state/SKILL.md](android-compose-architecture-and-state/SKILL.md) | UI/状态/网络分层、防闪烁与无抖动转场（独立 `ScrollState`、`sizeTransform = null`、`Crossfade` 防抖进度条）、Edge-to-Edge、零权限系统拍照/选图与超限压缩 |
| `flutter/参考flutter-testing-and-test-doctor/SKILL.md` | [android-testing-and-test-doctor/SKILL.md](android-testing-and-test-doctor/SKILL.md) | Test-Doctor 审计标准、JUnit/Coroutine/Compose 测试契约、Windows Gradle 编译/Lint 门禁及指定 `-s <serial>` ADB 安装与 SHA-256 校验 |

## 快速接入与编译验证

1. **接入 `lint.xml`（可选）**：将 [lint.xml](kotlin-style-and-coroutine-safety/lint.xml) 复制到 `community-portal-android/android/app/lint.xml`，并在 `android/app/build.gradle.kts` 的 `android { ... }` 中加入：
   ```kotlin
   lint {
       lintConfig = file("lint.xml")
       abortOnError = true
       warningsAsErrors = false
   }
   ```
2. **Android 编译与静态检查（Windows PowerShell）**：
   ```powershell
   Set-Location 'C:/Users/10762/Desktop/work/Software Engineering/community-portal-android/android'
   $env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
   .\gradlew.bat :app:lintDebug :app:assembleDebug
   ```
3. **接入 Agent Skill 目录（可选）**：如需让编码助手自动加载，可将 `android-skills/` 下的三个子目录复制到工作区或全局 `.gemini/antigravity/skills/`。
