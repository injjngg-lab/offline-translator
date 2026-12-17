## zh：识别结果翻成英文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **84.52**（300 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| qwen3-asr | 80.6（54.6） | 74.4（50.5） | 67.0（40.7） | 300 |
| app-zh | 79.6（53.7） | 70.7（47.3） | 63.1（37.6） | 300 |
| funasr-nano | 7.7（0.6） | 11.6（1.4） | 10.0（1.5） | 300 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。；人工中文：；原文译：Researchers at the university stated that crystals formed by the interaction of these two compounds 
  - qwen3-asr：该大学的研究人员表示：“这两种化合物相互作用形成的晶体可能会造造成肾脏功能障碍。” → Researchers at the university said: "Crystals formed by the interaction of these two compounds may c（86）
  - app-zh：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会导可能会造造成肾脏功能障碍。 → Researchers at the university stated that crystals formed by the interaction of these two compounds （85）
  - funasr-nano： → （0）
- 原文：录像的使用为阐释微表情（持续几毫秒的面部运动）带来了重大发现。；人工中文：；原文译：The use of recordings has yielded significant discoveries regarding the interpretation of microexpre
  - qwen3-asr：录像的使用为展示微表情、持续几毫秒的面部运动带来了重大发现。 → The use of recordings has led to significant discoveries regarding the display of microexpressions a（90）
  - app-zh：录像的使用为残试微表情，持续几毫秒的面部运动带来了重大发现。 → The use of a recording is the residual trial micro-expression; facial movements lasting mere millise（75）
  - funasr-nano： → （0）
- 原文：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。；人工中文：；原文译：Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes
  - qwen3-asr：其他提名包括：最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。 → Other nominations include: Best Picture, Best Director, Best Cinematography, Best Costume Design, Be（87）
  - app-zh：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳婚音和最佳原创剧本。 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（87）
  - funasr-nano：。 → .（15）
- 原文：欧洲是片面积相对较小但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。；人工中文：；原文译：Europe is a continent with relatively small area but numerous independent countries. Typically, trav
  - qwen3-asr：欧洲是片面积相对较小，但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。 → Europe is a continent with relatively small area but numerous independent states. Typically, traveli（89）
  - app-zh：欧洲是片面积相对较小，但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行，意味着必须多次经历签证申请和护照检查。 → Europe is a continent with relatively small area but numerous independent countries. Typically, trav（89）
  - funasr-nano：。 → .（22）

</details>

