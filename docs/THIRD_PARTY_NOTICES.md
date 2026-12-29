# 第三方开源声明（Third-Party Notices）

本项目所有第三方依赖均采用固定版本、可审计的 Maven 坐标。

---

## 1. MP3 编码引擎：`de.sciss:jump3r:1.0.5`

- **组件名称**：jump3r（LAME 3.98.4 纯 Java 移植实现）
- **版本与坐标**：`de.sciss:jump3r:1.0.5`（[Maven Central](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/)）
- **许可证**：GNU Lesser General Public License v2.1（LGPL-2.1）
- **集成与合规说明**：
  - 通过 Gradle 依赖引入并编译为独立包名的 DEX 字节码运行；Release 开启 R8 压缩时，通过 `app/proguard-rules.pro` 中的 `-keep class de.sciss.jump3r.** { *; }` 保持类与符号不混淆、可识别且可替换。
  - 对应版本的完整上游源码包归档于仓库 `docs/third_party/jump3r/jump3r-1.0.5-sources.jar`，LGPL-2.1 许可证全文随 APK 内置在 `app/src/main/assets/licenses/LGPL-2.1.txt`（可在应用内「设置 → 关于 → 开源许可」直接查阅）。

---

## 2. 其余核心依赖（Apache-2.0）

| 依赖坐标 | 版本 | 许可证 | 用途 |
|:-----|:-----|:-----|:-----|
| `androidx.compose:compose-bom` | `2025.02.00` | Apache-2.0 | Jetpack Compose UI 与 Material 3 |
| `androidx.activity:activity-compose` | `1.10.0` | Apache-2.0 | Activity Result、Photo Picker 与 Compose 宿主 |
| `androidx.core:core-ktx` | `1.15.0` | Apache-2.0 | FileProvider 与 AndroidX 核心扩展 |
| `androidx.core:core-splashscreen` | `1.2.0` | Apache-2.0 | Android 12+ 系统启动画面无缝衔接 |
| `com.airbnb.android:lottie-compose` | `6.6.2` | Apache-2.0 | 开屏声波矢量 Lottie 动效渲染 |
| `androidx.lifecycle:lifecycle-*` | `2.8.7` | Apache-2.0 | ViewModel 与生命周期感知状态流 |
| `androidx.datastore:datastore-preferences` | `1.1.7` | Apache-2.0 | 本地持久化偏好设置 |
| `androidx.media3:media3-exoplayer` | `1.5.1` | Apache-2.0 | 本地多格式试听与裁剪区间预览 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | `1.7.3` | Apache-2.0 | 异步媒体提取与并发任务调度 |
