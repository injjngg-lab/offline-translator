# 离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）

数据：release speech-e2e 的 real-{lang} 真人录音，每个语料最多 100 句（固定种子），干净录音（另测外放/嘈杂时单列一表），Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。
指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。

## 印地语（hi）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | commonvoice | conv_hindi | csfleurs_hineng | indicvoices_conv | indicvoices_r | lahaja | mucs_hinglish | shrutilipi | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| indicconf600-hi | 29.7 | 20.8（17.5） | 21.7 | 12.9（6.4） | 11.4（3.7） | — | 33.5（44.0） | 15.3（6.1） | 13.0（4.8） | 10.8（4.1） | 60.8（59.3） | 15.9（7.8） | 0.080 | 675.7 | 800 |
| indicconf-hi | 35.1 | 22.7（21.0） | 22.7 | 8.9（4.7） | 5.6（1.5） | 54.3（57.7） | 29.8（41.4） | 17.4（7.3） | 5.9（2.5） | 16.0（7.6） | 62.7（59.2） | 3.7（0.0） | 0.072 | 137.5 | 45 |
| **omni1b** | 40.2 | 33.5（25.0） | 35.1 | 23.8（12.7） | 33.5（20.2） | — | 35.2（43.3） | 30.3（15.8） | 24.1（8.1） | 24.6（9.6） | 66.2（62.8） | 43.3（29.3） | 0.179 | 1032.3 | 800 |
| **omni300** | 51.9 | 46.7（32.9） | 48.4 | 44.1（27.9） | 48.1（29.5） | — | 40.2（45.0） | 46.6（22.3） | 36.1（14.3） | 39.4（21.5） | 72.9（64.9） | 59.5（38.9） | 0.151 | 365.9 | 800 |
| omni300-deva | 失败：没有结果 | | | | | | | | | | | | | |
| omni1b-deva | 失败：没有结果 | | | | | | | | | | | | | |
| shruti-hi | 失败：没有结果 | | | | | | | | | | | | | |
| lekhan-hi | 失败：没有结果 | | | | | | | | | | | | | |
| whisper-turbo | 失败：没有结果 | | | | | | | | | | | | | |
| whisper-hi-base | 失败：OSError: vasista22/whisper-hindi-base is not a local folder and is not a valid model identifier listed on 'https://huggingface.co/models'
If this is a private r | | | | | | | | | | | | | |
| whisper-hi-small | 失败：没有结果 | | | | | | | | | | | | | |
| whisper-hi-medium | 失败：没有结果 | | | | | | | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| indicconf600-hi | 20.8（800） | 41.0（800） | 61.1（800） | 37.3 | 54.9 | 67.4 | 82.7 | 0.080 |
| indicconf-hi | 22.7（45） | nan（0） | nan（0） | nan | nan | nan | nan | 0.072 |
| **omni1b** | 33.5（800） | 47.9（800） | 63.2（800） | 46.9 | 55.5 | 63.2 | 85.7 | 0.180 |
| **omni300** | 46.7（800） | 67.1（800） | 78.7（800） | 64.3 | 75.4 | 81.3 | 92.7 | 0.151 |

| 候选 | 删字率 | 插字率 | 空结果 | 错文字 | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| indicconf600-hi | 2.1% | 3.4% | 0 | 0 | 2.19 | AI4Bharat IndicConformer 600M 多语 CTC 支（第三方 sherpa 转换，印地语词表掩码，int8），MIT |
| indicconf-hi | 3.9% | 2.6% | 1 | 0 | 0.84 | AI4Bharat IndicConformer 印地语 CTC（第三方 sherpa 转换，只留印地语输出层，int8），MIT |
| omni1b | 3.7% | 3.1% | 0 | 乌尔都/阿拉伯文 55、孟加拉文 7、古吉拉特文 7、泰卢固文 2、古木基文 5 | 1.95 | App 现用高质量档：Omnilingual 1B CTC v2 int8 |
| omni300 | 5.3% | 3.3% | 0 | 乌尔都/阿拉伯文 99、古吉拉特文 15、孟加拉文 8、泰卢固文 2、卡纳达文 2、古木基文 3 | 0.89 | App 现用标准档：Meta Omnilingual ASR 300M CTC v2 int8（1600 语） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：यह कहते हुए कि वे चीन के आर्थिक उत्पादन के आधार पर बनाए जाएँगे, उन्होंने कटौती के लिए कोई आँकड़ा निर्धारित नहीं किया.
  - indicconf600-hi（0%）：यह कहते हुए कि वे चीन के आर्थिक उत्पादन के आधार पर बनाए जाएंगे उन्होंने कटौती के लिए कोई आंकड़ा निर्धारित नहीं किया
  - omni1b（0%）：यह कहते हुए कि वे चीन के आर्थिक उत्पादन के आधार पर बनाए जाएंगे उन्होंने कटौती के लिए कोई आंकड़ा निर्धारित नहीं किया
  - omni300（0%）：यह कहते हुए कि वे चीन के आर्थिक उत्पादन के आधार पर बनाए जाएंगे उन्होंने कटौती के लिए कोई आँकड़ा निर्धारित नहीं किया
- **fleurs** 参考：पुलिस अधीक्षक चंद्र शेखर सोलंकी ने कहा कि आरोपी ढके हुए चेहरे के साथ अदालत में पेश हुए थे.
  - indicconf600-hi（11%）：पुलिस अधीक्षक चंद्रशेखर सोलंकी ने कहा कि आरोपी ढके हुए चेहरे के साथ अदालत में पेश हुए थे
  - omni1b（5%）：पुलिस अधीक्षक चंद्र शेखर सोलंकी ने कहा कि आरोपी ढके हुए चहरे के साथ अदालत में पेश हुए थे
  - omni300（100%）：پولیس ادیشک چندر شیکھر سولنکی نے کہا کہ آروپی ڈھکے ہوئے چہرے کے ساتھ عدالت میں پیش ہوئے تھے
- **commonvoice** 参考：महाराष्ट्र: पंकजा मुंडे समेत फडणवीस सरकार के कई मंत्री चुनाव हारे
  - indicconf600-hi（0%）：महाराष्ट्र पंकजा मुंडे समेत फडणवीस सरकार के कई मंत्री चुनाव हारे
  - omni1b（27%）：महाराष्ट्र पंकजा मुंडे समेत फडनवी सरकारके कई मंत्री चुनाव हारे
  - omni300（9%）：महाराष्ट्र पंकजा मुंडे समेत फडनवीस सरकार के कई मंत्री चुनाव हारे
- **commonvoice** 参考：मैंने तुम्हारी चिट्ठी का जवाब नहीं दिया क्योंकि मैं बहुत बिज़ी था।
  - indicconf600-hi（0%）：मैंने तुम्हारी चिट्ठी का जवाब नहीं दिया क्योंकि मैं बहुत बिजी था
  - omni1b（17%）：मैंने तुम्हारी चिट्टी का जवाब नहीं दिया क्योंकि मैं बहुत बीजी था
  - omni300（92%）：مینे तुम्ہारी چिटٹی کा जवاब نہیں दیयا क्यوंकि मैں बहुत بीसی थھا
- **conv_hindi** 参考：और यहाँ आप अगर management का बात भी अगर बोलेंगे mam की यहाँ पे mamREIT में आपका जो भी आप करेंगे mam बहुत professional होता है mam वहाँ पे बहुत अच्छे से लोग यहाँ पे काम करते हैं। किन भाई अगर आप directlyकरने जाएंगे तो वहाँ पे क्या होगा?
  - indicconf-hi（55%）：और यहा पेप मैनेजमेंट का बात भी बोलेंगे माम की यहा पे ट में आप जो भी आप करेंगे माम बोहोत प्रोोफेश्नली होता है माम वहा पे बहोत अच्छे से लोग यहाँ पे काम करते है
- **conv_hindi** 参考：हाँ, तो sir actually हमारा जो insurance company है, वो home insurance में जो,
  - indicconf-hi（57%）：हा तो सिर एक्टुअली हमारा जो इंश्योरेंस कम्पनी है वो होम इंश्योरेंस में जो अ
- **csfleurs_hineng** 参考：Vatican City की population लगभग 800 है. यह world का सबसे कम population वाला सबसे छोटा independent nation है.
  - indicconf600-hi（47%）：वैटिकन सिटी की पॉपुलेशन लगभग एट हंड्रेड है यह वर्ल्ड का सबसे कम पॉपुलेशन वाला सबसे छोटा इंडिपेंडेंट नेशन है
  - omni1b（47%）：वैटिकन सिटी की पॉप्ुलेशन लगभग एठ हंड्रेड है यह वर्ल्ड का सबसे कम पॉप्युलेशन वाला सबसे छोटा इंडिपेंडेंट नेशन है
  - omni300（47%）：वैटिकन सिटी की पॉपुलेशन लगभग ए हंडड है यह वर्ल्ड का सबसे कम पॉपुलेशन वाला सबसे छोटा इंडिपेंडेंट नेशन है
- **csfleurs_hineng** 参考：वर्तमान senator और अर्जेंटीना की प्रथम महिला क्रिस्टीना Fernandez de Kirchner ने कल शाम ब्यूनस आयर्स से 50 किलोमीटर (31 मील) दूर शहर ला प्लाटा में अपने presidential candidacy की घोषणा की।
  - indicconf600-hi（44%）：वर्तमान सेनेटर और अर्जेंटीना की प्रथम महिला क्रिस्टीना फर्नेंडेज ड कर्शनर ने कल शाम ब्योनस एरिस से फिफ्टी किलोमीटर थर्टी वन माइल दूर शहर लाप्लाटा में अपने प्रेसिडेंशियल कैंडिडेसी की घोषणा की
  - omni1b（56%）：वर्तमान सेनेटर और आर्जेंटीना की प्रथम महिला क्रिस्टीना फर्नैंडेज डिकर्शनर नेकलशम बयोनोस एरिस से फिफ्टी किलोमीटर थरटी वन माइल दूर शहर लाप्लाटा में अपने प्रेसिडेंशल कैंडिडेसी की घोषणा की
  - omni300（62%）：वर्तमान सेनेटर और आर्जेंटीना की प्रथम महिला क्रिस्टिना फर्नांडेस डिकर्शनर निकल्शम ब्योनोसएरिस से फिफटी किलॉमीटर थटीवन माइल दूर शहर लाप्लाटा में आपने प्रेसिडेंशियल कॅंडिडसी की घोषणा की
- **indicvoices_conv** 参考：हैलो हाँ कौन
  - indicconf600-hi（100%）：ह कन
  - omni1b（100%）：lo con
  - omni300（100%）：con
- **indicvoices_conv** 参考：हाँ जी अपने नया सैलून खोला है क्या
  - indicconf600-hi（25%）：हा जी आपने नया सैलून खोला है क्या
  - omni1b（25%）：हाँ जी आपने नया सेलून खोला है क्या
  - omni300（62%）：हाँ जी आपने नया सेलून खोलाए ग्या
- **indicvoices_r** 参考：मुंबई में कल मौसम कैसा रहेगा
  - indicconf600-hi（0%）：मुंबई में कल मौसम कैसा रहेगा
  - omni1b（33%）：मुंबई में कल मौसम कैसा रहे गा
  - omni300（0%）：मुंबई में कल मौसम कैसा रहेगा
- **indicvoices_r** 参考：हमारे देश में मूर्ति पूजा बहुत ही प्रचलित है हम नवरात्री के समय गणेश पूजन के समय मूर्ति को मूर्ति का स्थापन करते हैं और उसी की पूजा करते हैं जो विभिन्न प्रकार के
  - indicconf600-hi（21%）：हमारे देश में मूर्ति पूजा बहुत ही प्रचलित है हम अ नवरात्रि के समय गणेश पूजा के समय अः मूर्ति को अ मूर्ति का स्थापन करते हैं और उससे पूजा करते हैं जो विभिन्न प्रकार के
  - omni1b（18%）：हमारे देश में मूर्ति पूजा बहुत ही प्रचलित है हम नवरात्री के समय या गरीश पूजं के समय मूर्ति को मूर्ति का स्थापन करते हैं और ि पूजा करते हैं जो वभिननत प्रकार के
  - omni300（35%）：हमारे देश में मूर्ती पूजा बहुत ही प्रचलित है हमह नवरात्री के समय या गरीश पूजा ंके समय ह मूर्ती को मूर्ती का स्थापन करते हैं और क्सिक पूजा करते हैं जो वभिन प्रकार के
- **lahaja** 参考：मेरा ए पी वाई पेंशन राशि दिखाएँ मेरा पी आर ए एन नम्बर फ़ाइव नाइन फ़ोर फ़ाइव सिक्स थ्री एट सिक्स नाइन नाइन फ़ाइव सिक्स है
  - indicconf600-hi（4%）：मेरा ए पी वाई पेंशन राशि दिखाएँ मेरा पी आर ए एन नंबर फाइव नाइन फोर फाइव सिक्स थ्री एट सिक्स नाइन नाइन फाइव सिक्स है
  - omni1b（31%）：मेरा ए पीवाई पेंशन राशी दिखाएँ मेरा पीआर एएन नंबर फाइव नाइन फोर फाइव सिक्स थ्री एट सिक्स नाइन नाइन फाइव सिक्स है
  - omni300（54%）：मेरा ए पी वाई पेंशन राषी दिखाए मेरा पी आरए एन नंबर फा नाइन फर फ सकस थरी ए सकस नाइन नाइन फाइ सिकस है
