#include <fstream>
#include <sstream>
// 用法：mt_cli 模型.gguf 线程数 < 输入
// 输入每行一个提示词（换行写成 \n），输出每行一个 JSON：译文、首字耗时、总耗时
// 投机解码对照：MT_TEMP=0 MT_DRAFT=草稿模型.gguf MT_NDRAFT=5（只在贪心时生效）；MT_DRAFT_FORCE_TEXT=1 词表一致也按文字转换（测试用）
#include <chrono>
#include <cstdlib>
#include <cstdio>
#include <iostream>
#include <string>
#include <vector>

#include "llama.h"
#include "translator_core.h"

static std::string unescape(const std::string &s) {
    std::string o;
    for (size_t i = 0; i < s.size(); ++i) {
        if (s[i] == '\\' && i + 1 < s.size() && s[i + 1] == 'n') { o += '\n'; ++i; } else o += s[i];
    }
    return o;
}

static std::string json_escape(const std::string &s) {
    std::string o;
    for (char c : s) {
        if (c == '"' || c == '\\') { o += '\\'; o += c; }
        else if (c == '\n') o += "\\n";
        else if ((unsigned char) c < 0x20) o += ' ';
        else o += c;
    }
    return o;
}

int main(int argc, char **argv) {
    if (argc < 3) { fprintf(stderr, "usage: mt_cli model.gguf threads\n"); return 2; }
    using clk = std::chrono::steady_clock;
    auto t0 = clk::now();
    TranslatorEngine e;
    if (!e.load(argv[1], std::stoi(argv[2]), 1024)) return 1;
    // MT_BUSY=识别占用的线程数：核对抢核时翻译让出处理器（D-013E）
    if (const char *v = std::getenv("MT_BUSY"); v && *v) TranslatorEngine::set_busy_threads(std::atoi(v));
    // MT_NO_REUSE=1：每句从头计算提示词（对照公共前缀复用的效果）
    if (const char *v = std::getenv("MT_NO_REUSE"); v && *v == '1') e.set_reuse_prefix(false);
    // MT_LEGACY_TEMPLATE=1：按 D-001M 以前的做法套对话模板（新旧对比用）
    if (const char *v = std::getenv("MT_LEGACY_TEMPLATE"); v && *v == '1') e.set_legacy_template(true);
    // MT_RAW_PROMPT=1：提示词原样喂（候选模型的角色记号不是 llama.cpp 认得的那几家时，自己按模型卡拼）
    if (const char *v = std::getenv("MT_RAW_PROMPT"); v && *v == '1') e.set_raw_prompt(true);
    // MT_NO_BOS=1：分词时不加模型自带的开头记号（D-001MC 核对 MiLMMT 用）
    if (const char *v = std::getenv("MT_NO_BOS"); v && *v == '1') e.set_add_special(false);
    // MT_TEMP=0：贪心解码（对照混元推荐的采样参数 temperature 0.7 / top_k 20 / top_p 0.6）
    if (const char *v = std::getenv("MT_TEMP"); v && *v) e.set_sampling(std::stof(v), 20, 0.6f);
    // MT_SLOTS=1：只留一份提示词缓存（对照按方向留两份的效果）
    if (const char *v = std::getenv("MT_SLOTS"); v && *v) e.set_slots(std::atoi(v));
    // 查表投机：MT_LOOKUP=目标语言文字文件（每行一句），MT_LOOKUP_K=每轮最多猜几个（默认 4）
    if (const char *v = std::getenv("MT_LOOKUP"); v && *v) {
        std::ifstream f(v);
        std::stringstream ss;
        ss << f.rdbuf();
        if (const char *k = std::getenv("MT_LOOKUP_K"); k && *k) e.set_lookup_draft(std::atoi(k));
        fprintf(stderr, "lookup entries: %d\n", e.set_lookup_corpus(ss.str()));
    }
    // MT_DRAFT=草稿模型.gguf：投机解码（App 里是高质量档 7B 借已加载的 1.8B 当草稿）；MT_NDRAFT=每轮猜几个词元（默认 5）
    TranslatorEngine draft;
    if (const char *v = std::getenv("MT_DRAFT"); v && *v) {
        const char *nd = std::getenv("MT_NDRAFT");
        const int k = nd && *nd ? std::atoi(nd) : 5;
        // MT_DRAFT_FORCE_TEXT=1（只用于测试）：词表一致也按文字转换草稿（本地只有 1.8B，用它自己当草稿核对异构词表那条路径）
        if (const char *f = std::getenv("MT_DRAFT_FORCE_TEXT"); f && *f == '1') e.set_force_text_draft(true);
        if (!draft.load(v, std::stoi(argv[2]), 1024) || !e.attach_draft(&draft, k)) {
            fprintf(stderr, "draft not attached: %s\n", v);
            return 1;
        }
    }
    double load_ms = std::chrono::duration<double, std::milli>(clk::now() - t0).count();
    fprintf(stderr, "system_info: %s\n", llama_print_system_info());
    printf("{\"load_ms\":%.0f}\n", load_ms);
    fflush(stdout);
    // 核对投机解码的边界（和不投机比）：MT_MAX_TOKENS=最多生成几个词元（默认 256）、MT_STOP_AFTER=第几次回调后要求停下
    const char *mx = std::getenv("MT_MAX_TOKENS");
    const int max_tokens = mx && *mx ? std::atoi(mx) : 256;
    const char *sa = std::getenv("MT_STOP_AFTER");
    const int stop_after = sa && *sa ? std::atoi(sa) : 0;
    std::string line;
    // MT_BATCH=1：读完全部提示词，用 generate_batch 几句一起翻（拍照一页多块，12-31），每行输出同样的 JSON（total_ms = 整批平均）
    if (const char *b = std::getenv("MT_BATCH"); b && *b == '1') {
        std::vector<std::string> prompts;
        while (std::getline(std::cin, line)) if (!line.empty()) prompts.push_back(unescape(line));
        auto start = clk::now();
        auto outs = e.generate_batch(prompts, max_tokens, nullptr);
        double per = std::chrono::duration<double, std::milli>(clk::now() - start).count() / std::max<size_t>(1, prompts.size());
        for (auto &o : outs) printf("{\"out\":\"%s\",\"first_ms\":%.0f,\"total_ms\":%.0f}\n", json_escape(o).c_str(), per, per);
        fflush(stdout);
        return 0;
    }
    while (std::getline(std::cin, line)) {
        if (line.empty()) continue;
        const std::string prompt = unescape(line);
        auto start = clk::now();
        double first_ms = -1;
        int n_cb = 0;
        std::string out = e.generate(prompt, max_tokens, [&](const std::string &) {
            if (first_ms < 0) first_ms = std::chrono::duration<double, std::milli>(clk::now() - start).count();
            ++n_cb;
            return stop_after <= 0 || n_cb < stop_after;
        });
        double total_ms = std::chrono::duration<double, std::milli>(clk::now() - start).count();
        auto st = e.last_stats();
        printf("{\"out\":\"%s\",\"first_ms\":%.0f,\"total_ms\":%.0f,\"slot\":%d,\"n_prompt\":%d,\"n_reused\":%d,\"n_gen\":%d,"
               "\"prefill_ms\":%.0f,\"decode_ms\":%.0f,\"sample_ms\":%.0f,"
               "\"n_cb\":%d,\"n_draft\":%d,\"n_accept\":%d,\"accept_rate\":%.3f,\"n_verify\":%d,\"draft_ms\":%.0f}\n",
               json_escape(out).c_str(), first_ms, total_ms, st.slot, st.n_prompt, st.n_reused, st.n_gen, st.prefill_ms, st.decode_ms, st.sample_ms,
               n_cb, st.n_draft, st.n_accept, st.n_draft > 0 ? (double) st.n_accept / st.n_draft : 0.0, st.n_verify, st.draft_ms);
        fflush(stdout);
    }
    return 0;
}
