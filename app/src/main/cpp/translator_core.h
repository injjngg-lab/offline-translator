// 离线翻译推理核心（与安卓无关，便于在电脑上做自动化测试）
#pragma once
#include <algorithm>
#include <atomic>
#include <functional>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

struct llama_model;
struct llama_context;
struct llama_vocab;
struct llama_sampler;
struct llama_batch_ext;
typedef int32_t llama_token;

class TranslatorEngine {
public:
    ~TranslatorEngine();
    // n_threads_batch：读提示词（一次算一批 token，吃算力）用的线程数，<=0 时与 n_threads 相同；
    // 生成（一次一个 token，吃内存带宽）用 n_threads
    bool load(const std::string &path, int n_threads, int n_ctx, int n_threads_batch = 0);
    // 识别正在用几个线程（0 = 没在识别），全部引擎共用。计算库各线程每一步都空转着互相等，总线程超过核数时
    // 少一个线程没排上就全体干等（D-013E）；识别时翻译只用剩下的核，识别一结束下一个词元起恢复。只影响快慢，不改译文
    static void set_busy_threads(int n) { busy_threads_.store(n > 0 ? n : 0, std::memory_order_relaxed); }
    // 想用 want 个、识别占 busy 个、共 cores 个核时，实际用几个：至少 2 个，不超过 want
    static int share_threads(int want, int busy, int cores);
    // on_partial 返回 false 时中止生成；返回完整译文（保证是完整的 UTF-8）
    std::string generate(const std::string &user_prompt, int max_tokens,
                         const std::function<bool(const std::string &)> &on_partial);
    // 按 token 流式生成：每生成一个 token 就回调一次，参数是这个 token 新增的原始字节
    // （可能为空，也可能是被切断的半个 UTF-8 字符，由调用方自行缓冲拼接）。
    // on_token 返回 false 或调用了 cancel() 时立即停止；返回到停止为止的全部输出（保证是完整的 UTF-8）
    std::string generate_tokens(const std::string &user_prompt, int max_tokens,
                                const std::function<bool(const char *data, size_t len)> &on_token);
    // 几句一起翻（拍照一页几十块菜名/段落，12-31 用户“拍照翻译有点慢”）：同一模型另开一个上下文，最多 kBatch 句各占一条序列，
    // 读提示词一次读完，之后每步一次算完各句的下一个词元。手机/电脑上生成一个词元的时间主要花在读一遍模型权重，
    // 几句共用这一遍读，4 句一起每句约快 1.8 倍（电脑 4 线程，菜名提示词 60 词元）。贪心时每句结果和逐句翻基本一样
    // （矩阵按批算，浮点加法顺序不同，极少数句子个别词可能不同）。不用投机/查表、不复用提示词缓存；
    // on_done(第几句, 译文) 每句翻完回调一次。会拿本引擎的锁，和 generate 互斥。返回和 prompts 一一对应的译文
    std::vector<std::string> generate_batch(const std::vector<std::string> &user_prompts, int max_tokens,
                                            const std::function<void(int, const std::string &)> &on_done);
    static constexpr int kBatch = 4;
    // 放掉 generate_batch 的上下文（离开拍照页时调，省内存；下次用再建）
    void release_batch();
    void cancel() { cancel_ = true; }
    std::string formatted_prompt(const std::string &user_prompt) const;

    // 最近一次生成的耗时统计（用于性能测试）
    struct Stats { int slot = 0; int n_prompt = 0; int n_reused = 0; int n_gen = 0; double prefill_ms = 0; double decode_ms = 0; double sample_ms = 0;
                   // 投机解码：草稿一共猜了几个词元、主模型接受了几个（接受率 = n_accept / n_draft）、
                   // 主模型批量验证了几次、草稿模型花的时间（含草稿读提示词）
                   int n_draft = 0; int n_accept = 0; int n_verify = 0; double draft_ms = 0; };
    Stats last_stats() const { return stats_; }
    // 关掉后每句都从头计算提示词（对照测试用）
    void set_reuse_prefix(bool on) { reuse_prefix_ = on; }
    /** 只给对比测试：true = 按 D-001M 以前的做法套对话模板（见 formatted_prompt） */
    void set_legacy_template(bool on) { legacy_template_ = on; }
    // 只给 tests/host/mt_cli 筛候选模型用：提示词已经自己按模型卡拼好（含角色记号），不再套对话模板。App 不开。
    void set_raw_prompt(bool on) { raw_prompt_ = on; }
    // 只给 tests/host/mt_cli 做对比（MT_NO_BOS=1 = 任何模型都不加开头记号）；App 不调
    void set_add_special(bool on) { add_special_ = on; }
    // 分词时加不加模型自带的开头记号（BOS）：模板只是“原样输出内容”（MiLMMT）时按模型卡不加
    // （D-001MC 云端运行 52787219510，老挝↔中 1000 句：不加 合格 +0.4～+2.8 点、COMET 持平或 +0.3，四块里三块好一点）；其余按 GGUF 的 add_bos_token
    bool add_bos() const { return add_special_ && (legacy_template_ || !raw_content_template()); }
    bool raw_content_template() const;
    // 采样方式（对照测试用；App 默认用混元官方推荐参数）：temperature<=0 = 贪心（每步取概率最大的词，结果固定）
    void set_sampling(float temperature, int top_k, float top_p) { temp_ = temperature; top_k_ = top_k; top_p_ = top_p; }
    // 只用前 n 份提示词缓存（对照测试用：1 = 只留一份的老做法）
    void set_slots(int n) { n_slots_ = std::max(1, std::min(n, kSlots)); clear_all_slots(); }

