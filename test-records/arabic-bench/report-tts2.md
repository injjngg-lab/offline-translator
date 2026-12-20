# 阿拉伯语朗读实测（CI 电脑 CPU 4 线程）

回听错误率：合成语音再识别回来与原文比较（按词，统一写法），越低越清楚；回听用 Whisper turbo（本身识别就有误差，只作相对比较）。实时率 < 1 才能边合成边播。

| 语言 | 模型 | 回听错误率 | 每句耗时 | 实时率 |
|---|---|---|---|---|
| ar | FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic） | 21.4% | 1.09s | 0.34 |
| ar | MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数） | 23.2% | 0.20s | 0.06 |

## 回听结果

- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：عفواً، أين أقرب محطة مترو؟ → عفوا أين أقرب محطة متروين
- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：بكم هذا؟ ممكن تنزل السعر شوي؟ → بكم هذا ممكن تنزل السعر شوي؟
- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：لازم أروح المطار بكرة الصبح الساعة سبعة. → لازم أروح المطار بكرة الصبح الساعة سبعة
- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：آسف، ما فهمت. ممكن تتكلم أبطأ شوي؟ → آسف ما فهمت ممكن تتكلم أبطأ شوي
- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：رحلتي رقم EK 307 إلى دبي، البوابة B12. → رحلتين رقمعا إلى دبي البوا
- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：الغرفة حلوة كثير، بس المكيف ما يشتغل. → الغرفة حلوة كثير بص المكيّف ما يشت
- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：تعالي نامي جنبي الليلة، اشتقت لك كثير. → تعالي نامي جنب الليلة اشتقت ل
- ar FastPitch + HiFiGAN + CATT 自动加元音（tts_arabic）：يرجى من جميع المسافرين التوجه إلى بوابة الصعود فوراً. → يرجى من جميع المسافرين التوجه إلى بوابة الصعود فورا
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：عفواً، أين أقرب محطة مترو؟ → عفوا أين أقرب محطة مترو
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：بكم هذا؟ ممكن تنزل السعر شوي؟ → بكم هذا ممكن تنزل السعر شوية
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：لازم أروح المطار بكرة الصبح الساعة سبعة. → لازم أروح المطار بكرة الصبح الساعة سبعة
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：آسف، ما فهمت. ممكن تتكلم أبطأ شوي؟ → آسف ما فهمت ممكن تتكلم أبطأ شوي
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：رحلتي رقم EK 307 إلى دبي، البوابة B12. → رحلتين رقمع إلى دبي البوا
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：الغرفة حلوة كثير، بس المكيف ما يشتغل. → الغرفة حلوة كثير بص المكيّف ما يش
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：تعالي نامي جنبي الليلة، اشتقت لك كثير. → تعالي نامي جنب الليلة اشتقت ل
- ar MixerTTS-128 + Vocos + CATT 自动加元音（tts_arabic，290 万参数）：يرجى من جميع المسافرين التوجه إلى بوابة الصعود فوراً. → يرجى من جميع المسافرين التوجه إلى بوابة السعود فورا
运行 https://github.com/injjngg-lab/offline-translator/actions/runs/50607825744（提交 b1bee14）；Supertonic/MMS 对照见 report-tts.md（同句子同回听模型）
