## en：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **88.69**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| cohere14 | 86.2（37.5） | 82.7（33.4） | 76.4（27.7） | 200 |
| app-en | 85.4（36.0） | 77.2（29.5） | 71.6（25.3） | 200 |
| qwen3-asr-x | 85.3（35.9） | 79.8（30.5） | 72.1（24.4） | 200 |
| whisper-turbo-en | 84.5（35.9） | 78.0（29.6） | 70.3（23.1） | 200 |
| sv2024-en | 83.9（34.8） | 76.7（28.1） | 71.5（24.6） | 200 |
| funasr-nano-en | 7.4（0.5） | 11.1（0.9） | 10.2（0.7） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：The Report is highly critical of almost every aspect of the present policy of the Executive towards Iraq and it urges an immediate change of direction；人工中文：该报告对行政当局目前对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。；原文译：该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方针。
  - cohere14：The report is highly critical of almost every aspect of the present policy of the executive toward I → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - app-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎各个方面都提出了严厉批评，并敦促立即改变方针。（94）
  - qwen3-asr-x：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - whisper-turbo-en：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - sv2024-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - funasr-nano-en： → （0）
- 原文：The crust is about 70 km thick on the near side and 100 km thick on the far side.；人工中文：地壳近侧厚约 70 公里，远侧厚约 100 公里。；原文译：近侧地壳厚度约为70公里，远侧厚度为100公里。
  - cohere14：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - app-en：The crust is about seventy kilometres thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为七十公里，远侧厚度为100公里。（93）
  - qwen3-asr-x：The crust is about seventy kilometers thick on the near side and a hundred kilometers thick on the f → 近侧地壳厚度约为七十公里，远侧厚度为一百公里。（93）
  - whisper-turbo-en：The crust is about 70 kilometers thick on the near side and 100 kilometers thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - sv2024-en：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - funasr-nano-en： → （0）
- 原文：He was greeted by Singapore's Deputy Prime Minister Wong Kan Seng and discussed trade and terrorism issues with the Singapore Prime Minister Lee Hsien；人工中文：他受到了新加坡副总理黄根成的欢迎，并与新加坡总理李显龙探讨了贸易和恐怖主义问题。；原文译：他受到了新加坡副总理黄建声的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。
  - cohere14：He was greeted by Singapore's deputy prime minister Wang Khan Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。（93）
  - app-en：He was greeted by Singapore's Deputy Prime Minister Wang Kan Seng and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - qwen3-asr-x：He was greeted by Singapore's Deputy Prime Minister Wang Kahin, saying, "and discussed trade and ter → 他受到了新加坡副总理王凯欣的迎接，并表示“与新加坡总理李显龙讨论了贸易和恐怖主义问题”。（89）
  - whisper-turbo-en：He was greeted by Singapore's Deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - sv2024-en：He was greeted by Singapore's Deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - funasr-nano-en：。 → 。（24）
- 原文：Everything in the Universe is made of matter. All matter is made of tiny particles called atoms.；人工中文：宇宙中的一切都由物质构成，而所有的物质都由被称为原子的微小粒子组成。；原文译：宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。
  - cohere14：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - app-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - qwen3-asr-x：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - whisper-turbo-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - sv2024-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - funasr-nano-en： → （0）

</details>

