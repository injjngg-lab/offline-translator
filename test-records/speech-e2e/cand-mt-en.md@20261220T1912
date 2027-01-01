## en：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **88.73**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| pk110m-nemo-en | 84.8（35.0） | 76.3（27.8） | 67.5（22.5） | 200 |
| pk110m-ft-smoke6-en | 82.8（32.8） | 70.8（24.2） | 63.8（18.7） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：The Report is highly critical of almost every aspect of the present policy of the Executive towards Iraq and it urges an immediate change of direction；人工中文：该报告对行政当局目前对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。；原文译：该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方针。
  - pk110m-nemo-en：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - pk110m-ft-smoke6-en：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
- 原文：The crust is about 70 km thick on the near side and 100 km thick on the far side.；人工中文：地壳近侧厚约 70 公里，远侧厚约 100 公里。；原文译：近侧地壳厚度约为70公里，远侧厚度为100公里。
  - pk110m-nemo-en：The crust is about seventy kilometers stick on the near side and one hundred kilometers stick on the → 地壳在近侧约七十公里，在远侧约一百公里。（78）
  - pk110m-ft-smoke6-en：The crust is about seventy kilometers stick on the near side and one hundred kilometers stick on the → 地壳在近侧约七十公里，在远侧约一百公里。（78）
- 原文：He was greeted by Singapore's Deputy Prime Minister Wong Kan Seng and discussed trade and terrorism issues with the Singapore Prime Minister Lee Hsien；人工中文：他受到了新加坡副总理黄根成的欢迎，并与新加坡总理李显龙探讨了贸易和恐怖主义问题。；原文译：他受到了新加坡副总理黄建声的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。
  - pk110m-nemo-en：He was greeted by Singapore's deputy prime minister Wang Kan Seng and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。（93）
  - pk110m-ft-smoke6-en：He was greeted by Singapore's Deputy Prime Minister Wang Kang Sang and discussed trade and terrorism → 他受到了新加坡副总理王康桑的迎接，并与新加坡总理李海森隆讨论了贸易与恐怖主义问题。（90）
- 原文：Everything in the Universe is made of matter. All matter is made of tiny particles called atoms.；人工中文：宇宙中的一切都由物质构成，而所有的物质都由被称为原子的微小粒子组成。；原文译：宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。
  - pk110m-nemo-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - pk110m-ft-smoke6-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）

</details>

