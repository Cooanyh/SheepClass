# 绵羊课堂 (SheepClass) — 本地 Agent 开发交接文档

> **交接日期**：2026-12-07  
> **当前仓库**：`https://github.com/Cooanyh/SheepClass.git`（分支 `main`）  
> **当前状态**：MVP 全模块核心代码、UI、单元测试与 Debug APK 构建均已完成并通过验证，尚未进行真机麦克风与真实线上火山引擎/方舟 API 端到端实测。本文件为后续接手的本地 Agent 提供完整上下文、验证基线与联调指南。

---

## 一、 核心开发红线（接续开发必须严守）

1. **采集源限制**：严禁实例化 `MediaRecorder` 或使用 `AudioSource.VOICE_RECOGNITION`；音频采集必须仅通过 `AudioRecord` + `MediaRecorder.AudioSource.VOICE_COMMUNICATION` 完成。
2. **禁止生产 Mock**：严禁在 `app/src/main` 中写入假数据跳过真实音频采集、端侧 DSP、Silero VAD 或火山 V3 二进制协议封包/解包。
3. **禁止硬编码密钥**：任何火山 ASR Key / AppID / Access Token / LLM API Key 严禁写死在代码或资源中，全部默认空字符串并由设置页写入 Preferences DataStore。
4. **线程安全与零主线程阻塞**：音频读取、DSP、Silero ONNX 推理、Room/DataStore 读写及网络 I/O 禁止在主线程运行。

---

## 二、 端到端数据流与线程模型

```text
AudioCaptureEngine (专用音频线程 THREAD_PRIORITY_URGENT_AUDIO)
  └─ AudioRecord(VOICE_COMMUNICATION, 16kHz, MONO, PCM_16BIT, 512 shorts = 32ms)
  └─ 自动挂载 NoiseSuppressor + AutomaticGainControl
        │ trySend(frame)
        ▼
frameChannel (Channel capacity=256) ──▶ frameDispatcher (Dispatchers.Default.limitedParallelism(1))
  ├─ FarFieldDspProcessor.processFrame()
  │    ├─ 80Hz 一阶高通滤波 (跨帧保存状态)
  │    ├─ 底噪门限保护 (rms < noiseGateRms 时保持 1.0x) + 自适应 RMS 增益 (targetRms=3500)
  │    ├─ 帧内线性插值增益 + Soft Limiter (T=26000, L=32000)
  │    └─ 更新 audioLevelFlow: StateFlow<Float>
  ├─ VadGatekeeper.processFrame()
  │    ├─ SileroSpeechDetector (Mode.NORMAL, silenceDurationMs=1200, speechDurationMs=150)
  │    └─ 10 帧 (320ms) 环形预缓冲；触发人声时先按序吐出预缓冲帧，再送当前帧
  └─ PcmPacketAccumulator (4 帧 = 128ms = 4096 bytes; speechJustEnded 时立即 flush)
        │
        ▼
VolcAsrClient (sendDispatcher = Dispatchers.IO.limitedParallelism(1))
  ├─ OkHttp WebSocket 建连（单 Key / 双 Key Header + 随机 UUID X-Api-Connect-Id）
  ├─ onOpen 立即发送 Full Client Request (0x11 0x10 0x11 0x00 + BE4 + Gzip JSON)
  │    └─ 含 request.corpus.context (去重后前 100 个热词)
  ├─ 断线时自动将 PCM 暂存 AudioPendingBuffer (上限 5s = 160,000 bytes) 并指数退避重连
  └─ 收到二进制帧 (0x09 FullResponse / 0x0F ServerError)
        │
        ▼
UtteranceTracker ──▶ ClassroomSessionController (ioScope: Dispatchers.IO)
  ├─ definite == false -> 更新 runtimeState.draftText（UI 灰色斜体实时跳动）
  ├─ definite == true  -> 落库 Room (TranscriptSegmentEntity) 并在 UI 转黑字定稿
  └─ 每累计 3 句定稿（及结束课堂尾批）-> 后台协程调用 TranscriptRefiner (OpenAI 兼容)
        └─ 携带 <=500 字大纲关键词 + 前 1 句上下文 + 当前 3 句 -> 无感回写 refinedText
```

---

## 三、 关键代码索引

