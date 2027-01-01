## en：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **89.9**（100 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| cohere2-en-cap | 89.1（37.3） | 87.6（36.8） | 83.9（33.4） | 100 |
| cohere2-en | 89.0（37.3） | 87.3（36.6） | 83.1（33.2） | 100 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：The Report is highly critical of almost every aspect of the present policy of the Executive towards Iraq and it urges an immediate change of direction；人工中文：该报告对行政当局目前对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。；原文译：该报告对行政部门目前针对伊拉克政策的几乎各个方面都提出了高度批评，并呼吁立即改变方向。
  - cohere2-en-cap：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎各个方面都提出了高度批评，并敦促立即改变方向。（94）
  - cohere2-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了高度批评，并敦促立即改变方向。（95）
- 原文：The crust is about 70 km thick on the near side and 100 km thick on the far side.；人工中文：地壳近侧厚约 70 公里，远侧厚约 100 公里。；原文译：近侧地壳厚度约为70公里，远侧厚度为100公里。
  - cohere2-en-cap：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - cohere2-en：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
- 原文：He was greeted by Singapore's Deputy Prime Minister Wong Kan Seng and discussed trade and terrorism issues with the Singapore Prime Minister Lee Hsien；人工中文：他受到了新加坡副总理黄根成的欢迎，并与新加坡总理李显龙探讨了贸易和恐怖主义问题。；原文译：他受到了新加坡副总理黄建声的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。
  - cohere2-en-cap：He was greeted by Singapore's Deputy Prime Minister Wang Khan Seng and discussed trade and terrorism → 他受到了新加坡副总理王寒生迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。（92）
  - cohere2-en：He was greeted by Singapore's Deputy Prime Minister Wang Khan Seng and discussed trade and terrorism → 他受到了新加坡副总理王寒生迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。（92）
- 原文：Everything in the Universe is made of matter. All matter is made of tiny particles called atoms.；人工中文：宇宙中的一切都由物质构成，而所有的物质都由被称为原子的微小粒子组成。；原文译：宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。
  - cohere2-en-cap：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - cohere2-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）

</details>

