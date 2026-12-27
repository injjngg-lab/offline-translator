#include "intimacy_core.h"

#include <cmath>
#include <cstdio>
#include <limits>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define ILOGE(...) __android_log_print(ANDROID_LOG_ERROR, "IntimacyCore", __VA_ARGS__)
#else
#define ILOGE(...) (fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#endif

IntimacyModel::~IntimacyModel() {
    std::lock_guard<std::mutex> lock(mu_);
    if (ctx_) llama_free(ctx_);
    if (model_) llama_model_free(model_);
}

bool IntimacyModel::load(const std::string &path, int n_threads, const std::vector<float> &w, float b) {
    static std::once_flag once;
    std::call_once(once, [] { llama_backend_init(); });
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    model_ = llama_model_load_from_file(path.c_str(), mp);
    if (!model_) { ILOGE("failed to load model: %s", path.c_str()); return false; }
    n_embd_ = llama_model_n_embd(model_);
    if ((int) w.size() != n_embd_) { ILOGE("head size %d != n_embd %d", (int) w.size(), n_embd_); return false; }
    llama_context_params cp = llama_context_default_params();
    const int n = 1 + kCtxLen + 2 + kCurLen + 1;
    cp.n_ctx = cp.n_batch = cp.n_ubatch = (uint32_t) n;
    cp.n_threads = cp.n_threads_batch = n_threads;
    cp.embeddings = true;
    cp.pooling_type = LLAMA_POOLING_TYPE_MEAN;
    ctx_ = llama_init_from_model(model_, cp);
    if (!ctx_) { ILOGE("failed to create context"); return false; }
    vocab_ = llama_model_get_vocab(model_);
    bos_ = llama_vocab_bos(vocab_);
    eos_ = llama_vocab_eos(vocab_);
    if (eos_ < 0) eos_ = llama_vocab_sep(vocab_);
    w_ = w;
    b_ = b;
    return true;
}

std::vector<llama_token> IntimacyModel::tok(const std::string &s) const {
    int n = -llama_tokenize(vocab_, s.c_str(), (int32_t) s.size(), nullptr, 0, false, false);
    if (n <= 0) return {};
    std::vector<llama_token> out(n);
    llama_tokenize(vocab_, s.c_str(), (int32_t) s.size(), out.data(), n, false, false);
    return out;
}

std::vector<llama_token> IntimacyModel::input_ids(const std::string &cur, const std::vector<std::string> &ctx) const {
    std::vector<llama_token> c = tok(cur);
    if ((int) c.size() > kCurLen) c.resize(kCurLen);
    std::vector<llama_token> out{bos_};
    if (!ctx.empty()) {
        std::string joined;
        const size_t from = ctx.size() > (size_t) kCtxTurns ? ctx.size() - kCtxTurns : 0;
        for (size_t i = from; i < ctx.size(); ++i) {
            if (i > from) joined += " | ";
            joined += ctx[i];
        }
        std::vector<llama_token> p = tok(joined);
        if ((int) p.size() > kCtxLen) p.erase(p.begin(), p.end() - kCtxLen);
        out.insert(out.end(), p.begin(), p.end());
        out.push_back(eos_);
        out.push_back(eos_);
    }
    out.insert(out.end(), c.begin(), c.end());
    out.push_back(eos_);
    return out;
}

float IntimacyModel::score(const std::string &cur, const std::vector<std::string> &ctx) {
    const float nan = std::numeric_limits<float>::quiet_NaN();
    if (!ctx_) return nan;
    std::lock_guard<std::mutex> lock(mu_);
    const std::vector<llama_token> ids = input_ids(cur, ctx);
    llama_memory_clear(llama_get_memory(ctx_), true);
    llama_batch_ext *batch = llama_batch_ext_init(ctx_);
    for (size_t i = 0; i < ids.size(); ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, 0, ids[i]);
        const llama_pos p = (llama_pos) i;
        llama_batch_ext_set_pos(batch, idx, &p);
        llama_batch_ext_set_output_embd(batch, idx, true);
    }
    const int32_t rc = llama_process(ctx_, LLAMA_PROCESS_TYPE_ENCODE, batch);
    llama_batch_ext_free(batch);
    if (rc != 0) { ILOGE("encode failed: %d", rc); return nan; }
    const float *e = llama_get_embeddings_seq(ctx_, 0);
    if (!e) return nan;
    double n2 = 0, dot = 0;
    for (int i = 0; i < n_embd_; ++i) { n2 += (double) e[i] * e[i]; dot += (double) w_[i] * e[i]; }
    if (n2 <= 0) return nan;
    return (float) (dot / std::sqrt(n2) + b_);
}