    // 投机解码（只在贪心 temperature<=0 时生效，输出和不投机逐字相同）：借用另一个引擎已加载的小模型
    // （高质量档里给短句用的 1.8B）当草稿，用它的模型新建一个本引擎自己的草稿上下文（不碰对方的上下文、KV、锁，
    // 对方可以同时翻别的句子）；草稿上下文到第一次贪心生成时才建，采样时不多占内存。小模型一次猜 n_draft 个词元，主模型一次批量验证、接受和自己贪心结果一致的前缀。
    // 两个模型词表一致：草稿词元直接拿给主模型验证。词表不一致但都是字节级 BPE（7B 和 1.8B 就是这样）：
    // 按“文字”转换——草稿用它自己的聊天模板读同一份提示词、猜出一段文字，再用主模型的分词切成候选
    // （ICML 2025 异构词表无损投机解码的 SLEM 做法），输出照样和不投机逐字相同；其余情况不启用（打日志）返回 false。
    // 对方引擎被释放前会自动先把草稿摘掉，不会留下悬空指针；
    // 调用方也应在释放对方之前先调 detach_draft()。会等本引擎正在进行的生成结束。
    bool attach_draft(TranslatorEngine *draft_owner, int n_draft);
    void detach_draft();
    // 每轮让草稿猜几个词元（<=0 = 不投机，对照测试用）
    void set_n_draft(int n) { n_draft_ = std::max(0, std::min(n, kMaxDraft)); }
    // 只用于测试：词表一致也强制走“按文字转换”的路径（本地只有 1.8B，用它自己当草稿核对新路径）。要在 attach_draft 之前设
    void set_force_text_draft(bool on) { force_text_draft_ = on; }

    // 查表投机（D-008L）：老挝文在本模型词表里几乎全按字节切（一个老挝字 2–3 个词元，同样意思的中文只要七分之一），
    // 中→老挝每句要多生成好几倍词元，所以特别慢。给一段目标语言文字（每行一句），建“前 1–max_order 个词元 → 最常见的下一个”的表；
    // 贪心生成、没挂草稿模型时，用这张表接着猜几个词元，主模型一次批量验证（和投机解码同一套验证，输出和不查表逐字相同）。
    // 只收至少含一个“字节碎片”词元（单独不成完整字的）的上下文：中文、英文等正常切词的输出几乎查不到，不多算。
    // 返回表里的条目数；传空串 = 关掉。要在 load 之后调。
    int set_lookup_corpus(const std::string &lines, int max_order = 6);
    // 查表每轮最多猜几个词元（<=0 = 不查表，对照测试用）
    void set_lookup_draft(int n) { ng_draft_ = std::max(0, std::min(n, kMaxDraft)); }

private:
    llama_model *model_ = nullptr;
    llama_context *ctx_ = nullptr;
    llama_context *ctx_b_ = nullptr;  // generate_batch 用的上下文（第一次用时才建）
    bool ctx_b_failed_ = false;
    const llama_vocab *vocab_ = nullptr;
    std::string tmpl_;
    bool legacy_template_ = false;
    bool raw_prompt_ = false;
    bool add_special_ = true;
    int n_ctx_ = 0;
    std::atomic<bool> cancel_{false};
    std::mutex mu_;
    Stats stats_;
    // KV 缓存里留几份提示词：对话里两个人来回说，中→外、外→中的提示词开头（译成哪种语言的说明）不一样，
    // 只留一份时每换一次方向前缀就作废；按“谁的公共前缀最长、平手用最久没用的”在几份里挑一份接着用。
    static constexpr int kSlots = 2;
    struct Slot {
        std::vector<llama_token> toks;  // 这份缓存里依次存着哪些 token（位置 0 起，序列号 = 下标）
        uint64_t used = 0;              // 最近一次使用的序号（越小越久没用）
        int stable = 0;                 // 上次用它时接上了多长的公共前缀（这份缓存“值多少”）
    };
    Slot slots_[kSlots];
    uint64_t clock_ = 0;
    int n_slots_ = kSlots;
    bool reuse_prefix_ = true;
    // D-006L：默认贪心解码（temperature 0）。FLEURS 十个方向 + 日常口语对话 1173 句实测 1.8B：
    // 外→中 COMET +0.27～0.45、中→外 +0.19～0.38，不变慢，而且同一句每次结果一样（原来 0.7 采样单条会波动）。
    float temp_ = 0.0f;
    int top_k_ = 20;
    float top_p_ = 0.6f;
    void clear_all_slots();
    // 第一个词元就是结束符（译文为空）时，改取概率最高的非结束符词元（MiLMMT-4B 中→老挝 240 句里 43 句首词元即结束）
    llama_token first_non_eog(llama_token tok, int idx);

