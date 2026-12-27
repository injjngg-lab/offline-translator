// 看上下文的亲密程度打分小模型（intimacy_core.cpp 的 IntimacyModel）的 JNI 封装，对应 Kotlin 的 mt/IntimacyBridge。
// 和翻译模型编进同一个 libtranslator_jni.so、共用同一份 llama.cpp；CPU 计算库由 LlamaBridge.nativeInit 先加载好。
#include <jni.h>

#include <limits>
#include <new>
#include <string>
#include <vector>

#include "intimacy_core.h"

namespace {
// 和 llama_jni.cpp 一样走 String.getBytes("UTF-8")，不用 GetStringUTFChars（那是改过的 UTF-8，4 字节字符会错）
std::string utf8_of(JNIEnv *env, jstring js) {
    if (!js) return {};
    jclass strCls = env->GetObjectClass(js);
    jmethodID getBytes = env->GetMethodID(strCls, "getBytes", "(Ljava/lang/String;)[B");
    jstring enc = env->NewStringUTF("UTF-8");
    auto arr = (jbyteArray) env->CallObjectMethod(js, getBytes, enc);
    std::string out;
    if (arr && !env->ExceptionCheck()) {
        jsize len = env->GetArrayLength(arr);
        out.resize(len);
        if (len > 0) env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte *>(&out[0]));
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (arr) env->DeleteLocalRef(arr);
    env->DeleteLocalRef(enc);
    env->DeleteLocalRef(strCls);
    return out;
}

constexpr float kNaN = std::numeric_limits<float>::quiet_NaN();
}  // namespace

// 加载模型和线性头；失败返回 0（原因写进 logcat，标签 IntimacyCore）
extern "C" JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_mt_IntimacyBridge_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint nThreads,
                                                            jfloatArray jw, jfloat b) {
    if (!jpath || !jw) return 0;
    std::vector<float> w((size_t) env->GetArrayLength(jw));
    if (!w.empty()) env->GetFloatArrayRegion(jw, 0, (jsize) w.size(), w.data());
    auto *m = new (std::nothrow) IntimacyModel();
    if (!m) return 0;
    bool ok = false;
    try {
        ok = m->load(utf8_of(env, jpath), nThreads, w, b);
    } catch (...) {
        ok = false;
    }
    if (!ok) {
        delete m;
        return 0;
    }
    return reinterpret_cast<jlong>(m);
}

// 原始分（线性头输出）；ctx 是前面的话，按先后（C++ 里只用最后 2 句）。出错返回 NaN，不抛异常
extern "C" JNIEXPORT jfloat JNICALL
Java_com_offlinetranslator_app_mt_IntimacyBridge_nativeScore(JNIEnv *env, jobject, jlong handle, jstring jtext,
                                                             jobjectArray jctx) {
    auto *m = reinterpret_cast<IntimacyModel *>(handle);
    if (!m || !jtext) return kNaN;
    try {
        std::vector<std::string> ctx;
        const jsize n = jctx ? env->GetArrayLength(jctx) : 0;
        ctx.reserve((size_t) n);
        for (jsize i = 0; i < n; ++i) {
            auto js = (jstring) env->GetObjectArrayElement(jctx, i);
            if (!js) continue;
            ctx.push_back(utf8_of(env, js));
            env->DeleteLocalRef(js);
        }
        return m->score(utf8_of(env, jtext), ctx);
    } catch (...) {
        return kNaN;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_IntimacyBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<IntimacyModel *>(handle);
}
