## zh：识别结果翻成英文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **85.06**（400 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| cohere2 | 81.2（55.0） | 75.9（51.2） | 69.5（44.1） | 400 |
| xm-zip-xlarge-b1 | 81.1（54.6） | 72.4（49.5） | 66.1（41.6） | 400 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：许多流体的第二和第三维里系数的表也包括在这版本中。；人工中文：；原文译：Tables of the second and third Virial coefficients for many fluids are also included in this version
  - cohere2：许多流体的第二和第三微理系数的表也包括在这样本中。 → Tables of the second and third microkinetic coefficients for many fluids are also included in this b（87）
  - xm-zip-xlarge-b1：许多流体的第二和第三为理系数的表也包括在这二本中 → Many tables of the second and third coefficients for fluids are also included in these two volumes.（85）
- 原文：周日晚些时候，美国总统唐纳德·特朗普通过新闻秘书发表声明，宣布美军将撤离叙利亚。；人工中文：；原文译：Later on Sunday, U.S. President Donald Trump issued a statement through his press secretary, announc
  - cohere2：周日晚些时候,美国总统唐纳德·特朗普通过新闻秘书发表声明,宣布美军将撤离叙利亚。 → Later on Sunday, U.S. President Donald Trump issued a statement through his press secretary, announc（87）
  - xm-zip-xlarge-b1：周日晚些时候美国总统唐纳德特朗普通过新闻秘书发表声明宣布美军将撤离叙利亚 → Later on Sunday, U.S. President Donald Trump issued a statement through his press secretary announci（87）
- 原文：她卸任后加入无线电视。；人工中文：；原文译：She joined TVB after leaving her position.
  - cohere2：他卸任后加入无线电视。 → He joined TVB after leaving his position.（75）
  - xm-zip-xlarge-b1：他卸任后加入无线电视 → He joined TVB after leaving his position.（76）
- 原文：沙滩巧固球运动目前是台湾巧固球协会推展的主要方向之一；人工中文：；原文译：Beach Qigu Ball sports are currently one of the main directions promoted by the Taiwan Qigu Ball Ass
  - cohere2：沙滩巧骨球运动目前是台湾巧骨球协会推展的主要方向之一。 → Beach Qiu bone ball sports is currently one of the main directions promoted by the Taiwan Qiu Bone B（81）
  - xm-zip-xlarge-b1：沙滩乔鼓球运动目前是台湾乔鼓球协会推展的主要方向之一 → Beach Jo Drumballing is currently one of the main directions promoted by the Taiwan Jo Drumball Asso（82）

</details>

