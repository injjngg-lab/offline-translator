-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.offlinetranslator.app.mt.LlamaBridge { *; }
# 看上下文的打分小模型：native 方法按类名+方法名找（Java_com_..._IntimacyBridge_nativeLoad 等），类名和方法名都不能改
-keep class com.offlinetranslator.app.mt.IntimacyBridge { *; }
-keep interface com.offlinetranslator.app.mt.TokenCallback { *; }
# JNI 按名字和签名回调的方法，R8 不能改名、内联或删除
-keep interface com.offlinetranslator.app.mt.TokenBytesCallback { *; }
-keepclassmembers class * implements com.offlinetranslator.app.mt.TokenCallback { public void onPartial(java.lang.String); }
-keepclassmembers class * implements com.offlinetranslator.app.mt.TokenBytesCallback { public boolean onBytes(byte[]); }
-keep interface com.offlinetranslator.app.mt.BatchCallback { *; }
-keepclassmembers class * implements com.offlinetranslator.app.mt.BatchCallback { public void onDone(int, java.lang.String); }
# sherpa-onnx TTS 回调：JNI 查找 invoke([F)Ljava/lang/Integer;
-keep class com.offlinetranslator.app.tts.AudioChunkCallback { *; }

# ---- R66 流畅度（D-001S）：发布包开 R8 优化。只做代码优化（内联、删死代码、Compose 优化），不改类名/方法名：
# 12-13 的闪退就是混淆改名后 JNI 按名字找不到回调，所以名字一律不动，JNI 的风险降到最低
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
# 所有带 native 方法的类：类和 native 方法保留（翻译 VnxBridge、拍照识别 OrtBridge 等）
-keepclasseswithmembers,includedescriptorclasses class * { native <methods>; }
-keep class com.offlinetranslator.app.mt.VnxBridge { *; }
-keep class com.offlinetranslator.app.ocr.OrtBridge { *; }
-keep class com.offlinetranslator.app.asr.TinyBridge { *; }
# VoxNexus 翻译逐字回调：vnx_jni.cpp 用 GetMethodID(cls, "onText", "(Ljava/lang/String;)Z")
-keep interface com.offlinetranslator.app.mt.TextCallback { *; }
-keepclassmembers class * implements com.offlinetranslator.app.mt.TextCallback { public boolean onText(java.lang.String); }
-keepclassmembers class com.offlinetranslator.app.tts.AudioChunkCallback { public java.lang.Integer invoke(float[]); public int invoke(float[]); }
# 设置、记录里按名字存取的枚举（valueOf）
-keepclassmembers enum com.offlinetranslator.app.** { public static **[] values(); public static ** valueOf(java.lang.String); }
# 第三方库可选依赖（运行时用不到，R8 找不到就报错）
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.api.client.**
-dontwarn org.joda.time.**

# 日文读音词典（Kuromoji）：词典按资源文件读，类名别改
-keep class com.atilika.kuromoji.** { *; }
-dontwarn com.atilika.kuromoji.**
