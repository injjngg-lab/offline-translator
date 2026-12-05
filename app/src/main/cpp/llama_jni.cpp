// 离线翻译模型（Hy-MT2 GGUF）的 JNI 封装。写法与 llama.cpp b13002 的 examples/simple 保持一致。
#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

#define TAG "TranslatorJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

struct Engine {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    std::string tmpl;
    int n_ctx = 0;
    std::atomic<bool> cancel{false};
    std::mutex mu;
};

void batch_set_tokens(llama_batch_ext *batch, const llama_token *tokens, int32_t n, llama_pos pos0) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n; ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        const llama_pos pos = pos0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(batch, n - 1, true);
}

std::string apply_template(Engine *e, const std::string &user) {
    llama_chat_message msg{"user", user.c_str()};
    const char *names[] = {e->tmpl.empty() ? nullptr : e->tmpl.c_str(), "hunyuan-dense"};
    for (const char *t : names) {
        if (t == nullptr) continue;
        std::vector<char> buf(user.size() * 2 + 256);
        int32_t n = llama_chat_apply_template(t, &msg, 1, true, buf.data(), (int32_t) buf.size());
        if (n > (int32_t) buf.size()) {
            buf.resize(n + 1);
            n = llama_chat_apply_template(t, &msg, 1, true, buf.data(), (int32_t) buf.size());
        }
        if (n > 0) return std::string(buf.data(), n);
    }
    LOGE("chat template not supported, using raw prompt");
    return user;
}

// 把可能被截断的 UTF-8 片段攒齐再交给 Java，避免中文/泰文出现乱码
size_t complete_utf8_prefix(const std::string &s) {
    size_t i = s.size();
    int back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = (unsigned char) s[i - 1];
        if ((c & 0xC0) == 0x80) { --i; ++back; continue; }
        int need = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : 4;
        return (back + 1 >= need) ? s.size() : i - 1;
    }
    return s.size();
}

jstring to_jstring(JNIEnv *env, const std::string &s) {
    // 用 byte[] -> String(UTF-8) 构造，避免 NewStringUTF 对 4 字节字符的限制
    jbyteArray arr = env->NewByteArray((jsize) s.size());
    env->SetByteArrayRegion(arr, 0, (jsize) s.size(), reinterpret_cast<const jbyte *>(s.data()));
    jclass strCls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(strCls, "<init>", "([BLjava/lang/String;)V");
    jstring enc = env->NewStringUTF("UTF-8");
    auto out = (jstring) env->NewObject(strCls, ctor, arr, enc);
    env->DeleteLocalRef(arr);
    env->DeleteLocalRef(enc);
    env->DeleteLocalRef(strCls);
    return out;
}

std::string from_jstring(JNIEnv *env, jstring js) {
    jclass strCls = env->GetObjectClass(js);
    jmethodID getBytes = env->GetMethodID(strCls, "getBytes", "(Ljava/lang/String;)[B");
    jstring enc = env->NewStringUTF("UTF-8");
    auto arr = (jbyteArray) env->CallObjectMethod(js, getBytes, enc);
    jsize len = env->GetArrayLength(arr);
    std::string out(len, '\0');
    env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte *>(&out[0]));
    env->DeleteLocalRef(arr);
    env->DeleteLocalRef(enc);
    env->DeleteLocalRef(strCls);
    return out;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint nThreads, jint nCtx) {
    static std::once_flag once;
    std::call_once(once, [] { llama_backend_init(); });

    std::string path = from_jstring(env, jpath);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(path.c_str(), mp);
    if (!model) {
        LOGE("failed to load model: %s", path.c_str());
        return 0;
    }
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) nCtx;
    cp.n_batch = (uint32_t) nCtx;
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) {
        LOGE("failed to create context");
        llama_model_free(model);
        return 0;
    }
    auto *e = new Engine();
    e->model = model;
    e->ctx = ctx;
    e->vocab = llama_model_get_vocab(model);
    e->n_ctx = nCtx;
    const char *t = llama_model_chat_template(model, nullptr);
    if (t) e->tmpl = t;
    LOGI("model loaded, template=%s", e->tmpl.empty() ? "(none)" : "(embedded)");
    return reinterpret_cast<jlong>(e);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeGenerate(JNIEnv *env, jobject, jlong handle, jstring jprompt,
                                                             jint maxTokens, jobject callback) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (!e) return to_jstring(env, "");
    std::lock_guard<std::mutex> lock(e->mu);
    e->cancel = false;

    jmethodID onToken = nullptr;
    if (callback) {
        jclass cbCls = env->GetObjectClass(callback);
        onToken = env->GetMethodID(cbCls, "onPartial", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(cbCls);
    }

    const std::string prompt = apply_template(e, from_jstring(env, jprompt));
    const int n_prompt = -llama_tokenize(e->vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (n_prompt <= 0 || n_prompt + maxTokens > e->n_ctx) {
        LOGE("prompt too long: %d tokens", n_prompt);
        return to_jstring(env, "");
    }
    std::vector<llama_token> tokens(n_prompt);
    llama_tokenize(e->vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), n_prompt, true, true);

    llama_memory_clear(llama_get_memory(e->ctx), true);

    // Hy-MT2 官方推荐的采样参数：top_k 20, top_p 0.6, temperature 0.7, repetition_penalty 1.05
    auto sp = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(e->vocab), 64, 1.05f, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(20));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.6f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));

    llama_batch_ext *batch = llama_batch_ext_init(e->ctx);
    batch_set_tokens(batch, tokens.data(), n_prompt, 0);

    std::string out;
    size_t emitted = 0;
    int n_pos = 0;
    int n_tokens = n_prompt;
    for (int i = 0; i < maxTokens && !e->cancel; ++i) {
        if (llama_process(e->ctx, LLAMA_PROCESS_TYPE_DECODE, batch)) {
            LOGE("decode failed");
            break;
        }
        n_pos += n_tokens;
        llama_token tok = llama_sampler_sample(smpl, e->ctx, -1);
        if (llama_vocab_is_eog(e->vocab, tok)) break;
        char buf[256];
        int n = llama_token_to_piece(e->vocab, tok, buf, sizeof(buf), 0, false);
        if (n > 0) out.append(buf, n);
        if (onToken) {
            size_t ready = complete_utf8_prefix(out);
            if (ready > emitted) {
                emitted = ready;
                jstring partial = to_jstring(env, out.substr(0, ready));
                env->CallVoidMethod(callback, onToken, partial);
                env->DeleteLocalRef(partial);
                if (env->ExceptionCheck()) { env->ExceptionClear(); break; }
            }
        }
        batch_set_tokens(batch, &tok, 1, n_pos);
        n_tokens = 1;
    }
    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    return to_jstring(env, out.substr(0, complete_utf8_prefix(out)));
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeCancel(JNIEnv *, jobject, jlong handle) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (e) e->cancel = true;
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    auto *e = reinterpret_cast<Engine *>(handle);
    if (!e) return;
    e->cancel = true;
    std::lock_guard<std::mutex> lock(e->mu);
    llama_free(e->ctx);
    llama_model_free(e->model);
    delete e;
}
