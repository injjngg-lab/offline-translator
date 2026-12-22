## zh：识别结果翻成英文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **84.58**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| qwen3-asr | 81.1（53.8） | 74.6（49.0） | 67.4（40.7） | 200 |
| app-zh | 79.6（52.8） | 71.0（45.9） | 63.6（37.5） | 200 |
| voxnexus-zh | 79.6（52.2） | 67.1（44.7） | 62.1（36.3） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。；人工中文：；原文译：Researchers at the university stated that crystals formed by the interaction of these two compounds 
  - qwen3-asr：该大学的研究人员表示：“这两种化合物相互作用形成的晶体可能会导，可能会造造成肾脏功能障碍。” → Researchers at the university said: "Crystals formed by the interaction of these two compounds may l（83）
  - app-zh：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会导可能会造造成肾脏功能障碍。 → Researchers at the university stated that crystals formed by the interaction of these two compounds （85）
  - voxnexus-zh：该大学的研究人员表示,这两种化合物相互作用形成的涎体可能会到可能会造造成肾脏功能障碍。 → Researchers at the university stated that the saliva formed by the interaction of these two compound（78）
- 原文：录像的使用为阐释微表情（持续几毫秒的面部运动）带来了重大发现。；人工中文：；原文译：The use of recordings has yielded significant discoveries regarding the interpretation of microexpre
  - qwen3-asr：录像的使用为阐释微表情、持续几毫秒的面部运动带来了重大发现。 → The use of recordings has led to significant discoveries regarding the interpretation of microexpres（91）
  - app-zh：录像的使用为残试微表情，持续几毫秒的面部运动带来了重大发现。 → The use of a recording is the residual trial micro-expression—facial movements lasting mere millisec（71）
  - voxnexus-zh：录像的使用为砅描微表情持续几毫秒的面部运动带来呃重大发现。 → The use of recordings has brought a significant discovery regarding the facial movements of subtle m（86）
- 原文：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。；人工中文：；原文译：Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes
  - qwen3-asr：其他提名包括：最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。 → Other nominations include: Best Picture, Best Director, Best Cinematography, Best Costume Design, Be（87）
  - app-zh：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳婚音和最佳原创剧本。 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（87）
  - voxnexus-zh：其他提名包括最佳影片《最佳导演《最佳摄影《最佳服装设计、最佳电影嫉《最佳原创配乐《最佳艺术指导《最佳音效剪辑《最佳混音和最佳原创剧本。 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（85）
- 原文：欧洲是片面积相对较小但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。；人工中文：；原文译：Europe is a continent with relatively small area but numerous independent states. Typically, traveli
  - qwen3-asr：欧洲是片面积相对较小，但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。 → Europe is a continent with relatively small area but numerous independent states. Typically, traveli（89）
  - app-zh：欧洲是片面积相对较小，但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行，意味着必须多次经历签证申请和护照检查。 → Europe is a continent with relatively small area but numerous independent countries. Typically, trav（89）
  - voxnexus-zh：欧洲是片面积相对较小,但有着许多独立国家的大陆。在通常情况下,穿越多个国家旅行,意味着必须多次经历签证申请和护照检查。 → Europe is a continent with relatively small area but numerous independent states. Typically, traveli（89）

</details>

