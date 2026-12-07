# 绵羊课堂 (SheepClass)

> 仅依靠普通安卓手机自带麦克风，面向教室后排（10~15 米远场、高混响环境）的 Android 原生实时课堂语音转写与异步精修助手。

## 核心特性

- **远场音频采集与端侧 DSP (`audio/`)**：
  - 强制采用 `AudioRecord` + `MediaRecorder.AudioSource.VOICE_COMMUNICATION`（`16kHz / MONO / PCM 16-bit / 512 short = 32ms`），自动检测启用系统硬件 `NoiseSuppressor` 与 `AutomaticGainControl`。
  - 纯 Kotlin 端侧信号增强（`FarFieldDspProcessor`）：80Hz 一阶高通滤波去空调/震动低频嗡鸣 + 静音底噪门限保护自适应 RMS 动态增益 + 帧内平滑插值 + 软限幅（Soft Limiter）。
  - 端侧 Silero VAD (`com.github.gkonovalov.android-vad:silero:2.0.6`, `Mode.NORMAL`, `silenceDurationMs=1200`, `speechDurationMs=150`) + `10` 帧（`320ms`）环形预缓冲，开口不吞字。
  - 麦克风前台保活服务（`foregroundServiceType="microphone"` + `PARTIAL_WAKE_LOCK`）。
- **火山引擎 V3 大模型双向流式 ASR (`asr/`)**：
  - 严格实现 V3 SAUC 二进制帧协议（4 字节 Header + BE4 长度 + Gzip 负载）与 `Server Full Response (0x09)` / `Server Error (0x0F)` 解包。
  - 支持新版单 Key（`X-Api-Key`）与旧版双 Key（`X-Api-App-Key` + `X-Api-Access-Key`）鉴权切换，默认开启 `enable_itn` / `enable_punc` / `enable_ddc` / `show_utterances` / `enable_nonstream`。
  - 草稿态（`definite=false`）与云端二遍定稿态（`definite=true`）双态字幕更新，支持断线指数退避重连及 `5` 秒（`160,000` 字节）离线音频缓存队列。
- **课前热词与 LLM 后台精修 (`llm/`)**：
  - 支持粘贴大纲/PPT 或导入 `.txt`，本地提取 2~6 字中文专业词组（上限 100 词）注入 `request.corpus.context`。
  - 每累计 3 句定稿自动后台调用 OpenAI 兼容 Chat Completions 接口，带 ≤500 字大纲关键词 + 前 1 句上下文克制校对错别字与专业术语，支持查看「ASR 原文 vs 精修文本」对比。
- **极简课堂 UI 与本地落库 (`data/`, `ui/`)**：
  - Material 3（亮色/暗色自适应）、实时音频电平波形条、智能暂停自动滚动与一键回到底部、重点星标、Room 历史课堂全文搜索与 Markdown 导出/分享。

## 目录结构

```text
app/src/main/java/com/sheepclass/app/
├── SheepClassApplication.kt        # AppContainer 依赖装配
├── MainActivity.kt                 # Compose 宿主与 edge-to-edge 入口
├── ClassroomSessionController.kt   # 全链路会话与音频/ASR/LLM 编排中心
├── audio/                          # AudioCaptureEngine, FarFieldDspProcessor, VadGatekeeper, RecordingForegroundService
├── asr/                            # VolcModels, VolcBinaryProtocol, UtteranceTracker, VolcAsrClient
├── llm/                            # HotwordExtractor, TranscriptRefiner
├── data/                           # AppSettings, SettingsRepository (DataStore), Room DB/DAO, ClassroomRepository
└── ui/                             # ClassroomScreen, HistoryScreen, SessionDetailScreen, SettingsScreen, theme/
```

## 快速构建与测试

```bash
# 运行全部 JVM 单元测试 (19 项)
./gradlew testDebugUnitTest --console=plain

# 构建 Debug APK (产物: app/build/outputs/apk/debug/app-debug.apk)
./gradlew assembleDebug --console=plain

# 安装到连接设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 文档导航

- **本地 Agent 接续开发交接手册**：[`doc/HANDOFF.md`](doc/HANDOFF.md)
- **模块开发进度日志**：[`doc/programs.md`](doc/programs.md)
