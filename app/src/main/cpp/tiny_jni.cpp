// TinyASR 识别（D-001Y：韩语、老挝语）的 JNI 接口。
//
// 运行库是 github.com/dkaraush/tinyasr（Rust，GPL-3.0-or-later，不走 onnxruntime），编好的静态库由 scripts/fetch-deps.sh
// 下载到 tinyasr/（.github/workflows/mirror-tinyasr.yml 编），整套链进本库、符号隐藏，只导出下面几个 JNI 函数。
#include <jni.h>
#include <android/log.h>
#include <cstring>
#include <string>
#include <vector>

#include "tinyasr.h"

#define TAG "tiny_jni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

std::string jstr(JNIEnv * env, jstring s) {
    if (!s) return {};
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

}  // namespace

extern "C" {

/** 返回句柄；失败为 0（原因写日志） */
JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_asr_TinyBridge_nativeLoad(JNIEnv * env, jobject, jstring model, jstring vad, jint threads) {
    char err[512] = {0};
    tinyasr_models * m = tinyasr_load_file(jstr(env, model).c_str(), jstr(env, vad).c_str(), err, sizeof err);
    if (!m) {
        LOGE("加载失败：%s", err);
        return 0;
    }
    if (threads > 1) tinyasr_set_threads(m, (uint32_t) threads);
    return reinterpret_cast<jlong>(m);
}

/**
 * 识别一整段 16 kHz 单声道录音。返回若干行 JSON（每行一个片段数组 [{"text","start","end","join"}]，UTF-8 字节，
 * 由 Kotlin 侧 TinyText.join 拼成句子）；出错为 null。
 * [context]：B4（12-27）“我的词表”里这种语言的词，逗号隔开，交给 TinyASR 的上下文偏向（最多取 32 个）；null/空 = 不偏向。
 */
JNIEXPORT jbyteArray JNICALL
Java_com_offlinetranslator_app_asr_TinyBridge_nativeDecode(JNIEnv * env, jobject, jlong handle, jfloatArray samples, jstring lang, jstring context) {
    char err[512] = {0};
    tinyasr_file * f = tinyasr_file_new(reinterpret_cast<tinyasr_models *>(handle), jstr(env, lang).c_str(), 0, err, sizeof err);
    if (!f) {
        LOGE("识别失败：%s", err);
        return nullptr;
    }
    const std::string ctx = jstr(env, context);
    if (!ctx.empty()) tinyasr_file_set_context(f, ctx.c_str(), nullptr, nullptr, 0.0f);
    std::vector<float> pcm((size_t) env->GetArrayLength(samples));
    env->GetFloatArrayRegion(samples, 0, (jsize) pcm.size(), pcm.data());
    tinyasr_file_push(f, pcm.data(), pcm.size());
    tinyasr_file_finish(f);
    std::string out;
    while (const char * piece = tinyasr_file_next(f)) {
        out += piece;
        out += '\n';
    }
    tinyasr_file_free(f);
    jbyteArray bytes = env->NewByteArray((jsize) out.size());
    if (bytes) env->SetByteArrayRegion(bytes, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return bytes;
}

/**
 * 流式会话（D-005S 清单 D1：草稿只推新来的录音，不再每 0.5 秒整段重认）。和模型句柄一样不能两个线程同时用一个会话。
 * 返回会话句柄，失败为 0。
 */
JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_asr_TinyBridge_nativeSessionNew(JNIEnv * env, jobject, jlong handle, jstring lang) {
    char err[512] = {0};
    tinyasr_session * s = tinyasr_session_new(reinterpret_cast<tinyasr_models *>(handle), jstr(env, lang).c_str(), nullptr, 0, 0, err, sizeof err);
    if (!s) LOGE("流式会话失败：%s", err);
    return reinterpret_cast<jlong>(s);
}

/** 推一段新录音，返回这次的事件 JSON 数组（commit / partial / eou，UTF-8 字节）；没有事件或出错为 null */
JNIEXPORT jbyteArray JNICALL
Java_com_offlinetranslator_app_asr_TinyBridge_nativeSessionPush(JNIEnv * env, jobject, jlong session, jfloatArray samples) {
    std::vector<float> pcm((size_t) env->GetArrayLength(samples));
    env->GetFloatArrayRegion(samples, 0, (jsize) pcm.size(), pcm.data());
    const char * r = tinyasr_session_push(reinterpret_cast<tinyasr_session *>(session), pcm.data(), pcm.size());
    if (!r || !*r) return nullptr;
    size_t n = strlen(r);
    jbyteArray bytes = env->NewByteArray((jsize) n);
    if (bytes) env->SetByteArrayRegion(bytes, 0, (jsize) n, reinterpret_cast<const jbyte *>(r));
    return bytes;
}

JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_asr_TinyBridge_nativeSessionFree(JNIEnv *, jobject, jlong session) {
    if (session) tinyasr_session_free(reinterpret_cast<tinyasr_session *>(session));
}

JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_asr_TinyBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    tinyasr_free(reinterpret_cast<tinyasr_models *>(handle));
}

}  // extern "C"
