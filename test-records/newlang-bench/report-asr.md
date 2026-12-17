# 新语言识别实测（FLEURS 真人朗读，印地/马来/老挝各 30 句，CI 电脑 4 线程 CPU）

每格：错误率（印地/马来按词，老挝按字） · 按字错误率 · 每句耗时 · 实时率。

| 模型 | hi | ms | lo |
|---|---|---|---|
| Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包） | **23.3%** · 字 12.4% · 7.83s · 0.641 | **29.9%** · 字 11.6% · 3.84s · 0.345 |  |
| Omnilingual 300M v2（int8） | **29.8%** · 字 12.7% · 1.50s · 0.123 | **29.6%** · 字 7.1% · 1.36s · 0.122 | **51.5%** · 字 51.5% · 1.68s · 0.126 |
| Omnilingual 1B v2（int8） | **18.0%** · 字 7.8% · 3.90s · 0.319 | **17.6%** · 字 4.0% · 3.50s · 0.314 | **48.6%** · 字 48.6% · 4.35s · 0.326 |
| Dolphin base（int8） | **33.7%** · 字 17.1% · 0.21s · 0.017 | **34.2%** · 字 16.0% · 0.18s · 0.017 | **50.8%** · 字 50.8% · 0.23s · 0.017 |
| Dolphin small（int8） | **46.6%** · 字 31.4% · 0.43s · 0.035 | **27.9%** · 字 13.7% · 0.38s · 0.034 | **44.3%** · 字 44.3% · 0.49s · 0.036 |
| Whisper small（指定语种） | **79.7%** · 字 64.2% · 6.64s · 0.544 | **24.3%** · 字 8.5% · 4.17s · 0.375 | **99.4%** · 字 99.4% · 7.25s · 0.542 |
| Whisper turbo（指定语种） | **65.1%** · 字 53.3% · 5.31s · 0.435 | **11.0%** · 字 4.3% · 3.84s · 0.345 | **106.3%** · 字 106.3% · 5.66s · 0.423 |

## 语种判断（每种语言 20 句，给出的标签分布）

| 方法 | hi | ms | lo | en | zh | th | vi | id |
|---|---|---|---|---|---|---|---|---|
| SenseVoice 标签（现有自动模式） | en 100% | en 100% | en 55%、yue 25%、zh 20% | en 100% | zh 100% | yue 55%、en 40%、ko 5% | yue 80%、zh 10%、en 10% | en 95%、zh 5% |
| Whisper tiny 语种识别（每句 0.34s） | hi 100% | id 50%、ms 15%、it 10%、ml 10% | th 60%、vi 20%、km 10%、en 5% | en 100% | zh 100% | th 100% | vi 100% | id 85%、jw 10%、ml 5% |
| Whisper base 语种识别（每句 0.50s） | hi 100% | ms 55%、id 45% | th 100% | en 100% | zh 100% | th 100% | vi 100% | id 95%、ms 5% |
| Whisper small 语种识别（每句 1.01s） | hi 90%、ur 10% | ms 75%、id 15%、jw 5%、si 5% | th 95%、nn 5% | en 100% | zh 100% | th 100% | vi 100% | id 95%、ms 5% |
| Qwen3-ASR 输出的 language | ? 100% | ? 100% | ? 100% | ? 100% |  | ? 100% | ? 100% | ? 100% |

## 加载与失败记录

- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包） hi 加载 3.6s
- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包） ms 加载 0.0s
- Omnilingual 300M v2（int8） hi 加载 1.2s
- Omnilingual 300M v2（int8） ms 加载 0.0s
- Omnilingual 300M v2（int8） lo 加载 0.0s
- Omnilingual 1B v2（int8） hi 加载 2.4s
- Omnilingual 1B v2（int8） ms 加载 0.0s
- Omnilingual 1B v2（int8） lo 加载 0.0s
- Dolphin base（int8） hi 加载 0.5s
- Dolphin base（int8） ms 加载 0.0s
- Dolphin base（int8） lo 加载 0.0s
- Dolphin small（int8） hi 加载 0.8s
- Dolphin small（int8） ms 加载 0.0s
- Dolphin small（int8） lo 加载 0.0s
- Whisper small（指定语种） hi 加载 1.7s
- Whisper small（指定语种） ms 加载 1.3s
- Whisper small（指定语种） lo 加载 1.2s
- Whisper turbo（指定语种） hi 加载 1.7s
- Whisper turbo（指定语种） ms 加载 1.6s
- Whisper turbo（指定语种） lo 加载 1.5s

