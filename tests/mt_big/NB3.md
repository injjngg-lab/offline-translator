# 老挝↔中 普通集第 3 批（normal-b3）
先读 SPEC.md（格式、src/ref×2/must/must_not 写法同成人集，scene 换成下面的名字）。再读本方向已有 normal-b1/b2（仓库 /home/user/offline-translator/tests/mt_big/gen/<本方向>/normal-b*.jsonl，只读），不写意思相同或换几个字的句子。
这是“普通场景”测试集：日常交流、实用播报，绝不能有成人内容。用途是检查翻译模型在普通句子上准不准、会不会被带成成人意思。
场景配额（合计 500）：restaurant 40（点菜、口味、结账）、directions_transport 40（问路、嘟嘟车、长途车、机场）、clinic_pharmacy 35（看病、症状、药量）、hotel 35、shopping_bargain 40（市场砍价、数字价格）、work_colleague 35、family_relatives 35（家人亲戚日常）、weather_smalltalk 30、phone_internet 30（手机卡、流量、转账）、rent_housing 30、temple_festival 30（寺庙、泼水节、布施，老挝本地习俗）、announcement 40（机场/车站/商场广播、导游讲解，2–5 句）、collision 50（普通句里含有在别的语境可能被误读成成人意思的词，如“干”“搞”“上”“睡”“摸”“鸡”“套餐”“硬”“湿”等对应的老挝说法；must_not 写误读成成人意思的中文/老挝说法）、asr_noisy 50（语音识别风格：无标点、近音错一两个字、口头禅）。
比例：2–4 句长句约 25%，2–6 字短句约 10%。数字、时间、价格、地名要准确对应，must 里写上。
