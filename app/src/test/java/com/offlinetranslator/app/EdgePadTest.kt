package com.offlinetranslator.app

import com.offlinetranslator.app.asr.EdgePad
import com.offlinetranslator.app.model.ModelCatalog
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** D-002HM：印地语识别前前后补静音（IndicConformer 开头没有静音会整段吐空），别的模型不补 */
class EdgePadTest {
    @Test
    fun onlyHindiModelIsPadded() {
        assertEquals(4800, EdgePad.samplesFor(ModelCatalog.ASR_HI.id))
        for (p in listOf(ModelCatalog.ASR_TH, ModelCatalog.ASR_VI, ModelCatalog.ASR_MS)) assertEquals(p.id, 0, EdgePad.samplesFor(p.id))
    }

    @Test
    fun padsBothSidesWithZeros() {
        val x = floatArrayOf(0.5f, -0.25f, 0.1f)
        val y = EdgePad.padded(x, 2)
        assertArrayEquals(floatArrayOf(0f, 0f, 0.5f, -0.25f, 0.1f, 0f, 0f), y, 0f)
        assertSame(x, EdgePad.padded(x, 0))
    }

    @Test
    fun timestampsShiftBackAndClamp() {
        // 补 0.3 秒（4800 个采样）后，模型给的 0.1 秒（在补的静音里）挪回 0，0.8 秒挪回 0.5 秒，超出原长的压到原长
        val t = EdgePad.unshift(floatArrayOf(0.1f, 0.8f, 2.0f), 4800, 16000)
        assertArrayEquals(floatArrayOf(0f, 0.5f, 1.0f), t, 1e-5f)
    }
}