    // ---- 投机解码（草稿模型） ----
    static constexpr int kMaxDraft = 16;
    // 草稿取词元用的重复惩罚，必须和 generate_tokens 里采样器链的 penalties（64、1.05）一致
    static constexpr int kPenaltyLastN = 64;
    static constexpr float kPenaltyRepeat = 1.05f;
    int n_threads_ = 1, n_threads_batch_ = 1;
    static std::atomic<int> busy_threads_;
    // 所有推理都走这里：每一步开始前按识别占用的核数调整线程数
    int process(llama_context *ctx, llama_batch_ext *batch);
    llama_model *draft_model_ = nullptr;       // 借来的草稿模型（属于 draft_owner_）
    llama_context *draft_ctx_ = nullptr;        // 本引擎自己的草稿上下文（第一次贪心生成时才建）
    bool draft_ctx_failed_ = false;             // 建草稿上下文失败过：不再每句重试
    TranslatorEngine *draft_owner_ = nullptr;   // 借谁的模型
    const llama_vocab *draft_vocab_ = nullptr;  // 草稿模型的词表
    std::vector<llama_token> draft_toks_;       // 草稿 KV 里依次存着哪些 token（只用序列 0，跨句复用提示词前缀；草稿词表的编号）
    int n_draft_ = 5;
    bool draft_text_ = false;        // 按文字转换草稿（两个词表不一致时）
    bool force_text_draft_ = false;  // 测试用：词表一致也按文字转换
    llama_token eog_guess_ = -1;
    // ---- 查表投机 ----
    std::unordered_map<uint64_t, llama_token> ng_;  // 键 = (阶数, 前几个词元) 的哈希
    std::vector<char> frag_;                        // 每个词元是不是字节碎片
    std::vector<std::string> ng_leads_;             // 表里文字的三字节字常见的前两个字节（老挝文 E0BA/E0BB）：最近几个词元里有才查表
    int ng_order_ = 0;
    int ng_draft_ = 4;
    // 从 seq 末尾起查表连猜最多 k 个，放进 out（清空后追加）
    void lookup_drafts(const std::vector<llama_token> &seq, int k, std::vector<llama_token> &out) const;     // 文字路径里草稿说“结束了”时给主模型的候选结束符：主模型上次真正出的那个结束符
    // 谁借了本引擎的模型当草稿：本引擎析构前先让它们摘掉。只在交换/增删列表时短暂持有 reg_mu_，
    // 持有 reg_mu_ 时从不去拿任何引擎的 mu_（加锁顺序：借用方 mu_ → 出借方 reg_mu_），不会死锁
    std::mutex reg_mu_;
    std::vector<TranslatorEngine *> borrowers_;
    void free_draft_locked();  // 调用方已持有 mu_
    bool ensure_draft_ctx_locked();
    // 贪心 + 草稿：从读提示词开始的整个生成循环（generate_tokens 里调用，已持有 mu_）
    // user_prompt：文字路径里草稿用它自己的聊天模板渲染同一条消息
    void generate_speculative(llama_sampler *smpl, llama_batch_ext *batch, int s_id, const std::string &user_prompt,
                              const std::vector<llama_token> &tokens, int n_keep, int max_tokens,
                              const std::function<bool(const char *, size_t)> &on_token, std::string &out);
    // 文字路径的一轮草稿（generate_speculative 里调用）：草稿 KV 追上 [草稿提示词 + 草稿分词(已生成的文字 S)]，
    // 贪心猜 k 个草稿词元，还原成文字，再用主模型分词切成候选放进 cand（主模型词表，最多 k 个）。
    // last = 主模型最后一个已生成的词元；dseq、dguess 是复用的缓冲；草稿算错时把 draft_ok 置 false
    void draft_text_round(llama_batch_ext *dbatch, const std::vector<llama_token> &dprompt, const std::string &S,
                          llama_token last, int k, std::vector<llama_token> &dseq, std::vector<llama_token> &dguess,
                          std::vector<llama_token> &cand, bool &draft_ok);
};

size_t complete_utf8_prefix(const std::string &s);
