// 拍照翻译（D-001P）：跑 ONNX 文字检测/识别模型的最小 JNI 封装。
// 直接用 sherpa-onnx 自带的 libonnxruntime.so（1.28.2，C API 向后兼容），不再另带一份 onnxruntime。
// 只做“建会话 / 跑一次（单输入单输出 float，或中文标点模型的词元编号）/ 释放”；前后处理都在 Kotlin（ocr/ 下），和 Python 对照实现逐步一致。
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
    std::string in, in2, out;
    std::mutex mu;
};

// 输出张量 → Java 数组，形状写进 jout（最多 4 维，不足补 0）；用完就放掉 out
jfloatArray toFloats(JNIEnv* je, OrtValue* out, jlongArray jout) {
    const OrtApi* a = api();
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
    size_t inputs = 0;
    ok(a->SessionGetInputCount(ss->s, &inputs), "InputCount");
    if (inputs > 1 && ok(a->SessionGetInputName(ss->s, 1, al, &name), "InputName")) { ss->in2 = name; ok(a->AllocatorFree(al, name), "AllocatorFree"); }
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
    return toFloats(je, out, jout);
}

// 词元类模型（中文标点）：输入 int32 的 [1, n] 词元编号和 [1] 长度，输出 float。
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_offlinetranslator_app_ocr_OrtBridge_nativeRunTokens(JNIEnv* je, jclass, jlong h, jintArray jids, jlongArray jout) {
    auto* ss = reinterpret_cast<Sess*>(h);
    if (!ss || !ss->s || ss->in2.empty()) return nullptr;
    const OrtApi* a = api();
    jsize n = je->GetArrayLength(jids);
    std::vector<int32_t> ids(n);
    je->GetIntArrayRegion(jids, 0, n, reinterpret_cast<jint*>(ids.data()));
    int32_t len = n;
    const int64_t idShape[] = {1, n};
    const int64_t lenShape[] = {1};

    std::lock_guard<std::mutex> lk(ss->mu);
    OrtMemoryInfo* mi = nullptr;
    if (!ok(a->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mi), "MemInfo")) return nullptr;
    OrtValue* in[2] = {nullptr, nullptr};
    bool good = ok(a->CreateTensorWithDataAsOrtValue(mi, ids.data(), ids.size() * sizeof(int32_t), idShape, 2,
                                                     ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32, &in[0]), "CreateTensor") &&
                ok(a->CreateTensorWithDataAsOrtValue(mi, &len, sizeof(len), lenShape, 1,
                                                     ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32, &in[1]), "CreateTensor");
    a->ReleaseMemoryInfo(mi);
    const char* inNames[] = {ss->in.c_str(), ss->in2.c_str()};
    const char* outNames[] = {ss->out.c_str()};
    OrtValue* out = nullptr;
    if (good) good = ok(a->Run(ss->s, nullptr, inNames, in, 2, outNames, 1, &out), "Run");
    for (auto* v : in) if (v) a->ReleaseValue(v);
    return good ? toFloats(je, out, jout) : nullptr;
}

// 朗读模型（D-002R，tts/OrtTts）：输入个数、名字、类型各模型不同，按名字喂。
// kinds[i]：0 = float（datas[i] 是 float[]），1 = int64（datas[i] 是 long[]）。outName 为空取第一个输出；输出必须是 float。
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_offlinetranslator_app_ocr_OrtBridge_nativeRunNamed(JNIEnv* je, jclass, jlong h, jobjectArray jnames, jintArray jkinds,
                                                             jobjectArray jdatas, jobjectArray jshapes, jstring joutName,
                                                             jlongArray jout) {
    auto* ss = reinterpret_cast<Sess*>(h);
    if (!ss || !ss->s) return nullptr;
    const OrtApi* a = api();
    const jsize n = je->GetArrayLength(jnames);
    if (n <= 0 || je->GetArrayLength(jkinds) != n || je->GetArrayLength(jdatas) != n || je->GetArrayLength(jshapes) != n) return nullptr;
    std::vector<jint> kinds(n);
    je->GetIntArrayRegion(jkinds, 0, n, kinds.data());
    std::vector<std::string> names(n);
    std::vector<std::vector<float>> fbuf(n);
    std::vector<std::vector<int64_t>> ibuf(n), shapes(n);
    for (jsize i = 0; i < n; ++i) {
        auto js = static_cast<jstring>(je->GetObjectArrayElement(jnames, i));
        const char* c = je->GetStringUTFChars(js, nullptr);
        names[i] = c ? c : "";
        if (c) je->ReleaseStringUTFChars(js, c);
        je->DeleteLocalRef(js);
        auto jsh = static_cast<jlongArray>(je->GetObjectArrayElement(jshapes, i));
        const jsize nd = je->GetArrayLength(jsh);
        shapes[i].resize(nd);
        je->GetLongArrayRegion(jsh, 0, nd, reinterpret_cast<jlong*>(shapes[i].data()));
        je->DeleteLocalRef(jsh);
        jobject jd = je->GetObjectArrayElement(jdatas, i);
        if (kinds[i] == 1) {
            auto arr = static_cast<jlongArray>(jd);
            const jsize len = je->GetArrayLength(arr);
            ibuf[i].resize(len);
            je->GetLongArrayRegion(arr, 0, len, reinterpret_cast<jlong*>(ibuf[i].data()));
        } else {
            auto arr = static_cast<jfloatArray>(jd);
            const jsize len = je->GetArrayLength(arr);
            fbuf[i].resize(len);
            je->GetFloatArrayRegion(arr, 0, len, fbuf[i].data());
        }
        je->DeleteLocalRef(jd);
    }
    std::string outName = ss->out;
    if (joutName) {
        const char* c = je->GetStringUTFChars(joutName, nullptr);
        if (c && *c) outName = c;
        if (c) je->ReleaseStringUTFChars(joutName, c);
    }

    std::lock_guard<std::mutex> lk(ss->mu);
    OrtMemoryInfo* mi = nullptr;
    if (!ok(a->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mi), "MemInfo")) return nullptr;
    std::vector<OrtValue*> in(n, nullptr);
    std::vector<const char*> inNames(n);
    bool good = true;
    for (jsize i = 0; i < n && good; ++i) {
        inNames[i] = names[i].c_str();
        good = kinds[i] == 1
            ? ok(a->CreateTensorWithDataAsOrtValue(mi, ibuf[i].data(), ibuf[i].size() * sizeof(int64_t), shapes[i].data(),
                                                   shapes[i].size(), ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &in[i]), "CreateTensor int64")
            : ok(a->CreateTensorWithDataAsOrtValue(mi, fbuf[i].data(), fbuf[i].size() * sizeof(float), shapes[i].data(),
                                                   shapes[i].size(), ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in[i]), "CreateTensor float");
    }
    a->ReleaseMemoryInfo(mi);
    const char* outNames[] = {outName.c_str()};
    OrtValue* out = nullptr;
    if (good) good = ok(a->Run(ss->s, nullptr, inNames.data(), in.data(), static_cast<size_t>(n), outNames, 1, &out), "Run");
    for (auto* v : in) if (v) a->ReleaseValue(v);
    if (!good) return nullptr;
    return toFloats(je, out, jout);
}

extern "C" JNIEXPORT void JNICALL
Java_com_offlinetranslator_app_ocr_OrtBridge_nativeRelease(JNIEnv*, jclass, jlong h) {
    auto* ss = reinterpret_cast<Sess*>(h);
    if (!ss) return;
    if (ss->s) api()->ReleaseSession(ss->s);
    delete ss;
}
