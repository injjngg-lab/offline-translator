// 离线翻译模型（Hy-MT2 GGUF）的 JNI 封装，推理逻辑在 translator_core.cpp
#include <jni.h>

#include <mutex>
#include <string>

#include "ggml-backend.h"
#include "llama.h"

#include "translator_core.h"

namespace {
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
    if (len > 0) env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte *>(&out[0]));
    env->DeleteLocalRef(arr);
    env->DeleteLocalRef(enc);
    env->DeleteLocalRef(strCls);
    return out;
}
}  // namespace

// 从 App 的原生库目录加载最适合本机芯片的 CPU 计算库（只做一次），返回实际用上的计算设备名
extern "C" JNIEXPORT jstring JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeInit(JNIEnv *env, jobject, jstring jdir) {
    static std::once_flag once;
    std::string dir = from_jstring(env, jdir);
    std::call_once(once, [&] {
#ifdef GGML_BACKEND_DL
        ggml_backend_load_all_from_path(dir.c_str());
#endif
        llama_backend_init();
    });
    std::string info;
    for (size_t i = 0; i < ggml_backend_reg_count(); i++) {
        if (!info.empty()) info += ", ";
        info += ggml_backend_reg_name(ggml_backend_reg_get(i));
    }
    for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
        info += " | ";
        info += ggml_backend_dev_description(ggml_backend_dev_get(i));
    }
    return to_jstring(env, info);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint nThreads, jint nThreadsBatch,
                                                         jint nCtx) {
    auto *e = new TranslatorEngine();
    if (!e->load(from_jstring(env, jpath), nThreads, nCtx, nThreadsBatch)) {
        delete e;
        return 0;
    }
    return reinterpret_cast<jlong>(e);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeGenerate(JNIEnv *env, jobject, jlong handle, jstring jprompt,
                                                             jint maxTokens, jobject callback) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    if (!e) return to_jstring(env, "");
    jmethodID onPartial = nullptr;
    if (callback) {
        jclass cbCls = env->GetObjectClass(callback);
        onPartial = env->GetMethodID(cbCls, "onPartial", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(cbCls);
    }
    std::string result = e->generate(from_jstring(env, jprompt), maxTokens, [&](const std::string &partial) {
        if (!onPartial) return true;
        jstring js = to_jstring(env, partial);
        env->CallVoidMethod(callback, onPartial, js);
        env->DeleteLocalRef(js);
        if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
        return true;
    });
    return to_jstring(env, result);
}

// 几句一起翻（拍照一页多块，D-012P）：prompts 是用户提示词数组，返回同样长度的译文数组；
// callback.onDone(第几句, 译文) 每句翻完回调一次（在调用线程上），可以为 null
extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeGenerateBatch(JNIEnv *env, jobject, jlong handle, jobjectArray jprompts,
                                                                  jint maxTokens, jobject callback) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    jclass strCls = env->FindClass("java/lang/String");
    const jsize n = jprompts ? env->GetArrayLength(jprompts) : 0;
    std::vector<std::string> prompts;
    prompts.reserve(n);
    for (jsize i = 0; i < n; ++i) {
        auto js = (jstring) env->GetObjectArrayElement(jprompts, i);
        prompts.push_back(js ? from_jstring(env, js) : std::string());
        if (js) env->DeleteLocalRef(js);
    }
    std::vector<std::string> outs(n);
    if (e && n > 0) {
        jmethodID onDone = nullptr;
        if (callback) {
            jclass cbCls = env->GetObjectClass(callback);
            onDone = env->GetMethodID(cbCls, "onDone", "(ILjava/lang/String;)V");
            env->DeleteLocalRef(cbCls);
            if (!onDone) env->ExceptionClear();
        }
        outs = e->generate_batch(prompts, maxTokens, [&](int i, const std::string &out) {
            if (!onDone) return;
            jstring js = to_jstring(env, out);
            env->CallVoidMethod(callback, onDone, (jint) i, js);
            env->DeleteLocalRef(js);
            if (env->ExceptionCheck()) env->ExceptionClear();
        });
    }
    jobjectArray arr = env->NewObjectArray(n, strCls, nullptr);
    for (jsize i = 0; i < n; ++i) {
        jstring js = to_jstring(env, i < (jsize) outs.size() ? outs[i] : std::string());
        env->SetObjectArrayElement(arr, i, js);
        env->DeleteLocalRef(js);
    }
    return arr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeReleaseBatch(JNIEnv *, jobject, jlong handle) {
    if (auto *e = reinterpret_cast<TranslatorEngine *>(handle)) e->release_batch();
}

// 逐 token 流式生成：每个 token 把新增的原始字节以 byte[] 交给 callback.onBytes（可能是半个 UTF-8 字符，
// 由 Kotlin 侧的增量解码器拼接），onBytes 返回 false 表示取消。返回值是完整译文。
extern "C" JNIEXPORT jstring JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeGenerateStream(JNIEnv *env, jobject, jlong handle, jstring jprompt,
                                                                   jint maxTokens, jobject callback) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    if (!e) return to_jstring(env, "");
    jmethodID onBytes = nullptr;
    if (callback) {
        jclass cbCls = env->GetObjectClass(callback);
        onBytes = env->GetMethodID(cbCls, "onBytes", "([B)Z");
        env->DeleteLocalRef(cbCls);
        if (!onBytes) { env->ExceptionClear(); }
    }
    std::string result = e->generate_tokens(from_jstring(env, jprompt), maxTokens, [&](const char *data, size_t len) {
        if (!onBytes) return true;
        jbyteArray arr = env->NewByteArray((jsize) len);
        if (!arr) { env->ExceptionClear(); return false; }
        if (len > 0) env->SetByteArrayRegion(arr, 0, (jsize) len, reinterpret_cast<const jbyte *>(data));
        jboolean keep = env->CallBooleanMethod(callback, onBytes, arr);
        env->DeleteLocalRef(arr);
        if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
        return keep == JNI_TRUE;
    });
    return to_jstring(env, result);
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeCancel(JNIEnv *, jobject, jlong handle) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    if (e) e->cancel();
}

