// 离线翻译模型（Hy-MT2 GGUF）的 JNI 封装，推理逻辑在 translator_core.cpp
#include <jni.h>

#include <string>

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

extern "C" JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint nThreads, jint nCtx) {
    auto *e = new TranslatorEngine();
    if (!e->load(from_jstring(env, jpath), nThreads, nCtx)) {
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

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeCancel(JNIEnv *, jobject, jlong handle) {
    auto *e = reinterpret_cast<TranslatorEngine *>(handle);
    if (e) e->cancel();
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_mt_LlamaBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<TranslatorEngine *>(handle);
}
