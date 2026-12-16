#include "translator_core.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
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
void batch_set_tokens(llama_batch_ext *batch, llama_seq_id seq, const llama_token *tokens, int32_t n, llama_pos pos0) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n; ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, seq, tokens[i]);
        const llama_pos pos = pos0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(batch, n - 1, true);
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
    std::lock_guard<std::mutex> lock(mu_);
    if (ctx_) llama_free(ctx_);
    if (model_) llama_model_free(model_);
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
    const char *t = llama_model_chat_template(model_, nullptr);
    if (t) tmpl_ = t;
    // 记一行实际用上的 CPU 加速（DOTPROD / MATMUL_INT8(i8mm) / REPACK 等）和线程数，真机 logcat 搜 TranslatorCore 就能核对
    LOGI("loaded %s threads=%d/%d ctx=%d | %s", path.c_str(), cp.n_threads, cp.n_threads_batch, n_ctx, llama_print_system_info());
    return true;
}

void TranslatorEngine::clear_all_slots() {
    if (ctx_) llama_memory_clear(llama_get_memory(ctx_), true);
    for (auto &s : slots_) { s.toks.clear(); s.stable = 0; }
}

std::string TranslatorEngine::formatted_prompt(const std::string &user) const {
    llama_chat_message msg{"user", user.c_str()};
    const char *names[] = {tmpl_.empty() ? nullptr : tmpl_.c_str(), "hunyuan-dense"};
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
    const int n_prompt = -llama_tokenize(vocab_, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (n_prompt <= 0 || n_prompt + max_tokens > n_ctx_) {
        LOGE("prompt too long: %d tokens", n_prompt);
        return "";
    }
    std::vector<llama_token> tokens(n_prompt);
    llama_tokenize(vocab_, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), n_prompt, true, true);

    // 复用留在 KV 缓存里的公共前缀（聊天模板 + 成人语气引导 + “将以下文本翻译为…”说明，同方向每句都一样），
    // 只计算后面不同的部分：短句的提示词有一大半是这段固定前缀，7B 读提示词的时间能省一半以上。
    // 至少留最后一个 token 重新计算，才能拿到下一个 token 的概率。
    llama_memory_t mem = llama_get_memory(ctx_);
    int s_id = 0, n_keep = 0;
    if (reuse_prefix_) {
        // 公共前缀够长（占这句提示词三分之一以上，同方向的语气引导和说明都接上了）就接着用那一份；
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
    int n_pos = n_keep;
    int n_tokens = n_prompt - n_keep;
    // 送进模型的 token（成功算完后记入这份缓存，之后的句子据此找公共前缀）
    std::vector<llama_token> pending(tokens.begin() + n_keep, tokens.end());
    for (int i = 0; i < max_tokens && !cancel_; ++i) {
        auto t0 = clk::now();
        if (llama_process(ctx_, LLAMA_PROCESS_TYPE_DECODE, batch)) {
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
