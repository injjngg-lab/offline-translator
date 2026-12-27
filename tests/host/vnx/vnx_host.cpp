// 电脑上的 VoxNexus 包装库：和 App 的 libvnx_jni.so 一样，把 voxnexus-mt.cpp（llama.cpp 分叉）整套静态编进来、
// 符号全部隐藏，只导出下面三个函数。coexist.cpp 用它和 App 自带的 llama.cpp 在同一进程里交替翻译，
// 验证两份 ggml/llama 不串（D-010L）。
#include <cstdlib>
#include <cstring>
#include "voxnexus-mt.h"

#define VNXH_API extern "C" __attribute__((visibility("default")))

VNXH_API void * vnxh_load(const char * path, int n_threads) {
    voxnexus_mt_params p = voxnexus_mt_default_params();
    p.n_threads = n_threads;
    p.n_threads_batch = n_threads;
    voxnexus_mt_context * ctx = nullptr;
    return voxnexus_mt_init(path, &p, &ctx) == VOXNEXUS_MT_OK ? ctx : nullptr;
}

// 返回 malloc 出来的译文（调用方 free），失败返回 nullptr
VNXH_API char * vnxh_translate(void * h, const char * text, const char * src, const char * tgt) {
    voxnexus_mt_result r{};
    if (voxnexus_mt_translate(static_cast<voxnexus_mt_context *>(h), text, src, tgt, &r) != VOXNEXUS_MT_OK) {
        voxnexus_mt_result_free(&r);
        return nullptr;
    }
    char * out = strdup(r.text ? r.text : "");
    voxnexus_mt_result_free(&r);
    return out;
}

VNXH_API void vnxh_free(void * h) { voxnexus_mt_free(static_cast<voxnexus_mt_context *>(h)); }
