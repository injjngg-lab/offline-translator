## en：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **88.75**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| qwen3-asr-x | 85.2（35.6） | 79.7（30.6） | 72.1（24.4） | 200 |
| sv2024-en | 83.7（34.4） | 76.6（28.3） | 71.1（25.0） | 200 |
| voxnexus-en | 83.3（33.9） | 73.6（25.7） | 65.9（23.3） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：The Report is highly critical of almost every aspect of the present policy of the Executive towards Iraq and it urges an immediate change of direction；人工中文：该报告对行政当局目前对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。；原文译：该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。
  - qwen3-asr-x：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - sv2024-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - voxnexus-en：The report is highly critical of the almost every aspect of the prison policy of the executive towar → 该报告对行政部门针对伊拉克的监狱政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（92）
- 原文：The crust is about 70 km thick on the near side and 100 km thick on the far side.；人工中文：地壳近侧厚约 70 公里，远侧厚约 100 公里。；原文译：近侧地壳厚度约为70公里，远侧厚度为100公里。
  - qwen3-asr-x：The crust is about seventy kilometers thick on the near side and a hundred kilometers thick on the f → 近侧地壳厚度约为七十公里，远侧厚度为一百公里。（93）
  - sv2024-en：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - voxnexus-en：The crust is about 70 kilometer stick on the near side and 100-kilometer stick on the far side. → 地壳在近侧约70公里厚，在远侧约100公里厚。（93）
- 原文：He was greeted by Singapore's Deputy Prime Minister Wong Kan Seng and discussed trade and terrorism issues with the Singapore Prime Minister Lee Hsien；人工中文：他受到了新加坡副总理黄根成的欢迎，并与新加坡总理李显龙探讨了贸易和恐怖主义问题。；原文译：他受到了新加坡副总理黄建声的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。
  - qwen3-asr-x：He was greeted by Singapore's Deputy Prime Minister Wang Kahin, saying, "and discussed trade and ter → 他受到了新加坡副总理王凯欣的迎接，并表示“与新加坡总理李显龙讨论了贸易与恐怖主义问题”。（89）
  - sv2024-en：He was greeted by Singapore's Deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - voxnexus-en：He was greeted by Singapore's Deputy Prime Minister Wang Kan Seng and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
- 原文：Everything in the Universe is made of matter. All matter is made of tiny particles called atoms.；人工中文：宇宙中的一切都由物质构成，而所有的物质都由被称为原子的微小粒子组成。；原文译：宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。
  - qwen3-asr-x：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - sv2024-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - voxnexus-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）

</details>