## 示例（每种语言前 3 句）

**hi #1**
- 参考：कुछ अणुओं में अस्थिर केंद्रक होता है, जिसका मतलब यह है कि उनमें थोड़े या बिना किसी झटके से टूटने की प्रवृत्ति होती है,
- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包）：कुछ आंगों में आस्थिर केंद्रक होता है, जिसका मतलब यहां की उनमें थोड़े या बिना किसी झटके से टूटने की प्रवृत्ति होती है।
- Omnilingual 300M v2（int8）：कुछ अणुओं में आजसे केंद्रक होता है जिसका मतलब यहा कि उनमें थोड़े या बिना किसी झटके से टूटने की प्रवत्ति होती है
- Omnilingual 1B v2（int8）：कुछ अड़ुों में अस्थिर केंद्रक होता है जिसका मतलब यह ह कि उनमें थोड़े या बिना किसी झटके से टूटने की प्रवत्ती होती है
- Dolphin base（int8）：कुछ अड़ंगों में आज स्थि केंद्र होता है जिसका मतलब यहाँ कि उनमें थोड़े या बिना किसी झटके से टूटने की प्रवत्ति होती है
- Dolphin small（int8）：कुछ अण में अरकेंद्र होता है जिसका मतलब  कि उनमें थोड़ेया बिना किसी झटके से टूटने की प्रवत्ति होती है।
- Whisper small（指定语种）：कुچ आड़ूंवो में आजद्दर केंड़ा कोता है, जिस का मतला
- Whisper turbo（指定语种）：कुछ अणूओं में आजिस्तर केंद्रा कोता है जिसका मतलब यह

**hi #2**
- 参考：ग्रीनलैंड को बहुत कम जगह बसाया गया था. नॉर्स सगास में वे कहते हैं कि एरिक रेड हत्या के लिए आइसलैंड से निर्वासित किया गया था, और आगे पश्चिम की यात्रा करते समय, ग्रीनलैंड मिला जिसे ग्रीनलैंड नाम दिया गया.
- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包）：Greenland को बहुत कम जगह बसाया गया था। North सगास में वे कहते हैं कि Eric Red ध्यान के लिए Ice Land से निर्वासित किया गया था और आगे पश्चिम की यात्रा करते समय Greenland मिला जिसे Greenland nam दिया गया.
- Omnilingual 300M v2（int8）：ग्रीनलैंड को बहुतकम जगहब बसाया गया था नॉर्स सगा समय वे कहते हैं कि एरिक रेड हत्या के लिए आइसलैंड से निर्वासित किया गया था और आगे पश्चम की यात्रा करते समय ग्रीनलैंड मिला जिसे ग्रीनलैंड नाम दिया गया
- Omnilingual 1B v2（int8）：ग्रीनलैंड को बहुत कम जगह बसाया गया था नॉर्थ सगासमय वे कहते हैं कि एरिक रेड हत्या के लिए आइसलैंड से निर्वासित किया गया था और आगे पश्चिम की यात्रा करते समय ग्रीनलैंड मिला जिसे ग्रीनलैंड नाम दिया गया
- Dolphin base（int8）：ग्रीनलैंड को बहुत कम जगह बसाया गया था नोर्स सस कहते हैं कि  रेड हत्या के लिए आइसलैंड से निर्वाित किया गया था आगेपश्चिम की यात्रा करते समय रींड मिला जिस ग्रीनंड नाम दिया गया
- Dolphin small（int8）：ग्रीै कम ब गयाैश्चि समयग्ैेग्रीनैंड दिया गया
- Whisper small（指定语种）：ग्रील्लेंड को बहुत कम जग़ब बसाया गया था नोर्च शगास में भे कहते हैं के एरेक रेड
- Whisper turbo（指定语种）：ग्रीन लेंड को बहुत कम जगव बसाया गया था नौर्स सगास में वे कहते हैं कि एरिक रेड हत्य