- **lahaja** 参考：इकोप झील वर्तमान में कई मछली पकड़ने वाले सहकारी
  - indicconf600-hi（22%）：कोप झील वर्तमान में कई मछली पकड़ने वाले शहाकारी
  - omni1b（44%）：इकोप झील वर्तमान मे की मछली पकनने वाली सहकारी
  - omni300（100%）：ఇకోబ్ జీల్ వర్తమాన్మె కయి మచ్లీ పకణనేవాలి సహకారి
- **mucs_hinglish** 参考：ऊपरी आधा भाग सम्पर्कों को दर्शाता है
  - indicconf600-hi（29%）：ऊपरी आधा भाग संपर्कों को दर्शाता है ब
  - omni1b（14%）：ऊपरी आधा भाग संपर्कों को दर्शाता है
  - omni300（43%）：ऊपरी आधाभाग संपर्कों को दर्शाता है
- **mucs_hinglish** 参考：अब एक उदाहरण देखते हैं
  - indicconf600-hi（20%）：अब एक उदाहरण देखते हैं म
  - omni1b（0%）：अब एक उदाहरण देखते हैं
  - omni300（60%）：आबेक उधाहरण देखते हैं
- **shrutilipi** 参考：हालांकि कोरोना वायरस के संक्रमण को देखते हुए इंदौर में निकलने वाली वैष्विक ख्याति प्राप्त गेर को इस वर्ष निरस्त कर दिया गया है
  - indicconf600-hi（17%）：को हालांकि कोरोना वायरस के संक्रमण को देखते हुए इंदौर में निकलने वाली वैश्विक ख्याति प्राप्त गैर को इस वर्ष निरस्त कर दिया गया
  - omni1b（25%）：हालाँकि कोरोना वायरस के संक्रमण को देखते हुए इन दौर में निकलने वाली वैश्वयख्याती प्राप्त गैर को इस वर्ष निरस् कर दिया गया है
  - omni300（33%）：हालाकि कोरोना वाइरस के संक्रमण को देखते हुए इनदॉर मे निकरने वाली वैश्विक ख्याति प्राप्त गैर को इस वर्ष निरस् कर दिया गया है
- **shrutilipi** 参考：नगर निकाय अध्यक्ष के लिये अधिसूचना एक फरवरी को जारी की जायेगी और मतदान सात फरवरी को होगा
  - indicconf600-hi（11%）：नगर निकाय अध्यक्ष के लिए अधिसूचना एक फरवरी को जारी की जाएगी और मतदान सात फरवरी को होगा
  - omni1b（106%）：نگر نکاے ادھیکش کیلئے ادھی سوچنا ایک فروری کو جاری کی جائے گی اور متدان سات فروری کو ہوگا
  - omni300（100%）：نگر نکاے اधھیکش کےلئے ادی سوچنا ایک فروری کو جاری کی جائےگی اور متدان ساتھ فروری کو ہوگا

</details>

## 老挝语（lo）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | lao_stt | lao_thesis | lao_thesis_dev | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|
| omni300-laoft | 6.0 | 8.4（8.4） | 7.9 | 11.4（11.4） | 6.0（6.0） | 7.8（7.8） | 6.5（6.5） | 0.130 | 366.0 | 380 |
| omni300-laoft-qc | 6.2 | 8.7（8.7） | 8.3 | 11.7（11.7） | 6.2（6.2） | 8.2（8.2） | 6.9（6.9） | 0.242 | 328.2 | 380 |
| chanpaai-sherpa | 11.1 | 12.3（12.3） | 12.1 | 12.8（12.8） | 11.1（11.1） | 12.7（12.7） | 12.0（12.0） | 0.015 | 21.8 | 380 |
| **omni1b** | 24.6 | 20.9（20.9） | 21.0 | 24.2（24.2） | 24.6（24.6） | 17.6（17.6） | 17.7（17.7） | 0.387 | 1032.3 | 380 |
| **omni300** | 26.4 | 23.3（23.3） | 23.3 | 26.4（26.4） | 26.4（26.4） | 20.8（20.8） | 19.6（19.6） | 0.124 | 365.9 | 380 |
| **zipth** | 28.3 | 29.0（29.0） | 28.8 | 31.3（31.3） | 28.3（28.3） | 28.7（28.7） | 26.7（26.7） | 0.030 | 759.0 | 380 |
| whisper-turbo-lao | — | 67.2（67.2） | 67.0 | 67.4（67.4） | — | 67.7（67.7） | 65.8（65.8） | 0.815 | 1036.5 | 256（截断 768） |
| whisper-turbo | 89.9 | 90.2（90.2） | 88.3 | 109.2（109.2） | 89.9（89.9） | 73.8（73.8） | 80.2（80.2） | 0.426 | 1036.6 | 530 |
| whisper-lo-base | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | | | | |
| whisper-lo-medium | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | | | | |
| chanpaai-v2-nolm | 失败：模型没有下载/转换成功（看 fetch 日志） | | | | | | | | |
| chanpaai-v2 | 失败：sherpa-onnx 2.0.4 加载失败：ModuleNotFoundError: No module named 'lao_asr' | | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| omni300-laoft | 8.4（380） | 26.9（380） | 43.0（380） | 22.8 | 35.7 | 48.0 | 66.5 | 0.131 |
| omni300-laoft-qc | 8.7（380） | 27.0（380） | 44.0（380） | 23.6 | 36.4 | 49.1 | 67.9 | 0.243 |
| chanpaai-sherpa | 12.3（380） | 34.1（380） | 51.6（380） | 32.9 | 46.3 | 57.0 | 71.0 | 0.015 |
| **omni1b** | 20.9（380） | 30.6（380） | 46.7（380） | 30.4 | 37.2 | 50.6 | 70.3 | 0.390 |
| **omni300** | 23.3（380） | 36.3（380） | 52.3（380） | 36.2 | 42.8 | 58.0 | 73.9 | 0.125 |
| **zipth** | 29.0（380） | 40.3（380） | 51.6（380） | 38.9 | 46.3 | 53.0 | 69.2 | 0.030 |
| whisper-turbo-lao | 67.2（256） | 66.9（256） | 72.3（256） | 66.2 | 70.1 | 72.9 | 78.9 | 0.812 |
| whisper-turbo | 90.2（530） | nan（0） | nan（0） | nan | nan | nan | nan | 0.426 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| omni300-laoft | 2.9% | 1.4% | 0 | 0 | 0.95 | Omnilingual 300M v2 老挝语微调（补了原版缺的 8 个老挝声调/元音符号；作者自测字错误率 8.2%），本工作流转 sherpa int8 |
| omni300-laoft-qc | 2.9% | 1.4% | 0 | 0 | 1.15 | 同上，卷积特征提取层也量化成 int8（提速试验：原版 int8 只量化了矩阵乘） |
| chanpaai-sherpa | 3.8% | 1.9% | 0 | 0 | 0.21 | chanpaai v2 转成 sherpa omnilingual 格式（作者的梅尔前端写进 ONNX 图，贪心、不带拼写模型）——App 现有识别引擎能直接加载的版本 |
| omni1b | 13.7% | 1.4% | 0 | 0 | 2.81 | App 现用高质量档：Omnilingual 1B CTC v2 int8 |
| omni300 | 14.4% | 1.6% | 0 | 0 | 0.96 | App 现用标准档：Meta Omnilingual ASR 300M CTC v2 int8（1600 语） |
| zipth | 8.8% | 4.1% | 0 | 0 | 1.28 | App 现用：泰语 Zipformer 转写器直接识别老挝语（输出泰文） |
| whisper-turbo-lao | 51.1% | 3.2% | 0 | 0 | 3.5 | Whisper large-v3-turbo 老挝语微调（AIDC-LAOS，0.8B，慢，只当上限参考），本工作流转换 int8 |
| whisper-turbo | 9.3% | 33.7% | 0 | 0 | 2.25 | OpenAI Whisper large-v3-turbo（k2 官方 int8；以前 FLEURS 马来语最好；印地语以前被 sherpa 每秒 6 词元上限截断，这次放开） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：ອີງຕາມຂໍ້ມູນຂອງ ອົງການນິວເຄຼຍຂອງປະເທດຍີ່ປຸ່ນ, ທາດກຳມັນຕະພາບລັງສີ ແຄຊຽມ (radioactive caesium) ແລະ ທາດໄອໂອດິນ ໄດ້ຖືກພົບເຫັນຢູ່ໃນໂຮງງານ.
  - omni300-laoft（25%）：ອີງຕາມຂໍ້ມູນຂອງອົງການ ນິວເຄລຍຂອງປະເທດຍີ່ປຸ່ນ ທາດກັມັນຕາລະ ຕະພາບລັງສີ ແຄຊຽມ ແລະ ທາດ ໄ ອໂອູດີນ ໄດ້ຖືກພົເຫັນດີຢູ່ໃນໂຮງງານ
  - omni300-laoft-qc（27%）：ອີງຕາມຂໍ້ມູນຂອງອົງການ ນິວເຄລຍຂອງປະເທດຍູ່ປຸ່ນ ທາດກັບມັນຕາລະ ຕະພາບລັງສີ ແຄຊຽມ ແລະ ທາດ ໄອໂອຸດີນ ໄດ້ຖືກພໍເພັນນີຢູ່ໃນໂຮງງານ
  - omni1b（36%）：องตามขอมูลขององค์การ ນວເຄລຍ ຂອງ ປະເທດ ຍີ່ປ່ນ ຖາດ ກາມນຕະລຕະພາບ ລງສີ ແຄຊiມ ແລະ ຖາດ ໄອໂອດີນ ໄດ ຖືກ ໂພເພນນ ຢູ່ໃນ ໂຮງງານ
  - omni300（43%）：องตาม เขอมูลขององค์การ ນວເຄລຍ ຂອງ ປະເທດ ຢີ່ປນ ຖາດ ກບ ມນຕະຫລງຕະພາບ ຫລງຊີ ແຄສຽມ ແລະ ຖາດ ໄອໂອດີນ ໄດ ຖກ ພບເຫນໃນຢູ່ ໃນຮົງງານ
  - zipth（39%）：อิงตามข้อมูลขององค์การ นิวเคลียร์ของประเทศญี่ปุ่นถาดกําลังตภาพรังสีแคเซียมและถาดไอโอดีนได้ที่พบเห็นได้อยู่ในโรงงาน
- **fleurs** 参考：ມັນບໍ່ມີຄຳຈຳກັດຄວາມໃນລະດັບສາກົນວ່າ ສິ່ງຂອງຕ່າງໆທີ່ມາຈາກການຜະລິດແບບໃດ ແມ່ນວັດຖຸບູຮານ. ມີບາງໜ່ວຍງານບໍລິການດ້ານພາສີ ໄດ້ກຳນົດສິນຄ້າທີ່ມີອາຍຸຫຼາຍກວ່າ 100 ປີ ເປັນວັດຖຸບູຮານ.
- **lao_stt** 参考：ເປັນໄປໄດ້ຈັ່ງໃດ
  - omni300-laoft（20%）：ເປັນໄປໄດ້ຈຳໃດ
  - omni300-laoft-qc（20%）：ເປັນໄປໄດ້ຈຳໃດ
  - omni1b（20%）：เป็นไปได้จําไใด
  - omni300（20%）：เป็นไปได้จําไใด
  - zipth（40%）：จะเป็นไปได้จังไหน
