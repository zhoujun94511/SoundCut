# 架构设计与媒体管线（Architecture）

## 1. 模块与分层

工程采用单模块清晰分层架构（`app/src/main/java/com/soundcut/app/`）：

| 包路径 | 职责 |
|:-----|:-----|
| `ui/` · `ui/notice/` · `ui/icons/` · `ui/theme/` | Jetpack Compose Material 3 三栏/平板侧栏导航壳、开屏 Lottie 与欢迎页、波形裁剪弹窗、抢占式胶囊通知与本地轻量矢量图标集 |
| `i18n/` | 组件级双语引擎（`AppI18n` / `UiText` / `ProvideAppI18n`），基于缓存 `ConfigurationContext` 保证主界面、弹窗与底部抽屉零闪屏同步切换 |
| `task/` | 进程级单任务与批量队列协调器（`ExtractionTaskCoordinator`），负责槽位原子预占、参数快照锁定与取消/完成竞态收敛 |
| `media/` | 媒体探测、统一 `MediaCodecPcmDecoder` 流式解码、五种格式输出管线、声波包络采样与 PCM 数字信号处理 |
| `playback/` | 基于 Media3 ExoPlayer 的本地试听与裁剪区间直放（`ClippingConfiguration`），内置音频焦点与拔耳机自动暂停 |
| `data/` | DataStore 偏好设置、双备份自愈历史仓库（`records.json` + `records.json.bak`）、私有空间统计与 `512KB × 2` 循环脱敏日志 |
| `export/` · `service/` | `FileProvider` 分享授权、`MediaStore.Audio` 零权限写入 `Music/SoundCut`、SAF 导出及按需 `mediaProcessing` 前台保活服务 |

---

## 2. 单任务并发模型与生命周期

```mermaid
flowchart LR
    Pick["相册 / 文件 / 系统分享"] --> Reserve["AtomicBoolean 原子占槽"]
    Reserve --> Snapshot["锁定格式与编码参数快照"]
    Snapshot --> Run["IO 流式提取到 tmp/"]
    Run --> Validate["OutputValidator 校验纯音轨与非空"]
    Validate --> Commit["原子 renameTo 至 extracted/ + 更新 records.json"]
    Run -. "用户取消 / 异常" .-> Clean["NonCancellable 释放编解码器并清理 tmp/"]
```

- **零竞态占槽**：`slotReserved`（CAS）在挂起读取 DataStore 配置前即完成抢占，杜绝冷启动或双击窗口期的并发重入；已有任务运行时新请求统一提示等待或先取消当前任务。
- **配置快照隔离**：任务启动瞬间将输出格式、音质、声道、增益与淡入淡出封装进不可变 `TaskSpec`；运行期间修改设置仅作用于后续任务，「重试」严格沿用失败任务的原始快照。
- **确定性终态**：完成提交与取消清理均在 `NonCancellable` + `stateMutex` 内串行收敛，确保不残留半成品文件，也不会误删已提交成品。

---

## 3. 媒体提取与 DSP 管线

1. **输入适配（`MediaInputHelper`）**：完全基于 `ContentResolver` 文件描述符读取，兼容 Android 12+ Photo Picker / FUSE 虚拟描述符与不可寻址管道流（自动流式缓冲至私有临时文件并检查剩余空间，支持中途取消）。
2. **M4A 零重编码直封与毫秒秒裁（`M4aExtractorPipeline`）**：当源音轨为兼容 AAC 且未开启 PCM 级增益/淡入淡出/强制单声道转换时，直接通过 `MediaExtractor` + `MediaMuxer` 拷贝压缩帧（支持裁剪区间毫秒级直封秒裁与负时间戳预热帧校正）；不兼容源轨自动平滑回退至 AAC-LC 转码。
3. **统一流式解码与信号处理（`MediaCodecPcmDecoder` + `PcmConverter` + `PcmAudioProcessor`）**：
   - 支持 `8-bit`、`16-bit`、`24-bit packed`、`32-bit` 与 `IEEE Float` 五种解码器输出位深。
   - 支持 `3..8` 多声道（含 5.1 / 7.1 环绕声）按 ITU-R BS.775 系数防削波下混至立体声，以及二阶 Butterworth 抗混叠重采样（`4 ~ 192 kHz`）。
   - 支持 `+6 dB` 柔限幅增强、流式包络自适应 `-1.0 dBFS` 智能峰值标准化及余弦平滑首尾淡入淡出。
   - 全链路采用预分配定长缓冲（`32 ~ 64 KB`），长视频提取内存占用恒定有界。
4. **跨设备编解码兜底（`CodecSupport`）**：硬件编解码器拒绝特殊参数时，自动回退 AOSP 软件编解码器（`c2.android.*` / `OMX.google.*`），并内置 15 秒 `StallGuard` 防死锁看门狗。
