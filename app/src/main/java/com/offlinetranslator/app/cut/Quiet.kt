package com.offlinetranslator.app.cut

/** 找一小段录音里最轻的地方（切在这里最不容易切坏词） */
object Quiet {
    private const val RATE = 16000
    private const val HOP = 160

    /** [x] 的 [lo, hi] 秒之间连着 [win] 秒能量最小处的中点（秒）；范围太短就取正中 */
    fun at(x: FloatArray, lo: Double, hi: Double, win: Double): Double {
        val a = (lo * RATE).toInt().coerceIn(0, x.size)
        val b = (hi * RATE).toInt().coerceIn(0, x.size)
        if (b - a < (2 * win * RATE).toInt()) return (lo + hi) / 2
        val n = (win * RATE).toInt()
        val sum = DoubleArray(b - a + 1)
        for (i in a until b) sum[i - a + 1] = sum[i - a] + x[i].toDouble() * x[i]
        var best = 0
        var low = Double.MAX_VALUE
        var i = 0
        while (i + n < sum.size) {
            val e = sum[i + n] - sum[i]
            if (e < low) { low = e; best = i }
            i += HOP
        }
        return (a + best + n / 2.0) / RATE
    }
}
