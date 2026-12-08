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
- [x] 真机远场灵敏度与实时性调优（2026-12-07）：
  - `FarFieldDspProcessor`：最大增益上限提升至 `20.0x`（默认 `10.0x`）、底噪门限默认降至 `15.0` 并改为软门限过渡、加速增益拉起（`GAIN_RELEASE_ALPHA = 0.35`），新增 `DspMetrics` 实时诊断流
  - `AudioCaptureEngine` & `SettingsScreen`：新增「硬件通话降噪 (NS)」开关（默认关闭，避免部分机型将远场轻声误当作背景噪音消除，仍严格使用 `VOICE_COMMUNICATION`）
  - `VadGatekeeper` & `PcmPacketAccumulator`：Silero 触发/判停缩短至 `32ms / 450ms`、新增 `180.0` RMS 能量兜底唤醒与 `320ms` 拖尾保持、发包周期缩至 `32ms`（单帧直推），并新增 10 秒静默静音保活帧防止服务端空闲断开
  - `FarFieldDspProcessor`：新增 `speechClarityBoost` 高频预加重（`0.32` 系数 / `1.38` 归一化），提亮远场清辅音与平翘舌清晰度
  - `VolcRequestFactory` & `VolcAsrClient`：`bigmodel_async` 下注入 `end_window_size = 550`、`force_to_speech_time = 1000` 与 `vad_segment_duration = 5000`，重连首轮退避缩至 `300ms` 并记录 `X-Tt-Logid`
  - `UtteranceTracker` & `ClassroomRepository`：从数组下标去重重构为按 `start_time` 区间追踪，支持二遍重打分/补充语句原地更新 Room 字幕而不吞句、不重复，且免疫服务端滑动窗口下标重置
  - `FarFieldDspProcessor`：调整 `GAIN_ATTACK_ALPHA = 0.35` / `GAIN_RELEASE_ALPHA = 0.40`，在多人声/近处插话结束后更快恢复远处讲话人增益
  - `TranscriptRefiner` & `ClassroomSessionController`：精修批次缩至 2 句且停顿 8 秒自动 flush、`temperature = 0.0`、`max_tokens = 512`
  - `SettingsScreen`：新增「极速高敏（推荐）」与「教室省流均衡」一键预设及「远场辅音清晰度增强」开关
  - `AudioLevelWaveformBar`：录音时实时展示 `输入 RMS` 与当前 `增益倍数` 辅助真机调参
- [x] V2.0 课堂 AI 副驾驶与视觉设计全面升级（2026-12-07）：
  - **Room 无损升级 (v1 -> v2)**：`ClassroomSessionEntity` 新增 `polishedFullText` / `classReportMarkdown` / `mindMapJson`；新增 `TeacherQuestionEntity` 与 `SessionChatMessageEntity`，配备 `MIGRATION_1_2`
  - **自动识别老师提问与秒答救场**：`ClassroomAiAssistant.looksLikeTeacherQuestion` 毫秒级预筛 + LLM 判别与双层回答，课堂顶部 `TeacherQuestionBanner` 弹出「一句话秒答 + 详细要点」
  - **课后整理中心**：结束课堂自动/一键生成「整理全文」、「课堂汇报」、Compose `Canvas` 原生可缩放交互式「思维导图」(`MindMapSection`) 及持久化「课堂 AI 助教问答」
  - **视觉与设置页重构**：升级高质感双主题配色与 `SheepDesignComponents` 公共组件库；`SettingsScreen` 重构为大白话分层结构（状态总览胶囊 + 2 个核心密钥 + 2 张场景模式卡 + 折叠高级参数抽屉）
- [x] Phase 2 走神速览、快捷打标与暖羊毛视觉/图标升级（2026-12-07）：
  - **全新 App 图标与暖羊毛纸感主题**：接入 `sheepclass-android-icons.zip` 全套 Adaptive Icon 与单色通知图标，重构为「暖羊毛奶油纸感 (`#FAF5EF`) + 鼠尾草绿」与「深夜暖炭书房」配色
  - **走神速览（刚讲了啥）**：`ClassroomAiAssistant.summarizeRecentCatchup` 提炼最近 12 句 3 条要点，顶部弹出 `CatchupSummaryBanner`
  - **单手快捷打标与 Room v3 无损迁移 (`MIGRATION_2_3`)**：`TranscriptSegmentEntity` 新增 `tag` 字段，支持课中一键标记 `🔥 考点` / `📝 作业` / `❓ 没听懂`，课后支持按标签筛选并一键让 AI 助教细讲未听懂内容
- [x] Warm Editorial Studio 设计语言与底部悬浮 Dock 架构重构（2026-12-07）：
  - **组件库与排版语言升级**：扩展 `SheepDesignComponents`（`SheepTopHeader`、`SheepIconPill`、`SheepSegmentedControl`、`SheepFloatingDock`、`SheepTagBadge`、`SheepEmptyHero`），课堂字幕流采用去框化时间轴编辑部排版
  - **四维悬浮 Dock 导航 + 全部老师提问中心 (`LiveQaScreen`)**：彻底解决只能看最近 1 条提问的局限，完整保留本课全部老师提问与回答并支持课中随时问 AI；离屏录音时顶部显示迷你录音条一键返回
