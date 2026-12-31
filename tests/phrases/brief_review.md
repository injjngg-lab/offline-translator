# 常用句库 · 第三步：母语口吻复核（交叉验证）

安卓离线翻译 App 的“常用句”：中国用户点一句，App 把目标语言说法显示并朗读给当地人。另一位译者已经翻好，你是**第二位独立复核人**。
用户标准（原话）：“整句意思没错是最重要的，人要看的懂理解，然后是自然，通畅，地道”；“每个词都只是生硬对应并不是准确”。

输入：`工作目录 phrases/review/in_<代码>.jsonl`，每行 `{"id","scene","zh","en","t"}`，t 是待复核译文（复核英语时 t 就是 en）。以中文 zh 为准。
场景：greet 寒暄、food 餐馆、taxi 打车、transit 公交地铁火车、direction 问路、airport 机场、plane 飞机上、arrival 入境、hotel、shop、pay 付款、smalltalk 闲聊、sights 景点、cafe、market 超市、delivery 外卖快递、car 租车、medical 看病、pharmacy 药店、help 求助、police 报警、phone、money、beauty 按摩美发、work 商务、rent 租房、date 约会、bar 酒吧、flirt 调情、intimate 床上、aftercare 事后（后三个只在亲密模式显示，成年伴侣自愿，露骨照译不软化不夸大）。
约定：说话人默认男性（泰语 ครับ）；date/flirt/intimate/aftercare 对方默认女性，但句子内容明显是女方说的，可按女方口吻；陌生人场景礼貌口语，亲密场景平语。

逐句检查，只挑**真有问题**的：意思错/漏/多、对方听不懂或会误会、生硬直译不像母语者说的、语气/敬语不合场景、错字、文字混写（老挝文混泰文等）、一个句子里给了多个备选。小的风格偏好不要改。

输出：`工作目录 phrases/review/fix_<代码>.jsonl`，每行 `{"id": "...", "t": "改后的整句", "why": "中文简述原因"}`；没问题的句子不写。临时文件放 `临时目录 rev_<代码>/`，不要动其他文件。
最后用中文回报：检查了多少句、改了多少句、几类典型问题各举一例。
