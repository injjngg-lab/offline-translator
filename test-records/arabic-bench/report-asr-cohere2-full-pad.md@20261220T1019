# 阿拉伯语识别实测（真人录音，每个测试集最多 60 句，CI 电脑 4 线程 CPU）

每格：**按词错误率** · 按字错误率 · 每句耗时 · 实时率。“日常口语”= Casablanca + SADA 方言对白（选型主栏，按句数加权）。

| 模型 | 日常口语（加权） | fleurs | casa-Egypt | casa-Jordan | casa-Palestine | casa-UAE | casa-Morocco | sada |
|---|---|---|---|---|---|---|---|---|
| Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 |  |  |  |  |  |  |  |  |

## 加载与失败记录

- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 加载 7.8s（cohere2-full）
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 fleurs 失败：UnicodeDecodeError: 'utf-8' codec can't decode byte 0xd8 in position 0: unexpected end of data
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 casa-Egypt 失败：UnicodeDecodeError: 'utf-8' codec can't decode byte 0xd8 in position 0: unexpected end of data
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 casa-Jordan 失败：UnicodeDecodeError: 'utf-8' codec can't decode byte 0xd8 in position 0: unexpected end of data
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 casa-Palestine 失败：UnicodeDecodeError: 'utf-8' codec can't decode byte 0xd8 in position 0: unexpected end of data
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 casa-UAE 失败：UnicodeDecodeError: 'utf-8' codec can't decode byte 0xd8 in position 0: unexpected end of data
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 casa-Morocco 失败：UnicodeDecodeError: 'utf-8' codec can't decode byte 0xd8 in position 0: unexpected end of data
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解 sada 失败：UnicodeDecodeError: 'utf-8' codec can't decode byte 0xd8 in position 0: unexpected end of data
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：被截断重解 54 次 / 72 句
- SenseVoice 语种判断失败：本作业不测语种判断（NO_LID）

## 示例（每个测试集第 1 句）

**fleurs** 参考：تشكلت في المحيط الأطلسي اليوم عاشر عاصفة مُسماة لموسم الأعاصير الأطلسية، العاصفة شبه الاستوائية جيري.
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：تشكلت في المحيط الأطلسي اليوم عاشر عاصفة مسماة لموسم الأعاصير الأطلسية، العاصفة شبه الاستوائية جيري.

**casa-Egypt** 参考：لا حول ، ده أنا مش سامع حاجة، مش سامع حاجة و انت عارف يا معلم كويس.
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：لا حول، ده أنا مش سامع حاجة، مش سامع حاجة وأنت عارف يا معلم كويس.

**casa-Jordan** 参考：ول علي وعلى بختي ما في ناس تهتم فيي ولا بمستقبلي عشان انا يتيم انا عارف
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：والله علي وعلى بختي، ما في ناس مهتم في ولا في مستقبلي عشان أنا يتيم، أنا عارف.

**casa-Palestine** 参考：هاظا بتسلمو لعمك أبو جبر تسليم اليد، و بتقلو وزارة الحكم المحلي قررت تحويل المشاريع من كفر اللوز لإم الحيطان
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：هذا بتسلمه لعمك أبو جبر تسليم اليد، وبتقول له وزارة الحكم المحلي قررت تحويل المشاريع من كفر اللوز لأم الحيطان.

**casa-UAE** 参考：أبوي الله يهداك أي استقراطي إلي انته تقول عليه هذا، هذا مال شحاتين، أبوي هذي حفيدتك الوحيدة، إتيبلها جذي شهالذوق !
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：أبوي الله يهداك، أي سقراط اللي إنت تقول عليه هذا؟ هذا مال شحاتين؟ أبوي هذه حفيدتك الوحيدة تجيب لها تشذيش هالذوق.

**casa-Morocco** 参考：فراسك أماما كون مهدي بقا ساكن معانا فالدار كون شديت الباك شحال هادي من نهار مشا عند الجيلالي مابقيتش كانعرف نقرا حيت هو لي كان كايشرحليا كلشي
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：فراسك أماما كون مهدي بقى ساكن معانا فالدار كون شديت الباك شحال هادي من نهار مشى عند جيلال لي مبقيتش كنعرف نقرا حيت هو لي كان كيشرح لي كلشي

**sada** 参考：الديرة نت الديرة دوت الديرة نت الديرة نت
- Cohere Transcribe 2.0（sakurasui v1 接口）+ 截断重解：الدين الدين الإسلامي دون الدين الإسلامي دون الدين الإسلامي

CPU：4 核；sherpa-onnx 2.0.4；运行 https://github.com/injjngg-lab/offline-translator/actions/runs/50612059452（提交 dbed177）
