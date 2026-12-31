package com.offlinetranslator.app.asr

import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserDpdfNetModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.offlinetranslator.app.audio.AudioCapture
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 嘈杂开关打开时，识别前对这一段做轻度降噪（D-001DN，12-31，线程“提升吵闹环境下的识别”）。
 * 只给语言模块声明了 [com.offlinetranslator.app.lang.LangModule.noisyDenoise] 的语言用（现在孟加拉、乌尔都）：
 * 实测越泰老日韩的识别模型吃了降噪声反而更差（外放 +15～29 点），孟乌的 IndicConformer 吃轻度降噪声明显更准。
 *
 * 做法：DPDFNet-2（sherpa-onnx 自带的降噪）出全量降噪声 y，算每个频点的等效增益 |Y|/|X|（限 0～1），开 alpha 次方后乘回原声
 * （原声相位，arXiv 2607.11157 的“掩码指数”）。alpha 越小越轻：0.2 时孟加拉 嘈杂 −6.4、远讲 −7.5、耳语 −9.4，外放持平。
 * 段已经过 App 的 AutoGain（放大后再降噪），乌尔都同批实测和“先调音量再降噪”差不多。
 * 和电脑上的对照实现 tests/speech_e2e/denoise_front.py 的 mask_power 逐点一样（期望值 asr/mask_power_expected.json，MaskPowerTest 核对）。
 */
object NoisyDenoise {
    private var dn: OfflineSpeechDenoiser? = null
    private var dnPath = ""

    /** 加载（同一个文件只加载一次）；失败抛异常，调用方退回不降噪 */
    @Synchronized
    fun run(modelPath: String, samples: FloatArray, alpha: Float, threads: Int = 2): FloatArray {
        if (dn == null || dnPath != modelPath) {
            dn?.release()
            dn = OfflineSpeechDenoiser(
                config = OfflineSpeechDenoiserConfig(
                    model = OfflineSpeechDenoiserModelConfig(dpdfnet = OfflineSpeechDenoiserDpdfNetModelConfig(model = modelPath), numThreads = threads),
                ),
            )
            dnPath = modelPath
        }
        val out = dn!!.run(samples, AudioCapture.SAMPLE_RATE)
        val y = FloatArray(samples.size)
        System.arraycopy(out.samples, 0, y, 0, minOf(out.samples.size, y.size))   // 降噪输出比输入短几毫秒，尾巴补 0（Python run_dn 同样）
        return MaskPower.apply(samples, y, alpha)
    }

    /** 嘈杂开关关掉或换语言后放掉，省内存 */
    @Synchronized
    fun release() {
        dn?.release()
        dn = null
        dnPath = ""
    }
}

/**
 * 按短时傅里叶变换（窗长 512、每次移 128、周期汉宁窗，和 scipy.signal.stft/istft 默认做法一样：两头各补半窗零、尾部补齐、按窗平方和归一）
 * 算降噪的等效增益 |Y|/|X|（限 0～1）开 [alpha] 次方乘回原声，再合回时域；长度和 [x] 一样。
 */
object MaskPower {
    const val N_FFT = 512
    const val HOP = 128
    private val win = FloatArray(N_FFT) { (0.5 - 0.5 * cos(2 * PI * it / N_FFT)).toFloat() }
    private val winSum = win.sum()

    fun apply(x: FloatArray, y: FloatArray, alpha: Float): FloatArray {
        val n = x.size
        if (n == 0) return x
        val pad = N_FFT / 2
        var len = n + 2 * pad
        if (len < N_FFT) len = N_FFT
        len += (HOP - (len - N_FFT) % HOP) % HOP
        val frames = (len - N_FFT) / HOP + 1
        val fft = com.offlinetranslator.app.cut.Fft(N_FFT)
        val ola = DoubleArray(len)
        val norm = DoubleArray(len)
        val xr = FloatArray(N_FFT); val xi = FloatArray(N_FFT)
        val yr = FloatArray(N_FFT); val yi = FloatArray(N_FFT)
        for (f in 0 until frames) {
            val s = f * HOP - pad   // 这一帧第一个采样在原录音里的位置
            for (i in 0 until N_FFT) {
                val j = s + i
                xr[i] = if (j in 0 until n) x[j] * win[i] else 0f; xi[i] = 0f
                yr[i] = if (j in 0 until y.size && j < n) y[j] * win[i] else 0f; yi[i] = 0f
            }
            fft.run(xr, xi)
            fft.run(yr, yi)
            for (k in 0..N_FFT / 2) {
                val ax = sqrt(xr[k] * xr[k] + xi[k] * xi[k]) / winSum
                val ay = sqrt(yr[k] * yr[k] + yi[k] * yi[k]) / winSum
                val m = (ay / (ax + 1e-8f)).coerceIn(0f, 1f).toDouble().pow(alpha.toDouble()).toFloat()
                xr[k] *= m; xi[k] *= m
                if (k in 1 until N_FFT / 2) { xr[N_FFT - k] = xr[k]; xi[N_FFT - k] = -xi[k] }   // 只改单边谱，另一半按共轭补齐（实信号）
            }
            // 逆变换：ifft(z) = conj(fft(conj(z))) / N
            for (i in 0 until N_FFT) xi[i] = -xi[i]
            fft.run(xr, xi)
            for (i in 0 until N_FFT) {
                val t = xr[i] / N_FFT * win[i]
                val p = f * HOP + i
                ola[p] += t
                norm[p] += (win[i] * win[i]).toDouble()
            }
        }
        val out = FloatArray(n)
        for (j in 0 until n) {
            val p = j + pad
            out[j] = (ola[p] / (if (norm[p] > 1e-10) norm[p] else 1.0)).toFloat()
        }
        return out
    }
}