- [x] 主题色系重塑与系统深浅色自适应（2026-12-07）：
  - 全面升级为通透高质感的 **「晴空蓝 / 极简黑白 / 星夜紫 / 清雅青」** 4 套双态配色（浅色 `#F5F6F8` 云白 + 深色 `#09090B` 纯曜石黑）
  - 新增 `ThemeMode`（跟随系统 / 浅色 / 深色，默认跟随系统）与 `MainActivity` 动态状态栏/导航栏图标适配，设置页支持点击即刻实时换肤
- [x] Phase 3 旗舰打磨（2026-12-08）：
  - **迷你 UI 预览主题卡 & 全局颜色水墨渐变**：`Theme.kt` 使用 `animateColorAsState` 实现主题色平滑渐变；`SettingsScreen` 用 2×2 迷你预览卡替代色球，并新增「长时上课后台保活」电池优化白名单检测与跳转
  - **全局动效与触觉反馈**：`AnimatedContent` 页面切换、Dock 弹簧缩放与轻震反馈、`PulsingStatusDot` 呼吸光晕、字幕流 `animateItem()` 入场动画
  - **3D 翻转复习闪卡 & 断点续录**：Room 无损升级至 **v4 (`MIGRATION_3_4`)** 持久化闪卡，`FlashcardsTab` 实现 `rotationY` 3D 翻转自测；历史详情页新增「续录」入口可将历史课堂恢复为当前活跃会话继续追加录音
- [x] 多模型 AI 助教快捷切换与主界面视觉精修（2026-12-08）：
  - **动态模型读取与连通性测试 (`LlmModelClient` + `LlmProviderCatalog`)**：彻底移除硬编码过时模型列表，内置 DeepSeek、火山方舟、通义千问、Kimi、智谱清言、硅基流动、OpenAI 及自定义兼容接口，支持输入 API Key 后实时调用 `GET /models` 读取模型并缓存、调用 `POST /chat/completions` 一键测试连通性与延迟
  - **全场景一键模型切换 (`ModelSwitcherSheet` + `SheepModelBadgePill`)**：主界面顶栏、实时问答页、课堂详情页及设置页均可 1 秒弹出面板切换模型；胶囊采用智能去重 + 保头保尾中间省略显示
  - **视觉与动效精修**：`SheepSegmentedControl` 升级为选中滑块左右平移动画；`SheepSurfaceCard` 显式约束 `contentColor` 修复深色模式「走神速览」等半透明卡片文字发黑问题；设置页重构为极简一级目录 + 统一固定高度 (`0.76f`) 二级抽屉弹窗（零功能丢失）；默认主题调整为 **「极简黑白 (`MONO_INK`)」**，统一全卡片 `bouncyClick` 无水波纹按压反馈，修复 `MindMapCanvas` 深色模式根节点白底白字对比度问题（39/39 单测 PASS）
- [x] 花费金额计算与独立费用详情页（2026-12-08）：
  - **Room 无损升级 (v4 -> v5, `MIGRATION_4_5`)**：新增 `UsageCostRecordEntity` 持久化每次 ASR 收音时长与 LLM 真实 `usage`（或字符估算）Token 消耗及人民币费用
  - **计费引擎与采集器 (`CostPricingCalculator` + `UsageCostTracker`)**：支持在 `TranscriptRefiner`、`ClassroomAiAssistant`（精修、提问雷达、走神速览、课后整理、闪卡、AI 问答）与 `ClassroomSessionController`（ASR 时长）全链路异步自动记账
  - **独立费用详情页 (`CostDetailsScreen` + `CostViewModel`)**：支持按今日/本周/本月/全部查看总花费、转写时长、输入/输出 Token、按模块进度条分布、按模型分布与明细记录，并支持自定义或 **联网自动获取当前模型公开单价 (`OnlinePricingClient`)**（实时拉取 OpenRouter 价目与 USD→CNY 汇率）
- [x] 应用内更新模块 (`AppUpdateManager` + `StartupAppUpdateDialog` + 设置页更新抽屉)（2026-12-08）：
  - 全面对齐 `study-helper` 的 **OSS (`static.coren.xin`) + `stackbricks_manifest.json` (v4)** 更新通道，支持防缓存时间戳请求、强制 SHA-256 / 包名 / `versionCode` 三重校验、流式进度条与 `FileProvider` 安全安装，并配套本地发版清单生成脚本 [generate-oss-manifest.ps1](../scripts/generate-oss-manifest.ps1)（45/45 单测 PASS）
- [x] 实测体验深度打磨（2026-12-08）：
  - **详情页智能横幅**：`SessionDetailScreen` 在课堂汇报/思维导图已生成时不再误显示“一键生成全套”，仅在缺漏整理全文时轻提示「补全全文」
  - **问 AI 输入法贴合修复**：`SheepClassApp` 在软键盘弹起时自动隐藏悬浮 Dock 并将 `offTabBottomPadding` 归零，消除键盘与输入框之间的大块空白
  - **零闪烁字幕与稳定数字仪表**：`ClassroomScreen` 移除导致重绘闪烁的 `animateItem()` 并分离新增与草稿滚动；`AudioLevelWaveformBar` 对 `dspMetrics` 增加 `300ms` 节流并启用 `tnum` 等宽数字与固定槽位防抽搐
  - **可折叠录音控制岛**：录音时保留「刚讲了啥 / 考点 / 作业 / 没听懂」快捷操作始终可见，底部波形支持一键/自动折叠为单行紧凑控制条，提问横幅出现时自动释放转写空间

