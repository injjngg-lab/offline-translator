# 新语言朗读实测（CI 电脑 CPU 4 线程）

回听错误率：合成语音再识别回来与原文比较（印地/马来按词，老挝按字），越低越清楚；印地/马来回听用 Qwen3-ASR，老挝用 Omnilingual 1B（本身识别就有误差，只作相对比较）。实时率 < 1 才能边合成边播。

| 语言 | 模型 | 回听错误率 | 每句耗时 | 实时率 |
|---|---|---|---|---|
| hi | Supertonic 3（印地 hi；马来借印尼 id） | 6.7% | 0.57s | 0.15 |
| hi | MMS 印地 hin | 23.3% | 0.54s | 0.15 |
| ms | Supertonic 3（印地 hi；马来借印尼 id） | 13.2% | 0.47s | 0.11 |
| ms | Supertonic 3（马来按未知语言 na） | 17.0% | 0.51s | 0.12 |
| ms | MMS 马来 zlm | 15.1% | 0.56s | 0.14 |
| ms | MMS 印尼 ind 念马来语 | 24.5% | 0.61s | 0.14 |
| lo | Supertonic 3（马来按未知语言 na） | 100.0% | 0.51s | 0.19 |
| lo | MMS 老挝 lao | 56.1% | 0.43s | 0.15 |

## 回听结果

