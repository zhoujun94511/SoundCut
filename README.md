<div align="center">

<h1><img src="docs/images/logo.webp" width="64" height="64" alt="声萃 logo"><br>声萃</h1>

**极简、纯离线的 Android 一键视频转音频工具**

[![Kotlin](https://img.shields.io/badge/Kotlin-2.1.0-7F52FF.svg)](https://kotlinlang.org)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84.svg)](https://developer.android.com)
[![Compose](https://img.shields.io/badge/UI-Compose%20Material%203-4285F4.svg)](https://developer.android.com/compose)
[![Media3](https://img.shields.io/badge/Player-Media3%201.5.1-0F9D58.svg)](https://developer.android.com/media/media3)
[![License](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

[中文](README.md) · [English](README_en.md)

**[产品需求](docs/PRD.md)** · **[架构设计](docs/ARCHITECTURE.md)** · **[编码与音频规格](docs/AUDIO_SPECS.md)**

</div>

声萃（SoundCut）是一款原生 Android 本地视频转音频应用，选定视频即刻提取，无需二次确认。支持 **M4A、MP3、WAV、FLAC、OGG** 五种输出格式，内置可视化声波裁剪与选区试听、多音轨切换、首尾淡入淡出、智能峰值归一化、多视频批量提取与倍速试听。

应用无广告、无登录、无后端服务，**不申请联网与全局存储读取权限**，所有输入均通过系统单次 URI 授权在设备本地流式完成，支持一键存入系统音乐目录 `Music/SoundCut/` 或另存到任意目录。界面支持简体中英双语切换、浅色/深色主题、平板侧边导航栏适配。

## 界面

| 提取工作台 | 音频库 | 设置 |
|:---:|:---:|:---:|
| <img src="docs/images/screen_extract.webp" width="210" alt="提取工作台"> | <img src="docs/images/screen_library.webp" width="210" alt="音频库"> | <img src="docs/images/screen_settings.webp" width="210" alt="设置"> |

---

## 产品亮点

* **选中即提** — 开屏约 2 秒进入提取工作台（轻触可跳过）；首页直接切换五种输出格式并自动持久化，从相册、文件选择器或系统分享面板传入视频后立即按当前格式提取。
* **五种本地格式、无损直封优先** — `M4A` 对兼容 AAC 音轨采用零重编码直封（其余自动转码 AAC-LC），`MP3` 内置纯 Java LAME 编码，`WAV` / `FLAC` 提供无损输出，`OGG` 提供高压缩语音，无需打包庞大的 FFmpeg。
* **声波可视化裁剪与多音轨** — 「裁剪与选轨」展示 72 段声波包络，支持提取前直接试听选定区间、切换多语言音轨，以及 M4A 兼容源的零重编码毫秒级秒裁。
* **专业音频处理与广谱兼容** — 支持 `3..8` 多声道（含 5.1 / 7.1 环绕声）按 ITU-R BS.775 规范防削波下混、`4 ~ 192 kHz` 抗混叠重采样、余弦平滑首尾淡入淡出及 `-1.0 dBFS` 智能峰值增强。
* **双语与隐私构建门禁** — 打包前自动运行 `validateLocaleCatalog` 校验中英文词条一致性与零硬编码文案，并静态审计 `AndroidManifest.xml` 确保零联网与零宽泛存储权限。

---

## 快速开始

**环境：** Windows 10+ / macOS / Linux · JDK 17 / 21 · Android SDK Platform 35 · Build-Tools 35.0.0 · `adb`（Platform-Tools）· Android 8.0 及以上真机。

### 1. 配置 SDK 路径

复制 `local.properties.template` 为 `local.properties`，按系统填写 Android SDK 路径（已配置 `ANDROID_HOME` 环境变量时可省略）：

```properties
# 三选一，取消对应系统下方那一行的注释
# Windows:
# sdk.dir=C:/Users/<用户名>/AppData/Local/Android/Sdk
# macOS:
# sdk.dir=/Users/<用户名>/Library/Android/sdk
# Linux:
# sdk.dir=/home/<用户名>/Android/Sdk
```

### 2. 构建与测试

```powershell
# Windows
.\gradlew.bat testDebugUnitTest          # JVM 单元测试（含双语资源与源码门禁）
.\gradlew.bat assembleDebug              # 构建 Debug APK
.\gradlew.bat connectedDebugAndroidTest  # 真机集成测试
```

```bash
# macOS / Linux（首次克隆后如提示 Permission denied，先执行 chmod +x gradlew）
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest
```

依赖缓存就绪后可追加 `--offline` 纯离线构建。Debug 产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

### 3. Release 签名打包（可选）

复制 `keystore.properties.template` 为 `keystore.properties` 填写本地签名信息，或使用一键签名与构建脚本生成并归档至 `dist/android/`：

```powershell
# Windows：自动初始化本地签名密钥（若不存在）并构建已签名 Release 包 + apksigner 验签
.\scripts\build_android.ps1 -BuildType release -AutoInitKeystore -RunTests
```

```bash
# macOS / Linux
./scripts/build_android.sh release --auto-init-keystore --test
```

Release 产物按 `SoundCut_v<版本>_<时间戳>.apk` 命名，开启 R8 压缩与资源瘦身后约 **2.4 MB**。

### 4. 安装与使用

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 打开 **声萃**，无需授予任何存储或联网权限。
2. 在首页切换目标格式（`M4A` / `MP3` / `WAV` / `FLAC` / `OGG`），点击右上角参数胶囊可快速跳转设置调整音质、声道、音量增强与淡入淡出。
3. 点击 **选择视频**（从相册或文件选择），或在任意应用中通过「分享 → 声萃」传入视频，应用立即开始提取。
4. 如需截取片段、切换多音轨或一次提取多个视频，点击首页的 **裁剪与选轨** 或 **批量提取**。
5. 提取完成后可直接试听（支持倍速与 `±5s`）、存入系统音乐库、另存为或分享，并在 **音频库** 中搜索、筛选与批量管理。

---

## 能力范围

| 区域 | 能力 | 说明 |
|:-----|:-----|:-----|
| 视频导入 | 系统相册（Photo Picker）、文档选择器（SAF）、系统分享 `ACTION_SEND` | 相册不可用自动降级文件选择器；兼容虚拟 FUSE 描述符与管道流 |
| 输出格式 | `M4A`、`MP3`、`WAV`、`FLAC`、`OGG` | 默认 `M4A`；兼容 AAC 走零重编码直封 |
| 音频处理 | 音质三档、原声道 / 单声道、`+6 dB` 增强 / `-1 dBFS` 智能峰值、`0.5s ~ 2.0s` 淡入淡出 | 支持 `1..8` 声道防削波下混与 `4 ~ 192 kHz` 抗混叠重采样 |
| 进阶提取 | 72 段声波包络裁剪、提取前选区直放、多音轨选择、多视频批量队列 | M4A 兼容源支持毫秒级直封秒裁；后台长任务按需启动前台服务保活 |
| 试听与导出 | Media3 本地试听（`0.75x ~ 2.0x` 倍速 + `±5s`）、一键存入 `Music/SoundCut/`、SAF 另存为、分享 | 自动处理音频焦点与拔耳机暂停；支持多选批量导出与批量分享 |
| 音频库与设置 | 文件名搜索、格式/已保存筛选、重命名、存储占用清理、中英双语、浅色/深色主题 | 语言与主题实时切换无闪屏；连击「关于 → 版本」3 次可导出脱敏日志 |

---

## 核心能力

**媒体管线** — 统一基于 `MediaExtractor`、`MediaCodec` 与 `MediaMuxer` 流式处理，定长缓冲（`32 ~ 64 KB`）保证长视频内存恒定；硬件编解码器拒绝特殊参数时由 `CodecSupport` 自动降级 AOSP 软件编解码器，并带 15 秒防阻塞看门狗。详细编码规格见 [docs/AUDIO_SPECS.md](docs/AUDIO_SPECS.md)。

**任务与存储安全** — 单任务协调器在读取配置前原子占槽并锁定参数快照；所有输出先写入私有 `tmp/`，经 `OutputValidator` 校验纯音轨与编码完整性后再原子替换至 `extracted/`。历史索引采用 `records.json` + `records.json.bak` 双备份自愈机制，取消或异常中断绝不残留半成品。

---

## 目录结构

```
app/src/main/java/com/soundcut/app/
  data/                 DataStore 设置、双备份自愈历史仓库、存储统计与循环脱敏日志
  export/               FileProvider 分享、MediaStore 存入音乐库与 SAF 导出
  i18n/                 组件级中英双语引擎（AppI18n / UiText / ProvideAppI18n）
  media/                媒体探测、统一 PCM 流式解码、五种格式管线、波形采样与 DSP
  model/                格式、编码预设、任务状态与音频记录模型
  playback/             Media3 本地试听播放器与裁剪选区预览
  service/              按需启动的后台媒体提取前台服务
  task/                 单任务与批量队列并发协调器
  ui/                   开屏 Lottie、欢迎页、提取工作台、音频库、设置与悬浮通知组件
app/src/test/           JVM 单元测试与双语静态门禁
app/src/androidTest/    真机媒体管线与界面集成测试（含 assets 测试样本）
docs/                   产品需求、架构设计、编码规格、测试计划与第三方开源声明
scripts/                跨平台构建打包、密钥签名验签、质量门禁与测试样本生成脚本
```

---

## 文档

| 文档 | 适合谁 | 说明 |
|:-----|:-------|:-----|
| 本文 | 用户 / 开发者 | 构建安装、功能亮点与能力范围 |
| [docs/PRD.md](docs/PRD.md) | 产品 / 设计 | 核心交互流程、界面分层与无障碍规范 |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 开发者 | 模块职责、并发状态机与流式媒体管线 |
| [docs/AUDIO_SPECS.md](docs/AUDIO_SPECS.md) | 媒体开发 | 五种格式编码参数、DSP 算法与容器兼容矩阵 |
| [docs/TEST_PLAN.md](docs/TEST_PLAN.md) | 测试 / QA | 构建门禁、样本矩阵与真机集成测试说明 |
| [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md) | 合规 | 第三方开源软件声明（含 `jump3r` LGPL-2.1 说明） |
| [README_en.md](README_en.md) | English | 英文说明文档 |

---

## 常见问题

**从「从相册选择」导入的视频，文件名为什么是数字（如 `9175.m4a`）？** — Android 14 及以上系统的 Photo Picker 出于隐私保护会隐藏原文件名并返回媒体库 ID；如需保留原视频文件名，请使用 **从文件选择**，或在提取后于音频库重命名。

**在 Android 8 / 9 设备上选择 OGG 提示不支持？** — OGG/Opus 容器封装依赖 Android 10（API 29）引入的 `MediaMuxer.MUXER_OUTPUT_OGG`；Android 8 / 9 设备请使用 `M4A`、`MP3`、`WAV` 或 `FLAC`。

**支持 5.1 环绕声或 96 kHz 高采样率视频吗？** — 支持。`3..8` 声道自动按 ITU-R BS.775 规范防削波下混为立体声，非标或高采样率自动经抗混叠重采样转换；超过 8 声道或受 DRM 加密的音轨会明确提示不支持。

**清理或删除应用内记录会影响已导出的文件吗？** — 不会。音频库删除或设置中的「清理已保存副本」仅移除应用私有目录内的副本，已存入 `Music/SoundCut/` 或另存到外部目录的文件保持完好。

**macOS / Linux 执行 `./gradlew` 报 `Permission denied` 或 `bad interpreter`？** — 前者执行 `chmod +x gradlew scripts/*.sh`；后者为换行符被转为 CRLF，仓库 `.gitattributes` 已固定 Unix 脚本为 LF，重新检出即可。

---

## 许可

本项目源码采用 [MIT License](LICENSE) 开源。

## 致谢

- MP3 编码引擎使用 [`de.sciss:jump3r:1.0.5`](https://repo1.maven.org/maven2/de/sciss/jump3r/1.0.5/)（LAME 3.98.4 纯 Java 移植版，由 Maven Central 托管），遵循 **GNU LGPL v2.1** 许可，合规声明与源码归档见 [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md)（应用内「设置 → 关于 → 开源许可」亦可直接查阅全文）。
- 界面、存储、动效与本地播放基于 Jetpack Compose、Material 3、AndroidX DataStore、AndroidX Media3 ExoPlayer 与 [Lottie](https://github.com/airbnb/lottie-android)，均遵循 Apache 2.0 许可。
