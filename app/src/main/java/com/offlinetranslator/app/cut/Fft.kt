package com.offlinetranslator.app.cut

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 就地快速傅里叶变换，[n] 是 2 的整数次方（说话检测、“说完没有”打分、识别前降噪 MaskPower 共用） */
internal class Fft(private val n: Int) {
    private val cos = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sin = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }

    fun run(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t; val u = im[i]; im[i] = im[j]; im[j] = u }   // 虚部也要换（D-001DN 逆变换传入复数，原来只换实部；实数输入时虚部全 0，结果不变）
        }
        var len = 2
        while (len <= n) {
            val half = len / 2
            val hop = n / len
            var i = 0
            while (i < n) {
                for (k in 0 until half) {
                    val c = cos[k * hop]
                    val s = -sin[k * hop]
                    val p = i + k
                    val q = p + half
                    val r = re[q] * c - im[q] * s
                    val m = re[q] * s + im[q] * c
                    re[q] = re[p] - r; im[q] = im[p] - m
                    re[p] += r; im[p] += m
                }
                i += len
            }
            len = len shl 1
        }
    }
}
