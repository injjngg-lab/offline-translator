// 用和 App 同一份推理代码（intimacy_core）给台词打分：电脑上对答案、给测试集算分。
// 用法：intimacy_cli 模型.gguf head.json 线程数 < 输入 > 输出
// 输入每行一条，制表符分隔：这句话\t上文1\t上文2（上文可以没有；文字里的换行、制表符先换成空格）
// 输出每行：原始分（失败是 nan）；第一行先输出 {"load_ms":..}
// 环境变量 INTIMACY_IDS=1：每行再输出一列词元 id（空格分隔），对照 torch 的分词
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>
#include <vector>

#include "intimacy_core.h"

static std::vector<float> read_head(const char *path, float &b) {
    // head.json：{"w": [...], "b": 数, ...}，只取 w 和 b，不引入 JSON 库
    std::ifstream f(path);
    std::stringstream ss;
    ss << f.rdbuf();
    const std::string s = ss.str();
    std::vector<float> w;
    size_t p = s.find("\"w\"");
    p = s.find('[', p);
    size_t q = s.find(']', p);
    std::stringstream arr(s.substr(p + 1, q - p - 1));
    std::string tok;
    while (std::getline(arr, tok, ',')) w.push_back(std::strtof(tok.c_str(), nullptr));
    size_t pb = s.find("\"b\"");
    pb = s.find(':', pb);
    b = std::strtof(s.c_str() + pb + 1, nullptr);
    return w;
}

int main(int argc, char **argv) {
    if (argc < 4) { fprintf(stderr, "usage: intimacy_cli model.gguf head.json threads\n"); return 2; }
    auto t0 = std::chrono::steady_clock::now();
    float b = 0;
    std::vector<float> w = read_head(argv[2], b);
    IntimacyModel m;
    if (!m.load(argv[1], std::atoi(argv[3]), w, b)) return 1;
    const bool ids = std::getenv("INTIMACY_IDS") && *std::getenv("INTIMACY_IDS") == '1';
    printf("{\"load_ms\":%.0f}\n", std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count());
    std::string line;
    while (std::getline(std::cin, line)) {
        std::vector<std::string> parts;
        std::stringstream ss(line);
        std::string x;
        while (std::getline(ss, x, '\t')) parts.push_back(x);
        if (parts.empty()) parts.push_back("");
        std::vector<std::string> ctx(parts.begin() + 1, parts.end());
        const float s = m.score(parts[0], ctx);
        if (ids) {
            std::string o;
            for (auto t : m.input_ids(parts[0], ctx)) o += std::to_string(t) + " ";
            printf("%.6f\t%s\n", s, o.c_str());
        } else {
            printf("%.6f\n", s);
        }
    }
    return 0;
}
