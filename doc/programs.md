# 绵羊课堂 (SheepClass) 开发进度日志

> 目标：仅依靠普通安卓手机自带麦克风，在教室后排（10~15 米远场、高混响环境）实现高实时性、高准确率的课堂语音转写与异步精修。

## 总体阶段规划

| 阶段 | 模块 | 状态 | 核心交付 |
| --- | --- | --- | --- |
| 阶段 0 | 工程骨架与构建配置 | ✅ 已完成 | Gradle 8.8 + AGP 8.6.1 + Compose BOM + Room 2.7.0 + DataStore + Silero VAD 2.0.6 + Manifest/资源 |
| 阶段 1 | 本地持久化层 (`data/`) | ✅ 已完成 | DataStore 配置仓库、Room 实体/DAO/数据库、Markdown 导出 |
| 阶段 2 | 远场音频与端侧 DSP/VAD (`audio/`) | ✅ 已完成 | `AudioCaptureEngine`、`FarFieldDspProcessor`、`VadGatekeeper`、`RecordingForegroundService` |
| 阶段 3 | 火山引擎 V3 ASR 客户端 (`asr/`) | ✅ 已完成 | `VolcModels`、`VolcBinaryProtocol`、`UtteranceTracker`、`VolcAsrClient` |
| 阶段 4 | 本地热词与 LLM 精修 (`llm/`) | ✅ 已完成 | `HotwordExtractor`、`TranscriptRefiner` |
| 阶段 5 | 编排中心与 Compose UI (`ui/`) | ✅ 已完成 | `ClassroomSessionController`、课堂主页、历史课堂页、详情页、设置页 |
| 阶段 6 | 单元测试与构建验证 | ✅ 已完成 | 19 项单测全部 PASS、Debug APK 构建成功、红线静态审计通过 |

---

## 各模块完成清单与验证结果

