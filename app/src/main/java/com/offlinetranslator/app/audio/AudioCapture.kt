package com.offlinetranslator.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlin.math.sqrt

/**
 * 持续收音 + 说话检测。每检测到“一句话说完”，回调一次整句音频（16kHz 单声道 float）。
 * paused=true 时丢弃麦克风数据（朗读期间用，避免把自己的声音当成新的一句）。
 */
class AudioCapture(private val vadModelPath: String) {
    companion object {
        const val SAMPLE_RATE = 16000
        private const val WINDOW = 512
    }

    @Volatile var paused = false
    private var job: Job? = null
    private var vad: Vad? = null
    private var silenceSeconds = 0.7f

    val isRunning get() = job?.isActive == true

    private fun buildVad(silence: Float): Vad {
        val cfg = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = vadModelPath,
                threshold = 0.5f,
                minSilenceDuration = silence,
                minSpeechDuration = 0.25f,
                windowSize = WINDOW,
                // 一口气说很长也不硬切，留足 25 秒
                maxSpeechDuration = 25f,
            ),
            sampleRate = SAMPLE_RATE,
            numThreads = 1,
        )
        return Vad(assetManager = null, config = cfg)
    }

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        silence: Float,
        onLevel: (Float) -> Unit,
        onSpeechStart: () -> Unit,
        onSegment: (FloatArray) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (isRunning) return
        if (vad == null || silence != silenceSeconds) {
            vad?.release()
            vad = buildVad(silence)
            silenceSeconds = silence
        }
        val v = vad!!
        v.reset()
        job = scope.launch(Dispatchers.IO) {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, WINDOW * 8),
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                onError("无法打开麦克风，请在系统设置里允许本应用使用麦克风")
                return@launch
            }
            val buf = ShortArray(WINDOW)
            val floats = FloatArray(WINDOW)
            var wasPaused = false
            var speaking = false
            try {
                record.startRecording()
                while (isActive) {
                    val n = record.read(buf, 0, WINDOW)
                    if (n == 0) continue
                    if (n < 0) {
                        onError("麦克风读取失败（$n），可能被其他应用占用")
                        break
                    }
                    if (paused) {
                        wasPaused = true
                        onLevel(0f)
                        continue
                    }
                    if (wasPaused) {
                        // 朗读结束后清掉残留，重新开始判断
                        v.reset()
                        wasPaused = false
                        speaking = false
                    }
                    var sum = 0.0
                    for (i in 0 until n) {
                        val f = buf[i] / 32768f
                        floats[i] = f
                        sum += f * f
                    }
                    onLevel(sqrt(sum / n).toFloat())
                    v.acceptWaveform(if (n == WINDOW) floats else floats.copyOf(n))
                    val detected = v.isSpeechDetected()
                    if (detected && !speaking) onSpeechStart()
                    speaking = detected
                    while (!v.empty()) {
                        val seg = v.front().samples
                        v.pop()
                        if (seg.size > SAMPLE_RATE / 4) onSegment(seg)
                    }
                }
            } finally {
                runCatching { record.stop() }
                record.release()
                // 停止收音时，把还没说完的半句也交出去，不丢话
                runCatching {
                    v.flush()
                    while (!v.empty()) {
                        val seg = v.front().samples
                        v.pop()
                        if (seg.size > SAMPLE_RATE / 2) onSegment(seg)
                    }
                }
                onLevel(0f)
            }
        }
    }

    /** 停止并等上一轮收音完全结束（包括交出最后半句），避免两轮同时使用说话检测器 */
    fun stop() {
        val j = job ?: return
        job = null
        runBlocking { j.cancelAndJoin() }
    }

    fun release() {
        stop()
        vad?.release()
        vad = null
    }
}
