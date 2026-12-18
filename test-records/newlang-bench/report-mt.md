# 离线翻译对比（FLEURS/FLoRes 人工参考译文，12 个方向 × 10 句，CI 电脑 2 线程，每个模型单独一台）

chrF 和 COMET 越高越好（COMET 满分 100，85 以上算很好）。耗时是每句平均。

| 模型 | 平均 COMET | 平均 chrF | 每句耗时 | 首字延迟 | 加载 |
|---|---|---|---|---|---|
| Hy-MT3-1.8B Q4_K_M | 82.8 | 45.5 | 4.67s | 1.19s | 0.7s |
| Hy-MT3-7B Q4_K_M | 84.8 | 48.1 | 19.57s | 4.93s | 3.2s |

## 各方向 COMET / chrF

| 方向 | Hy-MT3-1.8B Q4_K_M | Hy-MT3-7B Q4_K_M |
|---|---|---|
| zh→hi | 75.5 / 48.2 | 75.5 / 46.2 |
| zh→ms | 86.2 / 53.3 | 85.9 / 54.3 |
| zh→lo | 72.4 / 29.7 | 82.2 / 37.5 |
| en→hi | 79.0 / 45.7 | 81.0 / 53.1 |
| en→ms | 86.7 / 59.7 | 89.2 / 63.1 |
| en→lo | 76.1 / 31.7 | 80.1 / 42.1 |
| hi→zh | 85.3 / 29.2 | 86.3 / 32.5 |
| hi→en | 89.9 / 65.3 | 89.5 / 59.6 |
| ms→zh | 86.1 / 36.8 | 87.2 / 36.0 |
| ms→en | 87.5 / 66.2 | 87.8 / 64.5 |
| lo→zh | 84.9 / 29.4 | 85.8 / 33.2 |
| lo→en | 83.9 / 51.2 | 86.4 / 55.1 |

## 示例（每方向第 1 句）

**zh→hi** 原文：浪漫主义具有很强的文化决定论色彩。这源于歌德、费希特和施莱格尔等作家。
- 参考：रूमानियत में सांस्कृतिक नियतिवाद का बड़ा तत्व था, जो गोएथे, फिच्ते और श्लेगल जैसे लेखकों से लिया गया.
- Hy-MT3-1.8B Q4_K_M：रोमांटिकवाद में बहुत ही प्रबल सांस्कृतिक निर्धारणवादी रंग है। यह गोएथ, फेइश्ट और श्लेगर जैसे लेखकों से उत्पन्न हुआ है।
- Hy-MT3-7B Q4_K_M：रोमांटिसिज्म में संस्कृति-निर्धारणवाद का प्रबल रंग है। यह गोएथे, फिशर और श्लेगल जैसे लेखकों से उत्पन्न हुआ है।

**zh→ms** 原文：浪漫主义具有很强的文化决定论色彩。这源于歌德、费希特和施莱格尔等作家。
- 参考：Romantisme mempunyai unsur besar determinisme budaya, terinspirasi oleh penulis seperti Goethe, Fichte, dan Schlegel.
- Hy-MT3-1.8B Q4_K_M：Romantisme mempunyai ciri-ciri determinisme budaya yang kuat. Ini berasal daripada penulis-penulis seperti Goethe, Fichte dan Schlegel.
- Hy-MT3-7B Q4_K_M：Romantisme mempunyai sifat determinisme budaya yang sangat kuat. Ini berpunca daripada penulis-penulis seperti Goethe, Fichte dan Schlegel.