- **lao_stt** 参考：ຂ້ອຍຊື່ທ້າວມາລິກ
- **lao_thesis** 参考：ຝາອັດທໍ່ລະບາຍນ້ຳ ແລະ ອື່ນໆໃຫ້ສົມກັບຄຳວ່າ ລັດກັບປະຊາຊົນຊ່ວຍກັນເຮັດ ຊ່ວຍກັນສ້າງສາພັດທະນາປເທດຊາດໃຫ້ຈະເລີນ
- **lao_thesis** 参考：ເຊິ່ງເປັນຜູ້ໜຶ່ງທີ່ໄດ້ເຂົ້າຮ່ວມໃນຂະບວນການຕໍ່ສູ້ນັ້ນ ເຮັດໃຫ້ຮູ້ວ່າ ໃນຂະນະນັ້ນສະຫາຍພ້ອມດ້ວຍຄະນະຜູ້ແທນແຂວງສະຫວັນນະເຂດ
- **lao_thesis_dev** 参考：ຄົ້ນຄວ້າຜັນຂະຫຍາຍແຜນນະໂຍບາຍຂອງພັກ ມະຕິ ຄໍາສັ່ງ ແລະ ຂໍ້ກຳນົດຕ່າງໆ ທີ່ພັກລັດ ຂັ້ນເທິງວາງອອກໃຫ້ເປັນອັນລະອຽດ
  - omni300-laoft（0%）：ຄົ້ນຄວ້າຜັນຂະຫຍາຍແຜນນະໂຍບາຍຂອງພັກ ມະຕິ ຄຳສັ່ງ ແລະ ຂໍ້ກຳນົດຕ່າງໆທີ່ພັກ ລັດຂັ້ນເທິງວາງອອກໃຫ້ເປັນອັນລະອຽດ
  - omni300-laoft-qc（0%）：ຄົ້ນຄວ້າຜັນຂະຫຍາຍແຜນນະໂຍບາຍຂອງພັກ ມະຕິຄຳສັ່ງ ແລະ ຂໍ້ກຳນົດຕ່າງໆທີ່ພັກ ລັດຂັ້ນເທິງວາງອອກໃຫ້ເປັນອັນລະອຽດ
  - omni1b（19%）：ຄົນຄວາ ຜນຂະຫຍາຍ ແຜນ ນະໂຍບາຍ ຂອງ ພກ ມະຕ ຄາສ່ງ ແລະ ຂການົດ ຕ່າງ ທີ່ ພກລດ ຂນເທງ ວາງອອກ ໃຫ ເປນ ອນລະອຽດ
  - omni300（20%）：ຄົນຄົວາຜນຂະຫຍາຍ ແຜນນະໂຍບາຍ ຂອງພກ ມະຕ ຄາສ່ງ ແລະ ຂການົດ ຕ່າງ ທີ່ ພກລດ ຂນເທງ ວາງອອກ ໃຫເປນອນລະອຽດ
  - zipth（34%）：กลัวพันขยายเปลี่ยนนโยบายของพักมติคําสั่งและข้อกําหนดต่างที่พักรัฐถึงวางออกให้เป็นอันละเอียด
- **lao_thesis_dev** 参考：ສືບຕໍ່ປັບປຸງຄະນະກຳມະການໂພຊະນາການຂັ້ນແຂວງ ແລະ ເມືອງ ຕາມຂໍ້ຕົກລົງຂອງນາຍົກລັດຖະມົນຕີ
  - omni300-laoft（0%）：ສືບຕໍ່ປັບປຸງຄະນະກຳມະການໂພຊະນາການຂັ້ນແຂວງແລະ ເມືອງ ຕາມຂໍ້ຕົກລົງຂອງນາຍົກລັດຖະມົນຕີ
  - omni300-laoft-qc（3%）：ສືບຕໍ່ປັບປຸງຄະນະກຳມະການໂພຊະນະການຂັ້ນແຂວງແລະ ເມືອງ ຕາມຂໍຕົກລົງຂອງນາຍົກລັດຖະມົນຕີ
  - omni1b（15%）：ສືບຕ່ປບປງຄະณະກາรມະກາรໂภษະນາການຄ้ນแຂວງແລະເມືອງ ຕາມຂຕົກลົງຂອງນາຍົກລດฐະມົນຕີ
  - omni300（19%）：ສືບຕ່ປບປງຂະນະກມະການໂພສະນາການຄນແຂວງ ແລະ ເມືອງ ຕາມຄຕົກລົງຂອງນຍົກລດຖະມົນຕີ
  - zipth（32%）：ต่อปรับปรุงคณะกรรมการโภชนาการคันแคร่งและเมืองตามข้อตกลงของนายกรัฐมนตรี

</details>

## 中文（zh）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | covost_zh_en | kespeech | magicdata_ramc | ramc_long | wenetspeech_meeting | wenetspeech_net | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| qwen3-asr | 9.5 | 8.6（8.6） | 8.7 | 8.1（8.1） | 9.4（9.4） | 7.6（7.6） | 10.5（10.5） | 10.8（10.8） | 7.4（7.4） | 7.2（7.2） | 0.394 | 984.2 | 1050 |
| app-zh-gtcrnm3 | 11.3 | 10.0（10.0） | 11.2 | 7.0（7.0） | 12.8（12.8） | 13.0（13.0） | 10.0（10.0） | 17.5（17.5） | 11.5（11.5） | 6.3（6.3） | 0.165 | 239.5 | 260 |
| app-zh-gtcrnm6 | 10.6 | 10.1（10.1） | 10.8 | 7.1（7.1） | 13.2（13.2） | 13.4（13.4） | 10.0（10.0） | 15.4（15.4） | 10.1（10.1） | 6.5（6.5） | 0.126 | 239.5 | 280 |
| app-zh-gtcrn | 9.3 | 10.2（10.2） | 10.8 | 7.7（7.7） | 12.5（12.5） | 15.1（15.1） | 11.7（11.7） | — | 11.0（11.0） | 6.9（6.9） | 0.075 | 239.5 | 360 |
| **app-zh** | 11.1 | 10.4（10.4） | 11.0 | 8.0（8.0） | 14.1（14.1） | 13.2（13.2） | 11.3（11.3） | 12.4（12.4） | 8.7（8.7） | 9.6（9.6） | 0.020 | 239.5 | 1050 |
| app-zh-dpdf | 11.2 | 11.0（11.0） | 11.6 | 8.1（8.1） | 12.5（12.5） | 14.4（14.4） | 12.9（12.9） | — | 12.0（12.0） | 9.5（9.5） | 0.361 | 239.5 | 360 |
| sv2025 | 10.1 | 11.2（11.2） | 11.4 | 10.4（10.4） | 11.2（11.2） | 15.5（15.5） | 12.8（12.8） | — | 11.2（11.2） | 7.4（7.4） | 0.045 | 237.4 | 360 |
| firered2-ctc | 10.2 | 11.4（11.4） | 11.4 | 12.1（12.1） | 12.8（12.8） | 13.5（13.5） | 12.3（12.3） | — | 9.9（9.9） | 8.1（8.1） | 0.252 | 775.9 | 360 |
| paraformer-zh | 10.8 | 12.2（12.2） | 12.6 | 10.7（10.7） | 10.7（10.7） | 20.2（20.2） | 13.2（13.2） | — | 12.6（12.6） | 8.4（8.4） | 0.030 | 238.5 | 360 |
| dolphin-base | 18.1 | 18.3（18.3） | 18.9 | 15.2（15.2） | 18.9（18.9） | 23.7（23.7） | 21.7（21.7） | — | 19.4（19.4） | 14.6（14.6） | 0.016 | 104.2 | 360 |
| funasr-nano | 266.4 | 177.7（177.7） | 189.6 | 119.0（119.0） | 173.4（173.4） | 118.0（118.0） | 197.9（197.9） | 290.9（290.9） | 117.7（117.7） | 310.4（310.4） | 0.249 | 995.9 | 1050 |
| sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17 | 失败：没有结果 | | | | | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| qwen3-asr | 8.6（1050） | 22.4（1050） | 38.3（1050） | 13.6 | 30.9 | 41.5 | 66.7 | 0.370 |
| app-zh-gtcrnm3 | 10.0（260） | 25.2（260） | 39.7（260） | 22.1 | 33.4 | 36.6 | 60.6 | 0.153 |
| app-zh-gtcrnm6 | 10.1（280） | 27.3（280） | 39.6（280） | 21.8 | 33.7 | 37.8 | 60.2 | 0.115 |
| app-zh-gtcrn | 10.2（360） | 40.8（360） | 50.0（360） | 22.2 | 45.1 | 59.7 | 68.5 | 0.069 |
| **app-zh** | 10.4（1050） | 26.2（1050） | 41.5（1050） | 17.6 | 34.2 | 45.5 | 68.2 | 0.020 |
| app-zh-dpdf | 11.0（360） | 58.0（360） | 54.8（360） | 33.2 | 50.6 | 61.8 | 69.8 | 0.395 |
| sv2025 | 11.2（360） | 29.5（360） | 45.1（360） | 18.2 | 34.3 | 49.7 | 70.9 | 0.045 |
| firered2-ctc | 11.4（360） | 25.5（360） | 44.1（360） | 17.4 | 30.7 | 47.3 | 72.5 | 0.252 |
| paraformer-zh | 12.2（360） | 32.3（360） | 49.1（360） | 20.1 | 40.9 | 56.6 | 72.6 | 0.030 |
| dolphin-base | 18.3（360） | 41.4（360） | 56.9（360） | 29.5 | 48.7 | 64.9 | 78.5 | 0.016 |
| funasr-nano | 177.7（1050） | 187.7（1050） | 194.5（1050） | 136.0 | 185.6 | 214.8 | 242.5 | 0.252 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| qwen3-asr | 2.5% | 0.8% | 0 | 0 | 4.28 | Qwen3-ASR 0.6B int8（以前韩语整段 8.6%） |
| app-zh-gtcrnm3 | 2.7% | 0.9% | 0 | 0 | 1.03 | App 现用标准档：SenseVoice 2024 + 降噪 gtcrn 与原声混合（降噪占 0.3） |
| app-zh-gtcrnm6 | 2.6% | 0.9% | 0 | 0 | 0.78 | App 现用标准档：SenseVoice 2024 + 降噪 gtcrn 与原声混合（降噪占 0.6） |
| app-zh-gtcrn | 2.8% | 0.8% | 0 | 0 | 0.55 | App 现用 SenseVoice 2024 + 识别前降噪 GTCRN（0.5 MB） |
| app-zh | 2.7% | 0.7% | 0 | 0 | 0.58 | App 现用标准档：SenseVoice 2024 |
| app-zh-dpdf | 2.9% | 0.8% | 2 | 0 | 1.04 | App 现用 SenseVoice 2024 + 识别前降噪 DPDFNet-2 |
| sv2025 | 3.1% | 0.8% | 0 | 0 | 0.97 | SenseVoice 2025-09-09 int8（新版） |
| firered2-ctc | 4.2% | 1.1% | 0 | 0 | 1.83 | FireRedASR2 CTC 中英 int8（520 MB） |
| paraformer-zh | 3.2% | 0.9% | 0 | 0 | 1.68 | Paraformer 中文 int8 2025-10-07（FunASR 大规模中文） |
| dolphin-base | 4.7% | 3.3% | 2 | 0 | 0.3 | Dolphin base CTC int8（东方 40 语 + 中文方言） |
| funasr-nano | 95.6% | 77.9% | 872 | 0 | 4.46 | FunASR-Nano int8 2025-12-30（842 MB，LLM 解码） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：合金基本上由两种或以上金属混合而成。不要忘记一点，元素周期表上有很多元素。
  - qwen3-asr（0%）：合金基本上由两种或以上金属混合而成。不要忘记一点：元素周期表上有很多元素。
  - app-zh（3%）：合金基本上有两种或以上金属混合而成，不要忘记一点元素周期表上有很多元素。
- **fleurs** 参考：买一张万能卡（Wild Card）也有不少好处。带着这张卡，你可以进入南非的一些公园或全部的国家公园。
  - qwen3-asr（18%）：买一张万能卡也有不少好处。带着这张卡，你可以进入南非的一些公园，或全部的国家公园。
  - app-zh-gtcrnm3（18%）：买一张万能卡也有不少好处，带着这张卡，你可以进入南非的一些公园或全部的国家公园。
  - app-zh（18%）：买一张万能卡也有不少好处，带着这张卡，你可以进入南非的一些公园或全部的国家公园。
- **covost_zh_en** 参考：长治市长城列表列出位于中国山西省长治市的古代长城墙体及附属设施。
- **covost_zh_en** 参考：万历三十六年，担任广东广州府永安县知县。
- **kespeech** 参考：与其说是免疫细胞自己找到时机
  - qwen3-asr（0%）：与其说是免疫细胞，自己找到时机。
  - app-zh（21%）：如其说是免疫细胞，自己找到实剂。
- **kespeech** 参考：就显得太过荒唐和不负责任了
  - qwen3-asr（0%）：就显得太过荒唐和不负责任了。
  - app-zh（0%）：就显得太过荒唐和不负责任了。
- **magicdata_ramc** 参考：是那种什么类型，动漫还是真人的
  - qwen3-asr（14%）：是那种什么类型？动漫的还是真人？
  - app-zh（0%）：是那种什么类型动漫还是真人的？
- **magicdata_ramc** 参考：还有那个顾森西啊好像都转学了
  - qwen3-asr（14%）：还有那个顾森西啊，现在都转学了。
  - app-zh（14%）：还有那个顾森喜好像都转学了。
- **ramc_long** 参考：我还看过那个你你的名字，那个电影你知道吗？就是那个新海诚的
  - qwen3-asr（11%）：我还看过那个《你的名字》那个电影，你知道吗？就是那个星海城的。
  - app-zh（11%）：我看过那个你你的名字，那个电影，你知道吗？就那个新海城的。
