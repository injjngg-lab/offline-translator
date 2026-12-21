package com.offlinetranslator.app.audio

import com.offlinetranslator.app.i18n.tr
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.offlinetranslator.app.core.ReleaseTail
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
 * J1（D-015）：设了 [echo] 且 [cancelEcho] 为 true 时，朗读期间不再丢数据，而是用朗读声当参考消掉回声（[EchoCanceller]）后照常
 * 说话检测，朗读时有人开口也不丢话；只有系统朗读引擎（拿不到声音数据）时才回到 paused。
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

        /** 提前识别截候选音频要留多长的录音：最长一句 25 秒 + 往前补 1 秒 + 余量 */
        private const val HISTORY_SECONDS = 28

        /** 把 AudioRecord.read 的错误码转成用户看得懂的话 */
        fun readErrorMessage(code: Int): String = when (code) {
            AudioRecord.ERROR_DEAD_OBJECT -> tr("麦克风连接中断（可能被其他应用或通话占用），请再点一次说话")
            AudioRecord.ERROR_INVALID_OPERATION -> tr("麦克风暂时不可用，请关闭其他正在录音的应用后再试")
            else -> tr("麦克风读取失败，可能被其他应用占用，请稍后再点一次说话")
        }
    }

    @Volatile var paused = false
    /** App 朗读声的时间轴（[EchoReference]）；null 时不做回声消除 */
    @Volatile var echo: EchoReference? = null
    /** 朗读期间继续收音、消回声（设置“朗读时继续听”打开且朗读能拿到声音数据时为 true） */
    @Volatile var cancelEcho = false
    /** 回声消除器跟着本对象，换说话方、重新开始收音都接着用（回声路径基本不变，学好了就一直好） */
    private val canceller = EchoCanceller()
    /** 学好的回声滤波器存在这里，下次开 App 第一句朗读就能用（null 不存） */
    @Volatile var echoStore: java.io.File? = null
    private var echoLoaded = false

    private val lock = Any()
    /** 当前这一轮收音（stop 后置空） */
    private var job: Job? = null
    /** 最近启动的一轮（可能已停止但还没完全结束），下一轮要先等它结束 */
    private var last: Job? = null
    private var released = false

    // 下面两个只在收音协程里访问（各轮之间串行），不需要加锁
    @Volatile private var vad: Vad? = null
    @Volatile private var silenceSeconds = 0.7f
    /** “停顿时提前识别”用的第二个说话检测（停顿判断短一些），见 [EarlyCut] */
    @Volatile private var earlyVad: Vad? = null
    @Volatile private var earlySilenceSeconds = 0f

    /**
     * 上一次“停顿时提前切出一段”之后，说话检测有没有再听到说话（D-002H）。
     * 停止收音（按住说话松手、点一下结束）时交出的最后半句，常常 = 提前那段 + 一截安静；没再听到说话就说明
     * 多出来的只是安静，上层可以把它截到和提前那段一样长、直接用提前识别的结果（和停顿满了正式切句的结果一致）。
     */
    @Volatile var speechSinceEarly = true
        private set

    /**
     * 按住说话时打开（D-003H）：另起一个说话检测器逐窗算“是说话”的概率（不动正式那路的状态），
     * 松手后交给 [endWhenQuiet] 判断什么时候停止收音。
     */
    @Volatile var trackSpeechProb = false
    @Volatile private var probeVad: Vad? = null
    @Volatile private var tail: ReleaseTail? = null
    @Volatile private var onTailQuiet: (() -> Unit)? = null

    /**
     * 松手了：从下一窗起看说话概率，说完（连续安静够长，或等够上限）就调 [onQuiet]（上层在里面停止收音）。
     * 没在算概率（[trackSpeechProb] 关、说话检测器建不起来）时返回 false，上层按固定时长停。
     */
    fun endWhenQuiet(t: ReleaseTail, onQuiet: () -> Unit): Boolean {
        if (!trackSpeechProb || probeVad == null || !isRunning) return false
        onTailQuiet = onQuiet
        tail = t
        return true
    }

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

    /** 在收音协程里调用：按需（重新）创建提前那路的说话检测 */
    private fun earlyVadFor(silence: Float): Vad {
        val cur = earlyVad
        if (cur != null && silence == earlySilenceSeconds) return cur
        cur?.release()
        earlyVad = null
        val v = buildVad(silence)
        earlyVad = v
        earlySilenceSeconds = silence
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
        /**
         * 停顿时提前识别（R29）：> 0 且小于 [silence] 时，另用这个停顿判断切一路；它先切出一段、而正式那路还没切时，
         * 回调 [onEarlySegment]（候选音频，和正式那段若是同一句话则逐个采样相同）。0 表示不用。
         */
        earlySilence: Float = 0f,
        onEarlySegment: (FloatArray) -> Unit = {},
    ) {
        synchronized(lock) {
            if (released || job?.isActive == true) return
            val prev = last
            val j = scope.launch(Dispatchers.IO) {
                try {
                    // 上一轮可能还在交出最后半句，等它彻底结束，保证 VAD 不被两个循环同时使用
                    prev?.join()
                    if (isActive) runLoop(silence, onLevel, onSpeechStart, onSegment, onError, onSpeechEnd, earlySilence, onEarlySegment)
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
        earlySilence: Float,
        onEarlySegment: (FloatArray) -> Unit,
    ) {
        val v = try {
            vadFor(silence).also { it.reset() }
        } catch (e: Throwable) {
            onError(tr("说话检测模型加载失败，请到“模型管理”重新下载"))
            return
        }
        // 提前那路建不起来不影响正常收音，只是不提前识别
        val ev: Vad? = if (earlySilence > 0f && earlySilence < silence) {
            runCatching { earlyVadFor(earlySilence).also { it.reset() } }.getOrNull()
        } else null
        val history = if (ev != null) SampleHistory(SAMPLE_RATE * HISTORY_SECONDS) else null
        val early = EarlyCut(SAMPLE_RATE)
        speechSinceEarly = true
        tail = null
        onTailQuiet = null
        runCatching { probeVad?.reset() }
        // 按住说话：先建好算概率的那个说话检测器（第一次要加载模型，别放进逐窗循环里卡一下）
        if (trackSpeechProb && probeVad == null) probeVad = runCatching { buildVad(silence) }.getOrNull()
        val record = try {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, WINDOW * 8),
            )
        } catch (e: SecurityException) {
            onError(tr("没有麦克风权限，请在系统设置里允许本应用使用麦克风")); return
        } catch (e: Exception) {
            onError(tr("无法打开麦克风，请稍后再试")); return
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onError(tr("无法打开麦克风，请在系统设置里允许本应用使用麦克风"))
            return
        }
        if (!echoLoaded) {
            echoLoaded = true
            echoStore?.takeIf { it.exists() }?.let { f -> runCatching { canceller.loadState(f.readBytes()) } }
        }
        val buf = ShortArray(WINDOW)
        val floats = FloatArray(WINDOW)
        val ecMic = FloatArray(EchoCanceller.BLOCK)
        val ecRef = FloatArray(WINDOW)
        val preRoll = PreRoll(PRE_ROLL_SAMPLES)
        var wasPaused = false
        var speaking = false
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                onError(tr("麦克风正被其他应用占用，请关闭其他录音或通话后再试"))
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
                    ev?.reset()
                    history?.reset()
                    early.reset()
                    wasPaused = false
                    speaking = false
                }
                for (i in 0 until n) floats[i] = buf[i] / 32768f
                val ref = echo
                if (cancelEcho && ref != null && n == WINDOW && ref.active()) {
                    // 朗读期间：取同一时刻的朗读声当参考，两块 16 ms 消回声（输出比输入晚 16 ms）
                    ref.read(System.nanoTime(), ecRef)
                    var b = 0
                    while (b < WINDOW) {
                        System.arraycopy(floats, b, ecMic, 0, EchoCanceller.BLOCK)
                        val out = canceller.push(ecMic, ecRef.copyOfRange(b, b + EchoCanceller.BLOCK))
                        System.arraycopy(out, 0, floats, b, EchoCanceller.BLOCK)
                        b += EchoCanceller.BLOCK
                    }
                }
                var sum = 0.0
                for (i in 0 until n) sum += floats[i] * floats[i]
                onLevel(sqrt(sum / n).toFloat())
                val chunk = if (n == WINDOW) floats else floats.copyOf(n)
                v.acceptWaveform(chunk)
                preRoll.feed(floats, n)
                if (ev != null && history != null) {
                    ev.acceptWaveform(chunk)
                    history.feed(floats, n)
                }
                if (trackSpeechProb) {
                    val pv = probeVad
                    val t = tail
                    if (pv != null) {
                        val prob = runCatching { pv.compute(chunk) }.getOrDefault(0f)
                        if (t != null && t.feed(prob)) {
                            tail = null
                            onTailQuiet?.let { cb -> onTailQuiet = null; runCatching { cb() } }
                        }
                    }
                }
                val detected = v.isSpeechDetected()
                if (detected && !speaking) {
                    speechSinceEarly = true
                    preRoll.onSpeechStart()
                    onSpeechStart()
                }
                val ended = speaking && !detected
                speaking = detected
                while (!v.empty()) {
                    val front = v.front()
                    val seg = front.samples
                    v.pop()
                    early.onFinal(front.start.toLong(), seg.size)
                    // 往前补一小段：说话检测常常晚半拍，不补会丢开头的词
                    val full = preRoll.extend(front.start, seg, PRE_ROLL_MIN_SEGMENT)
                    if (seg.size > SAMPLE_RATE / 4) onSegment(full)
                }
                if (ev != null && history != null) {
                    while (!ev.empty()) {
                        val front = ev.front()
                        val len = front.samples.size
                        ev.pop()
                        // 正式那路已经认定说完了（停顿够长）就不用提前了；太短的正式那路也会丢掉
                        if (!detected || len <= SAMPLE_RATE / 4) continue
                        val start = front.start.toLong()
                        val end = early.onEarly(start, len)
                        // 从本句第一段提前段起截（句中停顿把一句切成了几段时，正式那路是一整段）
                        val head = early.from()
                        val from = preRoll.fromFor(head, (start + len - head).toInt(), PRE_ROLL_MIN_SEGMENT)
                        history.slice(from, end)?.let { speechSinceEarly = false; runCatching { onEarlySegment(it) } }
                    }
                }
                // 放在 onSegment 之后：上层先拿到这句话，再知道“说完了”
                if (ended) onSpeechEnd()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(tr("麦克风读取出错，请再点一次说话"))
        } finally {
            echoStore?.let { f -> canceller.saveState()?.let { b -> runCatching { f.writeBytes(b) } } }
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
        val e = earlyVad
        earlyVad = null
        runCatching { e?.release() }
        val pv = probeVad
        probeVad = null
        runCatching { pv?.release() }
    }
}
