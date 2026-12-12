-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.offlinetranslator.app.mt.LlamaBridge { *; }
-keep interface com.offlinetranslator.app.mt.TokenCallback { *; }
# JNI 按名字和签名回调的方法，R8 不能改名、内联或删除
-keep interface com.offlinetranslator.app.mt.TokenBytesCallback { *; }
-keepclassmembers class * implements com.offlinetranslator.app.mt.TokenCallback { public void onPartial(java.lang.String); }
-keepclassmembers class * implements com.offlinetranslator.app.mt.TokenBytesCallback { public boolean onBytes(byte[]); }
# sherpa-onnx TTS 回调：JNI 查找 invoke([F)Ljava/lang/Integer;
-keep class com.offlinetranslator.app.tts.AudioChunkCallback { *; }
