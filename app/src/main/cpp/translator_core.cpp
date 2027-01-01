#include "translator_core.h"

#include <thread>

#include <algorithm>
#include <cstdlib>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <unordered_map>
#include <vector>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "TranslatorCore", __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "TranslatorCore", __VA_ARGS__)
#else
#define LOGE(...) (fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#define LOGI(...) (fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#endif

namespace {
uint64_t ng_key(const llama_token *t, int k) {
    uint64_t h = 1469598103934665603ULL ^ (uint64_t) k;
    for (int i = 0; i < k; ++i) { h ^= (uint64_t) (uint32_t) t[i]; h *= 1099511628211ULL; }
    return h;
}

// all_logits：每个位置都要 logits（投机解码时主模型批量验证用），否则只要最后一个
void batch_set_tokens(llama_batch_ext *batch, llama_seq_id seq, const llama_token *tokens, int32_t n, llama_pos pos0,
                      bool all_logits = false) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n; ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, seq, tokens[i]);
        const llama_pos pos = pos0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
        if (all_logits && i < n - 1) llama_batch_ext_set_output_logits(batch, idx, true);
    }
    llama_batch_ext_set_output_logits(batch, n - 1, true);
}

// 草稿模型取词元：和主模型一样先按最近 last_n 个生成的词元做重复惩罚（llama 的 penalties：正的除、负的乘），
// 再取最大的。草稿猜得准不准只影响接受率、不影响输出；不做惩罚时 1.8B 自己给自己当草稿接受率只有九成出头。
// 会改动 logits（草稿上下文自己的输出缓冲，取完就不用了）
llama_token draft_pick(float *logits, int n_vocab, const llama_token *hist, int n_hist, int last_n, float penalty) {
    std::vector<llama_token> seen(hist + std::max(0, n_hist - last_n), hist + n_hist);
    std::sort(seen.begin(), seen.end());
    seen.erase(std::unique(seen.begin(), seen.end()), seen.end());
    for (llama_token t : seen) {
        if (t < 0 || t >= n_vocab) continue;
        logits[t] = logits[t] <= 0 ? logits[t] * penalty : logits[t] / penalty;
    }
    int best = 0;
    for (int i = 1; i < n_vocab; ++i)
        if (logits[i] > logits[best]) best = i;
    return best;
}

// 两个模型能不能一个当另一个的草稿：特殊词元、抽查的词元文本都一样才行。
// 词表大小可以差一点（≤1024，只在末尾）：同一家的大小模型常给大的补几个占位词元（MiLMMT-46-4B 262208 vs 1B 262144），
// 共有的那段一样就行——草稿猜的编号都在共有段里；主模型序列里出现共有段以外的编号时本句不再投机（见 generate_speculative）
bool same_vocab(const llama_vocab *a, const llama_vocab *b, std::string &why) {
    const int na = llama_vocab_n_tokens(a), nb = llama_vocab_n_tokens(b);
    const int n = std::min(na, nb);
    if (std::abs(na - nb) > 1024) { why = "词表大小不同 " + std::to_string(na) + " vs " + std::to_string(nb); return false; }
    if (llama_vocab_type(a) != llama_vocab_type(b)) { why = "分词方式不同"; return false; }
    if (llama_vocab_bos(a) != llama_vocab_bos(b) || llama_vocab_eos(a) != llama_vocab_eos(b) || llama_vocab_eot(a) != llama_vocab_eot(b)) {
        why = "BOS/EOS/EOT 不同"; return false;
    }
    // 前 512 个（特殊词元、字节）、每隔 97 个抽一个、最后 512 个（后加的特殊词元）
    auto check = [&](int t) {
        const char *x = llama_vocab_get_text(a, t), *y = llama_vocab_get_text(b, t);
        if ((x == nullptr) != (y == nullptr) || (x && std::strcmp(x, y) != 0)) { why = "词元 " + std::to_string(t) + " 文本不同"; return false; }
        if (llama_vocab_is_eog(a, t) != llama_vocab_is_eog(b, t)) { why = "词元 " + std::to_string(t) + " 是否结束符不同"; return false; }
        return true;
    };
    for (int t = 0; t < n; t += (t < 512 || t >= n - 512) ? 1 : 97)
        if (!check(t)) return false;
    return true;
}

// 把一段文字切成词元（add_special：加 BOS 等；parse_special：把 <|...|> 这类写法认成特殊词元。模型生成的文字两个都不要）
std::vector<llama_token> tokenize_text(const llama_vocab *v, const std::string &s, bool add_special, bool parse_special) {
    if (s.empty() && !add_special) return {};
    int n = llama_tokenize(v, s.c_str(), (int32_t) s.size(), nullptr, 0, add_special, parse_special);
    if (n >= 0) return {};
    std::vector<llama_token> out(-n);
    n = llama_tokenize(v, s.c_str(), (int32_t) s.size(), out.data(), (int32_t) out.size(), add_special, parse_special);
    if (n < 0) return {};
    out.resize(n);
    return out;
}

// 一个词元的原始字节（特殊词元不出字）
std::string token_bytes(const llama_vocab *v, llama_token t) {
    char buf[256];
    const int n = llama_token_to_piece(v, t, buf, sizeof(buf), 0, false);
    return n > 0 ? std::string(buf, n) : std::string();
}

// 整段都是合法 UTF-8（开头不是半个字、结尾不缺字节）
bool utf8_whole(const std::string &s) {
    size_t i = 0;
    while (i < s.size()) {
        const unsigned char c = (unsigned char) s[i];
        const int need = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : (c & 0xF8) == 0xF0 ? 4 : 0;
        if (need == 0 || i + need > s.size()) return false;
        for (int j = 1; j < need; ++j)
            if (((unsigned char) s[i + j] & 0xC0) != 0x80) return false;
        i += need;
    }
    return true;
}
}  // namespace

size_t complete_utf8_prefix(const std::string &s) {
    size_t i = s.size();
    int back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = (unsigned char) s[i - 1];
        if ((c & 0xC0) == 0x80) { --i; ++back; continue; }
        int need = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : 4;
        return (back + 1 >= need) ? s.size() : i - 1;
    }
    return s.size();
}

