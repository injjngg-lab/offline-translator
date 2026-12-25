#!/usr/bin/env python3
"""检查发布版 APK 里 JNI 按名字/签名回调的方法没有被 R8 改名或删掉。

用法：check_jni_signatures.py <app.apk>
需要 Android SDK build-tools 里的 dexdump（ANDROID_HOME 或 ANDROID_SDK_ROOT）。
2026-12-12 真机闪退：sherpa-onnx 朗读回调找不到 invoke([F)Ljava/lang/Integer; 导致 SIGABRT。
"""
import glob, os, re, subprocess, sys, tempfile, zipfile

REQUIRED = {
    # 类描述符: [(方法名, 签名), ...]
    "Lcom/offlinetranslator/app/tts/AudioChunkCallback;": [("invoke", "([F)Ljava/lang/Integer;")],
    "Lcom/offlinetranslator/app/mt/TokenBytesCallback;": [("onBytes", "([B)Z")],
    "Lcom/offlinetranslator/app/mt/TokenCallback;": [("onPartial", "(Ljava/lang/String;)V")],
    "Lcom/k2fsa/sherpa/onnx/GeneratedAudio;": [("<init>", None)],
    # 翻译模型（llama_jni.cpp 按 Java_com_offlinetranslator_app_mt_LlamaBridge_* 找）；投机解码挂草稿的两个方法
    "Lcom/offlinetranslator/app/mt/LlamaBridge;": [
        ("nativeGenerateStream", "(JLjava/lang/String;ILcom/offlinetranslator/app/mt/TokenBytesCallback;)Ljava/lang/String;"),
        ("nativeAttachDraft", "(JJI)Z"),
        ("nativeDetachDraft", "(J)V"),
        ("nativeFree", "(J)V"),
    ],
    # R66（D-001S）发布包开 R8 后补上：VoxNexus 翻译（vnx_jni.cpp）和逐字回调、拍照翻译的 ONNX（ort_jni.cpp）
    "Lcom/offlinetranslator/app/mt/TextCallback;": [("onText", "(Ljava/lang/String;)Z")],
    "Lcom/offlinetranslator/app/mt/VnxBridge;": [
        ("nativeLoad", "(Ljava/lang/String;II)J"),
        ("nativeTranslate", "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Lcom/offlinetranslator/app/mt/TextCallback;)Ljava/lang/String;"),
        ("nativeCancel", "(J)V"),
        ("nativeFree", "(J)V"),
    ],
    "Lcom/offlinetranslator/app/ocr/OrtBridge;": [
        ("nativeCreate", "(Ljava/lang/String;I)J"),
        ("nativeRun", "(J[F[J[J)[F"),
        ("nativeRelease", "(J)V"),
    ],
    # 看上下文的打分小模型（intimacy_jni.cpp 按 Java_com_offlinetranslator_app_mt_IntimacyBridge_* 找）
    "Lcom/offlinetranslator/app/mt/IntimacyBridge;": [
        ("nativeLoad", "(Ljava/lang/String;I[FF)J"),
        ("nativeScore", "(JLjava/lang/String;[Ljava/lang/String;)F"),
        ("nativeFree", "(J)V"),
    ],
}

def dexdump_path():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    cands = sorted(glob.glob(os.path.join(sdk or "", "build-tools", "*", "dexdump")))
    if not cands:
        sys.exit("找不到 dexdump（请设置 ANDROID_HOME）")
    return cands[-1]

def parse(text):
    """返回 {类描述符: {(方法名, 签名)}}"""
    out, cls, name = {}, None, None
    for line in text.splitlines():
        m = re.match(r"\s*Class descriptor\s*:\s*'([^']+)'", line)
        if m:
            cls = m.group(1); out.setdefault(cls, set()); continue
        m = re.match(r"\s*name\s*:\s*'([^']+)'", line)
        if m:
            name = m.group(1); continue
        m = re.match(r"\s*type\s*:\s*'(\([^']*)'", line)
        if m and cls and name:
            out[cls].add((name, m.group(1))); name = None
    return out

def main():
    apk = sys.argv[1]
    dd = dexdump_path()
    found = {}
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as z:
        for n in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", n):
                p = z.extract(n, tmp)
                res = subprocess.run([dd, p], capture_output=True, text=True, errors="replace", check=True)
                for k, v in parse(res.stdout).items():
                    found.setdefault(k, set()).update(v)
    bad = []
    for cls, methods in REQUIRED.items():
        if cls not in found:
            bad.append(f"缺少类 {cls}（被 R8 改名或删除）"); continue
        for name, sig in methods:
            if not any(n == name and (sig is None or s == sig) for n, s in found[cls]):
                bad.append(f"{cls} 缺少方法 {name}{sig or ''}；现有：{sorted(found[cls])}")
    if bad:
        print("JNI 回调签名检查失败：\n" + "\n".join(bad)); sys.exit(1)
    print(f"JNI 回调签名检查通过（{len(REQUIRED)} 个类）")

if __name__ == "__main__":
    main()
