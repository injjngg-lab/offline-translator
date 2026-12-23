## ms：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **84.78**（100 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | 句数 |
|---|---|---|
| whisper-turbo | 82.1（28.0） | 100 |
| mswhisper-medium-v2 | 81.5（27.4） | 100 |
| mswhisper-turbo-v3 | 80.3（26.6） | 100 |
| scicom-tdt | 80.0（25.6） | 100 |
| scicom-ctc | 78.9（23.7） | 100 |
| mswhisper-small-v3-pad30 | 78.4（24.6） | 100 |
| mswhisper-small-v3 | 77.8（24.4） | 100 |
| omni1b | 77.0（22.6） | 100 |
| mswhisper-base | 72.2（21.3） | 100 |
| omni300 | 71.4（17.5） | 100 |
| mswhisper-tiny | 59.2（13.9） | 100 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：Gereja yang lebih tradisional sering mengadakan Malam Paskah pada malam Sabtu pada hujung minggu Easter, dengan para penganut yang bersorak tepat jam ；人工中文：更传统的教堂常常在复活节周末的周六晚上举行复活节守夜活动，会众通常在午夜钟声敲响之时涌入庆典，庆祝基督的复活。；原文译：更为传统的教会通常在复活节周末的星期六晚上举行复活节之夜，信徒们会在午夜十二点整高呼欢庆，以庆祝基督的复活。
  - whisper-turbo：Gereja yang lebih tradisional sering mengadakan malam pascah, Pada malam Sabtu pada hujung Minggu Ea → 更为传统的教会常常举办复活节后夜活动。在复活节周末的星期六夜晚，信徒们会在午夜12点30分齐声欢呼，以迎接基督的复活。（87）
  - mswhisper-medium-v2：Gereja yang lebih tradisional sering mengadakan malam pasca, Pada malam Sabtu pada hujung minggu ist → 较为传统的教会常常举行复活夜礼。在周末的周六夜晚，信徒们会在午夜12点准时高呼，以迎接基督的复活。（85）
  - mswhisper-turbo-v3：Gereja yang lebih tradisional sering mengadakan malam pascah, Pada malam Sabtu pada hujung minggu is → 较为传统的教会常常举办复活节之夜。在周末的星期六夜晚，信徒们会在午夜12点整高呼欢庆，以迎接基督的复活。（86）
  - scicom-tdt：Gereja yang lebih tradisional seri mengadakan malam paskah, Pada malam Sabtu pada hujung minggu iste → 更传统的系列教会会举办复活节之夜。在周末的星期六夜晚，信徒们会在午夜12点30分齐声欢呼，以庆祝基督的复活。（85）
  - scicom-ctc：Gereja yang lebih tradisional ser mengadakan malam paskah, Pada malam Sabtu pada hujung minggu Iah,  → 较为传统的教会会举行复活节之夜。在周末的星期六夜晚，信徒们会在午夜12点整高呼欢庆，以庆祝基督的复活。（85）
  - mswhisper-small-v3-pad30：Gereja yang lebih tradisional mengadakan malam pasca, Pada malam Sabtu pada hujung minggu, Isti deng → 更为传统的教会会举行后夜礼。在周末的星期六夜晚，伊斯蒂与信徒们会在午夜12点整高呼欢庆，以庆祝基督的复活。（80）
  - mswhisper-small-v3：Gereja yang lebih tradisional, maaf, mengadakan malam pasca, Pada malam Sabtu pada hujung minggu Eas → 更传统的教会，抱歉，会举行后夜礼。在复活节周末的周六夜晚，信徒们会在午夜12点整高呼庆祝基督复活。（81）
  - omni1b：Gereja yang lebih tradisional seri mengadakan malam paskah, Pada malam sabtu pada hujung minggu iste → 更传统的系列教会会举办复活节之夜。在周末的星期六夜晚，教友们与信徒们齐声欢呼，定在午夜十二点庆祝基督的复活。（82）
  - mswhisper-base：Geraja yang lebih tradisional daripada malam pasca, Pada malam Sabtu pada hujung minggu is the denga → 比后夜更为传统的聚会，在周末的周六夜晚，由那些领唱者于午夜12点准时高呼，以宣告基督的复活。（67）
  - omni300：Gereja yang lebih tradisional seri mengadakan malam paskah, Pada malam sabtu pada hujung minggu iste → 更传统的系列教会会举办复活节之夜。在周末的星期六晚上，信徒们会在午夜十二点整高呼庆祝，以纪念基督的复活。（83）
  - mswhisper-tiny：Geri yang lebih tradisional sangat mengadakan malam pasca, Pada malam 1 pada hujung minggu isteri de → 更为传统的团体会举办后夜聚会。在周末的第一天晚上，妻子们与同伴们会在午夜12点30分聚集起来，为唤醒基督而活动。（63）