TranslatorEngine::~TranslatorEngine() {
    cancel_ = true;
    // 先摘掉自己借来的草稿，再让借了本引擎模型的引擎摘掉草稿（会等它们正在进行的生成结束），最后才释放模型
    detach_draft();
    std::vector<TranslatorEngine *> bs;
    {
        std::lock_guard<std::mutex> g(reg_mu_);
        bs.swap(borrowers_);
    }
    for (auto *b : bs) b->detach_draft();
    std::lock_guard<std::mutex> lock(mu_);
    if (ctx_b_) llama_free(ctx_b_);
    if (ctx_) llama_free(ctx_);
    if (model_) llama_model_free(model_);
}

std::atomic<int> TranslatorEngine::busy_threads_{0};

int TranslatorEngine::share_threads(int want, int busy, int cores) {
    if (busy <= 0 || cores <= 0) return want;
    // 识别在跑时再空出一个核（D-001D）：边说边出时草稿识别几乎一直在跑，4 核上混元 3 + 草稿 1 把核占满，
    // 收音、界面也要处理器，草稿一次从 0.7 秒拖到 3 秒，中文原文 12 秒不动。8 核手机上混元 7 → 6。
    return std::max(1, std::min(want, std::max(2, cores - busy - 1)));
}

int TranslatorEngine::process(llama_context *ctx, llama_batch_ext *batch) {
    const int busy = busy_threads_.load(std::memory_order_relaxed);
    const int cores = (int) std::thread::hardware_concurrency();
    llama_set_n_threads(ctx, share_threads(n_threads_, busy, cores), share_threads(n_threads_batch_, busy, cores));
    return llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
}

bool TranslatorEngine::load(const std::string &path, int n_threads, int n_ctx, int n_threads_batch) {
    static std::once_flag once;
    std::call_once(once, [] { llama_backend_init(); });
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    model_ = llama_model_load_from_file(path.c_str(), mp);
    if (!model_) { LOGE("failed to load model: %s", path.c_str()); return false; }
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) n_ctx;
    cp.n_batch = (uint32_t) n_ctx;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads_batch > 0 ? n_threads_batch : n_threads;
    // 几份提示词缓存共用同一块 n_ctx 大小的 KV（不多占内存，7B 在手机上本来就紧）；放不下时丢掉最久没用的那份
    cp.n_seq_max = kSlots;
    cp.kv_unified = true;
    ctx_ = llama_init_from_model(model_, cp);
    if (!ctx_) { LOGE("failed to create context"); return false; }
    vocab_ = llama_model_get_vocab(model_);
    n_ctx_ = n_ctx;
    n_threads_ = (int) cp.n_threads;
    n_threads_batch_ = (int) cp.n_threads_batch;
    const char *t = llama_model_chat_template(model_, nullptr);
    if (t) tmpl_ = t;
    // 记一行实际用上的 CPU 加速（DOTPROD / MATMUL_INT8(i8mm) / REPACK 等）和线程数，真机 logcat 搜 TranslatorCore 就能核对
    LOGI("loaded %s threads=%d/%d ctx=%d | %s", path.c_str(), cp.n_threads, cp.n_threads_batch, n_ctx, llama_print_system_info());
    return true;
}

bool TranslatorEngine::attach_draft(TranslatorEngine *owner, int n_draft) {
    if (owner == nullptr || owner == this) return false;
    detach_draft();
    std::lock_guard<std::mutex> lock(mu_);
    if (!ctx_ || !owner->model_) return false;
    std::string why;
    const llama_vocab *dv = llama_model_get_vocab(owner->model_);
    const bool same = same_vocab(vocab_, dv, why);
    // 词表不一致：两边都是字节级 BPE（任何文字都能切、切出的词元能原样还原成字节）才能按文字转换
    const bool text_ok = llama_vocab_type(vocab_) == LLAMA_VOCAB_TYPE_BPE && llama_vocab_type(dv) == LLAMA_VOCAB_TYPE_BPE;
    if (!same && !text_ok) {
        LOGE("draft model not used: vocab mismatch (%s), not both byte-level BPE", why.c_str());
        return false;
    }
    {
        std::lock_guard<std::mutex> g(owner->reg_mu_);
        owner->borrowers_.push_back(this);
    }
    draft_owner_ = owner;
    draft_model_ = owner->model_;
    draft_vocab_ = dv;
    draft_ctx_failed_ = false;
    draft_text_ = !same || force_text_draft_;
    if (eog_guess_ < 0) eog_guess_ = llama_vocab_eot(vocab_) != LLAMA_TOKEN_NULL ? llama_vocab_eot(vocab_) : llama_vocab_eos(vocab_);
    set_n_draft(n_draft);
    LOGI("draft attached: n_draft=%d mode=%s%s%s", n_draft_, draft_text_ ? "text" : "token",
         same ? "" : " (vocab differs: ", same ? "" : (why + ")").c_str());
    return true;
}

bool TranslatorEngine::ensure_draft_ctx_locked() {
    if (draft_ctx_) return true;
    if (!draft_model_ || draft_ctx_failed_) return false;
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) n_ctx_;       // 要装下和主模型一样长的提示词 + 译文
    cp.n_batch = (uint32_t) n_ctx_;
    cp.n_threads = n_threads_;
    cp.n_threads_batch = n_threads_batch_;
    cp.n_seq_max = 1;
    draft_ctx_ = llama_init_from_model(draft_model_, cp);
    if (!draft_ctx_) { LOGE("failed to create draft context, speculation off"); draft_ctx_failed_ = true; return false; }
    draft_toks_.clear();
    return true;
}

void TranslatorEngine::free_draft_locked() {
    if (draft_ctx_) llama_free(draft_ctx_);
    draft_ctx_ = nullptr;
    draft_model_ = nullptr;
    draft_vocab_ = nullptr;
    draft_text_ = false;
    draft_toks_.clear();
    if (draft_owner_) {
        // 持有本引擎 mu_ 时出借方不会被析构完（它的析构要先拿到本引擎的 mu_ 来摘草稿），这里访问它是安全的
        std::lock_guard<std::mutex> g(draft_owner_->reg_mu_);
        auto &v = draft_owner_->borrowers_;
        v.erase(std::remove(v.begin(), v.end(), this), v.end());
    }
    draft_owner_ = nullptr;
}

void TranslatorEngine::detach_draft() {
    std::lock_guard<std::mutex> lock(mu_);
    free_draft_locked();
}