**zh→lo** 原文：浪漫主义具有很强的文化决定论色彩。这源于歌德、费希特和施莱格尔等作家。
- 参考：ການຂຽນເລື່ອງໃນເຊີງຄວາມຮັກ ມີສ່ວນປະກອບທີ່ສຳຄັນຂອງກຳນົດນິຍົມທາງວັດທະນະທຳ ຊຶ່ງໄດ້ມາຈາກນັກຂຽນຕ່າງໆເຊັ່ນ: (ເກເທີ) Goethe, ຟິດເທີ (Fichte) ແລະ ສະເລເຈວ (Schlegel).
- Hy-MT3-1.8B Q4_K_M：ລັດທິຮູບເງົາມີສີສັນການກຳນົດທາງວັດທະນະທຳທີ່ແຂງແຮງ. ສິ່ງນີ້ເກີດມາຈາກນັກຂຽນເຊັ່ນ ເອັກທອ, ເຟິດຊ໌ຕ໌ ແລະ ເຊລລາເກີລ.
- Hy-MT3-7B Q4_K_M：ລັດທິຣໂອແມນຕິກມີລັກສະນະກຳນົດນິຍົມທາງວັດທະນະທຳຢ່າງເຂັ້ມຂຸ້ນ. ສິ່ງນີ້ມາຈາກນັກຂຽນເຊັ່ນ ໂກເທ, ເຟິຊເຕ ແລະ ຊໄລເກີ.

**en→hi** 原文：Romanticism had a large element of cultural determinism, drawn from writers such as Goethe, Fichte, and Schlegel.
- 参考：रूमानियत में सांस्कृतिक नियतिवाद का बड़ा तत्व था, जो गोएथे, फिच्ते और श्लेगल जैसे लेखकों से लिया गया.
- Hy-MT3-1.8B Q4_K_M：रोमांटिसिज्म में सांस्कृतिक निर्धारण की प्रवृत्ति का महत्वपूर्ण योगदान था; इसका आधार गोएथे, फिच्टे एवं श्लेगेल जैसे लेखकों के विचारों पर आधारित था।
- Hy-MT3-7B Q4_K_M：रोमांटिसिज्म में सांस्कृतिक निर्धारणवाद का बड़ा तत्व था; यह गोएथे, फिचे एवं श्लेगेल जैसे लेखकों से प्राप्त हुआ।

**en→ms** 原文：Romanticism had a large element of cultural determinism, drawn from writers such as Goethe, Fichte, and Schlegel.
- 参考：Romantisme mempunyai unsur besar determinisme budaya, terinspirasi oleh penulis seperti Goethe, Fichte, dan Schlegel.
- Hy-MT3-1.8B Q4_K_M：Romantisme mempunyai unsur-unsur determinisme budaya yang penting, yang dipinjam daripada penulis-penulis seperti Goethe, Fichte, dan Schlegel.
- Hy-MT3-7B Q4_K_M：Romantisme mengandungi unsur yang besar berkaitan dengan determinisme budaya, yang diambil daripada penulis-penulis seperti Goethe, Fichte, dan Schlegel.

**en→lo** 原文：Romanticism had a large element of cultural determinism, drawn from writers such as Goethe, Fichte, and Schlegel.
- 参考：ການຂຽນເລື່ອງໃນເຊີງຄວາມຮັກ ມີສ່ວນປະກອບທີ່ສຳຄັນຂອງກຳນົດນິຍົມທາງວັດທະນະທຳ ຊຶ່ງໄດ້ມາຈາກນັກຂຽນຕ່າງໆເຊັ່ນ: (ເກເທີ) Goethe, ຟິດເທີ (Fichte) ແລະ ສະເລເຈວ (Schlegel).
- Hy-MT3-1.8B Q4_K_M：ຄວາມເປັນເຕັມແບບໂຣແມັງສະກິດມີອົງປະກາຍທາງວັດທະນະທຳທີ່ຫຼາຍ ເຊິ່ງໄດ້ຮັບຈາກນັກຂຽນຕ່າງໆ ເຊັ່ນ ໂກເອດ, ຟິຊເອລ, ແລະ ເຊລເກລ.
- Hy-MT3-7B Q4_K_M：ລັດທິຣໍແມນຕິກມີອົງປະກອບສ່ວນໃຫຍ່ຂອງລັດທິກຳນົດທາງວັດທະນະທຳ ເຊິ່ງຮັບແຮງບັນດານໃຈມາຈາກນັກຂຽນຕ່າງໆ ເຊັ່ນ ໂກເທ, ຟິຊເຕ ແລະ ຊເລເກລ.