- **ramc_long** 参考：这应该是我到电影院看过这种日本漫画嘛，它是一个日漫，然后看过的
  - qwen3-asr（0%）：这应该是我到电影院看过这种日本漫画嘛，它是一个日漫，然后看过的。
  - app-zh（0%）：这应该是我到电影院看过这种日本漫画嘛，它是一个日漫，然后看过的。
- **wenetspeech_meeting** 参考：学生翻墙出去上网去了或者说学生翻墙出去干别的事儿了然后在外面出出那个出车祸这就是咱们的责任所以就是到时候也会在这个学校的栅栏周边
  - qwen3-asr（5%）：学生翻墙出去上网去了，或者说学生翻墙出去干别的事了，然后在外面出出那个出车祸，那就是咱们的责任。所以就是到时候也会在这个，呃，学校的栅栏周边。
  - app-zh（8%）：学生翻墙出去上网去了，或者说学生翻墙出去干别的事了，然后在外面出出那个出车祸，那就是咱们的责任。所以就是到时候也会在这个，呃，学校的栅长这边。
- **wenetspeech_meeting** 参考：呃大部分都是老人嘛他们抓住了就是那个大妈在乎的是能不能跳广场舞那个广场弄大一点然后大爷在乎的就是
  - qwen3-asr（10%）：大部分都是老人嘛，他们在乎的就是那个大妈在乎的是能不能跳广场舞，那个广场能大一点。然后大爷在乎的就是。
  - app-zh（15%）：呃个大部分都是老人嘛，他们在乎的就是那个大妈在乎的是能不能跳广场舞，那个广场能能大一点，然后大悦在乎的就是。
- **wenetspeech_net** 参考：她要恢复社会功能她原来是个学习的机器我们不让她有机器感
  - qwen3-asr（11%）：它要恢复社会功能。它原来是个学习的机器，我们不让它有机器感。
  - app-zh（11%）：他要恢复社会功能，他原来是个学习的机器，我们不让他有机器感。
- **wenetspeech_net** 参考：林婷有种莫名的心动感
  - qwen3-asr（0%）：林婷有种莫名的心动感。
  - app-zh-gtcrnm3（0%）：林婷有种莫名的心动感。
  - app-zh（20%）：聆亭有种莫名的心动感。

</details>

