# 测试计划与门禁说明（Test Plan）

## 1. 自动化构建门禁

每次构建与打包均自动执行以下校验：

1. **双语资源与源码门禁（`validateLocaleCatalog`）**：
   - 绑定在 `mergeDebugAssets` 与 `mergeReleaseAssets` 之前自动运行（见 `LocaleCatalogTest.kt`）。
   - 强制校验 `values/strings.xml` 与 `values-zh/strings.xml` 键集合 100% 一致、无空白翻译、无中英混杂，并静态扫描 `src/main/java` 禁止在 Kotlin 代码中硬编码中文文案、禁止硬编码 `Text("...")` 字面量、禁止绕过 `AppI18n.s(...)`。
2. **零敏感权限门禁（`scripts/build_android.ps1` / `.sh`）**：
   - 静态扫描 `AndroidManifest.xml`，确保未声明 `INTERNET`、`MANAGE_EXTERNAL_STORAGE`、`READ_EXTERNAL_STORAGE` 或 `READ_MEDIA_*`。
3. **JVM 单元测试（`testDebugUnitTest`）**：
   - 覆盖默认格式与 DataStore 持久化、单任务并发锁与格式快照锁定、取消/完成竞态清理、PCM 位深转换、多声道下混与重采样、淡入淡出与智能峰值归一化、输出文件命名安全、历史记录双备份自愈及版本连击检测器。

---

## 2. 真机集成与媒体管线测试

测试样本位于 `app/src/androidTest/assets/`（可通过 `.\scripts\generate_test_samples.ps1` 调用 `ffmpeg` 一键重新生成），覆盖：

- **媒体管线（`MediaExtractionInstrumentedTest`）**：
  - M4A 兼容 AAC 直接封装逐帧校验与裁剪秒裁、WebM/MKV 非 AAC 转码、MP3 单声道 `96 kbps` / 立体声 `192 kbps` 完整解码与左右声道频率分离校验、WAV/FLAC/OGG 编码解码校验。
  - 5.1 环绕声下混、96 kHz 高解析重采样、0.35s 极短音轨尾部冲刷、非零起点 PTS、多音轨选择、静音轨、无音轨、CENC 加密轨道与损坏文件容错、30s 视频有界内存校验。
- **界面与生命周期（`MainActivityUiInstrumentedTest`）**：
  - 相册与文件选择器 × 五种输出格式选中即提矩阵、照片选择器不可用自动降级、取消选取不建任务。
  - 系统分享冷启动与温启动格式一致性、屏幕旋转与后台切回不重复启动任务、失败卡片 `×` 一键关闭、实时中英文无闪屏切换（含底部抽屉与弹窗）、深色模式与 `1.35x` 大字号无障碍校验。

### 执行命令

```powershell
# 1. 运行全量离线质量门禁（JVM 单测 + 双语门禁 + Lint + Debug & 已签名 Release 打包验签）
.\scripts\quality_gate.ps1

# 2. 连接 Android 8.0+ 真机执行仪器化集成测试
.\gradlew.bat connectedDebugAndroidTest --offline
```
