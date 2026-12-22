// 拍照翻译（D-001P）：跑 ONNX 文字检测/识别模型的最小 JNI 封装。
// 直接用 sherpa-onnx 自带的 libonnxruntime.so（1.28.2，C API 向后兼容），不再另带一份 onnxruntime。
// 只做“建会话 / 跑一次（单输入单输出 float）/ 释放”；前后处理都在 Kotlin（ocr/ 下），和 Python 对照实现逐步一致。
#include <jni.h>
#include <android/log.h>

#include <mutex>
#include <string>
#include <vector>

#include "onnxruntime_c_api.h"

#define TAG "OcrJni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

const OrtApi* api() {
    static const OrtApi* a = OrtGetApiBase()->GetApi(ORT_API_VERSION);
    return a;
}

bool ok(OrtStatus* st, const char* what) {
    if (!st) return true;
    LOGE("%s: %s", what, api()->GetErrorMessage(st));
    api()->ReleaseStatus(st);
    return false;
}

OrtEnv* env() {
    static OrtEnv* e = nullptr;
    static std::once_flag once;
    std::call_once(once, [] { ok(api()->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "ocr", &e), "CreateEnv"); });
    return e;
}

struct Sess {
    OrtSession* s = nullptr;
    std::string in, out;
    std::mutex mu;
};


}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_offlinetranslator_app_ocr_OrtBridge_nativeCreate(JNIEnv* je, jclass, jstring jpath, jint threads) {
    const OrtApi* a = api();
    if (!a || !env()) return 0;
    const char* p = je->GetStringUTFChars(jpath, nullptr);
    std::string path(p);
    je->ReleaseStringUTFChars(jpath, p);
    OrtSessionOptions* so = nullptr;
    if (!ok(a->CreateSessionOptions(&so), "CreateSessionOptions")) return 0;
    ok(a->SetIntraOpNumThreads(so, threads > 0 ? threads : 4), "SetIntraOpNumThreads");
    ok(a->SetInterOpNumThreads(so, 1), "SetInterOpNumThreads");
    ok(a->SetSessionGraphOptimizationLevel(so, ORT_ENABLE_ALL), "SetSessionGraphOptimizationLevel");
    // 拍照识别每张图、每行宽度都不一样：默认的内存池只涨不还，泰/韩/越再多一个识别模型后，
    // 关了拍照页内存也不回落，模拟器（6 GB）上接着加载日语识别大模型时进程被杀。关掉内存池和按形状预分配，用完就还。
    ok(a->DisableCpuMemArena(so), "DisableCpuMemArena");
    ok(a->DisableMemPattern(so), "DisableMemPattern");
    auto* ss = new Sess();
    bool good = ok(a->CreateSession(env(), path.c_str(), so, &ss->s), "CreateSession");
    a->ReleaseSessionOptions(so);
    if (!good) { delete ss; return 0; }
    OrtAllocator* al = nullptr;
    ok(a->GetAllocatorWithDefaultOptions(&al), "GetAllocatorWithDefaultOptions");
    char* name = nullptr;
    if (ok(a->SessionGetInputName(ss->s, 0, al, &name), "InputName")) { ss->in = name; ok(a->AllocatorFree(al, name), "AllocatorFree"); }
    if (ok(a->SessionGetOutputName(ss->s, 0, al, &name), "OutputName")) { ss->out = name; ok(a->AllocatorFree(al, name), "AllocatorFree"); }
    return reinterpret_cast<jlong>(ss);
}

// 输入 float 张量（shape 如 [N,C,H,W]），返回输出张量的数据；输出形状写进 outShape（最多 4 维，不足补 0）。
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_offlinetranslator_app_ocr_OrtBridge_nativeRun(JNIEnv* je, jclass, jlong h, jfloatArray jin, jlongArray jshape,
                                                        jlongArray jout) {
    auto* ss = reinterpret_cast<Sess*>(h);
    if (!ss || !ss->s) return nullptr;
    const OrtApi* a = api();
    jsize n = je->GetArrayLength(jin);
    jsize nd = je->GetArrayLength(jshape);
    std::vector<int64_t> shape(nd);
    je->GetLongArrayRegion(jshape, 0, nd, reinterpret_cast<jlong*>(shape.data()));
    std::vector<float> buf(n);
    je->GetFloatArrayRegion(jin, 0, n, buf.data());

    std::lock_guard<std::mutex> lk(ss->mu);
    OrtMemoryInfo* mi = nullptr;
    if (!ok(a->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mi), "MemInfo")) return nullptr;
    OrtValue* in = nullptr;
    bool good = ok(a->CreateTensorWithDataAsOrtValue(mi, buf.data(), buf.size() * sizeof(float), shape.data(), shape.size(),
                                                     ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in), "CreateTensor");
    a->ReleaseMemoryInfo(mi);
    if (!good) return nullptr;
    const char* inNames[] = {ss->in.c_str()};
    const char* outNames[] = {ss->out.c_str()};
    OrtValue* out = nullptr;
    good = ok(a->Run(ss->s, nullptr, inNames, &in, 1, outNames, 1, &out), "Run");
    a->ReleaseValue(in);
    if (!good) return nullptr;
    OrtTensorTypeAndShapeInfo* info = nullptr;
    ok(a->GetTensorTypeAndShape(out, &info), "GetTensorTypeAndShape");
    size_t dims = 0, count = 0;
    ok(a->GetDimensionsCount(info, &dims), "GetDimensionsCount");
    std::vector<int64_t> os(dims);
    ok(a->GetDimensions(info, os.data(), dims), "GetDimensions");
    ok(a->GetTensorShapeElementCount(info, &count), "GetTensorShapeElementCount");
    a->ReleaseTensorTypeAndShapeInfo(info);
    jlong o4[4] = {0, 0, 0, 0};
    for (size_t i = 0; i < dims && i < 4; ++i) o4[i] = os[i];
    je->SetLongArrayRegion(jout, 0, 4, o4);
    float* data = nullptr;
    ok(a->GetTensorMutableData(out, reinterpret_cast<void**>(&data)), "GetTensorMutableData");
    jfloatArray res = je->NewFloatArray(static_cast<jsize>(count));
    if (res) je->SetFloatArrayRegion(res, 0, static_cast<jsize>(count), data);
    a->ReleaseValue(out);
    return res;
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_ocr_OrtBridge_nativeRelease(JNIEnv*, jclass, jlong h) {
    auto* ss = reinterpret_cast<Sess*>(h);
    if (!ss) return;
    if (ss->s) api()->ReleaseSession(ss->s);
    delete ss;
}
