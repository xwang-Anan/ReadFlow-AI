# ReadFlow AI

面向 **安卓彩色墨水屏平板** 的儿童阅读训练应用：导入 PDF 书 → 自动分章分段 → 去批注重排 → 计时阅读 → 阅读理解与生字查词 → 成长记录。

当前版本：**v0.75.0**（开发中，个人项目，未经过完整测试）。

## 功能

| 模块 | 说明 |
|---|---|
| 书架 | 导入 PDF / 内置样章；自动识别目录、分章并切分为训练段落 |
| 版面分析 | 去除页边批注、页眉页脚、页码，只保留正文；支持多页眉与混合版面 |
| 分页重排 | 段首缩进、两端对齐、可调字号与页边距；兼顾墨水屏刷新 |
| 计时阅读 | 记录有效阅读时长、字数与速度；切后台自动暂停 |
| 阅读理解 | AI 生成 3~5 道题（细节 / 推断 / 词汇 / 结构），交卷后逐题订正并解析原文证据 |
| 生字本 / 查字 | 拖动划词查字词、拼音；一键加入生字本、多选管理 |
| 内置词典 | 单字释义 + 约 28.6 万条词语，本地离线查询（SQLite） |
| 进步记录 | 阅读速度、正确率、阅读量、坚持天数；按题型统计错因 |
| 家长模式 | 本周概览与建议、训练计划、数据导出与清空 |
| AI 模型 | 任意 OpenAI 兼容接口（DeepSeek / Kimi / 本地 Ollama 等），API Key 由 Android Keystore 加密保存 |

## 技术栈

- Kotlin + Jetpack Compose (Material 3)
- MuPDF（渲染 / 文本提取 / 版面分析，AGPL-3.0）
- PDFBox-Android（文本层兜底，Apache-2.0）
- minSdk 26 / targetSdk 34，仅 `arm64-v8a`

## 仓库结构

```
spike/                  Android 应用（App + 开发工具）
  app/src/main/java/ai/readflow/spike/
    ai/                 大模型接口、配置、自查
    dict/               离线词典与生字本
    library/            书架数据、PDF 导入与分段
    pdf/                MuPDF 封装、版面分析、目录识别
    reader/             分页排版与阅读偏好
    train/              文章、题目、计划、会话记录
    ui/                 各页面（书架 / 阅读 / 生字本 / 成长 / 家长 / 设置）
  app/src/main/assets/cidian.db   离线词典（约 32MB）
  tools/                探针脚本
tools/pdfprobe/         PDF 版面与目录识别探针（Java，独立工程）
docs/                   计划书与评审执行方案
scripts/                文档生成、词典构建等辅助脚本
build.ps1               本项目环境下的打包脚本（路径需按本机调整）
```

## 构建

需要 JDK 17、Android SDK 34（platform 34、build-tools 34、platform-tools）。

```powershell
cd spike
.\gradlew.bat assembleDebug
# 产物：app\build\outputs\apk\debug\app-debug.apk
```

首次构建会自动下载 Gradle 8.9 与依赖。`tools/pdfprobe` 为独立 Gradle 工程，可单独构建。

## 词典数据来源

`spike/app/src/main/assets/cidian.db` 由以下开源数据构建：

- [mapull/chinese-dictionary](https://github.com/mapull/chinese-dictionary)（MIT，单字释义、拼音）
- [pwxcoo/chinese-xinhua](https://github.com/pwxcoo/chinese-xinhua)（该仓库未声明许可证，商用前请自行确认）

构建脚本见 `scripts/`。

## 已知限制

- 仅支持带文本层的原生 PDF；扫描版 PDF 暂不支持（需 OCR）。
- 版面分析在混合版面（跨栏横框、章末栏目等）页面上可能漏判批注。
- 仅在文石 BOOX Tab10C Pro（Kaleido 3）上实机验证；其他墨水屏设备未测试。
- 尚未做混淆、签名发布与完整的自动化测试。

## 许可

本项目因使用 MuPDF（AGPL-3.0）而以 **AGPL-3.0** 发布，见 [LICENSE](LICENSE)。分发应用时须遵守 AGPL 的源码开放要求。

第三方组件：MuPDF（AGPL-3.0）、PDFBox-Android（Apache-2.0）、AndroidX / Compose（Apache-2.0）等。

## 安全

- 大模型 API Key 仅保存在本机，使用 Android Keystore 加密；不写入日志、不随数据导出。
- 仓库中不包含任何 API Key、个人阅读记录或用户书籍。
