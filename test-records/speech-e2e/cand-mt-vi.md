## vi：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **87.64**（100 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| cohere2 | 85.3（26.7） | 84.3（25.8） | 75.2（21.3） | 100 |
| cohere2-nano | 83.0（25.5） | 79.7（22.3） | 67.5（17.9） | 100 |
| app-vi | 81.9（22.3） | 76.0（19.0） | 64.6（14.9） | 100 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：Nó mỏng hơn dưới vùng maria (biển) và dày hơn ở vùng cao.；人工中文：阴暗面下面的地壳薄一些，高地下的地壳厚一些。；原文译：它在玛丽亚（海洋）区域更薄，而在高处区域更厚。
  - cohere2：Nó mỏng hơn, dưới vùng Magia biển và dày hơn ở vùng cao → 它更薄，位于海洋魔法区域下方，而在高处区域则更厚。（73）
  - cohere2-nano：Nó mỏng hơn, Dưới vùng Magia biển và dày hơn ở vùng cao → 它更薄，在海洋魔法区域下方，而在高处区域则更厚。（70）
  - app-vi：Nó mỏng hơn, Dưới vùng maggia biển và dày hơn ở vùng cao → 它更薄，在海洋区域下方较薄，在高处则较厚。（74）
- 原文：Đừng phá hoại cảnh quan bằng cách viết vẽ, khắc tranh phun sơn lên tường.；人工中文：切勿在建筑物上做标记或涂鸦，以免破坏遗址。；原文译：不要通过书写、绘画、刻画或喷漆在墙上破坏景观。
  - cohere2：Đừng phá hoại cảnh quan bằng cách viết vẽ khắc tranh phun sơn lên tường → 不要通过在墙上书写、绘画、刻画或喷漆来破坏景观。（82）
  - cohere2-nano：Đừng phá hoại cánh quang bằng cách viết vẽ khắc chanh phun sơn lên tường → 不要通过往墙上涂写、绘画或刻划颜料来破坏天穹。（69）
  - app-vi：Đừng phá hoại cảnh quan bằng cách viết vẽ khắc tranh phun sơn lên tường → 不要通过在墙上书写、绘画或刻画画作、喷漆等方式破坏景观。（81）
- 原文：Tiếng Ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang trong khi tiếng La tinh được sử dụng trong các nghi lễ tôn giáo.；人工中文：意大利语也是大部分在该国工作的人日常使用的语言，拉丁语则常使用于宗教仪式。；原文译：意大利语被该州的工作人员用作日常语言，而拉丁语则用于宗教仪式。
  - cohere2：Tiếng Ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang, trong khi tiếng L → 意大利语被州内工作人员用作日常语言，而拉丁语则用于宗教仪式。（91）
  - cohere2-nano：Tiếng Ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang, trong khi tiếng L → 意大利语被州内工作人员用作日常语言，而拉丁语则用于宗教仪式。（91）
  - app-vi：Tiếng ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang trong khi tiếng la → 意语被州内工作人员用作日常语言，而拉丁语则用于宗教仪式。（90）
- 原文：Cơ quan năng lượng hạt nhân Nhật Bản thông báo đã phát hiện chất xê-zi và i-ốt phóng xạ tại nhà máy này.；人工中文：日本原子能机构表示，核电站检测出了放射性物质铯和碘。；原文译：日本核能源机构通报称，已在该工厂发现了氚和放射性碘。
  - cohere2：Cơ quan Năng lượng Hạt nhân Nhật Bản thông báo đã phát hiện chất CG và iod phóng xạ tại nhà máy này. → 日本核能机构通报称，已在该工厂发现了CG物质和放射性碘。（90）
  - cohere2-nano：Cơ quan Năng lượng hạt nhân Nhật Bản thông báo đã phát hiện chất CG và iốt phóng xạ tại nhà máy này. → 日本核能机构宣布，在该工厂发现了CG物质和放射性碘。（90）
  - app-vi：Cơ quan năng lượng hạt nhân nhật bản thông báo đã phát hiện chất c và io phóng xạ tại nhà máy này → 日本核能源机构通报称，已在该工厂发现了C和Io放射性物质。（89）

</details>

