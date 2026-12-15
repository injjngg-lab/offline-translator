# 工作约定（每个会话开工前必读）

安卓离线语音翻译 App。用户只用中文交流；回复、提交说明、文档都用中文、说人话。

## 1. 开工先读（按顺序，5 分钟内读完）

1. **项目记忆** `/channel_private/MEMORY.md`（memory 工具读写）：用户确认过的要求、每轮真机反馈的修法与教训。和本次改动相关的专题文件必须读（索引里每行写了“改什么之前读”）。
2. **需求台账** `docs/acceptance/requirements.md`：所有已确认要求、来源日期、验收门禁。**以用户最新明确确认为准**；★ 是被用户纠正过的，最容易再犯。
3. **交付记录** `docs/acceptance/delivery-log.md` 最后几条：上一轮交付了什么、哪些还“待真机确认”、断在哪里。
4. **滚动规划** `docs/acceptance/roadmap.md`：下一轮先做什么、为什么这么排、哪些路试过不行。**开工不问用户优先级**，直接从第三节最前面没做的开始。
5. 进行中的线程（`list_threads` / `read_thread`）：别和正在做同一块的线程撞车。

## 2. 工具与环境限制（已核实，别再试）

- 安卓编译、模拟器只能靠 GitHub Actions；本地只能跑纯 Python / C++（mt_cli）/ 纯 Kotlin 小工程。
- 云端代理拦 dl.google.com、huggingface.co、modelscope；模型从仓库 release `model-mirror` 用 `gh api` 下载（Hy-MT3-1.8B Q4_K_M 等）。
- 本会话不能 `gh release upload`/改 release，只能让 CI 上传；`gh` 只能用 REST（`gh api`）。
- mt_cli：`ABIS="" ./scripts/fetch-deps.sh && cmake -S tests/host -B build-host && cmake --build build-host --target mt_cli`。

## 3. 分支与出包

- 主开发分支 `claude/project-thread-v3ymza`（PR #2 → main）。各线程开自己的分支，PR 指向主开发分支；推送前先 `git fetch` + merge。
- **只有主开发分支（和 main）的打包会覆盖下载直链 apk-latest**；其他分支的包发到 `apk-<分支名>` 预发布页，给用户试就发那个链接。
- App 的“设置 → 版本”和闪退记录里的版本号带提交号（如 `0.1.0-c14b209`），apk-latest 的发布说明写同一个提交号。

## 4. 每轮怎么做（Loop）

1. **先写交付物和通过条件**：在 `delivery-log.md` 加一条（模板在文件里）：要交付什么、对应哪些 R 编号、通过条件。通过条件优先用用户给过的原句/截图/原文。
2. **算门禁**：`python3 tests/acceptance/check_gates.py`（默认和主开发分支比）→ 列出这次必须过的门禁；`--markdown` 可直接贴进 PR。门禁定义在 `tests/acceptance/gates.json`。
3. 做 → 跑门禁 → 看结果改，直到通过。失败就修，不要换说法。
4. **通过才算完**；在交付记录里写每个门禁的证据（CI 链接、结果文件、对比数字），以及“无法验证（原因）”。
5. 卡住（权限、信息、工具）时：在交付记录里写卡点、已完成到哪、下一步从哪继续，再告诉用户需要他做什么。
6. **每轮收尾写下一轮规划**（用户 12-15 要求，R24）：出包后更新 `roadmap.md`——把这轮结果和之前各轮的遗留问题放在一起看，查资料、分析，写出下一轮要提升的点（**必须含速度**）和要补的测试集，自己按“提升多大、影响面、难易、云端能否验证”排先后并写理由；试过不行的记进“试过不行的”表，避免重复和返工；把“已覆盖到”改成这轮的 D 编号，同步一份要点到项目记忆。**排优先级不问用户**。

**只在这三种情况问用户**：会明显改变交付、会造成大量返工、难以撤销（比如换掉一个已确认的模型/方案、删用户数据）。其他可逆细节自己定，在回复里说一句按什么理解的。

## 5. 交付时怎么说（Verifier）

- 只有门禁全过才能说“修好了”；涉及真机才能看出的（速度、闪烁、回声、实际在用的模型、手感）只能说“云端测试通过，**待真机确认**”，并写清在哪看、看什么。
- 宣布“新包已出”前核对 G-apk：apk-latest 发布说明的提交号 = 这次交付的提交，改动确实在里面（PR 没合进主开发分支就不算）。
- 用户真机反馈后，在交付记录里补“用户验收结果”：通过 / 指出问题（对应 R 编号，是否第 2 次以上）。

## 6. 质量底线（每次都要守）

- **成人优化不外溢**：改词表、亲密语境、分句、提示词，必须跑普通对话回归（G-general），must_not 命中 0 条。
- 每轮真机反馈的原文/截图句子，修之前先放进回归集（tests/general、tests/adult_dialogue、tests/asr_correct、tests/asian4），修完用它证明。
- Python 对照实现与 App Kotlin 实现同步（G-mirror，check_gates 会查）。
- 速度不退步（G-perf）：准确和速度一起看，高质量档也不能让用户等。
- 界面文字固定中文（G-ui-zh）。
- 有无审查版本的模型同等条件下用无审查版；许可只记录。

## 7. 收尾

- 新结论/教训写进项目记忆对应专题文件（没有就新建，并在 MEMORY.md 加一行索引）；需求变化同步改 `requirements.md`。
- 返工（用户第 2 次指出同一问题）时，在 `docs/acceptance/rework-cases.md` 和 `tests/acceptance/rework_cases.json` 加一条，并让 `test_rework_replay.py` 覆盖它。
