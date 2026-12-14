package com.offlinetranslator.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * 持续收音 + 说话检测。每检测到“一句话说完”，回调一次整句音频（16kHz 单声道 float）。
 * paused=true 时丢弃麦克风数据（朗读期间用，避免把自己的声音当成新的一句）。
 *
 * 线程模型：start/stop/release 都不阻塞调用线程（可以在主线程调用）。
 * 每一轮收音是一个后台协程，新一轮先在后台等上一轮完全结束（包括交出最后半句）再开始，
 * 所以同一时刻只有一个收音循环在使用说话检测器（VAD）；VAD 原生对象也在后台创建和释放。
 */
class AudioCapture(private val vadModelPath: String) {
    companion object {
        const val SAMPLE_RATE = 16000
        private const val WINDOW = 512

        /**
         * 说话检测的门槛（越低越灵敏）。12-13 曾降到 0.4 想多收小声的话，结果有底噪时检测不出句中停顿
         * （Silero 要概率降到门槛 −0.15 以下才算停），录音一路到 25 秒被硬切在单词中间，真机英语里出现
         * managerger、exactlyly、tonight night 这类叠字，说完到出结果也更慢。改回 0.5；开头丢字靠 [PreRoll] 往前补。
         */
        private const val VAD_THRESHOLD = 0.5f

        /** 每段话往前补多少录音（见 [PreRoll]） */
        private const val PRE_ROLL_SAMPLES = SAMPLE_RATE

        /** 这段话本身短于它就不补（和上层丢弃太短片段的长度一致，补了就丢不掉了） */
        private const val PRE_ROLL_MIN_SEGMENT = SAMPLE_RATE * 2 / 5

        /** 把 AudioRecord.read 的错误码转成用户看得懂的话 */
        fun readErrorMessage(code: Int): String = when (code) {
            AudioRecord.ERROR_DEAD_OBJECT -> "麦克风连接中断（可能被其他应用或通话占用），请再点一次说话"
            AudioRecord.ERROR_INVALID_OPERATION -> "麦克风暂时不可用，请关闭其他正在录音的应用后再试"
            else -> "麦克风读取失败，可能被其他应用占用，请稍后再点一次说话"
        }
    }

    @Volatile var paused = false

    private val lock = Any()
    /** 当前这一轮收音（stop 后置空） */
    private var job: Job? = null
    /** 最近启动的一轮（可能已停止但还没完全结束），下一轮要先等它结束 */
    private var last: Job? = null
    private var released = false

    // 下面两个只在收音协程里访问（各轮之间串行），不需要加锁
    @Volatile private var vad: Vad? = null
    @Volatile private var silenceSeconds = 0.7f

    val isRunning get() = synchronized(lock) { job?.isActive == true }

    private fun buildVad(silence: Float): Vad {
        val cfg = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = vadModelPath,
                threshold = VAD_THRESHOLD,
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

    /** 在收音协程里调用：按需（重新）创建 VAD */
    private fun vadFor(silence: Float): Vad {
        val cur = vad
        if (cur != null && silence == silenceSeconds) return cur
        cur?.release()
        vad = null
        val v = buildVad(silence)
        vad = v
        silenceSeconds = silence
        return v
    }

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        silence: Float,
        onLevel: (Float) -> Unit,
        onSpeechStart: () -> Unit,
        onSegment: (FloatArray) -> Unit,
        onError: (String) -> Unit,
        /**
         * 说话检测从“有人在说”回到“没人说”时回调（在这段话的 onSegment 之后；太短被丢弃、没有 onSegment 时也会回调）。
         * 朗读暂停收音、停止收音时如果正处在“有人在说”，同样回调一次，保证和 onSpeechStart 成对。
         */
        onSpeechEnd: () -> Unit = {},
        /** 这一轮收音彻底结束（最后半句已经交出、麦克风已释放）时回调一次；没真正开始就被停掉也会回调 */
        onStopped: () -> Unit = {},
    ) {
        synchronized(lock) {
            if (released || job?.isActive == true) return
            val prev = last
            val j = scope.launch(Dispatchers.IO) {
                try {
                    // 上一轮可能还在交出最后半句，等它彻底结束，保证 VAD 不被两个循环同时使用
                    prev?.join()
                    if (isActive) runLoop(silence, onLevel, onSpeechStart, onSegment, onError, onSpeechEnd)
                } finally {
                    runCatching { onStopped() }
                }
            }
            job = j
            last = j
        }
    }

