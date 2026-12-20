## en：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **88.75**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| app-en | 85.8（35.9） | 77.5（29.2） | 71.6（25.5） | 200 |
| pk-unified-en | 85.4（36.2） | 79.6（31.3） | 71.4（26.1） | 200 |
| pk110m-tdt-en | 85.1（35.4） | 76.2（27.9） | 67.8（21.9） | 200 |
| pk110m-ctc-en | 84.4（33.9） | 74.7（26.1） | 65.6（21.6） | 200 |
| pk-ultra-en | 84.2（34.6） | 72.0（24.7） | 62.3（20.8） | 200 |
| vnx-beam-en | 83.8（34.7） | 74.9（27.2） | 67.7（23.5） | 200 |
| sv2024-en | 83.7（34.5） | 76.6（28.3） | 71.1（25.1） | 200 |
| zip-giga-en | 83.5（32.4） | 68.6（22.4） | 64.1（18.3） | 200 |
| voxnexus-en | 83.3（33.9） | 73.6（25.7） | 65.8（23.3） | 200 |
| moon2-base-en | 79.7（32.3） | 54.4（16.7） | 48.2（13.9） | 200 |
| moon-medium-en | 79.7（30.3） | 62.9（18.4） | 60.3（15.7） | 200 |
| moon-small-en | 76.4（29.5） | 59.4（15.9） | 56.7（14.1） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：The Report is highly critical of almost every aspect of the present policy of the Executive towards Iraq and it urges an immediate change of direction；人工中文：该报告对行政当局目前对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。；原文译：该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。
  - app-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - pk-unified-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - pk110m-tdt-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - pk110m-ctc-en：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - pk-ultra-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - vnx-beam-en：The report is highly critical of the almost every aspect of the prison policy of the executive towar → 该报告对行政部门针对伊拉克的监狱政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（92）
  - sv2024-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - zip-giga-en：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - voxnexus-en：The report is highly critical of the almost every aspect of the prison policy of the executive towar → 该报告对行政部门针对伊拉克的监狱政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（92）
  - moon2-base-en：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - moon-medium-en：The report is highly critical of the almost every aspect of the present policy of the executive towa → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
  - moon-small-en：The report is highly critical of almost every aspect of the present policy of the executive towards  → 该报告对行政部门目前针对伊拉克政策的几乎每一个方面都提出了严厉批评，并敦促立即改变方向。（95）
- 原文：The crust is about 70 km thick on the near side and 100 km thick on the far side.；人工中文：地壳近侧厚约 70 公里，远侧厚约 100 公里。；原文译：近侧地壳厚度约为70公里，远侧厚度为100公里。
  - app-en：The crust is about seventy kilometres thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为七十公里，远侧厚度为100公里。（93）
  - pk-unified-en：The crust is about seventy kilometers thick on the near side and a hundred kilometers thick on the f → 近侧地壳厚度约为七十公里，远侧厚度为一百公里。（93）
  - pk110m-tdt-en：The crust is about seventy kilometers thick on the near side and one hundred kilometers stick on the → 近侧地壳厚度约为七十公里，远侧则有一百公里。（91）
  - pk110m-ctc-en：The crust is about seventy kilometers thick on the near side and one hundred kilometers stick on the → 近侧地壳厚度约为七十公里，远侧则有一百公里。（91）
  - pk-ultra-en：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - vnx-beam-en：The crust is about 70-kilometer stick on the near side and 100-kilometer stick on the far side. → 地壳在近侧约70公里，在远侧约100公里。（75）
  - sv2024-en：The crust is about 70 km thick on the near side and 100 km thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - zip-giga-en：The crust is about seventy kilometer stick on the near side and a hundred kilometer stick on the far → 地壳在近侧约七十公里厚，在远侧约一百公里厚。（92）
  - voxnexus-en：The crust is about 70 kilometer stick on the near side and 100-kilometer stick on the far side. → 地壳在近侧约70公里厚，在远侧约100公里厚。（93）
  - moon2-base-en：The crust is about 70 km/stick on the near side and 100 kmstick on the far side. → 近侧地壳厚度约为70公里/棒，远侧为100公里/棒。（82）
  - moon-medium-en：The crust is about 70 kilometers thick on the near side and 100 kilometers thick on the far side. → 近侧地壳厚度约为70公里，远侧厚度为100公里。（93）
  - moon-small-en：The crust is about seventy kilometers thick on the near side and a hundred kilometers thick on the f → 近侧地壳厚度约为七十公里，远侧厚度为一百公里。（93）