**hi #3**
- 参考：ऐसी कोई वैश्विक परिभाषा नहीं है जिसके लिए निर्मित सामान एंटीक होते हैं. कुछ कर एजेंसियाँ 100 साल से पुराने सामान को एंटीक के तौर पर परिभाषित करती हैं.
- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包）：ऐसी कोई व्यस्पिक परिवाशा नहीं है, जिसके लिए निर्मित समान एंटिक होते हैं, कुछ कर एजेंसियां शासनालय से पुराने समान को एंटिक के तौर पर परिवाशित करती हैं.
- Omnilingual 300M v2（int8）：ऐसी कोई वैस्पिक परिवाषा नहीं हैं जिसके लिए निर्मित समान एंटिक होते हैं कुछ कर एजेंशिया शौ साल से पुरानी समान को एंटिक के तौर पर परिवाषित करती है
- Omnilingual 1B v2（int8）：ऐसी कोई वैसपिक परिवाषा नहीं हैं जिसके लिए निर्मित समान एंटीक होते हैं कुछकर एजेंसियाँ 1व साल से पुराने समान को एंटीक के तौर पर परिभाषित करती हैं
- Dolphin base（int8）：ऐसी कोई वापिक परिभाशा नहीं है, जिसके लिए निर्मित सामान एंिक होते हैं कुछ कर एजेशिया शव साल से पुराने सामान को एंटीिक के तौर पर परिवाित करती है।
- Dolphin small（int8）：इसी कोई वैस्पिक परि नहीं है जिसके लिए निर्मित समान एंिक होते हैं कुछ कर एजेंसयाश साल से पुरा सामान को एंटीिक के तौर पर प्रभाषित करती है।
- Whisper small（指定语种）：अएजेन्शिया शव साल से पुराने शमान को अन्पिक के तोर पर परवाशित करती है
- Whisper turbo（指定语种）：आईसी कोई वैस्पिक परिवाशा नहीं है जिसके लिए निर्मित समान एंटिक होते हैं कुछ कर एजेंशिय

**lo #1**
- 参考：ຫຼັງຈາກເຂື່ອນຖືກສ້າງຂຶ້ນໃນປີ 1963, ນໍ້າຖ້ວມຕາມລະດູການທີ່ກະຈາຍຕະກອນອອກໄປທົ່ວແມ່ນໍ້າກໍໄດ້ຢຸດລົງ.
- Omnilingual 300M v2（int8）：ลังจากเคือนถึกสานเข<unk>นในปี 1963 นําถอมตํานร<unk>การท<unk>กจายตระกรณออกไปทัวแม้นําก็ได่ย<unk>ดลง
- Omnilingual 1B v2（int8）：หลังจากคืกันถึกสางเข<unk>นในปี 1963 นําถอมตํมนร<unk>กกัรที่กระจายตะกรออกไปทั่วแม้นําก็ได้ย<unk>ดลก
- Dolphin base（int8）：หลังจาก ือອນ ึกสาร เข ใน ปี พัน  ๖๓ นําถ ตําการ ที่ กระจายกร ลง
- Dolphin small（int8）：หลังจาก คือ สารเข ใน ปี พันหก นําถม การ ที่ กระจายกร ออก ไป ถ่ว แม่น้ํา ก็ได้  หยุดลง
- Whisper small（指定语种）：หลังจากเรื่องถึกสายแข็นแน่ปี นิ้งภันการะ 63 นำทอมตำน
- Whisper turbo（指定语种）：LLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLLL

**lo #2**
- 参考：ທ່ານ Layton ໄດ້ຮຽກຮ້ອງໃຫ້ມີການປ່ຽນແປງກົດໝາຍດ້ານສະພາບແວດລ້ອມຂອງນັກອະນຸລັກນິຍົມໃນລະຫວ່າງການປະຊຸມກັບນາຍົກລັດຖະມົນຕີ, ເຊິ່ງໄດ້ຮຽກຮ້ອງໃຫ້ມີ “ການຮ່າງຄືນໃໝ່ຢ່າງລະອຽດ ແລະ ຄົບຖ້ວນ” ຂອງກົດໝາຍດ້ານສະພາບແວດລ້ອມຂອງພັກອະນຸລັກນິຍົມ.
- Omnilingual 300M v2（int8）：ທ່ານເລຕ<unk>ອນໄດ<unk>ຮຽກຮ<unk>ອງໃຫ<unk>ມີການປ່ຽນແປງກົດຫມາຍດ<unk>ານສະພາບແວດລ<unk>ອມຂອງນ<unk>ກອະນ<unk>ລ<unk>ກນ<unk>ຍົມໃນລະຫວ່າງການປະຊ<unk>ມກ<unk>ບນາຍົກລ<unk>ດຖະມົນຕີ ເຊ<unk>່ງໄດ<unk>ຮຽກຮ<unk>ອງໃຫ<unk>ມີການລ<unk>າງຄືນໃຫມ່ຢ່າງລະອຽດ ແລະ ຄົບຖ<unk>ວນຂອງກົດຫມາຍດ<unk>ານສະພາບແວດລ<unk>ອມຂອງພ<unk>ກອະນ<unk>ລ<unk>ກນ<unk>ຍົມ
- Omnilingual 1B v2（int8）：ທ່ານ ເລຕອນ ໄດ<unk>ຮຽກຮ<unk>ອງໃຫ<unk>ມີການປ່ຽນແປງກົດຫມາຍ ດ<unk>ານສະພາບແວດລ<unk>ອມຂອງນ<unk>ກອະນ<unk>ລ<unk>ກນ<unk>ຍົມໃນລະຫວ່າງການປະຊ<unk>ມກ<unk>ບນາຍົກລ<unk>ດຖະມົນຕີ ເຊ<unk>່ງໄດ<unk>ຮຽກຮ<unk>ອງໃຫ<unk>ມີການລ<unk>າງຄືນໃຫມ່ຢ່າງລະອຽດ ແລະ ຄົບຖ<unk>ວນຂອງກົດຫມາຍ ດ<unk>ານສະພາບແວດລ<unk>ອມຂອງພ<unk>ກອະນ<unk>ລ<unk>ກນ<unk>ຍົມ
- Dolphin base（int8）：ທ່ານເລຕ້ອນ ໄດ້ ແຮກຮ້ອງ ໃຫ້ ມີການ ປ່ຽນແປງ ກົດາຍ ດ້ານ ສະພາແວດລ້ອມ ຂອງ ນັກອຸລັກ ຍິຍົມ ໃນ ລະຫວ່າງ ການປະຊຸມ ກັບ นายາຍົກລັດຖະມົນຕີ.ເຊິ່ງໄດ້ ແຮຽກຮ້ອງ ໃຫ້ ມີ ການ ລ້າງຄືນ ໄຫມ່ ຢ່າງ ລະອຽດ ແລະ ຄົບຖ້ວນ ຂອງ ກົດາຍ ດ້າ ສະພາແວດລ້ອມ ຂອງ ພັກ ອຸລັກ ຍົມ.
- Dolphin small（int8）：ທ່ານ ເລຕອນ ໄດ້ ແຮກຮ້ອງ ໃຫ້ ມີ ການປຽນແປງ ກົດຫມາຍ ດ້ານ ສະພາະແວດລ້ອມ ຂອງ ນັກອະນຸລັກນິຍົມ ໃນ ລະຫວ່າງ ການປະຊຸມ ກັບ ນາຍົກລັດຖະມົນຕີ ເຊຶ່ງ ໄດ້ ແຮຽກຮ້ອງ ໃຫ້ ມີ ການ ລ້າງຄືນ ໃຫມ່ ຢ່າງ ລະອຽດ ແລະ ຄົບຖ້ວນ ຂອງ ກົດຫມາຍ ດ້ານ ສະພາແວດລ້ອມ ຂອງ ພັກ ອະນຸລັກນິຍົມ.
- Whisper small（指定语种）：ท่านเลต้นได้แห่งห้องให้มีการเป็นแปลงกดมายด้านสภาวแวดลมของหนักอันหุลักนิยุมในระวางการประสุมกับนายโยกรัฐมนตีซึ่งได้แห่งห้องให้มีการล่างคืนใหม่ยังระยี่แอดและคบ
- Whisper turbo（指定语种）：ทานเลตอน ได้หยกห้อง ใหมีการเป็นเป็นแปลงกฎหมาย ด้านสภาพแวดลอม ของ นักอนุรักนิยม ในระวางการปัสสม กับ นายโยกรธมนตี ซึ่งได้หยกห้อง ใหมีการล่างคคืน ไม่ยัง ยังล

