// 离线翻译推理核心（与安卓无关，便于在电脑上做自动化测试）
#pragma once
#include <atomic>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

struct llama_model;
struct llama_context;
struct llama_vocab;
typedef int32_t llama_token;

class TranslatorEngine {
public:
    ~TranslatorEngine();
    // n_threads_batch：读提示词（一次算一批 token，吃算力）用的线程数，<=0 时与 n_threads 相同；
    // 生成（一次一个 token，吃内存带宽）用 n_threads
    bool load(const std::string &path, int n_threads, int n_ctx, int n_threads_batch = 0);
    // on_partial 返回 false 时中止生成；返回完整译文（保证是完整的 UTF-8）
    std::string generate(const std::string &user_prompt, int max_tokens,
                         const std::function<bool(const std::string &)> &on_partial);
    // 按 token 流式生成：每生成一个 token 就回调一次，参数是这个 token 新增的原始字节
    // （可能为空，也可能是被切断的半个 UTF-8 字符，由调用方自行缓冲拼接）。
    // on_token 返回 false 或调用了 cancel() 时立即停止；返回到停止为止的全部输出（保证是完整的 UTF-8）
    std::string generate_tokens(const std::string &user_prompt, int max_tokens,
                                const std::function<bool(const char *data, size_t len)> &on_token);
    void cancel() { cancel_ = true; }
    std::string formatted_prompt(const std::string &user_prompt) const;

    // 最近一次生成的耗时统计（用于性能测试）
    struct Stats { int n_prompt = 0; int n_reused = 0; int n_gen = 0; double prefill_ms = 0; double decode_ms = 0; double sample_ms = 0; };
    Stats last_stats() const { return stats_; }
    // 关掉后每句都从头计算提示词（对照测试用）
    void set_reuse_prefix(bool on) { reuse_prefix_ = on; }
    // 采样方式（对照测试用；App 默认用混元官方推荐参数）：temperature<=0 = 贪心（每步取概率最大的词，结果固定）
    void set_sampling(float temperature, int top_k, float top_p) { temp_ = temperature; top_k_ = top_k; top_p_ = top_p; }

private:
    llama_model *model_ = nullptr;
    llama_context *ctx_ = nullptr;
    const llama_vocab *vocab_ = nullptr;
    std::string tmpl_;
    int n_ctx_ = 0;
    std::atomic<bool> cancel_{false};
    std::mutex mu_;
    Stats stats_;
    // 当前 KV 缓存里依次存着哪些 token（位置 0 起）
    std::vector<llama_token> cached_;
    bool reuse_prefix_ = true;
    // D-006L：默认贪心解码（temperature 0）。FLEURS 十个方向 + 日常口语对话 1173 句实测 1.8B：
    // 外→中 COMET +0.27～0.45、中→外 +0.19～0.38，不变慢，而且同一句每次结果一样（原来 0.7 采样单条会波动）。
    float temp_ = 0.0f;
    int top_k_ = 20;
    float top_p_ = 0.6f;
};

size_t complete_utf8_prefix(const std::string &s);