## 英语（en）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | ami_ihm | chime6 | covost_en_zh | earnings22 | edacc | nigerian_en | peoples_speech | sbcsae | svarah | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| cohere14 | 21.2 | 16.0（10.5） | 16.3 | 4.9（2.5） | 14.2（9.0） | 18.8（14.4） | 8.2（5.3） | 19.7（13.8） | 23.4（18.2） | 20.1（12.7） | 13.7（9.3） | 28.3（18.6） | 11.8（6.5） | 0.288 | 2888.1 | 1000 |
| parakeet-v3-en | 17.8 | 16.8（11.3） | 16.5 | 4.9（2.5） | 16.6（11.5） | 18.2（13.9） | 8.8（5.8） | 20.2（14.8） | 19.1（14.5） | 20.9（12.8） | 22.2（16.1） | — | 17.1（9.9） | 0.078 | 671.7 | 900 |
| **app-en** | 22.2 | 16.8（11.4） | 17.2 | 5.0（2.6） | 12.0（6.5） | 20.0（15.7） | 9.1（6.1） | 21.6（17.2） | 21.7（16.6） | 21.4（13.5） | 15.3（10.8） | 30.1（20.6） | 16.0（9.1） | 0.105 | 661.3 | 1000 |
| whisper-turbo-en | 25.1 | 17.9（11.5） | 18.7 | 5.0（2.4） | 22.6（14.3） | 27.3（20.5） | 11.7（8.0） | 15.2（9.9） | 26.3（20.1） | 24.1（15.8） | 16.7（11.6） | 27.6（18.3） | 10.4（5.1） | 0.246 | 1036.6 | 1000 |
| qwen3-asr-x | 21.4 | 18.3（11.9） | 18.7 | 6.2（3.4） | 19.9（11.4） | 20.1（16.2） | 10.3（6.8） | 19.6（12.9） | 24.0（17.8） | 22.5（14.1） | 17.9（11.4） | 26.2（18.8） | 20.1（13.8） | 0.383 | 984.2 | 1000 |
| canary180m-en | 23.6 | 18.8（12.3） | 18.8 | 6.8（3.9） | 20.4（11.6） | 25.5（19.0） | 10.5（6.7） | 21.9（16.2） | 24.8（18.3） | 24.0（15.1） | 15.8（10.4） | — | 19.3（12.2） | 0.110 | 207.2 | 900 |
| **sv2024-en** | 24.7 | 20.3（12.5） | 20.9 | 7.4（3.8） | 19.2（11.3） | 26.8（19.7） | 14.2（9.0） | 19.3（11.1） | 25.9（19.7） | 30.8（20.1） | 16.9（11.3） | 28.3（20.5） | 19.9（7.3） | 0.046 | 239.5 | 1000 |
| **app2-en** | 29.1 | 20.8（13.2） | 20.3 | 7.6（3.6） | 17.3（10.2） | 27.0（18.9） | 13.6（6.3） | 18.3（11.6） | 37.8（30.9） | 30.2（19.6） | 16.7（11.5） | — | 14.0（6.9） | 0.019 | 239.5 | 360 |
| app2-en-gtcrnm3 | 28.8 | 20.9（13.3） | 20.3 | 7.5（3.8） | 17.3（10.2） | 26.3（18.8） | 13.4（6.1） | 19.0（12.1） | 37.3（30.8） | 31.0（20.0） | 16.8（11.5） | — | 14.2（7.0） | 0.153 | 239.5 | 360 |
| app2-en-gtcrnm6 | 29.8 | 21.4（13.8） | 20.7 | 7.8（4.2） | 17.5（10.7） | 28.5（21.0） | 12.6（5.5） | 18.8（12.9） | 37.8（31.5） | 31.2（20.5） | 17.5（11.8） | — | 15.0（7.1） | 0.171 | 239.5 | 360 |
| moonshine-base-en | 33.9 | 23.8（15.9） | 24.2 | 10.4（6.0） | 17.4（10.0） | 42.4（33.7） | 20.3（13.3） | 22.0（13.8） | 31.4（25.0） | 35.5（25.4） | 20.9（14.2） | — | 17.5（9.4） | 0.122 | 286.9 | 900 |
| funasr-nano-en | 154.9 | 117.1（124.9） | 125.0 | 104.0（105.2） | 112.9（135.6） | 128.7（176.6） | 135.9（125.6） | 103.2（105.0） | 119.5（130.6） | 100.0（112.0） | 120.7（121.2） | 214.5（258.4） | 110.2（113.7） | 0.242 | 995.9 | 1000 |
| parakeet110m-en | 失败：sherpa-onnx 2.0.4 加载失败：FileNotFoundError: parakeet110m-en/*encoder*.onnx | | | | | | | | | | | | | | |
| sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8 | 失败：没有结果 | | | | | | | | | | | | | | |
| sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17 | 失败：没有结果 | | | | | | | | | | | | | | |
| funasr-nano | 失败：没有结果 | | | | | | | | | | | | | | |
| qwen3-asr | 失败：没有结果 | | | | | | | | | | | | | | |
| whisper-turbo | 失败：没有结果 | | | | | | | | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| cohere14 | 16.0（1000） | 27.7（1000） | 41.7（1000） | 21.4 | 37.5 | 45.8 | 63.6 | 0.280 |
| parakeet-v3-en | 16.8（900） | 31.7（900） | 41.1（900） | 21.6 | 35.0 | 44.6 | 64.8 | 0.078 |
| **app-en** | 16.8（1000） | 31.1（1000） | 44.2（1000） | 23.3 | 39.8 | 47.2 | 68.2 | 0.104 |
| whisper-turbo-en | 17.9（1000） | 33.4（1000） | 53.6（1000） | 27.0 | 46.7 | 63.7 | 79.6 | 0.237 |
| qwen3-asr-x | 18.3（1000） | 33.9（1000） | 47.1（1000） | 25.4 | 40.7 | 50.8 | 73.3 | 0.360 |
| canary180m-en | 18.8（900） | 37.9（900） | 54.5（900） | 29.1 | 43.3 | 57.2 | 90.4 | 0.105 |
| **sv2024-en** | 20.3（1000） | 35.5（1000） | 46.9（1000） | 29.0 | 43.3 | 50.6 | 66.3 | 0.046 |
| **app2-en** | 20.8（360） | 37.5（360） | 46.2（360） | 29.8 | 43.8 | 52.9 | 62.0 | 0.019 |
| app2-en-gtcrnm3 | 20.9（360） | 37.5（360） | 45.4（360） | 30.2 | 43.0 | 51.5 | 60.6 | 0.145 |
| app2-en-gtcrnm6 | 21.4（360） | 38.4（360） | 46.1（360） | 31.1 | 44.6 | 52.3 | 59.8 | 0.163 |
| moonshine-base-en | 23.8（900） | 58.8（900） | 69.0（900） | 46.3 | 66.8 | 72.8 | 91.7 | 0.110 |
| funasr-nano-en | 117.1（1000） | 124.6（1000） | 124.0（1000） | 118.2 | 129.4 | 133.8 | 116.0 | 0.261 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| cohere14 | 6.6% | 3.1% | 3 | 0 | 5.44 | Cohere Transcribe 03-2026 int8（2B，14 语，2.6 GB） |
| parakeet-v3-en | 5.5% | 4.7% | 19 | 0 | 2.25 | NVIDIA Parakeet TDT 0.6B v3（25 种欧洲语言，int8） |
| app-en | 5.8% | 3.8% | 9 | 0 | 2.56 | App 现用标准档：Parakeet TDT 0.6B v2（英语是高质量档） |
| whisper-turbo-en | 8.1% | 2.6% | 3 | 0 | 1.99 | Whisper large-v3-turbo int8（英语） |
| qwen3-asr-x | 6.8% | 3.7% | 9 | 0 | 4.19 | Qwen3-ASR 0.6B int8（中文上 8.4% 最好，试其他语言） |
| canary180m-en | 5.7% | 4.3% | 3 | 0 | 0.89 | NVIDIA Canary 180M flash（英/德/西/法，int8） |
| sv2024-en | 8.2% | 2.7% | 6 | 0 | 0.96 | App 现用英语标准档：SenseVoice 2024 |
| app2-en | 8.0% | 3.0% | 0 | 0 | 0.57 | App 现用标准档（D-006L）：SenseVoice（英语标准档） |
| app2-en-gtcrnm3 | 8.2% | 3.0% | 0 | 0 | 1.08 | App 现用标准档（D-006L）：SenseVoice（英语标准档） + 降噪 gtcrn 与原声混合（降噪占 0.3） |
| app2-en-gtcrnm6 | 8.4% | 3.2% | 0 | 0 | 0.88 | App 现用标准档（D-006L）：SenseVoice（英语标准档） + 降噪 gtcrn 与原声混合（降噪占 0.6） |
| moonshine-base-en | 9.8% | 4.0% | 47 | 0 | 1.51 | Moonshine base 英语（int8，61M） |
| funasr-nano-en | 96.5% | 17.1% | 798 | 0 | 4.78 | FunASR-Nano int8（英语） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Cochamó Valley - Chile's premier climbing destination, known as the Yosemite of South America, with a variety of granite big walls and crags.
  - cohere14（13%）：Cochemo Valley – Chile's premier climbing destination, known as the yozumi of South America, with a variety of granite brick, big walls and crags.
  - parakeet-v3-en（4%）：Cachemo Valley, Chile's premier climbing destination, known as the Yosemite of South America, with a variety of granite big walls and crags.
  - app-en（9%）：Cachimo Valley, Chile's premier climbing destination, known as the yosmite of South America, with a variety of granite big walls and crags.
  - sv2024-en（17%）：Cachimo Valley, Chile's premier climbing destination, known as the Yosite of South America, with a variety ofn big walls and crags.
- **fleurs** 参考：Be careful not to allow fabric to become too hot (which can cause shrinkage, or in extreme cases, scorch).
  - cohere14（0%）：Be careful not to allow fabric to become too hot, which can cause shrinkage or, in extreme cases, scorch.
  - parakeet-v3-en（0%）：Be careful not to allow fabric to become too hot, which can cause shrinkage or in extreme cases scorch.
  - app-en（0%）：Be careful not to allow fabric to become too hot, which can cause shrinkage or in extreme cases scorch.
  - sv2024-en（0%）：Be careful not to allow fabric to become too hot, which can cause shrinkage or in extreme cases, scorch.
  - app2-en（5%）：Be careful not to allow fabric to become too high, which can cause shrinkage or in extreme cases, scorch.
- **ami_ihm** 参考：It's probably best and do as you said
  - cohere14（11%）：It's probably best to do, as you said.
  - parakeet-v3-en（11%）：It's probably best to do, as you said.
  - app-en（22%）：It's probably best in two, as you said.
  - sv2024-en（11%）：It's probably best to do, as you said.
- **ami_ihm** 参考：So so the remote control have to um lay in your hand
  - cohere14（17%）：So, so the remote control have to uh lay in your hands.
  - parakeet-v3-en（17%）：So so the remote control I have to uh lay in your hand.
  - app-en（25%）：So so the remote control I have to uh lay in your hands.
  - sv2024-en（17%）：So, so the remote control have to lay in your hands.
- **chime6** 参考：I have a bag going.
  - cohere14（80%）：How do bad going?
  - parakeet-v3-en（80%）：How about going?
  - app-en（80%）：How's your bike going?
  - sv2024-en（80%）：How about going.
  - app2-en（80%）：How about going.
- **chime6** 参考：Yeah I guess this is, yeah sure.
  - cohere14（71%）：Yeah, sure.
  - parakeet-v3-en（57%）：Yeah. Yeah, sure.
  - app-en（29%）：Yeah, I guess. Yeah, sure.
  - sv2024-en（57%）：Yeah, you could yeah, sure.
- **covost_en_zh** 参考：You guys wanna play some more poker?
  - app2-en（86%）：You guys want to place for more book her.
- **covost_en_zh** 参考：May I ask any questions?
  - app2-en（0%）：May I ask any questions?
- **earnings22** 参考：At this time, we'll pause momentarily to assemble our roster.
  - cohere14（9%）：At this time, we will pause momentarily to assemble our roster.
  - parakeet-v3-en（0%）：At this time we'll pause momentarily to assemble our roster.
  - app-en（0%）：At this time we'll pause momentarily to assemble our roster.
  - sv2024-en（27%）：At this time, well pause momentarily dis assemble our roster.
- **earnings22** 参考：When can we expect next milestone there?
  - cohere14（43%）：Can we expect the next milestone then?
  - parakeet-v3-en（57%）：What can we expect the next uh milestone then?
  - app-en（43%）：What can we expect the next milestone then?
  - sv2024-en（29%）：Where can we expect next milestone day?
- **edacc** 参考：Wow that's nice
  - app2-en（100%）：No, I preferred both.
- **edacc** 参考：Mm hmm I think pottery is more like my thing working with soil earth and a spinning that's very it looks very magnificent too
  - cohere14（28%）：I think pottery is more like my thing. Working with soil, earth, And the spinning, I think, it looks very meditative, too.
  - parakeet-v3-en（32%）：Mm. I think pottery is more like my thing. Working with soil, earth, And the spinning as a it pretty too.
  - app-en（28%）：I think pottery is more like my thing. Working with soil, earth, And a spinning it looks very much pretty too.
  - sv2024-en（28%）：I think pot is more like my thing, working with soil, earth, And the spinning, let's say, it looks very me too.
- **nigerian_en** 参考：Calls to emergency services are not available.
  - cohere14（29%）：Cost emergency services are not available.
  - parakeet-v3-en（29%）：Cost emergency services are not available.
  - app-en（29%）：Cost emergency services are not available.
  - sv2024-en（29%）：Cost emergency services are not available.
- **nigerian_en** 参考：Ndidi Dike first became interested in art as a very young child taking art classes in primary school.
  - cohere14（17%）：Indidike first became interested in arts as a very young child taking art classes in primary school.
  - parakeet-v3-en（11%）：In Dickey first became interested in art as a very young child, taking art classes in primary school.
  - app-en（11%）：Indiddy Cave first became interested in art as a very young child taking art classes in primary school.
  - sv2024-en（22%）：Indeeddi Di first became interested in arts as a very young child taking arts classes in primary school.
  - app2-en（22%）：Indeeddi Di first became interested in arts as a very young child taking arts classes in primary school.
- **peoples_speech** 参考：if i moved what out of the track moved the pole vaulting and that on the other side of that track that would be an independent system out there which would not then in the future potentially affect the football field
  - cohere14（24%）：Move the pole vaulting that on the other side of that track that would be an independent system out there which would not then in the future potentially affect the football field
  - parakeet-v3-en（51%）：That would be an independent system out there which would not then in the future potentially affect the football field.
  - app-en（24%）：If you move the pole vaulting on the other side of that track, that would be an independent system out there which would not then in the future potentially affect the football field.
  - sv2024-en（24%）：move the pole vaulting in that on the other side of that track, that would be an independent system out there which would not then in the future potentially affect the football field.
- **peoples_speech** 参考：in due time we will respond appropriately
  - cohere14（0%）：In due time, we will respond appropriately.
  - parakeet-v3-en（0%）：In due time we will respond appropriately.
  - app-en（0%）：In due time, we will respond appropriately.
  - sv2024-en（0%）：In due time, we will respond appropriately.
- **sbcsae** 参考：i- if they make an issue out of it,
  - cohere14（11%）：If they make an issue out of it.
  - app-en（22%）：If they make an issue out of the
  - sv2024-en（11%）：If they make an issue out of it.
- **sbcsae** 参考：a tower of Babel type of thing,
  - cohere14（0%）：a Tower of Babel type of thing.
  - app-en（0%）：A Tower of Babel type of thing.
  - sv2024-en（0%）：A tower of babel type of thing.
- **svarah** 参考：disable autopay for my broadband
  - cohere14（0%）：Disable AutoPay for my broadband.
  - parakeet-v3-en（0%）：Disable autopay for my broadband.
  - app-en（0%）：Disable autopay for my broadband
  - sv2024-en（20%）：Disable autoy for my broadband.
- **svarah** 参考：and as a means of emphasis on the issues
  - cohere14（11%）：As a means of emphasis on the issues.
  - parakeet-v3-en（22%）：As a means of emphasis on the uh issues.
  - app-en（11%）：As a means of emphasis on the issues.
  - sv2024-en（11%）：As a means of emphasis on the issues.
  - app2-en（11%）：As a means of emphasis on the issues.

</details>

## 日语（ja）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | anime_sfw | callhome_ja | commonvoice | hth_casual | jsut_jvs_cv | magichub_ja | reazonspeech | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| app-ja-gtcrn | 14.7 | 8.0（8.0） | 8.2 | 6.6（6.6） | — | — | 1.8（1.8） | 16.3（16.3） | 3.4（3.4） | — | 13.2（13.2） | 0.114 | 659.4 | 289 |
| app-ja-gtcrnm3 | — | 8.5（8.5） | 8.5 | 8.5（8.5） | — | — | — | — | — | — | — | 0.115 | 659.4 | 11 |
| app-ja-dpdf | 16.4 | 8.7（8.7） | 9.2 | 5.8（5.8） | — | — | 1.6（1.6） | 18.2（18.2） | 5.9（5.9） | — | 14.6（14.6） | 0.390 | 659.4 | 289 |
| **app-ja** | 20.4 | 18.9（18.9） | 14.1 | 5.5（5.5） | 16.7（16.7） | 39.9（39.9） | 2.8（2.8） | 15.0（15.0） | 2.8（2.8） | 17.1（17.1） | 13.1（13.1） | 0.099 | 659.4 | 1099 |
| kanaria-ja | 22.1 | 20.2（20.2） | 16.5 | 8.7（8.7） | 20.5（20.5） | 37.0（37.0） | 6.8（6.8） | 18.5（18.5） | 6.4（6.4） | 14.1（14.1） | 20.4（20.4） | 0.093 | 287.0 | 1099 |
| app-ja-gtcrnm6 | 38.5 | 26.7（26.7） | 23.4 | 6.2（6.2） | — | 38.3（38.3） | 1.3（1.3） | 16.9（16.9） | 2.4（2.4） | 87.6（87.6） | 11.2（11.2） | 0.323 | 659.4 | 280 |
| funasr-nano | 34.8 | 28.5（28.5） | 25.0 | 9.0（9.0） | 30.3（30.3） | 49.7（49.7） | 8.1（8.1） | 35.6（35.6） | 9.0（9.0） | 15.5（15.5） | 43.1（43.1） | 0.289 | 995.9 | 1099 |
| sherpa-onnx-nemo-haas-ja-v1.0-int8 | 失败：没有结果 | | | | | | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| app-ja-gtcrn | 8.0（289） | 27.6（289） | 38.6（289） | 19.1 | 29.7 | 42.3 | 61.4 | 0.105 |
| app-ja-gtcrnm3 | 8.5（11） | 17.3（11） | 21.3（10） | 6.2 | 5.5 | 25.3 | 50.7 | 0.108 |
| app-ja-dpdf | 8.7（289） | 39.8（289） | 38.8（289） | 21.3 | 32.7 | 42.7 | 57.2 | 0.412 |
| **app-ja** | 18.9（1099） | 31.8（1099） | 45.1（1099） | 32.0 | 40.5 | 45.4 | 63.9 | 0.098 |
| kanaria-ja | 20.2（1099） | 34.0（1099） | 43.6（1099） | 30.4 | 39.2 | 45.0 | 61.1 | 0.093 |
| app-ja-gtcrnm6 | 26.7（280） | 42.2（280） | 48.6（280） | 36.2 | 53.0 | 47.0 | 59.6 | 0.307 |
| funasr-nano | 28.5（1099） | 51.2（1099） | 65.9（1099） | 46.9 | 48.7 | 73.1 | 97.6 | 0.300 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| app-ja-gtcrn | 2.9% | 2.0% | 1 | 0 | 1.7 | App 现用 HAAS 日语 + 识别前降噪 GTCRN（0.5 MB） |
| app-ja-gtcrnm3 | 2.5% | 1.1% | 0 | 0 | 1.52 | App 现用标准档：HAAS 日语 + 降噪 gtcrn 与原声混合（降噪占 0.3） |
| app-ja-dpdf | 3.7% | 1.7% | 3 | 0 | 2.92 | App 现用 HAAS 日语 + 识别前降噪 DPDFNet-2 |
| app-ja | 8.9% | 4.2% | 14 | 0 | 2.25 | App 现用标准档：HAAS 日语 |
| kanaria-ja | 7.7% | 5.3% | 14 | 0 | 0.85 | Kanaria v1.0 日语 RNN-T 262M（ReazonSpeech v2 + YODAS 约 4.4 万小时，自报 TEDxJP 7.5%，int8 编码器，Apache-2.0） |
| app-ja-gtcrnm6 | 12.6% | 4.1% | 7 | 0 | 2.26 | App 现用标准档：HAAS 日语 + 降噪 gtcrn 与原声混合（降噪占 0.6） |
| funasr-nano | 9.0% | 9.6% | 14 | 0 | 4.73 | FunASR-Nano int8 2025-12-30（842 MB，LLM 解码） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：自国以外の政府からの助言を参考にしてもかいまいませんが、そのような助言はその国の国民向けのものです。
  - app-ja（2%）：自国以外の政府からの助言を参考にしてもかまいませんが、そのような助言はその国の国民向けのものです
- **fleurs** 参考：警察のチャンドラ・シェカール・ソランキ総監によれば、被告人は顔を隠して法廷に出頭したそうです。
  - app-ja（0%）：警察のチャンドラシェカールソランキ総監によれば、被告人は顔を隠して法廷に出頭したそうです。
- **anime_sfw** 参考：でもお頭にくっついて
  - app-ja（0%）：でも、お頭にくっついて
- **anime_sfw** 参考：わ、私達だけでも決められないですよ
  - app-ja（38%）：あ、あたしたちだけでも決められないですよ
- **callhome_ja** 参考：隣 って 言う の は ちょっと 大変 えっ 隣 って ほんと に 隣 の 隣 な の そう そう 隣 ここ マンション な ん だ けど うん うん だから マンション の 隣 同士 って 事 嘘 ! うん だから もう えっ それじゃ まず い よ うん だから もう それで ね ちょっと 疲れ る し お 互い に さ 近 過ぎ る と うん だって ねえ うん, 音楽 とか ぎゃんぎゃん 鳴ら せ て 聞く 事 も 出来 ない もん ねえ 何となく いや そこ まで は 気 使わ ない けど うん そこ まで は 無い で も 例えば うん
  - app-ja（40%）：住んでる何してのちょっと大変え隣って本当に隣の隣なの?そうそう隣ここマンションなんだけどうんマンションの隣同士ってことそううんだからもう発行だからもうそれでねちょっと疲れるしお互いさやっぱり見るとうん音楽とかギャンギャン鳴らせて聞くこともできないもんねなんとなくそこまでは言わないけどうんでも例えば、本当だ
- **callhome_ja** 参考：うん そう だ よね
  - app-ja（0%）：うんそうだよね。
- **commonvoice** 参考：主客対立の認識論的立場というのも、なお一度吟味して見なければならない。
  - app-ja（0%）：主客対立の認識論的立場というのもなお一度吟味して見なければならない。
- **commonvoice** 参考：チルドにすることで賞味期限が長くなる.
  - app-ja（0%）：チルドにすることで賞味期限が長くなる
- **hth_casual** 参考：昨日ね、体調が悪くて会社を休んだんだけど、
  - app-ja-gtcrn（21%）：きのうね体調悪くて会社を休んだんだけど
  - app-ja（5%）：昨日ね、体調悪くて会社を休んだんだけど
- **hth_casual** 参考：ぶー。ふふっ、うーん、武家諸法度。
  - app-ja-gtcrn（54%）：ブー、武家諸法度
  - app-ja（54%）：グーハッ、ああ、武家諸法度
- **jsut_jvs_cv** 参考：和歌山県橋本市
  - app-ja（0%）：和歌山県橋本市
- **jsut_jvs_cv** 参考：ディオニューソスの、寵愛を受ける、オイネウス王と、妃、アルタイアーの間に、カリュドーンの王女として、生を受けた。
  - app-ja-gtcrn（2%）：ディオニューソスの寵愛を受けるオイネウス王と妃アルタイヤーの間にカリュドーンの王女として生を受けた。
  - app-ja（0%）：ディオニューソスの寵愛を受けるオイネウス王と妃アルタイアーの間にカリュドーンの王女として生を受けた。
- **magichub_ja** 参考：オッケーお願いします。
  - app-ja（40%）：okお願いします
- **magichub_ja** 参考：ああ、なるほど。
- **reazonspeech** 参考：最大２万円分のマイナポイントの申し込み期限が今月末に迫る中自治体の窓口には相談に訪れる人が相次いでいます。
  - app-ja（6%）：最大2万円分のマイナポイントの申し込み期限が今月末に迫る中実際の窓口には相談に訪れる人が相次いでいます。
- **reazonspeech** 参考：あっあのこのお花一輪頂いてもいいですか？
  - app-ja（21%）：このお花一輪頂いてもいいですか?

</details>

## 韩语（ko）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | commonvoice | commonvoice-连说4句 | fleurs-连说4句 | ksponspeech_clean | ksponspeech_clean-连说4句 | ksponspeech_other | ksponspeech_other-连说4句 | magichub_ko | zeroth | zeroth-连说4句 | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| **app-ko** | 13.8 | 9.2（9.2） | 10.3 | 6.1（6.1） | 12.5（12.5） | — | — | 13.4（13.4） | — | 14.1（14.1） | — | — | 5.4（5.4） | — | 0.023 | 72.1 | 300 |
| sv2024-ko | 14.8 | 9.3（9.3） | 10.6 | 7.5（7.5） | 9.5（9.5） | — | — | 15.2（15.2） | — | 15.7（15.7） | — | 13.5（13.5） | 2.2（2.2） | — | 0.043 | 239.5 | 874 |
| sv2024-ko-long12@连说4句 | — | 9.4（9.4） | 10.4 | — | — | 9.3（9.3） | 7.6（7.6） | — | 14.9（14.9） | — | 17.1（17.1） | — | — | 3.3（3.3） | 0.045 | 239.5 | 75 |
| sv2024-ko@连说4句 | — | 9.5（9.5） | 10.6 | — | — | 9.8（9.8） | 7.6（7.6） | — | 15.8（15.8） | — | 16.6（16.6） | — | — | 3.1（3.1） | 0.034 | 239.5 | 75 |
| sv2024-ko-long8@连说4句 | — | 9.6（9.6） | 10.5 | — | — | 9.8（9.8） | 8.0（8.0） | — | 15.0（15.0） | — | 15.5（15.5） | — | — | 4.2（4.2） | 0.020 | 239.5 | 75 |
| sv2024-ko-pause03@连说4句 | — | 9.7（9.7） | 10.8 | — | — | 9.5（9.5） | 7.7（7.7） | — | 17.3（17.3） | — | 15.8（15.8） | — | — | 3.7（3.7） | 0.042 | 239.5 | 75 |
| whisper-turbo-ko | 15.2 | 9.9（9.9） | 10.5 | 7.7（7.7） | 6.1（6.1） | — | — | 16.9（16.9） | — | 13.4（13.4） | — | — | 8.3（8.3） | — | 0.433 | 1036.6 | 300 |
| app-ko-dpdf | 16.0 | 10.7（10.7） | 12.0 | 6.8（6.8） | 14.6（14.6） | — | — | 15.1（15.1） | — | 16.9（16.9） | — | — | 6.4（6.4） | — | 0.220 | 72.1 | 300 |
| app-ko-gtcrn | 16.6 | 10.8（10.8） | 12.2 | 6.7（6.7） | 15.0（15.0） | — | — | 14.3（14.3） | — | 18.9（18.9） | — | — | 5.9（5.9） | — | 0.169 | 72.1 | 300 |
| app-ko@连说4句 | — | 11.3（11.3） | 12.6 | — | — | 12.4（12.4） | 7.3（7.3） | — | 18.5（18.5） | — | 18.9（18.9） | — | — | 6.0（6.0） | 0.033 | 72.1 | 75 |
| dolphin-base | 18.0 | 14.1（14.1） | 14.8 | 14.6（14.6） | 15.3（15.3） | — | — | 15.8（15.8） | — | 20.2（20.2） | — | — | 7.8（7.8） | — | 0.016 | 104.2 | 300 |
| zipko174 | 21.4 | 15.5（15.5） | 17.1 | 11.8（11.8） | 15.6（15.6） | — | — | 20.8（20.8） | — | 18.8（18.8） | — | 24.7（24.7） | 11.1（11.1） | — | 0.050 | 159.7 | 874 |
| qwen3-asr | 39.5 | 16.4（16.4） | 23.5 | 6.3（6.3） | 10.6（10.6） | — | — | 13.8（13.8） | — | 13.4（13.4） | — | 91.4（91.4） | 5.5（5.5） | — | 0.308 | 984.2 | 874 |
| zip-ko | 12.5 | 22.7（22.7） | 22.6 | 16.6（16.6） | 45.3（45.3） | — | — | 9.9（9.9） | — | 10.9（10.9） | — | 16.7（16.7） | 35.9（35.9） | — | 0.027 | 359.1 | 874 |
| sv2025 | 95.8 | 84.1（84.1） | 87.5 | 78.4（78.4） | 87.5（87.5） | — | — | 93.5（93.5） | — | 94.8（94.8） | — | 99.1（99.1） | 71.4（71.4） | — | 0.045 | 237.4 | 874 |
| sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27 | 失败：没有结果 | | | | | | | | | | | | | | | |
| sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17 | 失败：没有结果 | | | | | | | | | | | | | | | |
| whisper-turbo | 失败：没有结果 | | | | | | | | | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| **app-ko** | 9.2（300） | 60.5（300） | 68.0（300） | 34.6 | 66.6 | 85.0 | 87.7 | 0.024 |
| sv2024-ko | 9.3（874） | 21.3（874） | 33.7（874） | 17.4 | 25.3 | 38.7 | 54.5 | 0.043 |
| sv2024-ko-long12@连说4句 | 9.4（75） | 33.9（75） | 52.7（75） | 34.2 | 48.8 | 67.0 | 57.0 | 0.045 |
| sv2024-ko@连说4句 | 9.5（75） | 34.4（75） | 52.2（75） | 34.2 | 48.2 | 66.7 | 55.9 | 0.034 |
| sv2024-ko-long8@连说4句 | 9.6（75） | 35.8（75） | 53.7（75） | 34.1 | 51.5 | 67.7 | 58.3 | 0.020 |
| sv2024-ko-pause03@连说4句 | 9.7（75） | 34.1（75） | 54.2（75） | 33.8 | 49.2 | 68.6 | 60.9 | 0.041 |
| whisper-turbo-ko | 9.9（300） | 24.3（300） | 42.8（300） | 21.9 | 36.7 | 53.8 | 59.3 | 0.405 |
| app-ko-dpdf | 10.7（300） | 57.3（300） | 57.9（300） | 43.1 | 56.2 | 63.2 | 69.3 | 0.229 |
| app-ko-gtcrn | 10.8（300） | 69.0（300） | 68.4（300） | 42.5 | 65.3 | 81.3 | 85.5 | 0.160 |
| app-ko@连说4句 | 11.3（75） | 76.6（75） | 79.1（75） | 61.7 | 75.6 | 84.7 | 91.6 | 0.037 |
| dolphin-base | 14.1（300） | 41.3（300） | 53.7（300） | 31.8 | 48.8 | 63.2 | 71.4 | 0.016 |
| zipko174 | 15.5（874） | 33.3（874） | 51.2（874） | 33.0 | 45.0 | 58.4 | 69.2 | 0.050 |
| qwen3-asr | 16.4（874） | 31.7（874） | 46.5（874） | 26.1 | 36.8 | 56.5 | 67.2 | 0.289 |
| zip-ko | 22.7（874） | 93.8（874） | 90.9（874） | 84.3 | 88.9 | 95.0 | 95.2 | 0.026 |
| sv2025 | 84.1（874） | 91.2（874） | 94.5（874） | 89.4 | 92.7 | 96.0 | 100.1 | 0.045 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| app-ko | 1.8% | 1.1% | 0 | 0 | 0.32 | App 现用标准档：Moonshine tiny 韩语 |
| sv2024-ko | 4.0% | 1.0% | 0 | 0 | 1.1 | SenseVoice 2024 int8（App 中文用的那个）认韩语 |
| sv2024-ko-long12@连说4句 | 4.5% | 1.0% | 0 | 0 | 0.9 |  |
| sv2024-ko@连说4句 | 4.5% | 1.0% | 0 | 0 | 0.86 |  |
| sv2024-ko-long8@连说4句 | 4.3% | 1.1% | 0 | 0 | 0.84 |  |
| sv2024-ko-pause03@连说4句 | 3.9% | 1.2% | 0 | 0 | 0.82 |  |
| whisper-turbo-ko | 3.5% | 2.1% | 0 | 0 | 3.01 | Whisper large-v3-turbo int8（以前整段 4.7%，但慢 10 倍） |
| app-ko-dpdf | 1.8% | 0.9% | 0 | 0 | 0.45 | App 现用 Moonshine tiny 韩语 + 识别前降噪 DPDFNet-2 |
| app-ko-gtcrn | 1.9% | 1.1% | 0 | 0 | 0.51 | App 现用 Moonshine tiny 韩语 + 识别前降噪 GTCRN（0.5 MB） |
| app-ko@连说4句 | 3.3% | 1.2% | 0 | 0 | 0.32 |  |
| dolphin-base | 5.2% | 1.5% | 0 | 0 | 0.31 | Dolphin base CTC int8（东方 40 语 + 中文方言） |
| zipko174 | 9.6% | 0.5% | 4 | 0 | 1.69 | 流式 Zipformer 韩语 156M（KsponSpeech + AI-Hub 自由对话 + 会议 约 6500 小时，自报 Kspon 7.5%，chunk-64 int8，Apache-2.0） |
| qwen3-asr | 7.2% | 0.7% | 46 | 0 | 3.25 | Qwen3-ASR 0.6B int8（以前韩语整段 8.6%） |
| zip-ko | 10.1% | 0.7% | 8 | 0 | 0.95 | Zipformer 韩语（KsponSpeech 自发口语 965 小时，k2 官方） |
| sv2025 | 57.8% | 0.4% | 70 | 0 | 0.92 | SenseVoice 2025-09-09 int8（新版） |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：합금은 기본적으로 금속 두 개 이상의 혼합물이다. 주기율표 상에 원소가 많이 있다는 것을 잊지 마라.
  - sv2024-ko（2%）：합금은 기본적으로 금속 두 개 이상의 혼합물이다 주기율표상의 원소가 많이 있다는 것을 잊지 마라.
- **fleurs** 参考：남아프리카 공화국의 특정 공원 또는 남아프리카 공화국 국립공원 전체에 입장할 수 있는 와일드 카드를 구매하는 것이 이득일 수 있습니다.
  - app-ko（0%）：남아프리카공화국의 특정 공원 또는 남아프리카공화국 국립공원 전체에 입장할 수 있는 와일드카드를 구매하는 것이 이득일 수 있습니다.
  - sv2024-ko（2%）：남아프리카 공화국의 특정 공원 또는 남아프리카 공화국 국립공원 전체에 입장할 수 있는 와일드카드를 구하는 것이 이득일 수 있습니다.
- **commonvoice** 参考：그때도 김첨지가 오래간만에 돈을 얻어서 좁쌀 한 되와
  - app-ko（32%）：그때도 김철 씨가 올해 간만에 돈을 얻어서 줍살 한 데와
  - sv2024-ko（32%）：그때도 김천치가 올해 간만에 돈을 얻어서족쌀 한 대화.
- **commonvoice** 参考：여호와 경외하기를 깨달으며 하나님을 알게 되리니
  - app-ko（19%）：요와 경애하기를 깨달으며 하나님을 알게 되리며
  - sv2024-ko（5%）：여호와 경외 학 기를 깨달 으며 하나님 을 알게 되 리니.
- **commonvoice-连说4句** 参考：여호와 경외하기를 깨달으며 하나님을 알게 되리니 문제점을 찾지 말고 해결책을 찾아라. 이 여공의 특색은 웃으면 저렇게 눈이 되곤 하는 것이다. 간난이는 곤하던 차라 한잠 푹 자고 나서 벌떡 일어났다.
- **commonvoice-连说4句** 参考：더욱 신철의 집에서 몇 번 보기도 하였다. 창 밖에 밤비가 속살거려 첫째는 벌써 눈이 감겨 오는 모양이다. 작은 것을 가지고도 고마워하고 만족할 줄 안다면 그는 행복한 사람이다.
- **fleurs-连说4句** 参考：독립 전쟁 기간 동안 13개 주는 우선 연합 규약에 따라 의회가 유일한 구성 요소인 권력이 강하지 않은 중앙 정부를 구성했다. 그러한 발견은 또한 조류에 있어서 깃털의 진화에 대한 통찰을 제공한다. 인공위성은 로켓으로 우주에 발사되었습니다. 과학자들은 지구의 대기가 우리의 빛과 시야를 왜곡시키기 때문에 우주에서 망원경을 사용합니다. 스프링복스의 경우, 다섯 경기 연패를 기록했다.
- **fleurs-连说4句** 参考：아피아는 사모아의 수도다. 이 마을은 우폴루 섬에 있으며 인구는 4만 명이 조금 안 된다. 또한 각 왕조 사이에는 여러 지방으로 분열되어 불안한 시대가 있었습니다. 가장 잘 알려진 시대로는 한나라와 진나라 사이 60년에 해당하는 시기인 삼국 시대입니다. 이것은 몇몇 동사와 사물을 구별하는 중요한 방법이다. 에어로스미스는 투어 콘서트의 남아있는 공연들을 취소했다.
- **ksponspeech_clean** 参考：비행기 값도 알아보니까 70만 원 80만 원 선에서 형성되는데.
  - sv2024-ko（15%）：비행 값도 알아보니까 70만 원8십만 원성에서 형성되는는데.
- **ksponspeech_clean** 参考：우리 작년 1년 동안
  - app-ko（12%）：우리 작년 일 년 동안
- **ksponspeech_clean-连说4句** 参考：그러니까 이제 애들이 처음엔 아직도 적응을 못하는 애들이 있거든? 하긴 나이가 있으니까. 또 동질감이 좀 있기는 하군요. 네. 음 군대에 있을 때 되게 뭐 이렇게 힘들거나 아님 이렇게 많이 또 불편한 점은 없으셨는지 한 번 묻고 싶네요. 무조건 우리 책임이야.
- **ksponspeech_clean-连说4句** 参考：그래서 1학기 때 그 시험이 있었는데 중간고사하고 기말고사가 있을 거 아냐? 우리는 그리고 시험이 다 공대다 보니까 주관식이야. 객관식이 하나도 없어. 별로 재미 없을 것 같애 가지고. 우리 작년 1년 동안 그 사람하고 한번 갈려고 호주를. 그때 안 해본 것도 한 번 해보고 싶고.
- **ksponspeech_other** 参考：뭐 업체에서 아마 지금은 단종된 빼빼로인데 두꺼운 빼빼로 알아? 초콜렛 되게 많이 묻혀져있는? 그런 거였어.
  - sv2024-ko（12%）：업체에서 아마 지금은 단종된 빼빼로데, 두꺼운 빼빼 알 초콜이 되게 많이 묻혀져 있는, 그런 거였어.
- **ksponspeech_other** 参考：일본 가있었다 했잖아. 일본 걔 가 있는 그 기간에 우리 장 장바구니 담는 게 있었어. 저거 그거 같은데? 음성인식.
  - sv2024-ko（14%）：일본 가 있었댔잖아 일본 가 있는 그 기간에 우리 장바구니 담는 게 있었어, 저거 그거 같은데 음성.
- **ksponspeech_other-连说4句** 参考：그런가? 그렇게 하고 나가는 건가 그래서 오늘 뭐 옷 사러 나간다고 그러고 나갔어. 응. 아 도 나는 상향을 쓰고 싶긴 한데 마음은 그랬다가 내가 그래도 조금 자신 있는 건 내신인데 아니 뭐가 아까워서 이렇게 안하면 니가 한번 가슴하면 가슴이 지쳐서 다음 날 힘이 안 들어가는데
- **ksponspeech_other-连说4句** 参考：내신 같은 경우에서도 경쟁이 심하니까. 영화 타짜에서는 전라도 아귀 사투리 하고 경찰이 위장 잠입 수사를 하는데, 위장 잠입 수사를 할려고 치킨집을 인수를 했는데, 그 치킨집이 장사가 너무 잘 돼서 대박 맛집이 된 거야. 나는 엄청 요즘 바쁘게 지내지.
- **magichub_ko** 参考：어 그치. 여가는 하면 할수록 난 좋- 그렇게 하나씩 배워가면은 삶의 질이 올라가는 것 같애.
  - sv2024-ko（20%）：아 그렇지지 여가는 하면 할수록 단죠 그렇게 하나씩 배워가면은 삶의 질이 올라가는 것 같아.
- **magichub_ko** 参考：어떻게 보면 이게 약간 한 철 장사잖아. 여가 산업도.
  - sv2024-ko（5%）：어떻게 보면 게 약간 한철 장사잖아 여가산업도.
- **zeroth** 参考：안 의원의 선진화법 개정 찬성 주장으로 현재 정국 이슈로 부상한 선진화법 논의에 변화가 뒤따를지 주목된다
  - sv2024-ko（7%）：안 의원의 선진화법 개정 찬선 두 장으로 현재 정국 이슈로 부상한 선진화법 논의의 변화가 뒤따를지 주목된다.
- **zeroth** 参考：한 중견법조인은 성추행을 한 대학교수를 구속하면 그게 반 대학정서를 확산시키는 것이냐 고 반문하면서 사안을 있는 그대로 보면 된다
  - sv2024-ko（0%）：한 중견법조인은 성추행을 한 대학교수를 구속하면 그게 반 대학정서를 확산시키는 것이냐 고 반문하면서 사안을 있는 그대로 보면 된다.
- **zeroth-连说4句** 参考：정권교체의 희망도 드리지 못했습니다라며 호남이 지지를 거둔다면 정계에서 은퇴하겠다고 밝혔다 이세우 전체적으로 두 분이 병원에 지금 입원하셨었는데요 박준영 돈 안 되는 공익사건 남들 다 박수쳐주는 사건은 제가 하고 당신네들은 사무실 운영해야 되니까 돈 버는 사건 당신네들이 해라 통신 회사들 역시 수중 케이블을 설치할 때 가장 안전하고 효과적인 경로를 결정할 수 있게 된다
- **zeroth-连说4句** 参考：그는 미국 관료들은 전 씨를 약화시켜 한국을 불안정하게 만들고 예측 불가능한 결과를 부를까 봐 극도로 조심했다고 기술했다 서울대 약대 관계자는 약대 입시가 편입으로 바뀐 이후에 약대는 연구의 장이 아니라 직업훈련학교로 전락한 지 오래라고 씁쓸해했다 문제는 이 기 특조위에 선체 조사 권한이 넘어갈지 아니면 선조위에서 만든 보고서만 활용할지다 이날 박경림 팀은 가장 극적인 상황 히든카드를 발동해 눈길을 끌었다

</details>

## 泰语（th）

| 候选 | 日常口语 | 总 WER（CER） | 语料平均 WER | fleurs | commonvoice | gowajee | isan | lotusdis | lotusdis_val | nexdata_th | porjai_korat | thai_elderly | tvspeech | 实时率 | 大小 MB | 句数 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| **app2-th** | 24.6 | 17.1（17.1） | 29.9 | 9.3（9.3） | 2.6（2.6） | 66.3（66.3） | 7.5（7.5） | 32.6（32.6） | 30.4（30.4） | 29.4（29.4） | 21.1（21.1） | 93.6（93.6） | 6.3（6.3） | 0.015 | 176.0 | 400 |
| chaophraya-th | 24.8 | 17.2（17.2） | 30.0 | 9.5（9.5） | 2.9（2.9） | 66.3（66.3） | 7.6（7.6） | 32.5（32.5） | 30.3（30.3） | 30.1（30.1） | 21.0（21.0） | 93.6（93.6） | 6.3（6.3） | 0.022 | 176.0 | 400 |
| app2-th-gtcrnm3 | 24.4 | 17.2（17.2） | 29.8 | 9.5（9.5） | 2.4（2.4） | 66.3（66.3） | 7.8（7.8） | 31.1（31.1） | 31.7（31.7） | 28.6（28.6） | 20.8（20.8） | 93.6（93.6） | 6.4（6.4） | 0.127 | 176.0 | 400 |
| app2-th-gtcrnm6 | 24.0 | 17.2（17.2） | 29.7 | 9.9（9.9） | 2.5（2.5） | 66.3（66.3） | 8.0（8.0） | 31.7（31.7） | 30.6（30.6） | 27.5（27.5） | 20.8（20.8） | 93.4（93.4） | 6.5（6.5） | 0.097 | 176.0 | 400 |
| openthai21-hw | 28.2 | 18.9（18.9） | 30.7 | 10.4（10.4） | 3.9（3.9） | 55.5（55.5） | 8.3（8.3） | 39.6（39.6） | 32.5（32.5） | 31.7（31.7） | 27.4（27.4） | 88.3（88.3） | 9.1（9.1） | 0.032 | 44.4 | 1000 |
| openthai21 | 28.4 | 20.0（20.0） | 33.1 | 11.4（11.4） | 2.0（2.0） | 64.5（64.5） | 10.5（10.5） | 38.5（38.5） | 35.5（35.5） | 30.5（30.5） | 35.7（35.7） | 93.4（93.4） | 9.1（9.1） | 0.018 | 44.4 | 400 |
| typhoon-edge | 30.5 | 21.2（21.2） | 33.9 | 12.6（12.6） | 6.0（6.0） | 57.0（57.0） | — | 43.9（43.9） | 37.8（37.8） | 31.0（31.0） | 19.1（19.1） | 88.2（88.2） | 9.3（9.3） | 0.016 | 44.4 | 900 |
| typhoon-rt-hw | 29.9 | 21.2（21.2） | 34.7 | 12.0（12.0） | 5.2（5.2） | 57.2（57.2） | — | 43.4（43.4） | 38.7（38.7） | 29.0（29.0） | 29.8（29.8） | 88.1（88.1） | 8.7（8.7） | 0.163 | 137.9 | 900 |
| typhoon-edge-hw | 31.1 | 21.2（21.2） | 33.9 | 12.1（12.1） | 5.1（5.1） | 57.1（57.1） | — | 44.3（44.3） | 38.5（38.5） | 32.1（32.1） | 18.4（18.4） | 88.2（88.2） | 9.4（9.4） | 0.021 | 44.4 | 900 |
| **app-th** | 27.4 | 21.9（21.9） | 33.8 | 9.1（9.1） | 3.3（3.3） | 64.0（64.0） | 23.5（23.5） | 35.6（35.6） | 40.1（40.1） | 22.5（22.5） | 35.4（35.4） | 92.5（92.5） | 11.6（11.6） | 0.050 | 759.0 | 400 |
| typhoon-rt | 31.6 | 22.1（22.1） | 35.6 | 12.0（12.0） | 5.4（5.4） | 57.5（57.5） | — | 44.7（44.7） | 40.5（40.5） | 31.3（31.3） | 30.8（30.8） | 88.1（88.1） | 9.8（9.8） | 0.028 | 137.9 | 900 |
| typhoon-edge-k42 | 31.2 | 22.2（22.2） | 35.0 | 13.2（13.2） | 7.2（7.2） | 59.2（59.2） | — | 43.2（43.2） | 38.3（38.3） | 33.0（33.0） | 23.3（23.3） | 87.6（87.6） | 10.3（10.3） | 0.006 | 49.7 | 900 |
| pathumma-rnnt | 36.2 | 24.8（24.8） | 34.5 | 11.9（11.9） | 4.8（4.8） | 55.6（55.6） | 19.4（19.4） | 50.2（50.2） | 39.7（39.7） | 37.1（37.1） | 21.1（21.1） | 87.7（87.7） | 17.7（17.7） | 0.035 | 137.9 | 1000 |
| openthai21-ort | 失败：sherpa-onnx 2.0.4 加载失败：ModuleNotFoundError: No module named 'sentencepiece' | | | | | | | | | | | | | | |
| sherpa-onnx-zipformer-thai-2024-06-20 | 失败：没有结果 | | | | | | | | | | | | | | |

每格：词错误率（字错误率），%（中日韩泰老挝两栏都按字）。干净录音。加粗 = App 现用（对照）。“日常口语” = 两人对聊/自由说话/电话/聚会/成人话题各语料的平均（英语、马来语按统一写法后算），**选型主看这一栏**；会议、财报电话会、新闻朗读类只作补充。

### 三种条件（clean = 原样；phone = 外放+混响+底噪+回声；noisy = 真实噪声库 × 信噪比轮换）

| 候选 | clean | phone | noisy | noisy 20 dB | noisy 10 dB | noisy 5 dB | noisy 0 dB | 实时率（含降噪） |
|---|---|---|---|---|---|---|---|---|
| **app2-th** | 17.1（400） | 33.0（400） | 39.4（400） | 25.9 | 31.9 | 44.9 | 54.2 | 0.015 |
| chaophraya-th | 17.2（400） | 32.9（400） | 39.3（400） | 25.9 | 31.8 | 44.8 | 54.1 | 0.022 |
| app2-th-gtcrnm3 | 17.2（400） | 32.9（400） | 38.3（400） | 25.1 | 31.5 | 43.8 | 52.1 | 0.121 |
| app2-th-gtcrnm6 | 17.2（400） | 33.3（400） | 37.5（400） | 24.1 | 31.7 | 42.2 | 51.4 | 0.091 |
| openthai21-hw | 18.9（1000） | 39.9（1000） | 47.0（1000） | 26.9 | 42.2 | 58.3 | 62.2 | 0.031 |
| openthai21 | 20.0（400） | 42.5（400） | 48.8（400） | 36.6 | 40.5 | 54.9 | 62.7 | 0.018 |
| typhoon-edge | 21.2（900） | 40.8（900） | 49.2（900） | 29.4 | 44.3 | 60.9 | 64.4 | 0.016 |
| typhoon-rt-hw | 21.2（900） | 43.3（900） | 52.6（900） | 30.3 | 48.7 | 65.7 | 68.0 | 0.161 |
| typhoon-edge-hw | 21.2（900） | 40.1（900） | 49.0（900） | 29.0 | 43.4 | 60.8 | 64.9 | 0.021 |
| **app-th** | 21.9（400） | 40.3（400） | 47.7（400） | 36.0 | 37.9 | 54.8 | 61.4 | 0.051 |
| typhoon-rt | 22.1（900） | 42.4（900） | 52.1（900） | 30.0 | 48.0 | 64.9 | 67.9 | 0.027 |
| typhoon-edge-k42 | 22.2（900） | 41.9（900） | 49.8（900） | 31.0 | 44.4 | 61.5 | 64.4 | 0.006 |
| pathumma-rnnt | 24.8（1000） | 41.3（1000） | 51.0（1000） | 32.5 | 46.1 | 61.7 | 65.1 | 0.035 |

| 候选 | 删字率 | 插字率 | 空结果 | 宽松 WER（总 / 各语料） | 加载 s | 说明 |
|---|---|---|---|---|---|---|
| app2-th | 7.0% | 3.5% | 3 | 0 | 0.63 | App 现用标准档（D-006L）：Chao Phraya 泰语 |
| chaophraya-th | 7.0% | 3.5% | 3 | 0 | 0.69 | Chao Phraya ASR th-edge（FastConformer 110M CTC，int8 176 MB，作者 FLEURS 6.3% / LOTUSDIS 近讲 18.4%），CC BY-NC-SA |
| app2-th-gtcrnm3 | 7.2% | 3.5% | 4 | 0 | 0.82 | App 现用标准档（D-006L）：Chao Phraya 泰语 + 降噪 gtcrn 与原声混合（降噪占 0.3） |
| app2-th-gtcrnm6 | 7.1% | 3.6% | 5 | 0 | 0.58 | App 现用标准档（D-006L）：Chao Phraya 泰语 + 降噪 gtcrn 与原声混合（降噪占 0.6） |
| openthai21-hw | 6.9% | 3.9% | 6 | 0 | 0.9 | OpenThai2.1 ASR Edge TDT 束搜索 + 热词（泰语成人词表核心说法） |
| openthai21 | 7.4% | 4.1% | 4 | 0 | 0.79 | OpenThai2.1 ASR Edge（iApp，FastConformer 33M，TDT+CTC 混合，TDT 支；作者榜单 CER 16.5% vs Typhoon Edge 22.7%；本工作流 NeMo 导出 int8），OpenThai Community License 1.1（年收入 1000 万美元以下可商用） |
| typhoon-edge | 8.3% | 4.1% | 14 | 0 | 0.73 | Typhoon ASR Edge（SCB10X，FastConformer 33M，TDT+CTC 混合，这里用 TDT 支贪心；本工作流 NeMo 导出 int8），CC BY-SA 4.0 |
| typhoon-rt-hw | 9.4% | 3.9% | 26 | 0 | 0.95 | Typhoon ASR Realtime 束搜索 + 热词（泰语成人词表核心说法，hotwords_score 1.5） |
| typhoon-edge-hw | 8.7% | 4.0% | 19 | 0 | 0.59 | Typhoon ASR Edge TDT 束搜索 + 热词（默认：泰语成人词表每个意思前两个说法，hotwords_score 1.5） |
| app-th | 9.7% | 3.5% | 5 | 0 | 1.15 | App 现用标准档：Zipformer 泰语 |
| typhoon-rt | 10.0% | 4.1% | 24 | 0 | 0.82 | Typhoon ASR Realtime（SCB10X，FastConformer-Transducer 114M，RNNT 贪心；本工作流 NeMo 导出 int8），CC BY 4.0 |
| typhoon-edge-k42 | 9.2% | 4.5% | 8 | 0 | 0.43 | Typhoon ASR Edge CTC 头的第三方 sherpa int8 转换（krut42，50 MB，不用装 NeMo；和 typhoon-edge-ctc 应该差不多），CC BY-SA 4.0 |
| pathumma-rnnt | 16.9% | 2.2% | 12 | 0 | 1.06 | Pathumma STT FastConformer-RNNT large（NECTEC，114M，RNNT 贪心；本工作流 NeMo 导出 int8），CC BY 4.0 |

<details><summary>示例（每个语料前 2 句）</summary>

- **fleurs** 参考：Chandra Shekhar Solanki ผู้กำกับการตำรวจกล่าวว่า ผู้ต้องหาปรากฏตัวในศาลโดยปิดบังใบหน้าของตนเอง
  - app2-th（32%）：ชาานด้าเช็คคาโซลกิผู้กํากับการตํารวจกล่าวว่าผู้ต้องหาปรากฏตัวในสัตว์โดยปิดบังใบหน้าของตน
  - chaophraya-th（32%）：ชาานด้าเช็คคาโซลกิผู้กํากับการตํารวจกล่าวว่าผู้ต้องหาปรากฏตัวในสัตว์โดยปิดบังใบหน้าของตน
  - app-th（32%）：ชานด้าเช็คคาโซลากิผู้กํากับการตํารวจกล่าวว่าผู้ต้องหาปรากฏตัวในสัตว์โดยปิดบังใบหน้าของตน
- **fleurs** 参考：ระวังอย่าให้ผ้าร้อนเกินไป (ซึ่งอาจทำให้เกิดการหดตัวหรือไหม้เกรียมในกรณีที่รุนแรง)
  - app2-th（5%）：ระวังอย่าให้ผ้าร้อนเกินไปซึ่งอาจทําให้เกิดการหดตัวหรือไม่้เกรี่ยในกรณีที่รุนแรง
  - chaophraya-th（5%）：ระวังอย่าให้ผ้าร้อนเกินไปซึ่งอาจทําให้เกิดการหดตัวหรือไม่้เกรี่ยในกรณีที่รุนแรง
  - app-th（3%）：ระวังอย่าให้ผ้าร้อนเกินไปซึ่งอาจทําให้เกิดการหดตัวหรือไม่เกรียมในกรณีที่รุนแรง
- **commonvoice** 参考：นี่เป็นประสบการณ์ที่พบได้ทั่วไปกับพวกเราทุกคน
- **commonvoice** 参考：ฉันมีความสุขกับการดื่มด่ำสุขภาพเขา
- **gowajee** 参考：เครป หอ ใน สอง ไส้ กี่ บาท
- **gowajee** 参考：ลด ความแรง น้ำ
- **isan** 参考：ข้อยคิดว่ากู้เงินกับคนฮู้จักบ่ดีเลย เพราะว่าหยัง เพราะว่าเลาเป็นหมู่ ซั่วบางเที่ยฮู้ ยืมเงินเพิ่นแล้วฮู้บ่สามารถฮู้หนี้เลาได้ แล้วบัดนี้บ่กล้าสิไปหาเขาเดะ เสีย เสียหมู่อีก เดี๋ยวเขาสิ ห่าเขาเจ้าอยากได้เงิน โอ๊ย มา มาถามเงินนำฮู้ ฮู้บ่มีฮู้หนี้เพิ่นอีก โอ๊ย เสียหมู่อย่าไปยืม
  - app2-th（13%）：ข้อยคิดว่า กู้เงินกับคนรู้จักบ่ดีเลยเพราะว่าหเพราะว่าเลาเป็นหมู่ซ่วบางเที่ยเรายืมเงินเพิ่นแล้วเราบ่สามารถใช้หนี้เลาได้แล้วบัดนี้บ่กล้าสิไปหาเขานี้เสียเสียหมู่อีกเดี๋ยวเราจั่งสิห่าเขาเจ้าอยากได้เงินโอ๊ยมามาถามเงินนําเราเราบ่มีใช้หนี้ปานนี้โอ๊ยเสียหมู่อย่าไปยืม
  - chaophraya-th（13%）：ข้อยคิดว่า กู้เงินกับคนรู้จักบ่ดีเลยเพราะว่าหเพราะว่าเลาเป็นหมู่ซ่วบางเที่ยเรายืมเงินเพิ่นแล้วเราบ่สามารถใช้หนี้เลาได้แล้วบัดนี้บ่กล้าสิไปหาเขาที่เสียเสียหมู่อีกเดี๋ยวเราจั่งสิห่าเขาเจ้าอยากได้เงินโอ๊ยมามาถามเงินนําเราเราบ่มีใช้หนี้ปานนี้โอ๊ยเสียหมู่อย่าไปยืม
  - app-th（37%）：คอยคิดว่า ก็กู้เงินกับคนหูจากบ่อดีเลยผัวยังผัวเราเป็นมูซัวบางทีเขายืมเงินไปแล้วเขาก็สามารถใส่หนีเราได้เราบ่ดีบอกกล้าสิไปหาเขาที่เสียเสียมูอีกเดี๋ยวเขาจะข้าเจ้าอยากได้เงินมามาถามเงินนําห้องเขาบอกมีเสนีปณีโอ๊ยเสียมูอย่าไปยืม
- **isan** 参考：ผู้ใดที่เปิดบัญชีธนาคาร กะย่อมเป็นลูกค้าของธนาคารกันทั้งนั้นล่ะ
- **lotusdis** 参考：อื๊มอะไรอย่างนี้ครับผม
  - app2-th（18%）：อะไรอย่างนี้ครับผม
  - chaophraya-th（18%）：อะไรอย่างนี้ครับผม
  - app-th（18%）：อะไรอย่างนี้ครับผม
- **lotusdis** 参考：เออเราก็เลย
- **lotusdis_val** 参考：ไม่ได้เป็น Buffet นะ Buffet อ๋อเป็น Buffet ติ่มซำตอนเช้าใช่ใช่อื๋มก็กินอย่างละสองสามลูกครับ
- **lotusdis_val** 参考：อื๋มเพราะว่ามีพี่ที่รู้จักอะเค้าทำไข่เค็มมาให้เป็นของขวัญปีใหม่
  - app2-th（9%）：เพราะว่ามีพี่ที่รู้จักอะเค้าทําไขเคมมาให้เป็นของขวัญปีใหม่
  - chaophraya-th（9%）：เพราะว่ามีพี่ที่รู้จักอะเค้าทําไขเคมมาให้เป็นของขวัญปีใหม่
  - app-th（12%）：เพราะว่ามีพี่ที่รู้จักเขาทําไข่เค็มมาให้เป็นของขวัญปีใหม่
- **nexdata_th** 参考：ฮัลโหลสวัสดีครับ
  - app2-th（6%）：ฮัโหลสวัสดีครับ
  - chaophraya-th（6%）：ฮัโหลสวัสดีครับ
  - app-th（38%）：สวัสดีครับ
- **nexdata_th** 参考：เออมันมีเรื่องความที่มีร้านขายเยอะด้วยเลยแล้วเศรษฐกิจแบบนี้คนเขาก็ต้องซื้อแบบ
- **porjai_korat** 参考：สินค่า นี่ ชื่ออะไร๋ ครับ
- **porjai_korat** 参考：ท่าน ลด ราคา ลง ได้ไหม
- **thai_elderly** 参考：เปิดพัดลมให้ส่ายหน้าหันมาหาฉันหน่อย
- **thai_elderly** 参考：ปิดไฟในอีกสามสิบห้านาที
- **tvspeech** 参考：ตัวสั้นนี่ที่ผมเชียร์ที่สุดคือ skill program
- **tvspeech** 参考：ThaiPublica Podcast สนับสนุนโดย EXIM Bank ธนาคารเพื่อการส่งออกและนำเข้าแห่งประเทศไทย และ OR บริษัท ปตท. น้ำมันและการค้าปลีก จำกัด มหาชน สวัสดีครับ นี่คือพอดแคสต์ความยั่งยืน ThaiPublica sustainability จากไทยพับลิก้า

</details>


工作流运行：https://github.com/injjngg-lab/offline-translator/actions/runs/50074836042（提交 cab22c0）