**hi→zh** 原文：रूमानियत में सांस्कृतिक नियतिवाद का बड़ा तत्व था, जो गोएथे, फिच्ते और श्लेगल जैसे लेखकों से लिया गया.
- 参考：浪漫主义具有很强的文化决定论色彩。这源于歌德、费希特和施莱格尔等作家。
- Hy-MT3-1.8B Q4_K_M：浪漫主义中存在着文化宿命论这一重要要素，它取自戈埃特、菲奇特和斯莱格尔等作家。
- Hy-MT3-7B Q4_K_M：浪漫主义中带有相当浓厚的文化宿命论成分，这一成分源自歌德、菲希特和施莱格尔等作家。

**hi→en** 原文：रूमानियत में सांस्कृतिक नियतिवाद का बड़ा तत्व था, जो गोएथे, फिच्ते और श्लेगल जैसे लेखकों से लिया गया.
- 参考：Romanticism had a large element of cultural determinism, drawn from writers such as Goethe, Fichte, and Schlegel.
- Hy-MT3-1.8B Q4_K_M：In Romanticism, cultural determinism was a major element, borrowed from writers such as Goethe, Fichte, and Schlegel.
- Hy-MT3-7B Q4_K_M：In Romanticism, there was a strong element of cultural determinism, which was drawn from writers such as Goethe, Fichte, and Schlegel.

**ms→zh** 原文：Romantisme mempunyai unsur besar determinisme budaya, terinspirasi oleh penulis seperti Goethe, Fichte, dan Schlegel.
- 参考：浪漫主义具有很强的文化决定论色彩。这源于歌德、费希特和施莱格尔等作家。
- Hy-MT3-1.8B Q4_K_M：浪漫主义具有重大的文化决定论要素，其灵感来源于歌德、费希特和施莱格尔等作家。
- Hy-MT3-7B Q4_K_M：浪漫主义具有强烈的文化决定论因素，其灵感源自歌德、费希特和施莱格尔等作家。

**ms→en** 原文：Romantisme mempunyai unsur besar determinisme budaya, terinspirasi oleh penulis seperti Goethe, Fichte, dan Schlegel.
- 参考：Romanticism had a large element of cultural determinism, drawn from writers such as Goethe, Fichte, and Schlegel.
- Hy-MT3-1.8B Q4_K_M：Romanticism has a significant element of cultural determinism, inspired by writers such as Goethe, Fichte, and Schlegel.
- Hy-MT3-7B Q4_K_M：Romanticism has strong elements of cultural determinism, and it was inspired by writers such as Goethe, Fichte, and Schlegel.

**lo→zh** 原文：ການຂຽນເລື່ອງໃນເຊີງຄວາມຮັກ ມີສ່ວນປະກອບທີ່ສຳຄັນຂອງກຳນົດນິຍົມທາງວັດທະນະທຳ ຊຶ່ງໄດ້ມາຈາກນັກຂຽນຕ່າງໆເຊັ່ນ: (ເກເທີ) Goethe, ຟິດເທີ (Fichte) ແລະ ສະເລເຈວ (Schlegel).
- 参考：浪漫主义具有很强的文化决定论色彩。这源于歌德、费希特和施莱格尔等作家。
- Hy-MT3-1.8B Q4_K_M：在爱情题材写作中，蕴含着文化意识形态形成的关键要素，这些要素来自诸如歌德、费希特和施莱格尔等不同作家。
- Hy-MT3-7B Q4_K_M：在爱情领域中书写故事，是文化规范的重要组成部分，这些内容源自歌德、费希特和施莱格尔等不同作家。

**lo→en** 原文：ການຂຽນເລື່ອງໃນເຊີງຄວາມຮັກ ມີສ່ວນປະກອບທີ່ສຳຄັນຂອງກຳນົດນິຍົມທາງວັດທະນະທຳ ຊຶ່ງໄດ້ມາຈາກນັກຂຽນຕ່າງໆເຊັ່ນ: (ເກເທີ) Goethe, ຟິດເທີ (Fichte) ແລະ ສະເລເຈວ (Schlegel).
- 参考：Romanticism had a large element of cultural determinism, drawn from writers such as Goethe, Fichte, and Schlegel.
- Hy-MT3-1.8B Q4_K_M：Writing stories of love has an important component of cultural norms, which came from various writers such as: Goethe, Fichte, and Schlegel.
- Hy-MT3-7B Q4_K_M：Writing stories about love constitutes an important component of cultural norms, which originated from various writers such as Goethe, Fichte, and Schlegel.
