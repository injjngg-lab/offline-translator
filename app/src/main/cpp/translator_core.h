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

private:
    llama_model *model_ = nullptr;
    llama_context *ctx_ = nullptr;
    const llama_vocab *vocab_ = nullptr;
    std::string tmpl_;
    int n_ctx_ = 0;
    std::atomic<bool> cancel_{false};
    std::mutex mu_;
};

size_t complete_utf8_prefix(const std::string &s);
