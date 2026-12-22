## zh：识别结果翻成英文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **84.58**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| cohere2 | 81.2（53.8） | 76.9（50.8） | 68.1（41.5） | 200 |
| cohere2-nano | 78.4（50.9） | 70.3（46.8） | 63.6（38.3） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。；人工中文：；原文译：Researchers at the university stated that crystals formed by the interaction of these two compounds 
  - cohere2：该大学的研究人员表示,这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。 → Researchers at the university stated that crystals formed by the interaction of these two compounds （87）
  - cohere2-nano：该大使的研究人员表示,这两种化合物相互作用形成的晶体可能会导可能会造造成肾脏功能障碍。 → The researchers of this ambassador stated that the crystals formed by the interaction between these （73）
- 原文：录像的使用为阐释微表情（持续几毫秒的面部运动）带来了重大发现。；人工中文：；原文译：The use of recordings has yielded significant discoveries regarding the interpretation of microexpre
  - cohere2：录像的使用为尝试微表情持续几毫秒的面部运动,带来了重大发现。 → The use of recordings has led to significant discoveries regarding the microexpressions—facial movem（89）
  - cohere2-nano：录像的使用为禅士微表情持续几毫秒的面部运动,带来了重大发现。 → The use of a recording revealed significant findings regarding the microexpressions of Zen practitio（82）
- 原文：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。；人工中文：；原文译：Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes
  - cohere2：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（85）
  - cohere2-nano：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（85）
- 原文：欧洲是片面积相对较小但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。；人工中文：；原文译：Europe is a continent with relatively small area but numerous independent states. Typically, traveli
  - cohere2：欧洲是片面积相对较小但有着许多独立国家的大陆,在通常情况下,穿越多个国家旅行意味着必须多次经历签证申请和护照检查。 → Europe is a continent with relatively small area but numerous independent states. Under normal circu（90）
  - cohere2-nano：欧洲视频面积相对较小,但有着许多独立国家的大陆。在通常情况下,穿越多个国家旅行,意味着必须多次经历签证申请和护照检查。 → Europe has a relatively small video area, but it comprises many continents with independent countrie（84）

</details>