    @SuppressLint("MissingPermission")
    private fun CoroutineScope.runLoop(
        silence: Float,
        onLevel: (Float) -> Unit,
        onSpeechStart: () -> Unit,
        onSegment: (FloatArray) -> Unit,
        onError: (String) -> Unit,
        onSpeechEnd: () -> Unit,
    ) {
        val v = try {
            vadFor(silence).also { it.reset() }
        } catch (e: Throwable) {
            onError("说话检测模型加载失败，请到“模型管理”重新下载")
            return
        }
        val record = try {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, WINDOW * 8),
            )
        } catch (e: SecurityException) {
            onError("没有麦克风权限，请在系统设置里允许本应用使用麦克风"); return
        } catch (e: Exception) {
            onError("无法打开麦克风，请稍后再试"); return
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onError("无法打开麦克风，请在系统设置里允许本应用使用麦克风")
            return
        }
        val buf = ShortArray(WINDOW)
        val floats = FloatArray(WINDOW)
        val preRoll = PreRoll(PRE_ROLL_SAMPLES)
        var wasPaused = false
        var speaking = false
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                onError("麦克风正被其他应用占用，请关闭其他录音或通话后再试")
                return
            }
            while (isActive) {
                val n = record.read(buf, 0, WINDOW)
                if (n == 0) continue
                if (n < 0) {
                    onError(readErrorMessage(n))
                    break
                }
                if (paused) {
                    if (speaking) {
                        // 暂停时正听到一半：这半句会被丢掉，先告诉上层“没人在说了”，状态不会卡住
                        speaking = false
                        onSpeechEnd()
                    }
                    wasPaused = true
                    onLevel(0f)
                    continue
                }
                if (wasPaused) {
                    // 朗读结束后清掉残留，重新开始判断
                    v.reset()
                    preRoll.reset()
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
                preRoll.feed(floats, n)
                val detected = v.isSpeechDetected()
                if (detected && !speaking) {
                    preRoll.onSpeechStart()
                    onSpeechStart()
                }
                val ended = speaking && !detected
                speaking = detected
                while (!v.empty()) {
                    val front = v.front()
                    val seg = front.samples
                    v.pop()
                    // 往前补一小段：说话检测常常晚半拍，不补会丢开头的词
                    val full = preRoll.extend(front.start, seg, PRE_ROLL_MIN_SEGMENT)
                    if (seg.size > SAMPLE_RATE / 4) onSegment(full)
                }
                // 放在 onSegment 之后：上层先拿到这句话，再知道“说完了”
                if (ended) onSpeechEnd()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError("麦克风读取出错，请再点一次说话")
        } finally {
            runCatching { record.stop() }
            runCatching { record.release() }
            // 停止收音时，把还没说完的半句也交出去，不丢话
            runCatching {
                v.flush()
                while (!v.empty()) {
                    val front = v.front()
                    val seg = front.samples
                    v.pop()
                    val full = preRoll.extend(front.start, seg, PRE_ROLL_MIN_SEGMENT)
                    if (seg.size > SAMPLE_RATE / 2) onSegment(full)
                }
                v.reset()
            }
            if (speaking) runCatching { onSpeechEnd() }
            runCatching { onLevel(0f) }
        }
    }

    /**
     * 停止收音。不等待：收音协程在后台收尾（交出最后半句、释放麦克风）；
     * 下一次 start 会在后台先等它结束，所以不会有两轮同时使用说话检测器。
     */
    fun stop() {
        synchronized(lock) {
            val j = job ?: return
            job = null
            j.cancel()
        }
    }

    /** 释放说话检测器。不阻塞：等最后一轮收音结束后在后台释放。 */
    fun release() {
        val toWait: Job?
        synchronized(lock) {
            released = true
            job?.cancel()
            job = null
            toWait = last
            last = null
        }
        if (toWait == null) {
            releaseVad()
        } else {
            toWait.invokeOnCompletion { releaseVad() }
        }
    }

    private fun releaseVad() {
        val v = vad
        vad = null
        runCatching { v?.release() }
    }
}