**lo #3**
- 参考：ທ່າທາງຂອງຝູງສິງໂຕຄືກັນກັບຝູງໝາປ່າ ຫຼື ຝູງໝາ, ແຕ່ໜ້າແປກໃຈທີ່ສັດທີ່ມີພຶດຕິກຳຄ້າຍຄືກັບສິງໂຕ (ແຕ່ບໍ່ແມ່ນແມວໂຕໃຫຍ່ໆ) ກໍຍັງເປັນເຫຍື່ອໃຫ້ແກ່ພວກມັນ.
- Omnilingual 300M v2（int8）：ທ່າຖ<unk>າງຂອງຟ<unk>ງຊ<unk>ງໂຕຄືກ<unk>ນກ<unk>ບຟ<unk>ງມາປາ ລືບຟ<unk>ງມາແຕ່ຫນາແປກໃຈທີ່ສ<unk>ດທີ່ມີຜ<unk>ຕ<unk>ກ<unk>າຂາຍຄືກ<unk>ບສ<unk>ງໂຕ ແຕ່ບ<unk>່ແມ່ນແມວຕົວໃຫຍາໃຫຍ ວ<unk>ຍ<unk>ງເປ<unk>ນເຍີໃຫ<unk>ກ່ຝົງມ<unk>ນ
- Omnilingual 1B v2（int8）：ຖ<unk>າຖ<unk>າງຂອງຟູງຊ<unk>ງໂຕຄືກ<unk>ນກ<unk>ບຟູງມາປາ ຫ<unk>ື ຟູງມາ ແຕ່ຫນາແປກໃຈທີ່ສ<unk>ດທີ່ມີພ<unk>ດຕ<unk>ກ<unk>າຂາຍຄືກ<unk>ບຊ<unk>ງໂຕ ແຕ່ບ<unk>່ແມ່ນແມໂຕໃ່ ກະຍ<unk>ງເປ<unk>ນເຫຍື<unk>ອໃຫ<unk>ແກ່ພວກມ<unk>ນ
- Dolphin base（int8）：ທ່າຖາວ  ຂອງ ຟູງ ສິງໂຕ ຫື້ກ ກັບຟุ้งມາ ป่า ເລືກຟุ้งງມາ ຕຫນ ໄປໃຈ ທີ່ສັດ ທີ່ ມີ พฤติกรรมໍາຂາຍ ຄີ ກັບ ສິງໂโต   ບໍ່ມນແ ຍໆຍເຍ ແ .
- Dolphin small（int8）：ท่าທ້າ  ฟุ้งสิໂโตື້ັບ ฟุ้งມາป่า ືฟุ้งມາ ຕ ຫນຈ  ซั  มี พฤติกรรมขายกับັບ ซิงໂโต แต่ ใหญ่ เหื่อ
- Whisper small（指定语种）：ถ้าท่าของฟุงสิงโตรหือกับฟุงมาป่าหรือกฟุงมาแต่หน้าแป่กใจที่สัตว์ที่มีประติ
- Whisper turbo（指定语种）：ทาทาของฟงซิงโต หือกันกับฟงมาปา เลือกฟงมา แต่หนาแปลกใจทีสัตร์ที่มีพทิกรร