| 模块 | 文件路径 | 核心职责 |
| --- | --- | --- |
| **应用与编排** | `app/src/main/java/com/sheepclass/app/SheepClassApplication.kt` | `AppContainer` 组装 OkHttpClient、DataStore、Room、Refiner、Controller |
| | `app/src/main/java/com/sheepclass/app/ClassroomSessionController.kt` | 串联采集、DSP、VAD、ASR、Room 落库与每 3 句一批 LLM 精修 |
| **音频层 (`audio/`)** | `app/src/main/java/com/sheepclass/app/audio/PcmUtils.kt` | 16kHz/512 采样常量、LE 转换、`PcmPacketAccumulator` |
| | `app/src/main/java/com/sheepclass/app/audio/AudioCaptureEngine.kt` | `AudioRecord(VOICE_COMMUNICATION)` 512-short 采集与 NS/AGC 启用 |
| | `app/src/main/java/com/sheepclass/app/audio/FarFieldDspProcessor.kt` | 80Hz HPF、底噪门限自适应 RMS 增益、软限幅、实时电平流 |
| | `app/src/main/java/com/sheepclass/app/audio/VadGatekeeper.kt` | `SileroSpeechDetector` + `10` 帧 (320ms) 环形预缓冲门控 |
| | `app/src/main/java/com/sheepclass/app/audio/RecordingForegroundService.kt` | `microphone` 前台保活、`PARTIAL_WAKE_LOCK`、通知栏暂停/结束控制 |
| **ASR 层 (`asr/`)** | `app/src/main/java/com/sheepclass/app/asr/VolcModels.kt` | Full Client Request 与 `corpus.context` 模型及序列化 |
| | `app/src/main/java/com/sheepclass/app/asr/VolcBinaryProtocol.kt` | 4 字节 Header + BE4 + Gzip 封包及服务端 `0x09`/`0x0F` 解包 |
| | `app/src/main/java/com/sheepclass/app/asr/UtteranceTracker.kt` | 累积快照去重、草稿/定稿分离、重连 Epoch 隔离与尾包兜底 |
| | `app/src/main/java/com/sheepclass/app/asr/VolcAsrClient.kt` | OkHttp WebSocket 双向流、鉴权 Header、串行发包、断线重连与 5s 缓冲 |
| **LLM 与热词 (`llm/`)** | `app/src/main/java/com/sheepclass/app/llm/HotwordExtractor.kt` | 本地 2~6 字中文专业词提取、停用词/边界虚词剔除、子串去冗余 |
| | `app/src/main/java/com/sheepclass/app/llm/TranscriptRefiner.kt` | OpenAI `/chat/completions` 校对客户端（500 字截断、JSON 数组校验） |
| **数据层 (`data/`)** | `app/src/main/java/com/sheepclass/app/data/prefs/AppSettings.kt` | ASR / DSP / VAD / LLM 默认值定义（密钥均为空） |
| | `app/src/main/java/com/sheepclass/app/data/prefs/SettingsRepository.kt` | Preferences DataStore 异步读写 |
| | `app/src/main/java/com/sheepclass/app/data/db/ClassroomEntities.kt` | `ClassroomSessionEntity`、`TranscriptSegmentEntity`、`SessionSummaryRow` |
| | `app/src/main/java/com/sheepclass/app/data/db/ClassroomDao.kt` | 会话/字幕查询、全文模糊检索、精修与星标更新 |
| | `app/src/main/java/com/sheepclass/app/data/db/SheepClassDatabase.kt` | Room 2.7.0 单例数据库 |
| | `app/src/main/java/com/sheepclass/app/data/ClassroomRepository.kt` | 仓储封装与 Markdown 导出逻辑 |
| **UI 层 (`ui/`)** | `app/src/main/java/com/sheepclass/app/ui/classroom/ClassroomScreen.kt` | 课堂主页（状态灯、智能暂停滚动字幕流、波形条、权限申请） |
| | `app/src/main/java/com/sheepclass/app/ui/classroom/HotwordContextSheet.kt` | 粘贴大纲、SAF 导入 `.txt`、提取与增删热词芯片 |
| | `app/src/main/java/com/sheepclass/app/ui/classroom/RefinementDiffDialog.kt` | 点击字幕查看「ASR 原始文本 vs LLM 精修文本」、标星、复制 |
| | `app/src/main/java/com/sheepclass/app/ui/classroom/AudioLevelWaveformBar.kt` | 实时音频电平波形与 VAD/NS/AGC 状态指示 |
| | `app/src/main/java/com/sheepclass/app/ui/history/HistoryScreen.kt` | 历史课堂倒序列表、全文检索、导出/分享 Markdown、删除确认 |
| | `app/src/main/java/com/sheepclass/app/ui/history/SessionDetailScreen.kt` | 课堂回放详情、仅重点筛选、课内搜索、原文对比 |
| | `app/src/main/java/com/sheepclass/app/ui/settings/SettingsScreen.kt` | ASR 单/双 Key、端点、Resource-Id、DSP 滑块、VAD 与 LLM 完整设置 |
| | `app/src/main/java/com/sheepclass/app/ui/SheepClassApp.kt` | Compose Navigation 路由管理 |

---

## 四、 环境要求与构建验证基线

### 1. 工具链版本
- **Gradle**：`8.8`（已内置 `./gradlew`）
- **AGP**：`8.6.1`，**Kotlin**：`2.0.21`（含 Compose Compiler & Serialization 插件），**KSP**：`2.0.21-1.0.27`
- **JDK**：Java 17+（当前验证环境为 OpenJDK 21，`compileOptions` / `jvmTarget` 为 `17`）
- **Android SDK**：`compileSdk = 35`，`targetSdk = 35`，`minSdk = 26`

