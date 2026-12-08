# 第三方开源组件与资源声明 (Third-Party Notices)

**绵羊课堂 (SheepClass)** 的实现受益于以下优秀的开源项目、端侧模型与标准组件。在此向所有上游作者与开源社区致谢，并保留其对应的版权与许可声明。

---

## 一、 核心框架与基础库

| 组件 / 项目 | 用途 | 项目主页 | 开源协议 |
| --- | --- | --- | --- |
| **AndroidX & Jetpack Compose (Material 3)** | UI 构建、Navigation、生命周期与响应式状态管理 | https://developer.android.com/jetpack/compose | Apache-2.0 |
| **AndroidX Room (`2.7.0`)** | 本地课堂会话、字幕、提问、闪卡与费用账本数据库 | https://developer.android.com/training/data-storage/room | Apache-2.0 |
| **AndroidX Preferences DataStore (`1.1.1`)** | 本机配置与用户密钥的安全异步存储 | https://developer.android.com/topic/libraries/architecture/datastore | Apache-2.0 |
| **Kotlin / Coroutines / Serialization** | 语言运行时、异步协程调度与 JSON 序列化 | https://github.com/JetBrains/kotlin | Apache-2.0 |
| **OkHttp (`4.12.0`)** | HTTP 请求与双向流式 WebSocket 通信 | https://github.com/square/okhttp | Apache-2.0 |

---

## 二、 端侧语音与 AI 推理资源

| 组件 / 模型 | 用途 | 项目主页 | 开源协议 |
| --- | --- | --- | --- |
| **android-vad (`silero:2.0.6`)** | Android 端侧实时语音活动检测封装 | https://github.com/gkonovalov/android-vad | MIT |
| **Silero VAD** | 端侧低延迟人声检测模型 (`silero_vad.onnx`) | https://github.com/snakers4/silero-vad | MIT |
| **Sherpa-ONNX (`2.0.3` AAR)** | 端侧离线语音识别推理引擎 | https://github.com/k2-fsa/sherpa-onnx | Apache-2.0 |
| **Microsoft ONNX Runtime** | 端侧神经网络推理运行时 (`libonnxruntime.so`) | https://github.com/microsoft/onnxruntime | MIT |
| **FunAudioLLM / SenseVoice** | 可选本地离线多语种语音识别模型（由用户在设置页按需下载） | https://github.com/FunAudioLLM/SenseVoice | 遵循原模型仓库开源许可（SenseVoice Model License） |

---

## 三、 单元测试工具

| 组件 / 项目 | 用途 | 项目主页 | 开源协议 |
| --- | --- | --- | --- |
| **JUnit 4 (`4.13.2`)** | JVM 单元测试框架 | https://github.com/junit-team/junit4 | EPL-1.0 |
| **kotlinx-coroutines-test** | 协程异步逻辑单元测试 | https://github.com/Kotlin/kotlinx.coroutines | Apache-2.0 |
| **OkHttp MockWebServer** | WebSocket / HTTP 协议本地回放测试 | https://github.com/square/okhttp | Apache-2.0 |

---

## 四、 外部服务与商标声明

- 应用内预设或兼容接入的云端服务（包括但不限于 **火山引擎 / 火山方舟、阿里云百炼、硅基流动、Groq、DeepSeek、Kimi、智谱清言、OpenAI、OpenRouter** 等）均属于各自版权方与服务商所有，**均由用户自行申请密钥并按需配置使用**。
- 本仓库不包含任何内置第三方商业服务的 API Key、Token 或账号凭据，也不代表与上述任何平台存在官方合作或背书关系。
