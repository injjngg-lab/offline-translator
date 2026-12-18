package com.offlinetranslator.app

import com.offlinetranslator.app.mt.TokenBytesCallback
import com.offlinetranslator.app.mt.TokenCallback
import com.offlinetranslator.app.tts.AudioChunkCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JNI 按名字和签名查找回调方法，签名不对在真机上直接 SIGABRT（2026-12-12 真机闪退）。
 * 这里锁住 JNI 端期望的签名。
 */
class JniCallbackSignatureTest {
    @Test
    fun ttsCallbackHasBoxedIntegerInvoke() {
        // sherpa-onnx: GetMethodID(cls, "invoke", "([F)Ljava/lang/Integer;")
        val m = AudioChunkCallback::class.java.getMethod("invoke", FloatArray::class.java)
        assertEquals(java.lang.Integer::class.java, m.returnType)
        val cb = AudioChunkCallback { it.size > 1 }
        assertEquals(1, m.invoke(cb, floatArrayOf(0f, 0f)))
        assertEquals(0, m.invoke(cb, floatArrayOf(0f)))
    }

    @Test
    fun tokenCallbacksMatchJni() {
        // llama_jni.cpp: onPartial (Ljava/lang/String;)V，onBytes ([B)Z
        assertEquals(Void.TYPE, TokenCallback::class.java.getMethod("onPartial", String::class.java).returnType)
        assertEquals(java.lang.Boolean.TYPE, TokenBytesCallback::class.java.getMethod("onBytes", ByteArray::class.java).returnType)
    }

    @Test
    fun llamaBridgeDraftMatchesJni() {
        // llama_jni.cpp：nativeAttachDraft (JJI)Z、nativeDetachDraft (J)V（7B 投机解码借 1.8B 当草稿）
        val c = Class.forName("com.offlinetranslator.app.mt.LlamaBridge", false, javaClass.classLoader)
        val attach = c.getMethod("nativeAttachDraft", java.lang.Long.TYPE, java.lang.Long.TYPE, Integer.TYPE)
        assertEquals(java.lang.Boolean.TYPE, attach.returnType)
        val detach = c.getMethod("nativeDetachDraft", java.lang.Long.TYPE)
        assertEquals(Void.TYPE, detach.returnType)
        for (m in listOf(attach, detach)) assertTrue("${m.name} 要是 native", java.lang.reflect.Modifier.isNative(m.modifiers))
    }

    @Test
    fun intimacyBridgeMatchesJni() {
        // intimacy_jni.cpp：nativeLoad (Ljava/lang/String;I[FF)J、nativeScore (JLjava/lang/String;[Ljava/lang/String;)F、nativeFree (J)V
        // 不初始化类（初始化会去加载原生库，电脑上没有）
        val c = Class.forName("com.offlinetranslator.app.mt.IntimacyBridge", false, javaClass.classLoader)
        val load = c.getMethod("nativeLoad", String::class.java, Integer.TYPE, FloatArray::class.java, java.lang.Float.TYPE)
        assertEquals(java.lang.Long.TYPE, load.returnType)
        val score = c.getMethod("nativeScore", java.lang.Long.TYPE, String::class.java, Array<String>::class.java)
        assertEquals(java.lang.Float.TYPE, score.returnType)
        assertEquals(Void.TYPE, c.getMethod("nativeFree", java.lang.Long.TYPE).returnType)
        for (m in listOf(load, score)) assertTrue("${m.name} 要是 native", java.lang.reflect.Modifier.isNative(m.modifiers))
    }
}
