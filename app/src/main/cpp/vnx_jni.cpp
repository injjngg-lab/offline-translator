// VoxNexus-MT-0.6B（T5Gemma 2 编解码翻译小模型）的 JNI 接口（D-010L：标准档提速）。
//
// 运行库是 voxnexus-mt.cpp（llama.cpp 的分叉，C API 见 voxnexus-mt.h）。它和 App 自带的 llama.cpp 有同名的
// ggml/llama 符号，所以整套静态编进本库、符号全部隐藏（-fvisibility=hidden + --exclude-libs,ALL），
// 只导出下面这几个 JNI 函数，和 libtranslator_jni / libllama / libggml 互不干扰。
// 计算库只编一个 CPU 版本（arm64：armv8.2-a+dotprod+fp16），没有 dotprod 的老芯片 Kotlin 侧不加载本库。
#include <jni.h>
#include <android/log.h>
#include <cstring>
#include <string>

#include "voxnexus-mt.h"

#define TAG "vnx_jni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

std::string jstr(JNIEnv * env, jstring s) {
    if (!s) return {};
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

// Java 的 NewStringUTF 要“改良 UTF-8”，四字节字符（表情等）会出错：按 UTF-8 字节建 String
jstring to_jstring(JNIEnv * env, const char * s) {
    if (!s) s = "";
    const jsize n = (jsize) strlen(s);
    jbyteArray bytes = env->NewByteArray(n);
    env->SetByteArrayRegion(bytes, 0, n, reinterpret_cast<const jbyte *>(s));
    jclass str_cls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(str_cls, "<init>", "([BLjava/lang/String;)V");
    jstring cs = env->NewStringUTF("UTF-8");
    auto out = (jstring) env->NewObject(str_cls, ctor, bytes, cs);
    env->DeleteLocalRef(bytes);
    env->DeleteLocalRef(cs);
    env->DeleteLocalRef(str_cls);
    return out;
}

struct cb_state {
    JNIEnv *  env;
    jobject   cb;
    jmethodID mid;
};

bool on_progress(const char * text, void * user) {
    auto * st = static_cast<cb_state *>(user);
    if (!st->cb) return true;
    jstring js = to_jstring(st->env, text);
    const jboolean keep = st->env->CallBooleanMethod(st->cb, st->mid, js);
    st->env->DeleteLocalRef(js);
    if (st->env->ExceptionCheck()) {
        st->env->ExceptionClear();
        return false;
    }
    return keep == JNI_TRUE;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_offlinetranslator_app_mt_VnxBridge_nativeVersion(JNIEnv * env, jobject) {
    return to_jstring(env, voxnexus_mt_version());
}

JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_mt_VnxBridge_nativeLoad(JNIEnv * env, jobject, jstring path, jint n_threads, jint n_threads_batch) {
    voxnexus_mt_params p = voxnexus_mt_default_params();
    p.n_threads       = n_threads;
    p.n_threads_batch = n_threads_batch;
    voxnexus_mt_context * ctx = nullptr;
    const std::string f = jstr(env, path);
    const voxnexus_mt_status st = voxnexus_mt_init(f.c_str(), &p, &ctx);
    if (st != VOXNEXUS_MT_OK) {
        LOGE("加载失败 %s：%s", voxnexus_mt_status_str(st), voxnexus_mt_last_error());
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

// 返回译文；失败返回 null（取消时返回 null，调用方按取消处理）。callback、prefix 可为 null。
// prefix：译文已知的开头（前文的译文，D-002N），直接喂进解码器，不算在返回的译文里。
JNIEXPORT jstring JNICALL
Java_com_offlinetranslator_app_mt_VnxBridge_nativeTranslate(JNIEnv * env, jobject, jlong handle, jstring text,
                                                           jstring source, jstring target, jstring prefix, jobject callback) {
    auto * ctx = reinterpret_cast<voxnexus_mt_context *>(handle);
    if (!ctx) return nullptr;
    const std::string t = jstr(env, text), s = jstr(env, source), g = jstr(env, target), pre = jstr(env, prefix);
    voxnexus_mt_result res{};
    voxnexus_mt_status st;
    if (callback) {
        jclass cls = env->GetObjectClass(callback);
        cb_state cbs{ env, callback, env->GetMethodID(cls, "onText", "(Ljava/lang/String;)Z") };
        env->DeleteLocalRef(cls);
        st = voxnexus_mt_translate_prefix(ctx, t.c_str(), s.c_str(), g.c_str(), pre.c_str(), on_progress, &cbs, &res);
    } else {
        st = voxnexus_mt_translate_prefix(ctx, t.c_str(), s.c_str(), g.c_str(), pre.c_str(), nullptr, nullptr, &res);
    }
    if (st != VOXNEXUS_MT_OK) {
        if (st != VOXNEXUS_MT_ERROR_CANCELLED) LOGE("翻译失败 %s：%s", voxnexus_mt_status_str(st), voxnexus_mt_last_error());
        voxnexus_mt_result_free(&res);
        return nullptr;
    }
    jstring out = to_jstring(env, res.text);
    voxnexus_mt_result_free(&res);
    return out;
}

// I2（D-038L）：边说边出的草稿译文，只返回原文到目前为止撑得住的那截（AlignAtt，frames = 原文最后几个词元不算依据）。
// prefix 是已经上屏的译文，不算在返回里；失败返回 null。
JNIEXPORT jstring JNICALL
Java_com_offlinetranslator_app_mt_VnxBridge_nativeTranslateAligned(JNIEnv * env, jobject, jlong handle, jstring text,
                                                                  jstring source, jstring target, jstring prefix, jint frames) {
    auto * ctx = reinterpret_cast<voxnexus_mt_context *>(handle);
    if (!ctx) return nullptr;
    const std::string t = jstr(env, text), s = jstr(env, source), g = jstr(env, target), pre = jstr(env, prefix);
    voxnexus_mt_result res{};
    const voxnexus_mt_status st = voxnexus_mt_translate_aligned(ctx, t.c_str(), s.c_str(), g.c_str(), pre.c_str(), frames, &res);
    if (st != VOXNEXUS_MT_OK) {
        if (st != VOXNEXUS_MT_ERROR_CANCELLED) LOGE("草稿翻译失败 %s：%s", voxnexus_mt_status_str(st), voxnexus_mt_last_error());
        voxnexus_mt_result_free(&res);
        return nullptr;
    }
    jstring out = to_jstring(env, res.text);
    voxnexus_mt_result_free(&res);
    return out;
}

JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_VnxBridge_nativeCancel(JNIEnv *, jobject, jlong handle) {
    auto * ctx = reinterpret_cast<voxnexus_mt_context *>(handle);
    if (ctx) voxnexus_mt_cancel(ctx);
}

JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_VnxBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    auto * ctx = reinterpret_cast<voxnexus_mt_context *>(handle);
    if (ctx) voxnexus_mt_free(ctx);
}

}  // extern "C"