llama_token TranslatorEngine::first_non_eog(llama_token tok, int idx) {
    if (!llama_vocab_is_eog(vocab_, tok)) return tok;
    const float *lg = llama_get_logits_ith(ctx_, idx);
    if (!lg) return tok;
    const int n_vocab = llama_vocab_n_tokens(vocab_);
    llama_token best = tok;
    float bv = 0;
    bool have = false;
    for (llama_token t = 0; t < n_vocab; ++t) {
        if (llama_vocab_is_eog(vocab_, t) || llama_vocab_is_control(vocab_, t)) continue;
        if (!have || lg[t] > bv) { bv = lg[t]; best = t; have = true; }
    }
    return best;
}

void TranslatorEngine::clear_all_slots() {
    if (ctx_) llama_memory_clear(llama_get_memory(ctx_), true);
    for (auto &s : slots_) { s.toks.clear(); s.stable = 0; }
    if (draft_ctx_) llama_memory_clear(llama_get_memory(draft_ctx_), true);
    draft_toks_.clear();
}

// 按模型自带的对话模板（GGUF 里的 jinja）把一句用户话包成提示词。
// llama_chat_apply_template 不跑 jinja，只按模板里的关键词猜是哪一家的格式，有两处猜错（D-001M 核对，12-23）：
//  1) 混元 Hy-MT3-1.8B（还有 Hy-MT2/1.5-1.8B）官方模板 = <bos><｜hy_User｜>{话}<｜hy_Assistant｜>，但模板里同时有
//     hy_Assistant 和 hy_begin▁of▁sentence，llama.cpp b13002 把它认成 HunyuanVL（混元 OCR）格式，拼成
//     <bos>{话}<｜hy_User｜>——用户标记跑到话后面、也没有“该助手回答了”的标记；
//  2) 小米 MiLMMT-46 的模板是“原样输出内容”（模型卡：提示词直接喂、不加任何特殊记号），llama.cpp 认不出返回 -1，
//     以前就退回 "hunyuan-dense"，把混元的 <｜hy_User｜> 当普通文字塞给 Gemma 模型（偶尔吐出 <｜hy_User｜> 空壳就是这么来的）。
// 这两种自己按官方模板拼；其余（Hy-MT3-7B 的 <|startoftext|>…<|extra_0|> 等）llama.cpp 认得对，照旧。
// legacy_template_=true 时完全按旧做法（只给 tests/host/mt_cli 做新旧对比用，App 不开）。
static bool contains(const std::string &s, const char *x) { return s.find(x) != std::string::npos; }

bool TranslatorEngine::raw_content_template() const {
    return !tmpl_.empty() && tmpl_.find('<') == std::string::npos
        && (contains(tmpl_, "message.content") || contains(tmpl_, "message['content']")) && !contains(tmpl_, "role");
}

std::string TranslatorEngine::formatted_prompt(const std::string &user) const {
    if (raw_prompt_) return user;
    if (!legacy_template_ && !tmpl_.empty()) {
        if (contains(tmpl_, "<｜hy_User｜>") && contains(tmpl_, "<｜hy_Assistant｜>") && contains(tmpl_, "<｜hy_begin▁of▁sentence｜>")
            && contains(tmpl_, "hy_place▁holder▁no▁2")) {
            return "<｜hy_begin▁of▁sentence｜><｜hy_User｜>" + user + "<｜hy_Assistant｜>";
        }
        if (raw_content_template()) return user;   // 模板只是原样输出内容（MiLMMT）：提示词直接喂
    }
    llama_chat_message msg{"user", user.c_str()};
    const char *names[] = {tmpl_.empty() ? nullptr : tmpl_.c_str(), legacy_template_ ? "hunyuan-dense" : nullptr};
    for (const char *t : names) {
        if (t == nullptr) continue;
        std::vector<char> buf(user.size() * 2 + 256);
        int32_t n = llama_chat_apply_template(t, &msg, 1, true, buf.data(), (int32_t) buf.size());
        if (n > (int32_t) buf.size()) {
            buf.resize(n + 1);
            n = llama_chat_apply_template(t, &msg, 1, true, buf.data(), (int32_t) buf.size());
        }
        if (n > 0) return std::string(buf.data(), n);
    }
    LOGE("chat template not supported, using raw prompt");
    return user;
}

std::string TranslatorEngine::generate(const std::string &user_prompt, int max_tokens,
                                       const std::function<bool(const std::string &)> &on_partial) {
    // 在逐 token 接口上累积，只把完整的 UTF-8 前缀交给 on_partial
    std::string out;
    size_t emitted = 0;
    return generate_tokens(user_prompt, max_tokens, [&](const char *data, size_t len) {
        if (len == 0 || !on_partial) return true;
        out.append(data, len);
        size_t ready = complete_utf8_prefix(out);
        if (ready > emitted) {
            emitted = ready;
            return on_partial(out.substr(0, ready));
        }
        return true;
    });
}

