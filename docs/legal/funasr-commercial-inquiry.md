# 致 FunASR / 通义实验室：SenseVoice Small 商用许可书面确认请求（草稿，未发送）

> 使用说明（发送前删除本段）：
> - 【】中的内容请补全；发信人应为 App 的法定权利主体（公司或个人开发者）。
> - 建议发送渠道（任选，均需自行核实地址）：FunASR 项目 README 中公布的联系邮箱或钉钉群；GitHub 仓库 `FunAudioLLM/SenseVoice` 的 Issue（可在 issue #334 下补充询问）；ModelScope 模型页 `iic/SenseVoiceSmall` 的反馈渠道。
> - 收到回复后，把邮件原文（含邮件头）导出为 PDF，存档到 `docs/legal/correspondence/`。
> - 背景依据见 `docs/legal/license-audit.md` 第 3.1 节；协议原文见 `docs/legal/model-licenses/sensevoice-FunASR-MODEL_LICENSE-v1.1.txt`。

---

## 中文版

**主题**：请求书面确认：SenseVoice Small 模型（及 sherpa-onnx int8 转换版）在商业移动应用中的使用许可

FunASR / 通义实验室团队，您好：

我们是【公司 / 开发者名称】，正在开发一款名为“【App 名称】”的安卓离线语音翻译应用，计划在【应用商店名称，如 Google Play、国内各应用商店】上架，并可能以【付费下载 / 应用内购买 / 订阅】方式收费。

应用使用 SenseVoice Small 在用户手机上进行中文、英语、日语的离线语音识别。具体情况如下：

1. **使用的文件**：sherpa-onnx 项目发布的转换版本 `sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17`（int8 量化的 ONNX 格式），下载地址 https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models 。该转换由 sherpa-onnx 项目完成，我们没有对权重做任何修改或微调。
2. **分发方式**：应用安装包本身不含模型；用户首次使用时，由应用从上述地址下载到手机本地。模型只在设备上运行，不提供任何云端服务。
3. **署名**：应用内“开源许可”页面完整展示 FunASR 模型开源协议 1.1 版全文，并注明模型名称“SenseVoiceSmall”、作者“阿里巴巴集团 通义实验室 / FunASR 团队”及项目地址，以满足协议第 2.2 条。

我们已阅读《FunASR 模型开源协议》1.1 版（https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE ），也注意到 SenseVoice 仓库 README 中关于商用的澄清说明，以及 GitHub issue #334 的讨论。为了合规上线，恳请贵团队以**许可方名义**书面确认以下几点：

1. 在遵守协议（特别是第 2.2 条署名和保留模型名称）的前提下，我们可以将 SenseVoice Small 用于上述**商业**应用，无需另行取得授权或支付费用；
2. 协议第 3 条“仅作为参考和学习使用”属于责任与风险免责声明，**不构成**对商业使用的限制；
3. 上述确认同样适用于 sherpa-onnx 项目转换的 **int8 ONNX 版本**（即“第三方转换”）；
4. 我们的署名方式（见上文第 3 点）是否满足第 2.2 条的要求；如有指定的署名格式，烦请告知；
5. 协议第 6 条规定协议可修订并自动生效。若将来协议修订，已按 1.1 版取得使用的版本是否可以继续按 1.1 版使用？
6. 协议第 7 条的管辖法律为“[国家/地区]”占位，是否有确定的适用法律？

如需了解更多应用信息，我们很乐意提供。感谢贵团队开源 SenseVoice，它让离线语音识别在手机上成为可能。

此致
敬礼

【姓名】
【职务】，【公司 / 开发者名称】
【邮箱】｜【电话】｜【网站】
【日期】

---

## English version

**Subject**: Request for written confirmation: commercial use of SenseVoice Small (incl. the sherpa-onnx int8 conversion) in a mobile app

Dear FunASR / Tongyi Lab team,

We are [Company / Developer name], developing "[App Name]", an offline speech translation app for Android that we plan to publish on [Google Play and other app stores], possibly monetized through [paid download / in-app purchase / subscription].

The app uses SenseVoice Small for on-device speech recognition of Chinese, English and Japanese:

1. **Files used**: the sherpa-onnx conversion `sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17` (int8-quantized ONNX), downloaded from https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models . The conversion was done by the sherpa-onnx project; we have not modified or fine-tuned the weights.
2. **Distribution**: the model is not bundled in the APK. On first use the app downloads it from the address above to the user's phone. The model runs only on the device; we provide no cloud service.
3. **Attribution**: the in-app "Open-source licenses" page shows the full text of the FunASR Model Open Source License Agreement v1.1, the model name "SenseVoiceSmall", the authors "Alibaba Group, Tongyi Lab / FunASR team" and the project URL, to satisfy Section 2.2.

We have read the FunASR Model Open Source License Agreement v1.1 (https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE ), and we have also seen the commercial-use clarification in the SenseVoice README and the discussion in GitHub issue #334. To launch in compliance, we would be grateful if you could confirm in writing, **on behalf of the licensor**:

1. Provided we comply with the Agreement (in particular the attribution and model-name requirements of Section 2.2), we may use SenseVoice Small in the **commercial** app described above without a separate license or fee;
2. The wording "for reference and learning purposes only" in Section 3 is a responsibility and risk disclaimer and **does not** restrict commercial use;
3. This confirmation also covers the **int8 ONNX conversion** published by the sherpa-onnx project (a third-party conversion);
4. Whether our attribution described in point 3 above satisfies Section 2.2, or whether you require a specific attribution format;
5. Section 6 allows the Agreement to be revised with automatic effect. If it is revised in the future, may we continue to use the version obtained under v1.1 on the v1.1 terms?
6. Section 7 leaves the governing law as a "[Country/Region]" placeholder. Is there a designated governing law?

We are happy to provide any further information about the app. Thank you for open-sourcing SenseVoice; it makes high-quality offline speech recognition on phones possible.

Best regards,

[Name]
[Title], [Company / Developer name]
[Email] | [Phone] | [Website]
[Date]
