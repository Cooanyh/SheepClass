<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="108" height="108" alt="绵羊课堂图标" />

# 绵羊课堂 (SheepClass)

**只管抬头听课，整堂课绵羊替你记。**  
仅依靠普通安卓手机自带麦克风，面向大学阶梯教室后排（10~15 米远场、高混响环境）的 Android 原生实时课堂记录与 AI 伴学笔记助手。

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/License-GPLv3-blue?style=flat-square" alt="GPL-3.0" />
</p>

<p>
  <a href="https://static.coren.xin/sheepclass/index.html"><strong>官方网站</strong></a>
  ·
  <a href="https://static.coren.xin/software/update/sheepclass/SheepClass-1.0.0.apk"><strong>高速下载 APK</strong></a>
  ·
  <a href="https://github.com/Cooanyh/SheepClass/releases/latest"><strong>GitHub Releases</strong></a>
  ·
  <a href="THIRD_PARTY_NOTICES.md"><strong>第三方许可</strong></a>
</p>

</div>

---

## 使用指南

### 1. 安装与权限准备
1. 下载安装 APK（Android 8.0 及以上，建议优先使用 `arm64-v8a` 机型）。
2. 首次进入课堂主页时，按提示授予 **麦克风录音** 与 **通知** 权限（用于后台保活与实时进度通知）。
3. **长时上课防杀后台**：建议在设置页点击「长时上课后台保活」将本应用加入电池优化白名单；若希望切屏看讲义时接收静音答题提示，可一并开启 **悬浮窗权限**。

### 2. 首次配置（3 选 1 语音方案 + AI 助教）
打开右上角 **设置页**：
- **语音转写引擎（任选其一）**：
  - **免费云端（推荐）**：内置硅基流动 `TeleSpeechASR` / `SenseVoiceSmall` 预设，不占本地内存，填入免费 API Key 即可开录；
  - **纯本地离线模型**：在设置页一键下载 `SenseVoice` 离线模型，断网考场可用、零费用、录音数据不离开手机；
  - **高精度实时流式**：支持阿里云百炼 `qwen3-asr-flash-realtime`（逐字实时草稿 + 热词）与火山引擎 V3 双向流式。
- **AI 助教与精修模型**：
  - 支持 DeepSeek、火山方舟、通义千问、Kimi、智谱清言、硅基流动、OpenAI 及任意自定义兼容接口；
  - 填入 API Key 后点击即可自动拉取可用模型列表并一键测试连通性；支持将「课堂实时精修/提问雷达」与「课后深度复盘」拆分为快/慢双模型。

### 3. 课堂全流程使用
1. **课前（可选，3 秒）**：点击课堂页热词面板，粘贴本节课 PPT 大纲或导入 `.txt`，自动提取专业词汇注入识别上下文，大幅减少同音错别字。
2. **课中**：将手机平放桌面即可开始记录：
   - 字幕实时跳动显示并自动后台校对专业术语，点击任意一句可对比「ASR 原文 vs 精修文本」；
   - 走神了可点击 **「刚讲了啥」** 提炼前 3 分钟核心要点，或单手点击 **🔥 考点 / 📝 作业 / ❓ 没听懂** 快捷打标；
   - 老师突然口头提问或点名时，**提问雷达 2.0** 会自动弹出「一句话秒答 + 详细要点」；切屏看 PDF 时则通过 **悬浮胶囊** 静音提示。
3. **课后**：点击结束课堂后 10 秒内自动或一键生成 **整理全文**、**课堂汇报**、**可缩放交互式思维导图**、**3D 翻转复习闪卡**，并支持带着整节课记忆向 **AI 助教** 追问、按标签筛选复习、**断点续录** 或导出为 **Markdown** 分享。

---

## 核心特性

- **大教室后排远场拾音**：`AudioRecord (VOICE_COMMUNICATION)` + 80Hz 一阶高通去空调嗡鸣 + 辅音清晰度增强 + 软门限自适应增益（最高 `20.0x`）+ Soft Limiter + Silero VAD `320ms` 环形预缓冲，开口不吞字。
- **多引擎转写与热词校对**：支持免费云端切片、本地离线 SenseVoice、百炼实时与火山 V3 双向流式，断线自动退避重连并缓存 5 秒离线音频。
- **提问雷达 2.0**：跨句滑动窗口、长文本去噪、指代消解、隐性提问识别与三级防重，过滤废话只抓真提问。
- **透明费用账本**：内置 Room v5 记账与联网公开单价拉取，按今日/本周/本月、按模块与按模型精确统计每一分钱花费。
- **高质感双态主题**：支持极简黑白、晴空蓝、星夜紫、清雅青四套配色，默认跟随系统深浅色。

---

## 隐私与安全

- **零硬编码密钥**：仓库中不包含任何默认 API Key、AppID 或 Access Token；所有密钥默认为空，仅保存于用户本机 `Preferences DataStore`。
- **本地优先存储**：转写字幕、提问记录、AI 对话、闪卡与费用账本均存放在本机 Room 数据库，离线模式全程无数据上传。
- **安全更新校验**：应用内更新支持 `packageName`、`versionCode` 与 `SHA-256` 三重校验。

---

## 目录结构

```text
SheepClass/
├── app/                   # Android 原生应用源码 (Kotlin + Jetpack Compose M3 + Room + Sherpa-ONNX)
├── scripts/               # 发版清单生成脚本 (generate-oss-manifest.ps1)
├── doc/                   # 本地开发交接文档与进度日志 (HANDOFF.md, programs.md)
├── LICENSE                # GNU GPL v3.0 开源协议
├── THIRD_PARTY_NOTICES.md # 第三方开源组件与模型许可声明
└── README.md
```

---

## 本地构建与测试

```bash
# 运行全部 JVM 单元测试
./gradlew testDebugUnitTest --console=plain

# 构建 Debug APK (产物位于 app/build/outputs/apk/debug/app-debug.apk)
./gradlew assembleDebug --console=plain

# 安装到已连接的 Android 设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## 致谢与第三方许可

本项目的端侧语音与界面能力基于 **Jetpack Compose**、**OkHttp**、**Silero VAD (`android-vad`)**、**Sherpa-ONNX**、**ONNX Runtime** 与 **SenseVoice** 等优秀开源项目构建。完整的组件清单、模型来源及对应开源协议请参见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

---

## 开源协议

本项目基于 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 开源（`Copyright (c) 2026 Coren (Cooanyh)`）：

- **必须署名**：任何分发或衍生作品都必须保留原作者版权声明与本协议文本，并明确标注修改说明。
- **改进必须开源（强传染性 Copyleft）**：任何基于本项目的修改、二次开发或衍生作品在对外发布或分发时，**必须以相同的 GPL-3.0 协议公开完整源代码**（不允许闭源套壳）。
- **允许商业使用**：允许个人与商业用途，但商业发行方同样必须履行署名及开源其修改代码的义务；协议内包含明确专利授权条款与免责声明。
