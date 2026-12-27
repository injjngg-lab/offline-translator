## en：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **90.65**（80 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | clean|silver COMET（chrF） | phone|silver COMET（chrF） | noisy|silver COMET（chrF） | 句数 |
|---|---|---|---|---|---|---|---|
| app2-en-gtcrnm3 | 87.6（39.9） | 77.2（30.6） | 74.2（24.9） | 81.0（45.0） | 71.5（30.4） | 66.2（24.4） | 280 |
| app2-en-gtcrnm6 | 87.4（39.3） | 76.7（28.3） | 72.7（23.0） | 80.7（44.2） | 71.0（29.6） | 65.7（23.5） | 280 |
| app2-en | 87.4（39.4） | 77.7（30.4） | 73.4（24.6） | 81.5（45.7） | 71.2（30.1） | 65.1（24.4） | 280 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：The Report is highly critical of almost every aspect of the present policy of the Executive towards Iraq and it urges an immediate change of direction；人工中文：该报告对行政当局目前对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。；原文译：该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方针。
  - app2-en-gtcrnm3：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - app2-en-gtcrnm6：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - app2-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
- 原文：The crust is about 70 km thick on the near side and 100 km thick on the far side.；人工中文：地壳近侧厚约 70 公里，远侧厚约 100 公里。；原文译：近侧地壳厚度约为70公里，远侧厚度为100公里。
  - app2-en-gtcrnm3：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - app2-en-gtcrnm6：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - app2-en：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
- 原文：He was greeted by Singapore's Deputy Prime Minister Wong Kan Seng and discussed trade and terrorism issues with the Singapore Prime Minister Lee Hsien；人工中文：他受到了新加坡副总理黄根成的欢迎，并与新加坡总理李显龙探讨了贸易和恐怖主义问题。；原文译：他受到了新加坡副总理黄建声的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。
  - app2-en-gtcrnm3：He was greeted by Singapore's Deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - app2-en-gtcrnm6：He was greeted by Singapore's deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - app2-en：He was greeted by Singapore's Deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
- 原文：Everything in the Universe is made of matter. All matter is made of tiny particles called atoms.；人工中文：宇宙中的一切都由物质构成，而所有的物质都由被称为原子的微小粒子组成。；原文译：宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。
  - app2-en-gtcrnm3：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - app2-en-gtcrnm6：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - app2-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）

</details>