- hi Supertonic 3（印地 hi；马来借印尼 id）：माफ़ कीजिए, सबसे नज़दीकी मेट्रो स्टेशन कहाँ है? → माफ़ कीजिए सबसे नजदीकी मेट्रो स्टेशन कहां है?
- hi Supertonic 3（印地 hi；马来借印尼 id）：यह कितने का है? क्या थोड़ा सस्ता कर सकते हैं? → ये कितने का है, क्या थोड़ा सस्ता सकते हैं?
- hi Supertonic 3（印地 hi；马来借印尼 id）：मुझे कल सुबह हवाई अड्डे जाना है। → मुझे कल सुबह हवाई अड्डे जाना है.
- hi Supertonic 3（印地 hi；马来借印尼 id）：माफ़ कीजिए, मैं समझ नहीं पाया। कृपया थोड़ा धीरे बोलिए। → माफ़ कीजिए, मैं समझ नहीं पाया। कृपया थोड़ा धीरे बोलिए।
- hi Supertonic 3（印地 hi；马来借印尼 id）：आज रात मेरे साथ रुकोगी? मुझे तुम्हारी बहुत याद आ रही है। → आज रात मेरे साथ रुकोगी, मुझे तुम्हारी बहुत याद आ रही है.
- hi Supertonic 3（印地 hi；马来借印尼 id）：होटल का कमरा बहुत अच्छा है, लेकिन एयर कंडीशनर काम नहीं कर रहा। → होटल का कमरा बहुत अच्छा है, लेकिन एयर कंडीशनर काम नहीं कर रहा।
- hi Piper 印地 pratham：माफ़ कीजिए, सबसे नज़दीकी मेट्रो स्टेशन कहाँ है? → （没有合成出声音）
- hi Piper 印地 rohan：माफ़ कीजिए, सबसे नज़दीकी मेट्रो स्टेशन कहाँ है? → （没有合成出声音）
- hi MMS 印地 hin：माफ़ कीजिए, सबसे नज़दीकी मेट्रो स्टेशन कहाँ है? → पुमाफ की जे सबसे नजदीकी मेट्रो स्पेशल कहा है.
- hi MMS 印地 hin：यह कितने का है? क्या थोड़ा सस्ता कर सकते हैं? → ए कितने का है क्या थोड़ा सा साक्षात्कार सत्य है
- hi MMS 印地 hin：मुझे कल सुबह हवाई अड्डे जाना है। → मुझे कल सुबह हवाई आटे जाना है.
- hi MMS 印地 hin：माफ़ कीजिए, मैं समझ नहीं पाया। कृपया थोड़ा धीरे बोलिए। → माफ कीजिए, मैं समझ नहीं पाया, कृपया थोड़ा धीरे बोलिए.
- hi MMS 印地 hin：आज रात मेरे साथ रुकोगी? मुझे तुम्हारी बहुत याद आ रही है। → आज रात मेरे साथ रुकोगी, मुझे तुम्हारी बहुत याद आ रही है.
- hi MMS 印地 hin：होटल का कमरा बहुत अच्छा है, लेकिन एयर कंडीशनर काम नहीं कर रहा। → फॉर्टल का कमरा बहुत अच्छा है, लेकिन एयर कंडीशनर काम नहीं कर रहा।
- ms Supertonic 3（印地 hi；马来借印尼 id）：Maaf, di manakah stesen kereta api bawah tanah yang paling dekat? → Maaf, dimanakah stesen kereta api bawah tanah yang paling dekat?
- ms Supertonic 3（印地 hi；马来借印尼 id）：Berapa harga ini? Boleh kurang sedikit? → berapa harga ini boleh kurang sedikit
- ms Supertonic 3（印地 hi；马来借印尼 id）：Saya perlu ke lapangan terbang esok pagi. → Saya perlu kelapangan terbang esok pagi.
- ms Supertonic 3（印地 hi；马来借印尼 id）：Maaf, saya tidak faham. Boleh cakap perlahan sikit? → Maaf saya tidak faham, boleh cakap perlahan si kit?
- ms Supertonic 3（印地 hi；马来借印尼 id）：Malam ni awak nak tidur dengan saya tak? Saya rindu sangat. → Malam ni awak nak tidur dengan saya tak, saya rindu sangat.
- ms Supertonic 3（印地 hi；马来借印尼 id）：Bilik hotel ini sangat selesa, tetapi penghawa dingin tidak berfungsi. → bilik hotel ini sangat selesa tetapi pengawasan dingin tidak berfungsi.
- ms Supertonic 3（马来按未知语言 na）：Maaf, di manakah stesen kereta api bawah tanah yang paling dekat? → Maaf, di mana kashtesen kereta api bawah tanah yang paling dekat.
- ms Supertonic 3（马来按未知语言 na）：Berapa harga ini? Boleh kurang sedikit? → berapa harga ini borang sedikit
- ms Supertonic 3（马来按未知语言 na）：Saya perlu ke lapangan terbang esok pagi. → Saya perlu ke lapangan terbang esok pagi.
- ms Supertonic 3（马来按未知语言 na）：Maaf, saya tidak faham. Boleh cakap perlahan sikit? → maaf saya tidak faham boleh cakap perlahan si kit
- ms Supertonic 3（马来按未知语言 na）：Malam ni awak nak tidur dengan saya tak? Saya rindu sangat. → Malam nih awak nanti dur dengan saya tak, saya rindu sangat.
- ms Supertonic 3（马来按未知语言 na）：Bilik hotel ini sangat selesa, tetapi penghawa dingin tidak berfungsi. → bilik hotel ini sangat selesa tetapi penghawa dingin tidak berfungsi
- ms Piper 印尼语念马来语：Maaf, di manakah stesen kereta api bawah tanah yang paling dekat? → （没有合成出声音）
- ms MMS 马来 zlm：Maaf, di manakah stesen kereta api bawah tanah yang paling dekat? → Maaf dimanakah stesen kereta api bawa tanah yang paling dekat.
- ms MMS 马来 zlm：Berapa harga ini? Boleh kurang sedikit? → berapa harga ini boleh kurang sedikit.
- ms MMS 马来 zlm：Saya perlu ke lapangan terbang esok pagi. → Saya pelu ke lapangan terbang Esok pagi.
- ms MMS 马来 zlm：Maaf, saya tidak faham. Boleh cakap perlahan sikit? → Maaf saya tidak paham, boleh cakap perlahan sikut.
- ms MMS 马来 zlm：Malam ni awak nak tidur dengan saya tak? Saya rindu sangat. → Malam nih awak nak tidur dengan saya tati saya rindu sangat.
- ms MMS 马来 zlm：Bilik hotel ini sangat selesa, tetapi penghawa dingin tidak berfungsi. → Bilik hotel ini sangat selesa tetapi penghawa dingin tidak berfungsi.
- ms MMS 印尼 ind 念马来语：Maaf, di manakah stesen kereta api bawah tanah yang paling dekat? → Maas, di mana kasus tesen kereta api bawah tanah yang paling dekat.
- ms MMS 印尼 ind 念马来语：Berapa harga ini? Boleh kurang sedikit? → berapa harga ini memulih kurang sedikit.
- ms MMS 印尼 ind 念马来语：Saya perlu ke lapangan terbang esok pagi. → Saya perlu kelapangan terbang esok pagi.
- ms MMS 印尼 ind 念马来语：Maaf, saya tidak faham. Boleh cakap perlahan sikit? → Maf, saya tidak faham, boleh cakap perlahan, sikit.
- ms MMS 印尼 ind 念马来语：Malam ni awak nak tidur dengan saya tak? Saya rindu sangat. → Malam ini awak nak tidur dengan sayat tak sayar rindu sangat.
- ms MMS 印尼 ind 念马来语：Bilik hotel ini sangat selesa, tetapi penghawa dingin tidak berfungsi. → Bilik hotel ini sangat selesa tetapi pengawasan dingin tidak bersungsi.
- lo Supertonic 3（马来按未知语言 na）：ຂໍໂທດ, ສະຖານີລົດໄຟທີ່ໃກ້ທີ່ສຸດຢູ່ໃສ? → a to oi hokabe wordev
- lo Supertonic 3（马来按未知语言 na）：ອັນນີ້ລາຄາເທົ່າໃດ? ຫຼຸດໄດ້ບໍ່? → and doki drowd up a you
- lo Supertonic 3（马来按未知语言 na）：ມື້ອື່ນເຊົ້າຂ້ອຍຕ້ອງໄປສະໜາມບິນ. → otowatadnoniaj
- lo Supertonic 3（马来按未知语言 na）：ຂໍໂທດ, ຂ້ອຍບໍ່ເຂົ້າໃຈ. ກະລຸນາເວົ້າຊ້າໆແດ່. → o the door crow on no dur you own
- lo Supertonic 3（马来按未知语言 na）：ຄືນນີ້ນອນນຳກັນບໍ່? ຂ້ອຍຄິດຮອດເຈົ້າຫຼາຍ. → erporuro ufqayo
- lo Supertonic 3（马来按未知语言 na）：ຫ້ອງໂຮງແຮມນີ້ດີຫຼາຍ ແຕ່ແອບໍ່ເຢັນ. → ea abotereyerbeguin
- lo MMS 老挝 lao：ຂໍໂທດ, ສະຖານີລົດໄຟທີ່ໃກ້ທີ່ສຸດຢູ່ໃສ? → ຂ<unk>ໂທບສະຖານີລກໄຟທີ່ໃກ<unk>ທີ່ສ<unk>ດຢູ່ສາຍ
- lo MMS 老挝 lao：ອັນນີ້ລາຄາເທົ່າໃດ? ຫຼຸດໄດ້ບໍ່? → ອ<unk>ນນີ<unk>ລາຄາເທົ່າໃດຈົດໄດ<unk>ບອກ
- lo MMS 老挝 lao：ມື້ອື່ນເຊົ້າຂ້ອຍຕ້ອງໄປສະໜາມບິນ. → ມื<unk>อອື່ນເศົ<unk>າຂອຍຕ<unk>ອງໄປຊํາບ<unk>ນ
- lo MMS 老挝 lao：ຂໍໂທດ, ຂ້ອຍບໍ່ເຂົ້າໃຈ. ກະລຸນາເວົ້າຊ້າໆແດ່. → ຂ<unk>ໂທດຂ<unk>ອຍບ<unk>່ເຂົ<unk>າໃຈຕນາເວົາຊາດແດ່
- lo MMS 老挝 lao：ຄືນນີ້ນອນນຳກັນບໍ່? ຂ້ອຍຄິດຮອດເຈົ້າຫຼາຍ. → ຄືຫນີ<unk>ກນົນກ<unk>ນບ<unk>່ຂ່ອຍຄ<unk>ດທອດເຈົ<unk>າຫລາຍ
- lo MMS 老挝 lao：ຫ້ອງໂຮງແຮມນີ້ດີຫຼາຍ ແຕ່ແອບໍ່ເຢັນ. → ຂອງໂຮງແຮມຫນີ<unk>ຕີຫ<unk>າຍ ແຕ່ແອ<unk>ບ<unk>່ເຢ<unk>ນ