- 原文：Institut Keadilan dan Demokrasi Haiti telah merujuk kepada kajian bebas yang mencadangkan bahawa batalion pengaman keselamatan PBB Nepal membawa penya；人工中文：海地正义与民主研究所 (Haitian Institute for Justice and Democracy) 引用的独立研究表明，是尼泊尔的联合国维和部队在不知情的情况下将这种疾病带到了海地。；原文译：海地正义与民主研究所援引了一项独立研究，该研究表明，尼泊尔联合国安全维和部队的营曾无意中将这种疾病带到了海地。
  - whisper-turbo：Institut Keadilan dan Demokrasi Haiti telah merujuk kepada kajian bebas yang mencadangkan bahawa Bat → 海地正义与民主研究所援引了一项独立研究，该研究表明，尼泊尔联合国安全维持部队营在不知情的情况下将这种疾病带到了海地。（87）
  - mswhisper-medium-v2：Institut Keadilan dan Demokrasi Haiti telah merujuk kepada kajian bebas yang mencadangkan bahawa bat → 海地正义与民主研究所援引了一项独立研究，该研究表明，尼泊尔联合国安全维和部队旅在不知情的情况下将这种疾病带到了海地。（86）
  - mswhisper-turbo-v3：Institut Keadilan dan Demokrasi Haiti telah merujuk kepada kajian bebas yang mencadangkan bahawa Bat → 海地正义与民主研究所援引了一项独立研究，该研究表明，尼泊尔联合国安全维持部队营在不知情的情况下将这种疾病带到了海地。（87）
  - scicom-tdt：Institut Keadilan dan Demokrasi telah merujuk kepada kajian bebas yang mencadangkan bahawa batalian  → 正义与民主研究所参考了一项独立研究，该研究表明联合国维和部队纳波尔小队在不知情的情况下将这种疾病带到了那里。（79）
  - scicom-ctc：Institut Kadilan dan Demokrasi Haiaiti telah merujuk kepada kajian bebas yang mencadangkan bahawa ba → 海伊蒂公正与民主研究所参考了一项独立研究，该研究表明联合国纳波尔安全维和人员将这种疾病带到了海伊蒂，而他们并未察觉。（80）
  - mswhisper-small-v3-pad30：Institut Keadilan dan Demokrasi Haiti telah merujuk kepada kajian bebas yang mencadangkan bahawa bat → 海地正义与民主研究所援引了一项独立研究，该研究表明，联合国尼泊尔安全部队的营曾无意中将这种疾病带到了海地。（84）
  - mswhisper-small-v3：Institut Keadilan dan Demokrasi Haiti telah merujuk kepada kajian bebas yang mencadangkan bahawa bat → 海地正义与民主研究所援引了一项独立研究，该研究表明，联合国尼泊尔安全部队的营曾无意中将这种疾病带到了海地。（84）
  - omni1b：Institut keadilan dan demokrasi hiti telah merujuk kepada kerjian bebas yang mencedangkan bahawa bat → 零正义与民主研究所已援引自由事件，指出尼泊尔PBB安全护卫营将这种疾病带到了海地，而他们并未意识到。（73）
  - mswhisper-base：Yang sedikit keadilan dan demokras yang Haiti telah merujuk kepada kajian Bebas yang mencerangkan ba → 海地所援引的自由研究中所揭示的少量正义与民主，进一步表明，BBB安全保卫营也把那种疾病带到了海地，这一点也已为人所知。（60）
  - omni300：Institut keadil andan demokrasi haiti telmerujuk kepada kajian bebas yang mencedangkan bahwa batalia → 海地民主司法研究所指的是一项独立研究，该研究表明，PBB安全部队的部署使这种疾病传入海地却未被察觉。（67）
  - mswhisper-tiny：Yang setidak ada lendang demokrasi hai title-modulation kepada kerajaan Bebas yang mencadangkan baha → 至少民主的兰当，对自由政府进行标题调制，这表明这些联合国安全从业者的取消是最具影响力的，即附加标题在边缘。（41）