### 2. 已验证通过命令（2026-12-07）
```bash
# 1. 单元测试（7 个测试类，共 19 个测试用例，全部 PASS）
./gradlew testDebugUnitTest --console=plain

# 2. 构建 Debug APK（BUILD SUCCESSFUL，产物约 78MB，包含 assets/silero_vad.onnx 与各 ABI libonnxruntime.so）
./gradlew assembleDebug --console=plain

# 3. 红线静态审计（确认无违规输出）
rg -n "VOICE_RECOGNITION|MediaRecorder\(" app/src/main
```

> **提示**：克隆仓库后在本地首次编译会下载 Maven / Google / JitPack (`silero:2.0.6` + `onnxruntime-android:1.16.3`) 依赖；若在国内网络环境下 JitPack 速度较慢，可确保终端代理配置正确或使用镜像。

---

## 五、 本地 Agent 接手后的优先工作清单

由于云端环境无真机麦克风且未填入用户私有 API Key，以下事项需由本地 Agent 结合真机（`adb`）与真实凭据优先验证与打磨：

### P0：真机端到端联调与排障（最高优先级）
1. **真实火山 ASR WebSocket 握手与协议实测**：
   - 在设置页填入真实 `X-Api-Key`（或双 Key `AppID + Access Token`）并测试 `wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async`。
   - 检查 `VolcAsrClient.kt` 的握手响应头：建议在 `onOpen` / `onFailure` 中捕获并展示服务端返回的 `X-Tt-Logid`（方便工单排查）。
   - 注意确认所购语音控制台账号对应的节点鉴权头格式：当前实现按规范在请求头携带 `X-Api-Connect-Id`；若后续对接 BytePlus 国际节点，可在 `VolcAsrClient` 中根据 URL 判断补充 `X-Api-Request-Id`。
   - 若服务端在 `bigmodel`（非 `_async`）或特定 Resource-Id 下不支持 `enable_nonstream`，目前代码已仅在 URL 包含 `bigmodel_async` 时序列化 `enable_nonstream`（`VolcRequestFactory`），真机需实际验证返回帧是否符合预期。
2. **Silero VAD 长静默与 WebSocket 空闲超时交互**：
   - 现状：教室无人说话时，`VadGatekeeper` 会停止向 `VolcAsrClient` 发送音频包（直到触发人声才吐出 320ms 预缓冲）。
   - 风险点：如果老师板书或教室连续静默超过火山 ASR 服务端的无音频超时（通常 30~60 秒），服务端可能会主动关闭 WebSocket，进而触发 `VolcAsrClient` 的断线重连循环与提示条闪烁。
   - 建议本地优化方案：测试真实服务端空闲超时时间；若出现静默断连频繁提示，可在静默持续超过阈值后主动发送极低频静音帧保活，或在静默态主动断开并等 `VadGatekeeper` 触发人声时瞬间静默重连（`AudioPendingBuffer` 已能缓存 5 秒前置音频），避免弹出报错横幅打扰课堂。
3. **10~15 米真机教室远场声学调优**：
   - 使用小米 / 华为 / OPPO / vivo / Pixel 等真机在教室后排测试 `VOICE_COMMUNICATION` 下的系统 `NoiseSuppressor` / `AutomaticGainControl` 实际开启状态（UI 波形条下方会实时显示 `硬件 NS · 硬件 AGC`）。
   - 部分手机机型在 `VOICE_COMMUNICATION` 下可能触发听筒模式或过度回声消除，如实测存在音量异常衰减或失真，可对比不同机型的 `dspNoiseGateRms`（默认 `50`）与 `dspMaxGain`（默认 `6.0x`）默认值，并考虑在设置页增加「音频源调试诊断信息（实时 RMS / 当前增益倍数 / NS&AGC 状态）」辅助调参。
4. **LLM 后台精修真机实测**：
   - 使用火山方舟真实 Endpoint / API Key 验证 `TranscriptRefiner` 请求与返回（特别是某些模型开启思考模式或返回非标准数组时的兼容处理）。

### P1：体验增强与功能完善
1. **词级 Diff 高亮与手动编辑**：在 [`SegmentDetailDialog`](../app/src/main/java/com/sheepclass/app/ui/classroom/RefinementDiffDialog.kt) 中对「ASR 原文 vs 精修文本」做差异词高亮，并允许用户手动微调单句错字后回写 Room。
2. **断点续录（Resume Historical Session）**：目前用户点击「结束课堂」后 `isEnded = true`，主界面再点开始会新建课堂；可考虑在历史详情页增加「继续在这节课后追加录音」入口。
3. **息屏与国产 ROM 后台保活引导**：检测电池优化白名单（`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`）提示，确保 MIUI / ColorOS / HarmonyOS 下长时（90 分钟）不杀进程。

### P2：工程优化
1. **Release 包体积裁剪**：当前 Debug APK 因包含 `arm64-v8a` / `armeabi-v7a` / `x86` / `x86_64` 全量 ONNX Runtime 原生库达到 78MB；后续可在 `app/build.gradle.kts` 的 `release` / `ndk.abiFilters` 或 `splits` 中按 `arm64-v8a` 分包以大幅瘦身。
2. **文档进度同步**：每次开发新功能或完成真机问题修复后，请同步更新 [`doc/programs.md`](programs.md) 并跑通 `./gradlew testDebugUnitTest assembleDebug`。