std::string TranslatorEngine::generate_tokens(const std::string &user_prompt, int max_tokens,
                                              const std::function<bool(const char *, size_t)> &on_token) {
    if (!ctx_) return "";
    std::lock_guard<std::mutex> lock(mu_);
    cancel_ = false;

    const std::string prompt = formatted_prompt(user_prompt);
    const int n_prompt = -llama_tokenize(vocab_, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, add_bos(), true);
    if (n_prompt <= 0 || n_prompt + max_tokens > n_ctx_) {
        LOGE("prompt too long: %d tokens", n_prompt);
        return "";
    }
    std::vector<llama_token> tokens(n_prompt);
    llama_tokenize(vocab_, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), n_prompt, add_bos(), true);

    // 复用留在 KV 缓存里的公共前缀（聊天模板 + “将以下文本翻译为…”说明，同方向每句都一样；D-011 前成人语境还多一段语气引导），
    // 只计算后面不同的部分：短句的提示词有一大半是这段固定前缀，7B 读提示词的时间能省一半以上。
    // 至少留最后一个 token 重新计算，才能拿到下一个 token 的概率。
    llama_memory_t mem = llama_get_memory(ctx_);
    int s_id = 0, n_keep = 0;
    if (reuse_prefix_) {
        // 公共前缀够长（占这句提示词三分之一以上，同方向的说明接上了）就接着用那一份；
        // 只接上聊天模板开头那几个 token 时，说明换了方向或换了上文：改用最不值钱的一份（接上的最少、最久没用），
        // 把另一个方向的缓存留着，下次换回来还能接上
        int k_of[kSlots] = {0};
        int best = 0;
        for (int s = 0; s < n_slots_; ++s) {
            const auto &c = slots_[s].toks;
            const int lim = std::min((int) c.size(), n_prompt - 1);
            int k = 0;
            while (k < lim && c[k] == tokens[k]) ++k;
            k_of[s] = k;
            if (k > k_of[best]) best = s;
        }
        s_id = best;
        if (k_of[best] * 3 < n_prompt) {
            for (int s = 0; s < n_slots_; ++s) {
                const Slot &a = slots_[s], &b = slots_[s_id];
                if (a.stable < b.stable || (a.stable == b.stable && a.used < b.used)) s_id = s;
            }
        }
        best = k_of[s_id];
        n_keep = best;
        // 共用的 KV 放不下这一句（提示词 + 最多生成的 token）时，从最久没用的开始丢别的缓存
        auto others = [&] { int t = 0; for (int s = 0; s < kSlots; ++s) if (s != s_id) t += (int) slots_[s].toks.size(); return t; };
        while (others() + n_prompt + max_tokens > n_ctx_) {
            int victim = -1;
            for (int s = 0; s < kSlots; ++s)
                if (s != s_id && !slots_[s].toks.empty() && (victim < 0 || slots_[s].used < slots_[victim].used)) victim = s;
            if (victim < 0) break;
            llama_memory_seq_rm(mem, victim, -1, -1);
            slots_[victim].toks.clear();
            slots_[victim].stable = 0;
        }
        if (n_keep == 0 || !llama_memory_seq_rm(mem, s_id, n_keep, -1)) {
            llama_memory_seq_rm(mem, s_id, -1, -1);
            n_keep = 0;
        }
    } else {
        clear_all_slots();
    }
    Slot &slot = slots_[s_id];
    slot.toks.assign(tokens.begin(), tokens.begin() + n_keep);
    slot.used = ++clock_;
    slot.stable = n_keep;

    // Hy-MT2 官方推荐的采样参数：top_k 20, top_p 0.6, temperature 0.7, repetition_penalty 1.05；
    // 默认 temp_=0 走贪心（D-006L 实测更准、结果稳定），重复惩罚照留
    auto sp = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab_), 64, 1.05f, 0.0f, 0.0f));
    if (temp_ <= 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(top_k_));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p_, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp_));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));
    }

    llama_batch_ext *batch = llama_batch_ext_init(ctx_);
    batch_set_tokens(batch, s_id, tokens.data() + n_keep, n_prompt - n_keep, n_keep);

    using clk = std::chrono::steady_clock;
    auto ms = [](clk::time_point a, clk::time_point b) { return std::chrono::duration<double, std::milli>(b - a).count(); };
    stats_ = Stats();
    stats_.slot = s_id;
    stats_.n_prompt = n_prompt;
    stats_.n_reused = n_keep;

    std::string out;
    // 贪心 + 挂了草稿：走投机解码（只有贪心时输出才和不投机逐字相同，采样时不用）
    const bool use_model_draft = draft_model_ && n_draft_ > 0 && temp_ <= 0.0f && ensure_draft_ctx_locked();
    const bool use_lookup = !use_model_draft && temp_ <= 0.0f && ng_draft_ > 0 && !ng_.empty();
    if (use_model_draft || use_lookup) {
        generate_speculative(smpl, batch, s_id, user_prompt, tokens, n_keep, max_tokens, on_token, out);
        llama_batch_ext_free(batch);
        llama_sampler_free(smpl);
        return out.substr(0, complete_utf8_prefix(out));
    }
    int n_pos = n_keep;
    int n_tokens = n_prompt - n_keep;
    // 送进模型的 token（成功算完后记入这份缓存，之后的句子据此找公共前缀）
    std::vector<llama_token> pending(tokens.begin() + n_keep, tokens.end());
    for (int i = 0; i < max_tokens && !cancel_; ++i) {
        auto t0 = clk::now();
        if (process(ctx_, batch)) {
            LOGE("decode failed");
            // 缓存状态不确定：下次从头算
            clear_all_slots();
            break;
        }
        slot.toks.insert(slot.toks.end(), pending.begin(), pending.end());
        auto t1 = clk::now();
        if (i == 0) stats_.prefill_ms += ms(t0, t1); else stats_.decode_ms += ms(t0, t1);
        n_pos += n_tokens;
        llama_token tok = llama_sampler_sample(smpl, ctx_, -1);
        if (i == 0) tok = first_non_eog(tok, -1);
        stats_.sample_ms += ms(t1, clk::now());
        stats_.n_gen++;
        if (llama_vocab_is_eog(vocab_, tok)) break;
        char buf[256];
        int n = llama_token_to_piece(vocab_, tok, buf, sizeof(buf), 0, false);
        if (n < 0) n = 0;  // 单个 token 超过 256 字节的情况不会出现在本模型里，忽略
        if (n > 0) out.append(buf, n);
        // 每个 token 都回调一次（即使没有新字节），让调用方有机会及时取消
        if (on_token && !on_token(buf, (size_t) n)) break;
        if (cancel_) break;
        batch_set_tokens(batch, s_id, &tok, 1, n_pos);
        pending.assign(1, tok);
        n_tokens = 1;
    }
    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    return out.substr(0, complete_utf8_prefix(out));
}

void TranslatorEngine::release_batch() {
    std::lock_guard<std::mutex> lock(mu_);
    if (ctx_b_) { llama_free(ctx_b_); ctx_b_ = nullptr; }
    ctx_b_failed_ = false;
}

