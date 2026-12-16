// 用法：mt_cli 模型.gguf 线程数 < 输入
// 输入每行一个提示词（换行写成 \n），输出每行一个 JSON：译文、首字耗时、总耗时
#include <chrono>
#include <cstdlib>
#include <cstdio>
#include <iostream>
#include <string>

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
    // MT_NO_REUSE=1：每句从头计算提示词（对照公共前缀复用的效果）
    if (const char *v = std::getenv("MT_NO_REUSE"); v && *v == '1') e.set_reuse_prefix(false);
    // MT_TEMP=0：贪心解码（对照混元推荐的采样参数 temperature 0.7 / top_k 20 / top_p 0.6）
    if (const char *v = std::getenv("MT_TEMP"); v && *v) e.set_sampling(std::stof(v), 20, 0.6f);
    // MT_SLOTS=1：只留一份提示词缓存（对照按方向留两份的效果）
    if (const char *v = std::getenv("MT_SLOTS"); v && *v) e.set_slots(std::atoi(v));
    double load_ms = std::chrono::duration<double, std::milli>(clk::now() - t0).count();
    fprintf(stderr, "system_info: %s\n", llama_print_system_info());
    printf("{\"load_ms\":%.0f}\n", load_ms);
    fflush(stdout);
    std::string line;
    while (std::getline(std::cin, line)) {
        if (line.empty()) continue;
        const std::string prompt = unescape(line);
        auto start = clk::now();
        double first_ms = -1;
        std::string out = e.generate(prompt, 256, [&](const std::string &) {
            if (first_ms < 0) first_ms = std::chrono::duration<double, std::milli>(clk::now() - start).count();
            return true;
        });
        double total_ms = std::chrono::duration<double, std::milli>(clk::now() - start).count();
        auto st = e.last_stats();
        printf("{\"out\":\"%s\",\"first_ms\":%.0f,\"total_ms\":%.0f,\"slot\":%d,\"n_prompt\":%d,\"n_reused\":%d,\"n_gen\":%d,"
               "\"prefill_ms\":%.0f,\"decode_ms\":%.0f,\"sample_ms\":%.0f}\n",
               json_escape(out).c_str(), first_ms, total_ms, st.slot, st.n_prompt, st.n_reused, st.n_gen, st.prefill_ms, st.decode_ms, st.sample_ms);
        fflush(stdout);
    }
    return 0;
}
