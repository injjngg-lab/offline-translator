#include "translator_core.h"

#include <chrono>
#include <cstdio>
#include <vector>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "TranslatorCore", __VA_ARGS__)
#else
#define LOGE(...) (fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#endif

namespace {
void batch_set_tokens(llama_batch_ext *batch, const llama_token *tokens, int32_t n, llama_pos pos0) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n; ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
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

bool TranslatorEngine::load(const std::string &path, int n_threads, int n_ctx) {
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
    cp.n_threads_batch = n_threads;
    ctx_ = llama_init_from_model(model_, cp);
    if (!ctx_) { LOGE("failed to create context"); return false; }
    vocab_ = llama_model_get_vocab(model_);
    n_ctx_ = n_ctx;
    const char *t = llama_model_chat_template(model_, nullptr);
    if (t) tmpl_ = t;
    return true;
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

    llama_memory_clear(llama_get_memory(ctx_), true);

    // Hy-MT2 官方推荐的采样参数：top_k 20, top_p 0.6, temperature 0.7, repetition_penalty 1.05
    auto sp = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab_), 64, 1.05f, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(20));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.6f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));

    llama_batch_ext *batch = llama_batch_ext_init(ctx_);
    batch_set_tokens(batch, tokens.data(), n_prompt, 0);

    using clk = std::chrono::steady_clock;
    auto ms = [](clk::time_point a, clk::time_point b) { return std::chrono::duration<double, std::milli>(b - a).count(); };
    stats_ = Stats();
    stats_.n_prompt = n_prompt;

    std::string out;
    int n_pos = 0;
    int n_tokens = n_prompt;
    for (int i = 0; i < max_tokens && !cancel_; ++i) {
        auto t0 = clk::now();
        if (llama_process(ctx_, LLAMA_PROCESS_TYPE_DECODE, batch)) { LOGE("decode failed"); break; }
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
        batch_set_tokens(batch, &tok, 1, n_pos);
        n_tokens = 1;
    }
    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    return out.substr(0, complete_utf8_prefix(out));
}
