## zh：识别结果翻成英文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **84.58**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| belle-zh | 77.7（51.2） | 64.6（41.3） | 58.8（33.8） | 200 |
| whisper-turbo-x | 77.1（50.6） | 63.9（39.9） | 56.0（31.3） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。；人工中文：；原文译：Researchers at the university stated that crystals formed by the interaction of these two compounds 
  - belle-zh：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。 → Researchers at the university stated that crystals formed by the interaction of these two compounds （87）
  - whisper-turbo-x：该大使的研究人员表示,这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。 → The researchers of this ambassador stated that the crystals formed by the interaction between these （74）
- 原文：录像的使用为阐释微表情（持续几毫秒的面部运动）带来了重大发现。；人工中文：；原文译：The use of recordings has yielded significant discoveries regarding the interpretation of microexpre
  - belle-zh：录像的使用为尝试微表情持续几毫秒的面部运动带来的重大发现。 → The use of recordings has led to significant discoveries regarding the microexpressions—facial movem（89）
  - whisper-turbo-x：录像的使用为尝试微表情持续几毫秒的面部运动带来重大发现 → The use of recordings has led to significant discoveries regarding the microexpressions—facial movem（89）
- 原文：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。；人工中文：；原文译：Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes
  - belle-zh：其他题名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。 → Other titles include Best Picture, Best Director, Best Cinematography, Best Costume Design, Best Fil（86）
  - whisper-turbo-x：其他提名包括最佳影片最佳导演最佳摄影最佳服装设计最佳电影剪辑最佳原创配乐最佳艺术指导最佳音效剪辑最佳混音和最佳原创剧本 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（86）
- 原文：欧洲是片面积相对较小但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。；人工中文：；原文译：Europe is a continent with relatively small area but numerous independent states. Typically, traveli
  - belle-zh：欧洲是片面积相对矫小，但有着许多独立国家的大陆。在通常情况下，创业多个国家旅行，意味着必须多次经历签证申请和呼召检查。 → Europe is a continent with relatively small area but numerous independent countries. Typically, trav（85）
  - whisper-turbo-x：欧洲是片面积相对小小但有着许多独立国家的大陆在通常情况下创业多个国家旅行意味着必须多次经历签证申请和护照检查 → Europe is a continent with relatively small area but many independent countries. Typically, travelin（86）

</details>