std::vector<std::string> TranslatorEngine::generate_batch(const std::vector<std::string> &user_prompts, int max_tokens,
                                                         const std::function<void(int, const std::string &)> &on_done) {
    std::vector<std::string> outs(user_prompts.size());
    if (!ctx_ || user_prompts.empty()) return outs;
    std::unique_lock<std::mutex> lock(mu_);
    cancel_ = false;
    constexpr int kCtxB = 2048;
    if (!ctx_b_ && !ctx_b_failed_) {
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = kCtxB;
        cp.n_batch = kCtxB;
        cp.n_threads = n_threads_;
        cp.n_threads_batch = n_threads_batch_;
        cp.n_seq_max = kBatch;
        cp.kv_unified = true;
        ctx_b_ = llama_init_from_model(model_, cp);
        if (!ctx_b_) { LOGE("failed to create batch context"); ctx_b_failed_ = true; }
    }
    struct Seq {
        int idx = -1;                  // 第几句
        std::vector<llama_token> toks; // 提示词
        llama_sampler *smpl = nullptr;
        int n_pos = 0, n_gen = 0, out_i = -1;
        llama_token last = 0;
        bool done = false;
        std::string out;
    };
    auto make_sampler = [&] {
        llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
        llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab_), 64, 1.05f, 0.0f, 0.0f));
        if (temp_ <= 0.0f) {
            llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
        } else {
            llama_sampler_chain_add(smpl, llama_sampler_init_top_k(top_k_));
            llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p_, 1));
            llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp_));
            llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));
        }
        return smpl;
    };
    // 没有批量上下文（建不出来）：逐句翻，结果一样只是慢
    auto one_by_one = [&](std::vector<size_t> idx) {
        lock.unlock();
        for (size_t i : idx) {
            if (cancel_) break;
            outs[i] = generate_tokens(user_prompts[i], max_tokens, nullptr);
            if (on_done) on_done((int) i, outs[i]);
        }
    };
    auto rest_from = [&](size_t from) { std::vector<size_t> v; for (size_t i = from; i < user_prompts.size(); ++i) v.push_back(i); return v; };
    if (!ctx_b_) { one_by_one(rest_from(0)); return outs; }
    llama_memory_t mem = llama_get_memory(ctx_b_);
    llama_batch_ext *batch = llama_batch_ext_init(ctx_b_);
    size_t next = 0;
    while (next < user_prompts.size() && !cancel_) {
        // 取下一组：最多 kBatch 句，提示词 + 最多生成的词元一起装得进 kCtxB
        std::vector<Seq> seqs;
        int need = 0;
        while (next < user_prompts.size() && (int) seqs.size() < kBatch) {
            const std::string prompt = formatted_prompt(user_prompts[next]);
            const int n = -llama_tokenize(vocab_, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
            if (n <= 0 || n + max_tokens > n_ctx_) {  // 和 generate_tokens 同一上限：放不下的句子给空译文
                LOGE("prompt too long: %d tokens", n);
                if (on_done) on_done((int) next, "");
                ++next;
                continue;
            }
            if (!seqs.empty() && need + n + max_tokens > kCtxB) break;
            Seq q;
            q.idx = (int) next++;
            q.toks.resize(n);
            llama_tokenize(vocab_, prompt.c_str(), (int32_t) prompt.size(), q.toks.data(), n, true, true);
            need += n + max_tokens;
            seqs.push_back(std::move(q));
        }
        if (seqs.empty()) continue;
        llama_memory_clear(mem, true);
        // 一次读完各句提示词：每句最后一个词元要 logits
        llama_batch_ext_clear(batch);
        for (int s = 0; s < (int) seqs.size(); ++s) {
            Seq &q = seqs[s];
            q.smpl = make_sampler();
            for (int i = 0; i < (int) q.toks.size(); ++i) {
                const int32_t bi = llama_batch_ext_add_token(batch, s, q.toks[i]);
                const llama_pos pos = i;
                llama_batch_ext_set_pos(batch, bi, &pos);
                if (i + 1 == (int) q.toks.size()) { llama_batch_ext_set_output_logits(batch, bi, true); q.out_i = bi; }
            }
            q.n_pos = (int) q.toks.size();
        }
        bool failed = false;
        for (int step = 0; step <= max_tokens && !cancel_; ++step) {
            if (process(ctx_b_, batch)) { LOGE("batch decode failed"); failed = true; break; }
            int alive = 0;
            for (auto &q : seqs) {
                if (q.done) continue;
                llama_token tok = llama_sampler_sample(q.smpl, ctx_b_, q.out_i);
                if (q.n_gen == 0 && llama_vocab_is_eog(vocab_, tok)) {
                    // 同 first_non_eog：第一个词元就是结束符时取概率最高的非结束符
                    const float *lg = llama_get_logits_ith(ctx_b_, q.out_i);
                    if (lg) {
                        const int nv = llama_vocab_n_tokens(vocab_);
                        float bv = 0; bool have = false;
                        for (llama_token t = 0; t < nv; ++t) {
                            if (llama_vocab_is_eog(vocab_, t) || llama_vocab_is_control(vocab_, t)) continue;
                            if (!have || lg[t] > bv) { bv = lg[t]; tok = t; have = true; }
                        }
                    }
                }
                q.n_gen++;
                if (llama_vocab_is_eog(vocab_, tok) || q.n_gen > max_tokens) { q.done = true; continue; }
                char buf[256];
                int n = llama_token_to_piece(vocab_, tok, buf, sizeof(buf), 0, false);
                if (n > 0) q.out.append(buf, n);
                q.last = tok;
                alive++;
            }
            // 翻完的句子马上回调（界面先显示），并把它占的缓存腾出来
            for (auto &q : seqs) {
                if (q.done && q.smpl) {
                    llama_sampler_free(q.smpl);
                    q.smpl = nullptr;
                    outs[q.idx] = q.out.substr(0, complete_utf8_prefix(q.out));
                    if (on_done) on_done(q.idx, outs[q.idx]);
                }
            }
            if (alive == 0) break;
            llama_batch_ext_clear(batch);
            for (int s = 0; s < (int) seqs.size(); ++s) {
                Seq &q = seqs[s];
                if (q.done) continue;
                const int32_t bi = llama_batch_ext_add_token(batch, s, q.last);
                const llama_pos pos = q.n_pos++;
                llama_batch_ext_set_pos(batch, bi, &pos);
                llama_batch_ext_set_output_logits(batch, bi, true);
                q.out_i = bi;
            }
        }
        std::vector<size_t> redo;
        for (auto &q : seqs) {
            if (!q.smpl) continue;
            llama_sampler_free(q.smpl);
            q.smpl = nullptr;
            outs[q.idx] = q.out.substr(0, complete_utf8_prefix(q.out));
            if (failed) redo.push_back((size_t) q.idx);
            else if (on_done) on_done(q.idx, outs[q.idx]);
        }
        if (failed) {
            // 批量算出错：这组没翻完的和剩下的逐句翻
            llama_memory_clear(mem, true);
            llama_batch_ext_free(batch);
            for (size_t i : rest_from(next)) redo.push_back(i);
            one_by_one(redo);
            return outs;
        }
    }
    llama_memory_clear(mem, true);
    llama_batch_ext_free(batch);
    return outs;
}