- 原文：He was greeted by Singapore's Deputy Prime Minister Wong Kan Seng and discussed trade and terrorism issues with the Singapore Prime Minister Lee Hsien；人工中文：他受到了新加坡副总理黄根成的欢迎，并与新加坡总理李显龙探讨了贸易和恐怖主义问题。；原文译：他受到了新加坡副总理黄建声的迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。
  - app-en：He was greeted by Singapore's Deputy Prime Minister Wang Kan Seng and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - pk-unified-en：He was greeted by Singapore's Deputy Prime Minister Wang Khan Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - pk110m-tdt-en：He was greeted by Singapore's deputy prime minister Wang Kan Seng and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李显龙就贸易与恐怖主义问题进行了讨论。（92）
  - pk110m-ctc-en：He was greeted by Singapore's deputy Prime Minister Wang Kan Sang and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李显龙就贸易与恐怖主义问题进行了讨论。（92）
  - pk-ultra-en：He was greeted by Singapore's deputy Prime Minister Wang Khan Sang and discussed trade and terrorism → 他受到了新加坡副总理王堪桑的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（91）
  - vnx-beam-en：He was greeted by Singapore's Deputy Prime Minister Wang Khan Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - sv2024-en：He was greeted by Singapore's Deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - zip-giga-en：He was greeted by singapore's deputy prime minister wang khan sang and discussed trade and terrorism → 他受到了新加坡副总理王健生迎接，并与新加坡总理李显龙讨论了贸易与恐怖主义问题。（92）
  - voxnexus-en：He was greeted by Singapore's Deputy Prime Minister Wang Kan Seng and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（92）
  - moon2-base-en：He was greeted by Singapore's Deputy Prime Minister Wang Kang-sing and discussed trade and terrorism → 他受到了新加坡副总理王康星的迎接，并与新加坡总理李哈辛隆就贸易与恐怖主义问题进行了讨论。（91）
  - moon-medium-en：He was greeted by Singapore's deputy Prime Minister Wang Kang Seng and discussed trade and terrorism → 他受到了新加坡副总理王康盛的迎接，并与新加坡总理李哈辛讨论了贸易与恐怖主义问题。在，去吧。（83）
  - moon-small-en：He was greeted by Singapore's deputy Prime Minister Wang Kan Sang and discussed trade and terrorism  → 他受到了新加坡副总理王建盛的迎接，并与新加坡总理李哈辛讨论了贸易与恐怖主义问题。（92）
- 原文：Everything in the Universe is made of matter. All matter is made of tiny particles called atoms.；人工中文：宇宙中的一切都由物质构成，而所有的物质都由被称为原子的微小粒子组成。；原文译：宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。
  - app-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - pk-unified-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - pk110m-tdt-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - pk110m-ctc-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - pk-ultra-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - vnx-beam-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - sv2024-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - zip-giga-en：Everything in the universe is made of matter all matter is made of tiny particles called atoms → 宇宙中的一切都是由物质构成的，所有物质都由被称为原子的微小粒子构成。（96）
  - voxnexus-en：Everything in the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙中的一切都是由物质构成的。所有物质都由被称为原子的微小粒子构成。（96）
  - moon2-base-en：The rethink of the universe is made of matter. All matter is made of tiny particles called atoms. → 宇宙的重新思考由物质构成。所有物质都由被称为原子的微小粒子构成。（88）
  - moon-medium-en：Everything in the universe is made of matter. All matter is made of tiny particles called that → 宇宙中的一切都是由物质构成的。所有物质都由被称为……的微小粒子构成（93）
  - moon-small-en：Everything in the universe is made of matter. All matter is made of tiny particles, called deaf. → 宇宙中的一切都是由物质构成的。所有物质都由微小的粒子构成，这些粒子被称为“聋”。（88）

</details>

