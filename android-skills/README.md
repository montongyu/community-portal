# 原生 Android 工程规范与编译指南

本目录适用于本仓库的 `android/` 工程，覆盖 Kotlin、Jetpack Compose、协程和 Gradle 构建。

## 技能与配置

| 技能或配置 | 核心覆盖范围 |
| --- | --- |
| [kotlin-style-and-coroutine-safety/SKILL.md](kotlin-style-and-coroutine-safety/SKILL.md) | Kotlin 2.2 官方代码风格、协程作用域与 `CancellationException` 传播、`Dispatchers.IO` 调度、媒体资源回收、幂等重试与 KDoc |
| [kotlin-style-and-coroutine-safety/lint.xml](kotlin-style-and-coroutine-safety/lint.xml) | 严格的 Android Lint 规则配置（API 兼容、权限、Compose/Coroutine 缺陷、资源释放与传输安全设为 `error`） |
| [android-compose-architecture-and-state/SKILL.md](android-compose-architecture-and-state/SKILL.md) | UI/状态/网络分层、防闪烁与无抖动转场（独立 `ScrollState`、`sizeTransform = null`、`Crossfade` 防抖进度条）、Edge-to-Edge、零权限系统拍照/选图与超限压缩 |
| [android-testing-and-test-doctor/SKILL.md](android-testing-and-test-doctor/SKILL.md) | Test-Doctor 审计标准、JUnit/Coroutine/Compose 测试契约、Windows Gradle 编译/Lint 门禁及指定 `-s <serial>` ADB 安装与 SHA-256 校验 |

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