// 投机解码（贪心）：
//   1. 第一步和不投机完全一样：主模型读提示词、取第一个词元、回调（首字时间不变）；
//   2. 之后每轮：草稿模型先把自己的 KV 追上（复用上一句留下的提示词前缀），再逐个猜 k 个词元；
//      主模型把 [上一个词元, 猜的 k 个] 一次算完（每个位置都要 logits），
//      从前往后对每个位置用同一个采样器链（重复惩罚 + 贪心）取词元——链里每次 accept 的就是已接受的历史，
//      所以每个位置的惩罚和不投机时一模一样；取到的和草稿一致就接着看下一个，不一致就以主模型取到的为准、本轮结束；
//      全部一致时最后一个位置再白得一个词元；
//   3. 主模型 KV 里没被接受的位置用 llama_memory_seq_rm 删掉；草稿 KV 下一轮按公共前缀自动回滚。
// 每个被接受的词元依次回调一次，EOG、max_tokens、cancel 的处理和不投机一致。
//
// 词表不一致（draft_text_）时第 2a 步换成按文字转换（arXiv 2502.05202 的 SLEM / HF 的 Universal Assisted Generation），
// 第 2b、3 步完全不变，所以输出仍然只由主模型自己的取词决定、和不投机逐字相同：
//   - 草稿用它自己的聊天模板渲染同一条消息，草稿 KV 的内容 = 草稿提示词词元 + 草稿分词(主模型已生成的文字 S)，
//     每轮重新切一遍 S，和 KV 里已有的按公共前缀复用、多余的删掉；
//   - 草稿贪心猜 k 个（草稿词表的）词元 → 还原成文字 D，末尾半个字截掉；
//   - 用主模型分词把 D 切成候选：把主模型最后一个词元的文字拼在 D 前面一起切（D 可能接在一个词的半中间），
//     切出来第一个就是那个词元就取后面的，否则只切 D；草稿猜到结束符时候选末尾加主模型的结束符；最多 k 个。
//   - S 末尾是半个字（主模型按字节出词元、还没出完）时这一轮不猜，下一轮再说。
void TranslatorEngine::generate_speculative(llama_sampler *smpl, llama_batch_ext *batch, int s_id, const std::string &user_prompt,
                                            const std::vector<llama_token> &tokens, int n_keep, int max_tokens,
                                            const std::function<bool(const char *, size_t)> &on_token, std::string &out) {
    using clk = std::chrono::steady_clock;
    auto ms = [](clk::time_point a, clk::time_point b) { return std::chrono::duration<double, std::milli>(b - a).count(); };
    const int n_prompt = (int) tokens.size();
    // 词元路径下草稿词表可以比主模型小一点（共有段一样，见 same_vocab）；草稿取词只在它自己的词表里取
    const int n_dvocab = draft_vocab_ ? llama_vocab_n_tokens(draft_vocab_) : llama_vocab_n_tokens(vocab_);
    llama_memory_t mem = llama_get_memory(ctx_);
    // 没有草稿上下文 = 查表投机（set_lookup_corpus）
    llama_memory_t dmem = draft_ctx_ ? llama_get_memory(draft_ctx_) : nullptr;
    Slot &slot = slots_[s_id];

    // 交出一个取到的词元；返回 false = 到此为止（EOG / 调用方要停 / 取消）
    auto emit = [&](llama_token tok) -> bool {
        stats_.n_gen++;
        if (llama_vocab_is_eog(vocab_, tok)) { eog_guess_ = tok; return false; }
        char buf[256];
        int n = llama_token_to_piece(vocab_, tok, buf, sizeof(buf), 0, false);
        if (n < 0) n = 0;
        if (n > 0) out.append(buf, n);
        if (on_token && !on_token(buf, (size_t) n)) return false;
        return !cancel_;
    };

    if (max_tokens <= 0 || cancel_) return;
    // 1. 主模型读提示词（batch 里已放好提示词里没复用上的部分）
    auto t0 = clk::now();
    if (process(ctx_, batch)) {
        LOGE("decode failed");
        clear_all_slots();
        return;
    }
    slot.toks.insert(slot.toks.end(), tokens.begin() + n_keep, tokens.end());
    auto t1 = clk::now();
    stats_.prefill_ms += ms(t0, t1);
    llama_token tok = first_non_eog(llama_sampler_sample(smpl, ctx_, -1), -1);
    stats_.sample_ms += ms(t1, clk::now());
    if (!emit(tok)) return;

    // seq：提示词 + 已取到的全部词元；主模型 KV 里是 seq 去掉最后一个（n_pos 个），最后一个下一轮才送进去
    std::vector<llama_token> seq(tokens);
    seq.push_back(tok);
    int n_pos = n_prompt;
    bool draft_ok = true;
    llama_batch_ext *dbatch = draft_ctx_ ? llama_batch_ext_init(draft_ctx_) : nullptr;
    std::vector<llama_token> drafts, vb, hist;
    drafts.reserve(kMaxDraft);
    vb.reserve(kMaxDraft + 1);
    // 文字路径：草稿自己的提示词（草稿的聊天模板渲染同一条消息，草稿词表切）
    std::vector<llama_token> dprompt, dseq, dguess;
    if (draft_text_) {
        auto d0 = clk::now();
        dprompt = tokenize_text(draft_vocab_, draft_owner_->formatted_prompt(user_prompt), draft_owner_->add_bos(), true);
        if (dprompt.empty()) draft_ok = false;
        stats_.draft_ms += ms(d0, clk::now());
    }

    while (!cancel_ && stats_.n_gen < max_tokens) {
        // 2a. 草稿：最多猜到 max_tokens 为止（本轮最多取 k+1 个）
        const int k = std::min(draft_ctx_ ? n_draft_ : ng_draft_, max_tokens - stats_.n_gen - 1);
        drafts.clear();
        if (!draft_ctx_) {
            if (k > 0) {
                auto d0 = clk::now();
                lookup_drafts(seq, k, drafts);
                stats_.draft_ms += ms(d0, clk::now());
            }
        } else if (draft_ok && k > 0 && draft_text_) {
            auto d0 = clk::now();
            draft_text_round(dbatch, dprompt, out, seq.back(), k, dseq, dguess, drafts, draft_ok);
            stats_.draft_ms += ms(d0, clk::now());
        } else if (draft_ok && k > 0) {
            auto d0 = clk::now();
            // 草稿 KV 和 seq 的公共前缀（上一句的提示词前缀、本句已接受的部分）留着，其余删掉重算；至少重算最后一个拿 logits
            const int lim = std::min((int) draft_toks_.size(), (int) seq.size() - 1);
            int c = 0;
            while (c < lim && draft_toks_[c] == seq[c]) ++c;
            if (c == 0 || !llama_memory_seq_rm(dmem, 0, c, -1)) {
                llama_memory_seq_rm(dmem, 0, -1, -1);
                c = 0;
            }
            draft_toks_.resize(c);
            std::vector<llama_token> fed(seq.begin() + c, seq.end());
            // 主模型序列里有草稿词表以外的编号（主模型多出来的占位词元）：草稿读不了，本句不再投机
            if (std::any_of(fed.begin(), fed.end(), [&](llama_token t) { return t < 0 || t >= n_dvocab; })) {
                draft_ok = false;
                fed.clear();
            }
            if (!fed.empty()) batch_set_tokens(dbatch, 0, fed.data(), (int) fed.size(), c);
            for (int j = 0; j < k && !fed.empty(); ++j) {
                if (process(draft_ctx_, dbatch)) {
                    // 草稿出错不影响正确性：本句剩下的部分不再投机，草稿 KV 清空
                    LOGE("draft decode failed, speculation off for this request");
                    llama_memory_clear(dmem, true);
                    draft_toks_.clear();
                    drafts.clear();
                    draft_ok = false;
                    break;
                }
                draft_toks_.insert(draft_toks_.end(), fed.begin(), fed.end());
                // 重复惩罚的历史 = 本句已生成的 + 这一轮已猜的（和主模型采样器链里 accept 过的一样）
                hist.assign(seq.begin() + n_prompt, seq.end());
                hist.insert(hist.end(), drafts.begin(), drafts.end());
                const llama_token d = draft_pick(llama_get_logits_ith(draft_ctx_, -1), n_dvocab, hist.data(), (int) hist.size(),
                                                 kPenaltyLastN, kPenaltyRepeat);
                drafts.push_back(d);
                if (llama_vocab_is_eog(vocab_, d) || j + 1 == k) break;  // 猜到结束符就不用再往后猜了
                batch_set_tokens(dbatch, 0, &d, 1, (int) draft_toks_.size());
                fed.assign(1, d);
            }
            stats_.draft_ms += ms(d0, clk::now());
        }

        // 2b. 主模型一次验证 [上一个词元, 草稿...]，每个位置都要 logits
        vb.assign(1, seq.back());
        vb.insert(vb.end(), drafts.begin(), drafts.end());
        batch_set_tokens(batch, s_id, vb.data(), (int) vb.size(), n_pos, true);
        auto v0 = clk::now();
        if (process(ctx_, batch)) {
            LOGE("decode failed");
            clear_all_slots();
            break;
        }
        auto v1 = clk::now();
        stats_.decode_ms += ms(v0, v1);
        stats_.n_verify++;
        stats_.n_draft += (int) drafts.size();

        int m = 0;          // 被接受的草稿个数
        bool stop = false;
        for (int i = 0; i < (int) vb.size(); ++i) {
            const llama_token t = llama_sampler_sample(smpl, ctx_, i);
            seq.push_back(t);
            if (!emit(t) || stats_.n_gen >= max_tokens) { stop = true; if (i < (int) drafts.size() && t == drafts[i]) ++m; break; }
            if (i < (int) drafts.size() && t == drafts[i]) { ++m; continue; }
            break;  // 草稿猜错（或全部猜对后白得的那个）：以主模型取到的为准，本轮结束
        }
        stats_.sample_ms += ms(v1, clk::now());
        stats_.n_accept += m;

        // 3. 主模型 KV：[上一个词元, 被接受的 m 个草稿] 有效，后面的删掉
        slot.toks.insert(slot.toks.end(), vb.begin(), vb.begin() + m + 1);
        n_pos += m + 1;
        if (m + 1 < (int) vb.size()) llama_memory_seq_rm(mem, s_id, n_pos, -1);
        if (stop) break;
    }
    if (dbatch) llama_batch_ext_free(dbatch);
}

