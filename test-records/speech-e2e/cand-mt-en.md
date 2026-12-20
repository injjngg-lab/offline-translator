## en：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **88.75**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| vnx-beam-th30-en | 84.3（35.0） | 73.6（26.2） | 67.4（23.2） | 200 |
| vnx-beam-th40-en | 84.0（34.3） | 74.0（27.1） | 66.2（23.0） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：The Report is highly critical of almost every aspect of the present policy of the Executive towards Iraq and it urges an immediate change of direction；人工中文：该报告对行政当局目前对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。；原文译：该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。
  - vnx-beam-th30-en：The report is highly critical of the almost every aspect of the prison policy of the executive towar → 该报告对行政部门针对伊拉克的监狱政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（92）
  - vnx-beam-th40-en：The report is highly critical of the almost every aspect of the prison, policy of the executive towa → 该报告对监狱的几乎各个方面、行政部门对伊拉克的政策都提出了严厉批评，并敦促立即改变方向。（87）
- 原文：The crust is about 70 km thick on the near side and 100 km thick on the far side.；人工中文：地壳近侧厚约 70 公里，远侧厚约 100 公里。；原文译：近侧地壳厚度约为70公里，远侧厚度为100公里。
  - vnx-beam-th30-en：The crust is about 70-kilometer stick on the near side and 100-kilometer stick on the far side. → 地壳在近侧约70公里，在远侧约100公里。（75）
  - vnx-beam-th40-en：The crust is about 70-kilometer stick on the near side and 100-kilometer stick on the far side. → 地壳在近侧约70公里，在远侧约100公里。（75）
- 原文：He was greeted by Singapore's Deputy Prime Minister Wong Kan Seng and discussed trade and terrorism issues with the Singapore Prime Minister Lee Hsien；人工中文：他受到了新加坡副总理黄根成的欢迎，并与新加坡总理李显龙探讨了贸易和恐怖主义问题。；原文译：他受到了新加坡副总理黄建声的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。
  - vnx-beam-th30-en：He was greeted by Singapore's Deputy Prime Minister Wang Khan Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - vnx-beam-th40-en：He was greeted by Singapore's Deputy Prime Minister Wang Kan Sang and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。（93）
- 原文：Everything in the Universe is made of matter. All matter is made of tiny particles called atoms.；人工中文：宇宙中的一切都由物质构成，而所有的物质都由被称为原子的微小粒子组成。；原文译：宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。
  - vnx-beam-th30-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - vnx-beam-th40-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）

</details>

