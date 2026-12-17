# Claude 裁判参考（R35，12-17 用户提议并同意）

难句（ref_clean.py 的 B/C 类）由 Claude 看多个识别模型的结果 + 上下文/词表，挑或改出最可信的一版，标把握 high/mid/low。
Claude 听不了音频，只能在候选之间裁判；low 的不进干净子集。

## 试点 1（en-pilot1.jsonl，12-17）
英语难句 30 句（AMI/EDACC/CHiME-6/People's Speech/Svarah/尼日利亚口音，旧的 5 个候选模型，裁判时没看人工参考），
统一写法后和人工参考比的错误率：Claude 裁判 15.4%，最好的单个模型（Parakeet v2）17.8%，Parakeet v3 18.9%，
Canary/SenseVoice 23.5%，Moonshine 30.5%。按把握：high 8 句 10.7%、mid 10 句 10.9%、low 12 句 28.9%。
high 里剩下的差别多是写法（Rs 1000 ↔ rupees one thousand、TNG ↔ T and G）和人工参考自己的错（Columbia Free Trade
Agreement 应为 Colombia），也有句首口头禅没听全。结论：裁判比任何单个模型更接近人工参考，但只看文字到不了 1% 级参考；
要配能听音频的大模型给候选，并且候选模型要更强（这轮英语 Cohere/Qwen3/Whisper）。