int TranslatorEngine::set_lookup_corpus(const std::string &lines, int max_order) {
    std::lock_guard<std::mutex> lock(mu_);
    ng_.clear();
    ng_order_ = 0;
    if (!vocab_ || lines.empty()) return 0;
    const int n_vocab = llama_vocab_n_tokens(vocab_);
    if ((int) frag_.size() != n_vocab) {
        frag_.assign(n_vocab, 0);
        char buf[256];
        for (int t = 0; t < n_vocab; ++t) {
            const int n = llama_token_to_piece(vocab_, t, buf, sizeof(buf), 0, false);
            if (n <= 0) continue;
            const std::string p(buf, n);
            // 以续字节开头，或末尾是半个字：单独不成完整的字
            frag_[t] = ((unsigned char) p[0] & 0xC0) == 0x80 || complete_utf8_prefix(p) != p.size();
        }
    }
    ng_order_ = std::max(1, std::min(max_order, 8));
    // 这段文字用的是哪种文字：数三字节字（泰、老挝、天城文等）的前两个字节，占 5% 以上的留下。
    // 只在最近几个词元里出现这几种前缀时才查表，不然印地语等同样按字节切的输出会被表里通用的续字节上下文误猜（本机中→印地慢 7%）
    {
        std::unordered_map<std::string, int> lead;
        int n3 = 0;
        for (size_t i = 0; i + 2 < lines.size(); ++i) {
            const unsigned char c = (unsigned char) lines[i];
            if (c >= 0xE0 && c <= 0xEF) { ++lead[lines.substr(i, 2)]; ++n3; i += 2; }
        }
        ng_leads_.clear();
        for (auto &kv : lead)
            if (kv.second * 20 >= n3) ng_leads_.push_back(kv.first);
    }
    // 先数每个上下文后面各词元出现几次，再只留最多的那个
    std::unordered_map<uint64_t, std::vector<std::pair<llama_token, int>>> cnt;
    std::vector<llama_token> toks;
    size_t a = 0;
    while (a < lines.size()) {
        size_t b = lines.find('\n', a);
        if (b == std::string::npos) b = lines.size();
        const std::string line = lines.substr(a, b - a);
        a = b + 1;
        if (line.empty()) continue;
        toks = tokenize_text(vocab_, line, false, false);
        for (int i = 1; i < (int) toks.size(); ++i) {
            bool has_frag = false;
            for (int k = 1; k <= ng_order_ && i - k >= 0; ++k) {
                has_frag = has_frag || frag_[toks[i - k]];
                if (!has_frag) continue;
                auto &v = cnt[ng_key(&toks[i - k], k)];
                auto it = std::find_if(v.begin(), v.end(), [&](const std::pair<llama_token, int> &x) { return x.first == toks[i]; });
                if (it == v.end()) v.emplace_back(toks[i], 1); else ++it->second;
            }
        }
    }
    ng_.reserve(cnt.size());
    for (auto &kv : cnt) {
        auto best = std::max_element(kv.second.begin(), kv.second.end(),
                                     [](const std::pair<llama_token, int> &x, const std::pair<llama_token, int> &y) { return x.second < y.second; });
        ng_[kv.first] = best->first;
    }
    LOGI("lookup table: %zu entries, order %d", ng_.size(), ng_order_);
    return (int) ng_.size();
}

