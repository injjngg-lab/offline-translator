-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.offlinetranslator.app.mt.LlamaBridge { *; }
# 看上下文的打分小模型：native 方法按类名+方法名找（Java_com_..._IntimacyBridge_nativeLoad 等），类名和方法名都不能改
-keep class com.offlinetranslator.app.mt.IntimacyBridge { *; }
-keep interface com.offlinetranslator.app.mt.TokenCallback { *; }
# JNI 按名字和签名回调的方法，R8 不能改名、内联或删除
-keep interface com.offlinetranslator.app.mt.TokenBytesCallback { *; }
-keepclassmembers class * implements com.offlinetranslator.app.mt.TokenCallback { public void onPartial(java.lang.String); }
-keepclassmembers class * implements com.offlinetranslator.app.mt.TokenBytesCallback { public boolean onBytes(byte[]); }
# sherpa-onnx TTS 回调：JNI 查找 invoke([F)Ljava/lang/Integer;
-keep class com.offlinetranslator.app.tts.AudioChunkCallback { *; }
