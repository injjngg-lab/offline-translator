## vi：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **87.64**（100 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| whisper-turbo-x | 80.9（23.2） | 69.9（17.2） | 57.9（13.0） | 100 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：Nó mỏng hơn dưới vùng maria (biển) và dày hơn ở vùng cao.；人工中文：阴暗面下面的地壳薄一些，高地下的地壳厚一些。；原文译：它在玛丽亚（海洋）区域更薄，而在高处区域更厚。
  - whisper-turbo-x：Nó mỏng hơn, dưới vùng magia biển và dày hơn ở vùng cao. → 它更薄，位于海洋魔法区域下方，而在高处区域则更厚。（72）
- 原文：Đừng phá hoại cảnh quan bằng cách viết vẽ, khắc tranh phun sơn lên tường.；人工中文：切勿在建筑物上做标记或涂鸦，以免破坏遗址。；原文译：不要通过书写、绘画、刻画或喷漆在墙上破坏景观。
  - whisper-turbo-x：Đừng phá hoại cánh quan bằng cách viết, vẽ, khắc tranh phung sơn lên tường. → 不要通过书写、绘画、刻画或涂绘颜料来破坏窗扇。（70）
- 原文：Tiếng Ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang trong khi tiếng La tinh được sử dụng trong các nghi lễ tôn giáo.；人工中文：意大利语也是大部分在该国工作的人日常使用的语言，拉丁语则常使用于宗教仪式。；原文译：意大利语被该州的工作人员用作日常语言，而拉丁语则用于宗教仪式。
  - whisper-turbo-x：Tiếng Ý được sử dụng như một ngôn ngữ hàng ngày bởi những người làm việc tại bang, trong khi tiếng L → 意大利语被州内工作人员用作日常语言，而拉丁语则用于宗教仪式。（91）
- 原文：Cơ quan năng lượng hạt nhân Nhật Bản thông báo đã phát hiện chất xê-zi và i-ốt phóng xạ tại nhà máy này.；人工中文：日本原子能机构表示，核电站检测出了放射性物质铯和碘。；原文译：日本核能源机构通报称，已在该工厂发现了氚和放射性碘。
  - whisper-turbo-x：Cơ quan năng lượng hạt nhân Nhật Bản thông báo đã phát hiện chất CZ và EOS phóng xạ tại nhà máy này. → 日本核能源机构通报称，已在该工厂发现了CZ和EOS放射性物质。（88）

</details>

