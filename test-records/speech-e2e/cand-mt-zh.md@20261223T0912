## zh：识别结果翻成英文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **84.85**（600 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| qwen3-asr | 81.3（55.2） | 73.8（50.2） | 67.8（42.2） | 600 |
| app-zh | 80.0（54.2） | 70.3（47.7） | 62.9（38.6） | 600 |
| voxnexus-zh | 78.7（52.8） | 66.9（45.4） | 61.0（37.6） | 600 |
| paraformer-zh | 78.1（52.5） | 66.5（45.4） | 59.8（35.9） | 600 |
| sv2025 | 78.0（52.6） | 67.9（46.6） | 60.0（36.6） | 600 |
| firered2-ctc | 77.4（51.4） | 67.2（46.0） | 60.4（37.3） | 600 |
| dolphin-base | 74.3（49.1） | 59.6（38.3） | 52.2（30.3） | 600 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会造成肾脏功能障碍。；人工中文：；原文译：Researchers at the university stated that crystals formed by the interaction of these two compounds 
  - qwen3-asr：该大学的研究人员表示：“这两种化合物相互作用形成的晶体可能会导，可能会造造成。”，肾脏功能障碍。 → Researchers at the university said: "Crystals formed by the interaction of these two compounds may l（81）
  - app-zh：该大学的研究人员表示，这两种化合物相互作用形成的晶体可能会导可能会造造成，肾脏功能障碍。 → Researchers at the university stated that crystals formed by the interaction of these two compounds （85）
  - voxnexus-zh：该大学的研究人员表示,这两种化合物相互作用形成的晶体可能会导,可能会造造成，肾脏功能障碍。 → Researchers at the university stated that crystals formed by the interaction of these two compounds （83）
  - paraformer-zh：该大学的研究人员表示这两种化合物相互作用形成的晶体可能会导可能会造造成，肾脏功能障碍 → Researchers at the university stated that crystals formed by the interaction of these two compounds （82）
  - sv2025：该大学的研究人员表示这两种化合物相互作用形成的晶体可能会导可能会造造成，肾脏功能障碍 → Researchers at the university stated that crystals formed by the interaction of these two compounds （82）
  - firered2-ctc：该大学的研究人员表示这两种化合物相互作用形成的晶体可能会可能会造成，肾功能障碍 → Researchers at the university stated that crystals formed by the interaction of these two compounds （86）
  - dolphin-base：该大学的研究人员表示这两种化合物相互作用形成的晶体可能会到可能会造造成，肾脏功能障碍 → Researchers at the university stated that crystals formed by the interaction of these two compounds （84）
- 原文：录像的使用为阐释微表情（持续几毫秒的面部运动）带来了重大发现。；人工中文：；原文译：The use of recordings has yielded significant discoveries regarding the interpretation of microexpre
  - qwen3-asr：录像的使用为展示微表情持续几毫秒的面部运动，带来了重大发现。 → The use of recordings, which showcase facial movements of microexpressions lasting just a few millis（88）
  - app-zh：录像的使用为残试微表情，持续几毫秒的面部运动带来了重大发现。 → The use of a recording is the residual trial micro-expression; facial movements lasting mere millise（75）
  - voxnexus-zh：录像的使用为砅描微表情持续几毫秒的面部运动带来呃重大发现。 → The use of recordings has led to a significant discovery regarding the facial movements that occur f（86）
  - paraformer-zh：录像的使用为禅师微表情持续几毫秒的面部运动带来了重大发现 → The use of recordings has led to significant discoveries regarding the microexpressions of Master Ch（85）
  - sv2025：录像的使用为残试微表情持续几毫秒的面部运动带来了重大发现 → The use of recordings has led to significant discoveries regarding the facial movements that occur f（82）
  - firered2-ctc：录像的使用为微表型持续几毫秒的面部运动带来了重大发现 → The use of recordings has led to significant discoveries regarding facial movements that are microph（86）
  - dolphin-base：录像的使用为禅释微表情持续几毫秒的面部运动带来了重大发现。 → The use of recordings has led to significant discoveries regarding the facial movements that Zen Shi（81）