// 投机解码：handle（7B）借 draftHandle（已加载的 1.8B）的模型当草稿，新建自己的草稿上下文；只在贪心解码时生效。
// 词表不一致或建上下文失败返回 false。draftHandle 释放前要先 nativeDetachDraft（C++ 里也会自动摘，双保险）
extern "C" JNIEXPORT jboolean JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeAttachDraft(JNIEnv *, jobject, jlong handle, jlong draftHandle, jint nDraft) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    auto *d = reinterpret_cast<TranslatorEngine *>(draftHandle);
    if (!e || !d) return JNI_FALSE;
    return e->attach_draft(d, nDraft) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeDetachDraft(JNIEnv *, jobject, jlong handle) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    if (e) e->detach_draft();
}

// 查表投机（D-008L）：给目标语言文字（每行一句，现在是老挝文），建“前几个词元 → 下一个”的表；返回条目数，空串 = 关掉
extern "C" JNIEXPORT jint JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeSetLookupCorpus(JNIEnv *env, jobject, jlong handle, jstring text, jint nDraft) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    if (!e || !text) return 0;
    const char *c = env->GetStringUTFChars(text, nullptr);
    std::string s = c ? c : "";
    if (c) env->ReleaseStringUTFChars(text, c);
    e->set_lookup_draft(nDraft);
    return e->set_lookup_corpus(s);
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<TranslatorEngine *>(handle);
}

// 识别占用的线程数（0 = 没在识别），见 TranslatorEngine::set_busy_threads
extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeSetBusyThreads(JNIEnv *, jobject, jint n) {
    TranslatorEngine::set_busy_threads(n);
}
