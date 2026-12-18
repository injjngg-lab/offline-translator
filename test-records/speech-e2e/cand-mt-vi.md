## vi：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **87.64**（100 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| app-vi | 81.8（22.5） | 75.5（19.2） | 64.3（15.1） | 100 |
| qwen3-asr-x | 78.5（21.4） | 69.4（15.6） | 56.8（11.7） | 100 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：Nó mỏng hơn dưới vùng maria (biển) và dày hơn ở vùng cao.；人工中文：阴暗面下面的地壳薄一些，高地下的地壳厚一些。；原文译：它在玛丽亚（海洋）区域更薄，而在高处区域更厚。
  - app-vi：Nó mỏng hơn, Dưới vùng maggia biển và dày hơn ở vùng cao → 它更薄，在海洋区域下方较薄，在高处则较厚。（74）
  - qwen3-asr-x：nó mỏng hơn, Dưới vùng Magia biển và dày hơn ở vùng cao. → 或者更薄，在海洋魔法区下方较厚，在高处则更厚。（65）
- 原文：Đừng phá hoại cảnh quan bằng cách viết vẽ, khắc tranh phun sơn lên tường.；人工中文：切勿在建筑物上做标记或涂鸦，以免破坏遗址。；原文译：不要通过书写、绘画、刻画或喷漆在墙上破坏景观。
  - app-vi：Đừng phá hoại cảnh quan bằng cách viết vẽ khắc tranh phun sơn lên tường → 不要通过在墙上书写、绘画或刻画画作、喷漆等方式破坏景观。（81）
  - qwen3-asr-x：đừng phá hoại cảnh quan, bận cách viết vẽ, khắc tranh phong sơn lên tường. → 不要破坏景观，专心于书写、绘画，在墙上刻画山水图案。（62）
- 原文：Tiếng Ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang trong khi tiếng La tinh được sử dụng trong các nghi lễ tôn giáo.；人工中文：意大利语也是大部分在该国工作的人日常使用的语言，拉丁语则常使用于宗教仪式。；原文译：意大利语被该州的工作人员用作日常语言，而拉丁语则用于宗教仪式。
  - app-vi：Tiếng ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang trong khi tiếng la → 意语被州内工作人员用作日常语言，而拉丁语则用于宗教仪式。（90）
  - qwen3-asr-x：Tiến lý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang, trong khi tiến lá → Tiến lý被州内工作者用作日常语言，而tiến látin则用于宗教仪式中。（67）
- 原文：Cơ quan năng lượng hạt nhân Nhật Bản thông báo đã phát hiện chất xê-zi và i-ốt phóng xạ tại nhà máy này.；人工中文：日本原子能机构表示，核电站检测出了放射性物质铯和碘。；原文译：日本核能源机构通报称，已在该工厂发现了氚和放射性碘。
  - app-vi：Cơ quan năng lượng hạt nhân nhật bản thông báo đã phát hiện chất c và io phóng xạ tại nhà máy này → 日本核能源机构通报称，已在该工厂发现了C和Io放射性物质。（89）
  - qwen3-asr-x：Cơ quan năng lượng hạt nhân Nhật Bản thông báo đã phát hiện chất C, D và Iốt phóng xạ tại nhà máy nà → 日本核能源机构通报称，已在该工厂发现了放射性C、D和碘物质。（88）

</details>