- 原文：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。；人工中文：；原文译：Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes
  - qwen3-asr：其他提名包括：最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳混音和最佳原创剧本。 → Other nominations include: Best Picture, Best Director, Best Cinematography, Best Costume Design, Be（87）
  - app-zh：其他提名包括最佳影片、最佳导演、最佳摄影、最佳服装设计、最佳电影剪辑、最佳原创配乐、最佳艺术指导、最佳音效剪辑、最佳婚音和最佳原创剧本。 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（87）
  - voxnexus-zh：其他提名包括最佳影片《最佳导演《最佳摄影《最佳服装设计、最佳电影嫉《最佳原创配乐《最佳艺术指导《最佳音效剪辑《最佳混音和最佳原创剧本。 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（85）
  - paraformer-zh：其他提名包括最佳影片最佳导演最佳摄影最佳服装设计最佳电影剪辑最佳原创配乐最佳艺术指导最佳音效剪辑最佳婚音和最佳原创剧本 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（85）
  - sv2025：其他提名包括最佳影片最佳导演最佳摄影最佳服装设计最佳电影剪辑最佳原创配乐最佳艺术指导最佳音效剪辑最佳混音和最佳原创剧本 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（86）
  - firered2-ctc：其他提名包括最佳影片最加导演最加摄影最加服装设计最佳电影剪辑最加原创配乐最加艺术指导最加音效剪辑最加混音和最加原创剧本 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（85）
  - dolphin-base：其他提名包括最佳影片最佳导演最佳摄影最佳服装涉及最佳电影剪辑最佳原创配约最佳艺术指导最佳音效剪辑最佳混和最佳原创剧本。 → Other nominations include Best Picture, Best Director, Best Cinematography, Best Costume Design, Bes（84）
- 原文：欧洲是片面积相对较小但有着许多独立国家的大陆。在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。；人工中文：；原文译：Europe is a continent with relatively small area but numerous independent countries. Typically, trav
  - qwen3-asr：欧洲是片，面积相对较小，但有着许多独立国家的大陆，在通常情况下，穿越多个国家旅行意味着必须多次经历签证申请和护照检查。 → Europe is a continent with relatively small area, but it comprises many independent states. Under no（88）
  - app-zh：欧洲食片面积相对较小，但有着许多独立国家的大陆，在通常情况下，穿越拖个国家旅行，意味着必须多次经历签证申请和护照检查。 → Europe's territory is relatively small, but it comprises many independent countries. Under normal ci（87）
  - voxnexus-zh：欧洲饰片面积相对较小，但有着许多独立国家的大陆,在通常情况下,穿越多个国家旅行,意味着必须多次经历签证羁和护照检查。 → The European section is relatively small in area, but it encompasses the continents of many independ（85）
  - paraformer-zh：欧洲食片面积相对较小，但有着许多独立国家的大陆在通常情况下穿越多个国家旅行意味着必须多次经历签证申请和护照检查 → Europe's food parcels area is relatively small, but in many independent countries, traveling across （73）
  - sv2025：欧洲食片面积相对较小，但有着许多独立国家的大陆在通常情况下穿越多个国家旅行意味着必须多次经历签证申请和护照检查 → Europe's food parcels area is relatively small, but in many independent countries, traveling across （73）
  - firered2-ctc：欧洲市片面积相对较小，但有着许多独立国家的大陆在通常情况下穿业多个国家旅行意味着必须多次经历签证申请和护照检查 → Europe's metropolitan area is relatively small, but there are many continental countries that are in（80）
  - dolphin-base：欧洲市片面积相对较小，但有着许多独立国家的大陆在通常畅情况下,穿越多个个国家旅行,意味着必须多次尽力签证申请和护照检查。 → The area of Europe is relatively small, but there are many independent states. Under normal circumst（86）

</details>

