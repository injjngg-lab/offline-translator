# 常用句库（R65★，D-001PH，2026-12-31）

App 读的是 `app/src/main/assets/phrases/phrases.json`（它就是源文件，改句子直接改它）：
- `categories` 按显示顺序排；每个场景 `names` 是 22 种界面语言的场景名，`adult: true` 的场景（调情/亲密/事后）只在亲密模式显示。
- 每句 `_id` 是固定编号，收藏按它记：旧句沿用“场景-序号”（如 `food-3`），新句是“场景-nNNN”。**改句子、重排、挪场景都不要改 `_id`**；新加的句子用新编号。
- 场景内顺序 = 使用频率（最常说的在前）。同一句话可以出现在几个场景，但同一场景内不重复。

这次扩充的做法（可照着再扩）：
1. `brief_write.md`：按 `scenes.json`（场景、目标句数、覆盖范围）写中文原句 + 英文，旧句全部保留并按频率混排。
2. `brief_translate.md`：以中文为准翻其余 20 种语言（说话人默认男性；约会/亲密类对方默认女性，句子明显是女方说的按女方口吻）。
3. `brief_review.md`：英日韩越泰老挝由第二人独立逐句复核，只改真有问题的句子（这次共改 112 句）。
4. `python3 tests/phrases/script_check.py app/src/main/assets/phrases/phrases.json`：按 App 的 TextLang 规则查中日韩泰老印阿俄每句文字是不是那种语言（和 PhrasebookTest.scriptMatchesLanguage 同一规则），没输出就是全过。

- 女性说话人版本：键 `<语言码>@f`（如 `th@f`），只在和男性版不同时才写；设置“我的性别”选女时 App 用它（Phrase.text(lang, female)）。约会类场景（date/flirt/intimate/aftercare）的女性版里对方是男性。写法见 `brief_female.md`。
- 所有 20 种外语都经过第二人逐句复核（英日韩越泰老挝 112 句、其余 15 种 422 句）。

已知限制：没按“对方的性别”再分版本（同性情侣用约会类句子时称呼可能不对）；“我软了”“叫我爸爸”这类女性不适合说的句子女性版照用原句。