- 原文：Arus Trafik merupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan interaksi yang berlangsung antara satu sama lain.；人工中文：交通流量研究的是驾驶员和车辆在两点之间的运动，以及它们之间的相互作用。；原文译：交通流是对个体驾驶员与车辆在两点之间移动以及彼此之间发生的相互作用的研究。
  - whisper-turbo：Arus trafik merupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan  → 交通流是对个体驾驶员与车辆在两点之间移动以及彼此之间相互作用的研究。（89）
  - mswhisper-medium-v2：Arus trafik merupakan kajian tentang pergerakan pemandu individu dan keneraan antara dua titik dan i → 交通流是对个体驾驶员的移动以及两点之间的空间流动，以及彼此之间发生的交互作用的考察。（84）
  - mswhisper-turbo-v3：Arus trafik merupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan  → 交通流是对个体驾驶员与车辆在两点之间移动以及彼此之间相互作用的研究。（89）
  - scicom-tdt：Arus trafik merupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan  → 交通流是对个体驾驶员与车辆在两点之间移动以及彼此之间相互作用的研究。（89）
  - scicom-ctc：Arus trafik merupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan  → 交通流是对个体驾驶员与车辆在两点之间移动以及彼此之间相互作用的研究。（89）
  - mswhisper-small-v3-pad30：Arus Trafik merupakan kajian tentang pergerakan pemandu individu dan keneraan antara dua titik dan i → 交通流是对个体驾驶员在两个点之间的移动以及彼此之间发生的交互作用的考察。（84）
  - mswhisper-small-v3：Arus Trafik merupakan kajian tentang pergerakan pemandu individu dan keneraan antara dua titik dan i → 交通流是对个体驾驶员在两个点之间的移动以及彼此之间发生的交互作用的考察。（84）
  - omni1b：Arus trafik merupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan  → 交通流是对个体驾驶员与车辆在两点之间移动以及彼此之间发生的相互作用的研究。（89）
  - mswhisper-base：Arus trafik melupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan  → 交通流量忽略了关于个体驾驶员与车辆在两点之间移动以及彼此之间发生的互动的研究。（83）
  - omni300：Arus trafik menupatkan keajian tentang pegerakkan pemandu idividu dan kenderaan antara dua titik dan → 交通流量研究涉及个人驾驶员与车辆在两点之间的移动，以及彼此之间发生的相互作用。（91）
  - mswhisper-tiny：Arostrafik merupakan kajian tentang pergerakan pemandu individu dan kenderaan antara dua titik dan i → 交通流研究是关于个体驾驶员与车辆在两点之间移动以及彼此之间发生的交互作用的探讨。（89）
- 原文：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan dari Perlawanan.；人工中文：他一直无法用药物来缓解疼痛，因为比赛禁止参赛者服用这些药物。；原文译：他无法服用所需的药物来缓解疼痛，因为该药物在Perlawanan中被禁止。
  - whisper-turbo：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan  → 他无法服用所需的药物来缓解疼痛，因为该药物已被禁止参赛。（87）
  - mswhisper-medium-v2：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan  → 他无法服用所需的药物来缓解疼痛，因为该药物已被禁止参赛。（87）
  - mswhisper-turbo-v3：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan  → 他无法服用所需的药物来缓解疼痛，因为该药物已被禁止参赛。（87）
  - scicom-tdt：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan  → 他无法服用所需的药物来缓解疼痛，因为该药物已被禁止参赛。（87）
  - scicom-ctc：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan  → 他无法服用所需的药物来缓解疼痛，因为该药物已被禁止参赛。（87）
  - mswhisper-small-v3-pad30：Beliau tidak dapat menambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan d → 他无法服用用来缓解疼痛所需的药物，因为该药物已被禁止参赛。（84）
  - mswhisper-small-v3：Beliau tidak dapat menambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan d → 他无法服用用来缓解疼痛所需的药物，因为该药物已被禁止参赛。（84）
  - omni1b：Beliau tidak dapat mengambil ubat yang diperlukan untuk melahan sakitnya kerana ia telah diharamkan  → 他无法服用所需的药物来缓解他的疼痛，因为该药物已被禁止在比赛中使用。（89）
  - mswhisper-base：Beliau tidak dapat menemui ubat yang diperlukan untuk menariknya kerana ia telah diharamkan dari per → 他未能找到所需的药物来将其拉回，因为它已被禁止参加比赛。（65）
  - omni300：Beliau tidak dapat mengambir ubat yang diperlukan untuk mengahan sakitnya kerana ia telah diharamkan → 他无法服用治疗其疼痛所需的药物，因为该药物已被禁止在药房出售。（82）
  - mswhisper-tiny：Beliau tidak dapat menambil ubat yang diperlukan untuk menaruh sakitnya kerana ia telah diharamkan d → 他无法服用治疗自己疼痛所需的药物，因为该药物已被禁止使用。（84）

</details>