**ms #1**
- 参考：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan dari Perlawanan.
- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包）：Bella tidak dapat mengambil ubah yang diperlukan untuk menahan seekian yang kerana ia telah dihararkan dari pelawanan.
- Omnilingual 300M v2（int8）：beliau tidak dapat mengebir ubat yang diperlukan untuk menahan sekitnya kerana ia telah diharamkan dari pelawanan
- Omnilingual 1B v2（int8）：beliau tidak dapat mengambir ubat yang diperlukan untuk menahan sekitnya kerana ia telah diharamkan dari pelawanan
- Dolphin base（int8）：Beliau tidak dapat mengambilbit ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan dari perlawanan.
- Dolphin small（int8）：Beliau tidak dapat mengambil ubat yang diperlukan untuk menahan sakitnya kerana ia telah diharamkan dari perlawanan.
- Whisper small（指定语种）：Beliau tidak dapat mengubah ubat yang diperlukan untuk melahan sekejapnya kerana ia telah diharamkan dari pelawanan.
- Whisper turbo（指定语种）：Beliau tidak dapat mengambil ubat yang diperlukan untuk melahan sakitnya kerana ia telah diharamkan dari perlawanan.

**ms #2**
- 参考：Mereka biasnya mempunyai makanan istemewa, minuman dan tawaran hiburan, untuk memastikan tetamu berada dalam mood yang baik dan mengekalkan mereka di premis.
- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包）：Mereka biasanya mempunyai makanan istimewa, minuman dan tawaran hiburan untuk memastikan detamu berada dalam mood yang baik dan mengakalkan mereka di premises.
- Omnilingual 300M v2（int8）：mereka biasanya mempunyai makanan istimewah minuman dan tauran hiburan untuk memastikan tertamu berada dalam mut yang baik dan mengekalkan mereka di premis
- Omnilingual 1B v2（int8）：mereka biasanya mempunyai makanan istimewah minuman dan tawaran hiburan untuk memastikan tertamu berada dalam mud yang baik dan mengekalkan mereka di premis
- Dolphin base（int8）：Mereka biasanya mempunyai makanan istimewah, minuman dan tawaran hiburan untuk memastikan tetamu berada dalammuodd yang baik dan mengekalkan mereka diprimis.
- Dolphin small（int8）：Mereka biasanya mempunyai makanan istimewa, minuman dan tawaran hiburan untuk memastikan tetamu berada dalam mood yang baik dan mengekalkan mereka di premis.
- Whisper small（指定语种）：Mereka biasanya mempunyai makanan istimewa, minuman dan tauran hiburan untuk memastikan tetamu berada dalam mod yang baik dan mengekalkan mereka di premise.
- Whisper turbo（指定语种）：Mereka biasanya mempunyai makanan istimewa, minuman dan tawaran hiburan untuk memastikan tetamu berada dalam mood yang baik dan mengekalkan mereka di premis.

**ms #3**
- 参考：Kini, satu-satunya serangga yang tidak boleh melipat sayapnya adalah pepatung dan lalat mayfly.
- Qwen3-ASR-0.6B（int8，不指定语种，韩语高质量档同一个包）：Kini satu-satunya serangga yang tidak boleh melipat sayamnya adalah pepatong dan lalat mayfly.
- Omnilingual 300M v2（int8）：kini satu-satunya serangga yang tidak boleh melipat sayapnya adalah pepatung dan lalat mafli
- Omnilingual 1B v2（int8）：kini satu-satunya serangga yang tidak boleh melipat sayabnya adalah pepatung dan lalat mayfli
- Dolphin base（int8）：Kini, satu-satu  serangga yang tidak boleh melipat sayapnya adalah pepatung dan lalatMaflight.
- Dolphin small（int8）：Kini, satu- satunya serangga yang tidak boleh mepat sayapnya adalah pepatung dan lalatMaflight.
- Whisper small（指定语种）：Kini, satu-satunya serangga yang tidak boleh melepat sayapnya adalah pepatong dan lalat Mei Fly.
- Whisper turbo（指定语种）：Kini, satu-satunya serangga yang tidak boleh melipat sayapnya adalah pepatung dan lalat mayfly.

CPU：4 核                               Intel(R) Xeon(R) 6975P-C