void TranslatorEngine::lookup_drafts(const std::vector<llama_token> &seq, int k, std::vector<llama_token> &out) const {
    out.clear();
    std::vector<llama_token> ctx(seq.end() - std::min((int) seq.size(), ng_order_), seq.end());
    // 最近几个词元拼起来的字节里要有表里那种文字的前缀（见 set_lookup_corpus）
    {
        std::string recent;
        char buf[256];
        for (llama_token t : ctx) {
            const int n = llama_token_to_piece(vocab_, t, buf, sizeof(buf), 0, false);
            if (n > 0) recent.append(buf, n);
        }
        bool hit = false;
        for (const auto &l : ng_leads_) hit = hit || recent.find(l) != std::string::npos;
        if (!hit) return;
    }
    while ((int) out.size() < k) {
        llama_token next = -1;
        // 从最长的上下文往短里找，找到就用
        for (int o = std::min(ng_order_, (int) ctx.size()); o >= 1 && next < 0; --o) {
            auto it = ng_.find(ng_key(ctx.data() + ctx.size() - o, o));
            if (it != ng_.end()) next = it->second;
        }
        if (next < 0) break;
        out.push_back(next);
        ctx.push_back(next);
        if ((int) ctx.size() > ng_order_) ctx.erase(ctx.begin());
    }
}

void TranslatorEngine::draft_text_round(llama_batch_ext *dbatch, const std::vector<llama_token> &dprompt, const std::string &S,
                                        llama_token last, int k, std::vector<llama_token> &dseq, std::vector<llama_token> &dguess,
                                        std::vector<llama_token> &cand, bool &draft_ok) {
    cand.clear();
    dguess.clear();
    // S 末尾是半个字（主模型按字节出的词元还没凑齐一个字）：切不出正确的草稿词元，这一轮不猜，下一轮再说
    if (complete_utf8_prefix(S) != S.size()) return;
    llama_memory_t dmem = llama_get_memory(draft_ctx_);
    const int n_dvocab = llama_vocab_n_tokens(draft_vocab_);
    // 草稿 KV 应有的内容：草稿提示词 + 草稿分词(S)。每轮重切 S（BPE 末尾那个词可能随后面的字变），按公共前缀复用
    const std::vector<llama_token> dgen = tokenize_text(draft_vocab_, S, false, false);
    dseq.assign(dprompt.begin(), dprompt.end());
    dseq.insert(dseq.end(), dgen.begin(), dgen.end());
    if ((int) dseq.size() + k > n_ctx_) return;  // 草稿上下文装不下（草稿词表切得更碎的极端情况）：这一轮不猜
    const int lim = std::min((int) draft_toks_.size(), (int) dseq.size() - 1);
    int c = 0;
    while (c < lim && draft_toks_[c] == dseq[c]) ++c;
    if (c == 0 || !llama_memory_seq_rm(dmem, 0, c, -1)) {
        llama_memory_seq_rm(dmem, 0, -1, -1);
        c = 0;
    }
    draft_toks_.resize(c);
    batch_set_tokens(dbatch, 0, dseq.data() + c, (int) dseq.size() - c, c);
    std::vector<llama_token> fed(dseq.begin() + c, dseq.end()), hist;
    bool deog = false;
    for (int j = 0; j < k; ++j) {
        if (process(draft_ctx_, dbatch)) {
            // 草稿出错不影响正确性：本句剩下的部分不再投机，草稿 KV 清空
            LOGE("draft decode failed, speculation off for this request");
            llama_memory_clear(dmem, true);
            draft_toks_.clear();
            dguess.clear();
            draft_ok = false;
            return;
        }
        draft_toks_.insert(draft_toks_.end(), fed.begin(), fed.end());
        // 重复惩罚的历史 = 草稿分词的已生成部分 + 这一轮已猜的（草稿词表里和主模型采样器链对应的那段）
        hist.assign(dgen.begin(), dgen.end());
        hist.insert(hist.end(), dguess.begin(), dguess.end());
        const llama_token d = draft_pick(llama_get_logits_ith(draft_ctx_, -1), n_dvocab, hist.data(), (int) hist.size(),
                                         kPenaltyLastN, kPenaltyRepeat);
        if (llama_vocab_is_eog(draft_vocab_, d)) { deog = true; break; }  // 猜到结束符就不用再往后猜了
        dguess.push_back(d);
        if (j + 1 == k) break;
        batch_set_tokens(dbatch, 0, &d, 1, (int) draft_toks_.size());
        fed.assign(1, d);
    }

    // 草稿词元 → 文字 D：末尾半个字截掉；中间有坏字节（草稿乱出字节词元）就不给候选
    std::string D;
    for (llama_token d : dguess) D += token_bytes(draft_vocab_, d);
    const size_t full = D.size();
    D.resize(complete_utf8_prefix(D));
    if (!D.empty() && utf8_whole(D)) {
        // D 可能接在主模型最后一个词元的半个词后面：把那个词元的文字拼在前面一起切，第一个切出来还是它就取后面的；
        // 否则（拼起来后边界变了）只切 D
        const std::string lt = token_bytes(vocab_, last);
        bool done = false;
        if (!lt.empty() && utf8_whole(lt)) {
            std::vector<llama_token> t = tokenize_text(vocab_, lt + D, false, false);
            if (t.size() >= 2 && t[0] == last) {
                cand.assign(t.begin() + 1, t.end());
                done = true;
            }
        }
        if (!done) cand = tokenize_text(vocab_, D, false, false);
    } else if (!D.empty()) {
        return;
    }
    // 草稿说到这里结束（而且 D 没被截掉字节）：候选末尾加主模型的结束符（主模型上次真正出的那个）
    if (deog && D.size() == full && (int) cand.size() < k && eog_guess_ >= 0) cand.push_back(eog_guess_);
    if ((int) cand.size() > k) cand.resize(k);
}
