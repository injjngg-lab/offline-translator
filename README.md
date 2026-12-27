# 离线对话翻译（安卓）

面对面双向对话翻译：一方说话，屏幕显示译文并朗读。支持中文、英语、日语、越南语、泰语，完全离线可用；联网时可选用国内或国外大模型提升质量，失败自动退回离线。

## 使用方法

1. 安装 APK，首次打开会进入“模型管理”，点“一键下载所需模型”（建议 Wi-Fi，中英约 1.6GB）。
2. 回到对话页：上半屏倒过来朝向对方，下半屏朝向自己。选好“我说 / 对方说”的语言。
3. 谁要说话就点谁那半屏的麦克风按钮，然后正常说话；停顿一下就算一句，自动识别、翻译、朗读。
4. 点住某条消息可重听；朗读中点任意麦克风按钮会立即停止朗读并开始听。

## 技术方案

| 环节 | 方案 |
| --- | --- |
| 说话检测 | Silero VAD（sherpa-onnx） |
| 语音识别 | 中/英/日：SenseVoice；越南语、泰语：Zipformer（sherpa-onnx） |
| 离线翻译 | 腾讯混元 Hy-MT3 GGUF（llama.cpp b13002，随 App 编译）：标准档 1.8B Q4_K_M；高质量档 7B Q4_K_M（总内存 ≥ 12GB 的手机默认使用，可用内存不足时自动退回 1.8B） |
| 离线朗读 | 英语：nano-edge（约 57 MB，含读音词典；直接用 onnxruntime 跑，没下载时用已装的 Supertonic 3）；越南语：VietTiny（约 8 MB，直接用 onnxruntime 跑，没下载时用已装的 Supertonic 3）；日/韩等：Supertonic 3；中文：Piper 小雅（21 MB；英文词和字母不念）；泰语：MakHam（8 MB，直接用 onnxruntime 跑；没下载时用系统朗读引擎），可选男声 Vachana（61 MB） |
| 联网翻译 | OpenAI 兼容接口，预设 DeepSeek、通义千问、豆包、Kimi、智谱、OpenAI、Gemini、Claude，可自定义 |

## 编译

GitHub Actions 会在每次推送后自动编译，安装包在 Actions 页面的 `offline-translator-apk` 里下载。本地编译：

```bash
./scripts/fetch-deps.sh      # 下载 sherpa-onnx 原生库和 llama.cpp 源码
./gradlew assembleRelease    # 需要 Android SDK + NDK
```

## 已知事项

- 离线翻译模型默认下载地址的文件名需要以 Hugging Face 页面为准；国内无法访问 Hugging Face 时，可在设置里改成 ModelScope 地址，或在电脑上下载后用“从手机导入”。
- 国内下载 GitHub 上的模型较慢时，可在设置里填写 GitHub 下载加速前缀。
- 离线朗读模型未下载时的朗读（中文、泰语等）依赖手机系统的语音包（系统“文字转语音”设置里下载）；手机装不了泰语语音时，可在“模型管理”里下载可选的泰语离线朗读模型。
- 只支持 64 位手机（arm64-v8a），建议 8GB 内存及以上。
