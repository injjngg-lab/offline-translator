// 同一进程里：App 的混元推理（translator_core + App 版 llama.cpp）和 VoxNexus（libvnx_host.so，隐藏符号的分叉 llama.cpp）
// 交替翻译。输入每行：源语言\t目标语言\t原文。每行输出一条 JSON：两边的译文。
// 用法：coexist hy.gguf vnx.gguf threads < lines.tsv
#include <cstdio>
#include <cstdlib>
#include <iostream>
#include <string>

#include "translator_core.h"

extern "C" {
void * vnxh_load(const char * path, int n_threads);
char * vnxh_translate(void * h, const char * text, const char * src, const char * tgt);
void vnxh_free(void * h);
}

static std::string esc(const std::string & s) {
    std::string o;
    for (char c : s) {
        if (c == '"' || c == '\\') { o += '\\'; o += c; }
        else if (c == '\n') o += "\\n";
        else if ((unsigned char) c < 0x20) o += ' ';
        else o += c;
    }
    return o;
}

static const char * name_of(const std::string & c) {
    if (c == "zh") return "Chinese";
    if (c == "en") return "English";
    if (c == "th") return "Thai";
    if (c == "vi") return "Vietnamese";
    if (c == "ja") return "Japanese";
    if (c == "ko") return "Korean";
    return "English";
}

static const char * zh_name_of(const std::string & c) {
    if (c == "zh") return "中文";
    if (c == "en") return "英语";
    if (c == "th") return "泰语";
    if (c == "vi") return "越南语";
    if (c == "ja") return "日语";
    if (c == "ko") return "韩语";
    return "英语";
}

int main(int argc, char ** argv) {
    if (argc < 4) { fprintf(stderr, "usage: coexist hy.gguf vnx.gguf threads < lines.tsv\n"); return 2; }
    const int th = std::atoi(argv[3]);
    TranslatorEngine e;
    if (!e.load(argv[1], th, 1024)) { fprintf(stderr, "混元加载失败\n"); return 1; }
    void * v = vnxh_load(argv[2], th);
    if (!v) { fprintf(stderr, "VoxNexus 加载失败\n"); return 1; }
    std::string line;
    int n = 0, bad = 0;
    while (std::getline(std::cin, line)) {
        const auto a = line.find('\t'), b = line.find('\t', a + 1);
        if (a == std::string::npos || b == std::string::npos) continue;
        const std::string src = line.substr(0, a), tgt = line.substr(a + 1, b - a - 1), text = line.substr(b + 1);
        char * vo = vnxh_translate(v, text.c_str(), src.c_str(), tgt.c_str());   // 先 VoxNexus
        // 混元提示词同 App（tests/adult_dialogue/prompts.py base）：涉及中文用中文指令
        const bool zh = src == "zh" || tgt == "zh";
        const std::string prompt = zh ? "将以下文本翻译为" + std::string(zh_name_of(tgt)) + "，注意只需要输出翻译后的结果，不要额外解释：\n\n" + text
                                      : "Translate the following segment into " + std::string(name_of(tgt)) + ", without additional explanation.\n\n" + text;
        const std::string ho = e.generate(prompt, 256, [](const std::string &) { return true; });   // 再混元
        char * vo2 = vnxh_translate(v, text.c_str(), src.c_str(), tgt.c_str());   // 混元之后再来一次：结果应逐字相同
        const bool same = vo && vo2 && std::string(vo) == vo2;
        bad += !same || !vo || ho.empty();
        printf("{\"src\":\"%s\",\"tgt\":\"%s\",\"text\":\"%s\",\"vnx\":\"%s\",\"hy\":\"%s\",\"vnx_stable\":%s}\n", src.c_str(), tgt.c_str(),
               esc(text).c_str(), esc(vo ? vo : "").c_str(), esc(ho).c_str(), same ? "true" : "false");
        fflush(stdout);
        free(vo);
        free(vo2);
        ++n;
    }
    vnxh_free(v);
    fprintf(stderr, "共 %d 句，有问题 %d 句\n", n, bad);
    return bad == 0 && n > 0 ? 0 : 3;
}
