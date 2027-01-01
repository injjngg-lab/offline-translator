// 亲密程度打分小模型（微调过的 multilingual-e5-small，带上一两句一起看）的推理核心。
// 和安卓无关，电脑上的 tests/host/intimacy_cli 用同一份代码给测试台词打分，保证手机和测试算出来一样。
// 输入格式和训练时一样（tests/bench/intimacy/finetune.py 的 Scorer.ids_many）：
//   有上文：<s> 上文（最后 CTX_LEN 个词元，多句用 " | " 连）</s></s> 这句话（前 CUR_LEN 个词元）</s>
//   没上文：<s> 这句话 </s>
// 输出 = 线性头（平均池化后 L2 归一的向量）得到的原始分；校准（每语 q2/q4）在 Kotlin/Python 里做。
// multilingual-e5-small 是 BERT 结构（位置从 0 开始），只是分词用 XLM-R 的 sentencepiece：
// 转 GGUF 时按 XLMRobertaModel 转（为了分词），但不能让转换脚本按 pad_token_id 裁位置表（D-008 第二版就裁错了 1 行）。
#pragma once
#include <mutex>
#include <string>
#include <vector>

struct llama_model;
struct llama_context;
struct llama_vocab;
typedef int32_t llama_token;

class IntimacyModel {
public:
    ~IntimacyModel();
    // head：线性头权重（维度 = 模型输出维度）和偏置
    bool load(const std::string &path, int n_threads, const std::vector<float> &w, float b);
    // ctx：前面的话，按先后（只用最后 kCtxTurns 句）；失败返回 NaN
    float score(const std::string &cur, const std::vector<std::string> &ctx);
    // 只做分词拼接（对照测试用）
    std::vector<llama_token> input_ids(const std::string &cur, const std::vector<std::string> &ctx) const;

    static constexpr int kCurLen = 40, kCtxLen = 32, kCtxTurns = 2;

private:
    std::vector<llama_token> tok(const std::string &s) const;
    llama_model *model_ = nullptr;
    llama_context *ctx_ = nullptr;
    const llama_vocab *vocab_ = nullptr;
    std::vector<float> w_;
    float b_ = 0;
    int n_embd_ = 0;
    llama_token bos_ = 0, eos_ = 2;
    std::mutex mu_;
};