### 阶段 0：工程骨架与资源
- [x] `settings.gradle.kts` 配置 Google / MavenCentral / JitPack (`https://jitpack.io`)
- [x] `build.gradle.kts` & `app/build.gradle.kts` (`minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`)
- [x] Gradle Wrapper (`8.8`) 初始化
- [x] `app/src/main/AndroidManifest.xml`：声明 `RECORD_AUDIO`、`INTERNET`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MICROPHONE`、`POST_NOTIFICATIONS`、`WAKE_LOCK`，注册 `RecordingForegroundService` (`foregroundServiceType="microphone"`)

### 阶段 1：本地持久化层 (`data/`)
- [x] `data/prefs/AppSettings.kt` & `SettingsRepository.kt`：DataStore 持久化火山 ASR 单/双 Key、端点、Resource-Id、`enable_nonstream`、DSP 最大增益/底噪门限/VAD 开关及 LLM 参数（无任何硬编码 Key）
- [x] `data/db/ClassroomEntities.kt`、`ClassroomDao.kt`、`SheepClassDatabase.kt`：Room 2.7.0 + KSP 建表，支持外键级联删除、全文检索
- [x] `data/ClassroomRepository.kt`：课堂与字幕管理、热词编解码、`exportSessionToMarkdown` 导出

### 阶段 2：远场音频采集与端侧 DSP/VAD (`audio/`)
- [x] `audio/PcmUtils.kt`：`16kHz / MONO / PCM 16-bit / 512 short (32ms)` 常量与 `PcmPacketAccumulator`（每 4 帧 128ms 打包，人声结束即刻 flush）
- [x] `audio/AudioCaptureEngine.kt`：强制使用 `AudioRecord` + `MediaRecorder.AudioSource.VOICE_COMMUNICATION`，挂载 `NoiseSuppressor` 与 `AutomaticGainControl`（含 `isAvailable()` 与异常防护）
- [x] `audio/FarFieldDspProcessor.kt`：80Hz 一阶高通滤波 + 底噪门限保护自适应 RMS 动态增益（`targetRms=3500`、帧内线性插值防咔哒）+ 软限幅（Soft Limiter）+ `StateFlow<Float>` 实时电平
- [x] `audio/VadGatekeeper.kt`：`SileroSpeechDetector` (`SAMPLE_RATE_16K`, `FRAME_SIZE_512`, `Mode.NORMAL`, `silenceDurationMs=1200`, `speechDurationMs=150`) + 10 帧 (320ms) 环形预缓冲
- [x] `audio/RecordingForegroundService.kt`：麦克风前台服务 + `PARTIAL_WAKE_LOCK` + 通知栏暂停/结束动作

### 阶段 3：火山引擎 V3 大模型双向流式 ASR (`asr/`)
- [x] `asr/VolcModels.kt`：Full Client Request JSON（`enable_itn`/`enable_punc`/`enable_ddc`/`show_utterances` 全开启，`corpus.context` 去重前 100 词热词序列化）
- [x] `asr/VolcBinaryProtocol.kt`：4 字节 Header (`0x11`, `0x10`/`0x20`/`0x22`, `0x11`/`0x01`, `0x00`) + BE4 长度 + Gzip 封包；`Server Full Response (0x09)` 与 `Server Error (0x0F)` 解包
- [x] `asr/UtteranceTracker.kt`：草稿态 (`definite=false`) 与定稿态 (`definite=true`) 双态字幕同步，支持重连 Epoch 隔离与尾包兜底
- [x] `asr/VolcAsrClient.kt`：单 Key (`X-Api-Key`) / 双 Key (`X-Api-App-Key` + `X-Api-Access-Key`) 切换、单线程串行发送调度、断线自动指数退避重连与 5 秒 (160,000 字节) 离线音频缓存队列

### 阶段 4：本地热词提取与 LLM 异步精修 (`llm/`)
- [x] `llm/HotwordExtractor.kt`：本地 2~6 字中文专业词组提取、停用词与边界虚词剔除、最大子串去冗余、100 词上限
- [x] `llm/TranscriptRefiner.kt`：OpenAI Chat Completions 兼容接口、500 字大纲截断 + 前 1 句上下文 + 每 3 句一批严格 JSON 校对

### 阶段 5：编排中心与 Compose UI (`ui/`)
- [x] `ClassroomSessionController.kt` & `SheepClassApplication.kt`：端到端串联全管线（后台线程运行，主线程零阻塞）
- [x] `ui/classroom/`：极简课堂主页（标题编辑、连接状态灯、智能上滑暂停自动滚动与「回到底部」、点句查看「ASR 原文 vs 精修文本」/标星/复制、实时波形条、大纲/热词 `.txt` 导入面板）
- [x] `ui/history/`：历史课堂列表（时间倒序、全文检索、Markdown 导出/分享、删除确认）与详情页
- [x] `ui/settings/`：完整火山 ASR、远场 DSP/VAD 与 LLM 精修设置页

### 阶段 6：验证结果（✅ 全部通过）
- [x] `./gradlew testDebugUnitTest`：**19 / 19 全部通过（0 failures, 0 errors）**
  - `FarFieldDspProcessorTest` (4 tests PASS)
  - `VadGatekeeperTest` (2 tests PASS)
  - `VolcBinaryProtocolTest` (4 tests PASS)
  - `UtteranceTrackerTest` (2 tests PASS)
  - `VolcAsrClientTest` (3 tests PASS)
  - `HotwordExtractorTest` (2 tests PASS)
  - `TranscriptRefinerTest` (2 tests PASS)
- [x] `./gradlew assembleDebug`：**BUILD SUCCESSFUL**，产物 `app/build/outputs/apk/debug/app-debug.apk`（78 MB，已内置 `assets/silero_vad.onnx` 与 `libonnxruntime.so`）
- [x] 红线静态审计：`rg -n "VOICE_RECOGNITION|MediaRecorder\(" app/src/main` 无违规匹配，无硬编码 API Key，无主线程阻塞，无生产 Mock 数据

---

### 交接与仓库状态（2026-12-07）
- [x] 新增项目说明 [README.md](../README.md) 与本地 Agent 交接手册 [HANDOFF.md](HANDOFF.md)
- [x] 待本地 Agent 优先接续：真机 `VOICE_COMMUNICATION` 远场标定、真实火山 ASR / 方舟 LLM 端到端联调及长静默保活策略实测

