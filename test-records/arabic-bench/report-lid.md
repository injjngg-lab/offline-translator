# 阿拉伯语识别实测（真人录音，每个测试集最多 60 句，CI 电脑 4 线程 CPU）

每格：**按词错误率** · 按字错误率 · 每句耗时 · 实时率。“日常口语”= Casablanca + SADA 方言对白（选型主栏，按句数加权）。

| 模型 | 日常口语（加权） | fleurs | casa-Egypt | casa-Jordan | casa-Palestine | casa-UAE | casa-Morocco | sada |
|---|---|---|---|---|---|---|---|---|

## 语种判断（阿拉伯语取各测试集共 28 句，其余语言 FLEURS 各 24 句）

| 方法 | ar | zh | en | hi | ms | lo | th | vi | ja | ko |
|---|---|---|---|---|---|---|---|---|---|---|
| SenseVoice 标签（现有自动模式） | en 71%、ja 18%、zh 4% | zh 96%、yue 4% | en 100% | en 100% | en 100% | en 58%、yue 25%、zh 17% | yue 50%、en 38%、zh 8% | yue 71%、en 21%、zh 8% | ja 100% | ko 100% |
| Whisper tiny 语种识别（每句 0.29s） | ar 79%、en 4%、cy 4% | zh 100% | en 100% | hi 100% | id 46%、ms 21%、ml 12% | th 67%、vi 17%、km 8% | th 100% | vi 100% | ja 100% | ko 100% |
| Whisper base 语种识别（每句 0.45s） | ar 96%、cs 4% | zh 100% | en 100% | hi 96%、ur 4% | ms 58%、id 42% | th 100% | th 96%、vi 4% | vi 100% | ja 100% | ko 100% |
| Whisper small 语种识别（每句 1.23s） | ar 89%、en 7%、mn 4% | zh 100% | en 100% | hi 92%、ur 8% | ms 79%、id 12%、jw 4% | th 100% | th 100% | vi 100% | ja 100% | ko 100% |

## 加载与失败记录


## 示例（每个测试集第 1 句）

CPU：4 核                               AMD EPYC 7763 64-Core Processor；运行 https://github.com/injjngg-lab/offline-translator/actions/runs/50591403740（提交 6f69f3c）
