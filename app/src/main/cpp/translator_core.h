// 离线翻译推理核心（与安卓无关，便于在电脑上做自动化测试）
#pragma once
#include <atomic>
#include <functional>
#include <mutex>
#include <string>

struct llama_model;
struct llama_context;
struct llama_vocab;

class TranslatorEngine {
public:
    ~TranslatorEngine();
    bool load(const std::string &path, int n_threads, int n_ctx);
    // on_partial 返回 false 时中止生成；返回完整译文（保证是完整的 UTF-8）
    std::string generate(const std::string &user_prompt, int max_tokens,
                         const std::function<bool(const std::string &)> &on_partial);
    void cancel() { cancel_ = true; }
    std::string formatted_prompt(const std::string &user_prompt) const;

    // 最近一次生成的耗时统计（用于性能测试）
    struct Stats { int n_prompt = 0; int n_gen = 0; double prefill_ms = 0; double decode_ms = 0; double sample_ms = 0; };
    Stats last_stats() const { return stats_; }

private:
    llama_model *model_ = nullptr;
    llama_context *ctx_ = nullptr;
    const llama_vocab *vocab_ = nullptr;
    std::string tmpl_;
    int n_ctx_ = 0;
    std::atomic<bool> cancel_{false};
    std::mutex mu_;
    Stats stats_;
};

size_t complete_utf8_prefix(const std::string &s);
