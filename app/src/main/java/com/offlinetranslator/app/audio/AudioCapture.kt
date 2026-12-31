package com.offlinetranslator.app.audio

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.i18n.tr
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
class AudioCapture(private val newVad: () -> com.offlinetranslator.app.cut.TenVad) {
    /** 收音诊断（只读记录，见 [CaptureDiag]） */
    val diag = CaptureDiag()

    companion object {
        const val SAMPLE_RATE = 16000
        private const val WINDOW = 512

        /** 录音自动放大到这么多倍以上算很小声：说话检测放低门槛（[SpeechTracks]，按意思切段时 [com.offlinetranslator.app.cut.CutKit.threshold]） */
        const val QUIET_GAIN = 4f
        /** 交给说话检测和识别前先滤掉 120 Hz 以下（见 [LowCut]）；音量条仍按原始声音画 */
        @Volatile var LOW_CUT = true

        /** 每段话往前补多少录音（见 [PreRoll]） */
        private const val PRE_ROLL_SAMPLES = SAMPLE_RATE

        /** 这段话本身短于它就不补（和上层丢弃太短片段的长度一致，补了就丢不掉了） */
        private const val PRE_ROLL_MIN_SEGMENT = SAMPLE_RATE * 2 / 5

        /** 提前识别截候选音频要留多长的录音：最长一句 25 秒 + 往前补 1 秒 + 余量 */
        private const val HISTORY_SECONDS = 28
        /** 12 秒必切的切口：下一段多带切口前的录音，识别后文字去重（D-033L） */
        const val SEAM_OVERLAP = true
        /** 多带几秒。等于“切口每侧 1 秒”；原型量过每侧 0.5 秒是负收益（重叠里只有三四个词，四成对不上） */
        const val SEAM_OVERLAP_SECONDS = 2
        /**
         * 长段说话先切出来翻（D-007H，用户 12-22：“长对话首次翻译出现太慢”“分段尽快出给对方时间看”
         * “但也不要一句没说完就疯狂跳”“有时候是短句，这种就先出”）：这句已经连着说了这么久（秒），
         * 碰到提前那路的短停顿（约 0.5 秒）就正式切一段交出去，不再等满整段停顿判断（1 秒）或 25 秒硬切。
         * 短于它的话（面对面一两句来回）照旧等满停顿判断，不会把没说完的短句切碎；切点都落在停顿上，不会切在词中间。
         * 切出来的各段在上层并进同一个气泡（D-015 TurnWindow），后面的段带前文翻、整轮再识别精修。
         * D-008H（用户 12-22“还能不能再优化速度”）：3 → 2 秒。七种语言连说模拟（tests/speech_e2e/long_turn_cut_sweep.py，
         * 每语 40 句、句间停 0.3–0.9 秒，报告 test-records/vad/long-turn-cut-sweep-d008h.md）每句说完到交出平均
         * 中 1.18→0.87、英 1.66→1.04、越 1.94→1.21、泰 2.47→1.70、老挝 1.40→0.81、韩 2.16→1.76 秒，句中误切不变多；
         * 日语句中逗号处停顿多，2 秒误切变多（两套录音 11→14、6→15），所以日语仍 3 秒（[LONG_TURN_CUT_SECONDS_JA]）。
         */
        const val LONG_TURN_CUT_SECONDS = 2.0f
        /** 日语（说话的人可能说日语时）长段先切的门槛：句中停顿多，2 秒会切在半句上 */
        const val LONG_TURN_CUT_SECONDS_JA = 3.0f

        /** 这一轮可能说的语言里有日语就用 3 秒，否则 2 秒（自动判断说话方时按两种语言都可能） */
        fun longTurnCutSeconds(langs: Collection<Lang>): Float =
            if (Lang.JA in langs) LONG_TURN_CUT_SECONDS_JA else LONG_TURN_CUT_SECONDS
        /** 长段先切的总开关（整机测试对比用） */
        @Volatile var LONG_TURN_CUT = true
        /** 连着说太久先切开的总开关（见 [ForceCut]；整机测试对比用） */
        @Volatile var FORCE_CUT = true
        /** 长段先切的起点回补到正式那路认定的开头（D-032L；整机测试对比用） */
        @Volatile var EARLY_BACKFILL = true
        /** 没开提前识别时，长段先切用的短停顿（秒），和提前识别默认的一样 */
        const val LONG_TURN_PAUSE_SECONDS = 0.5f

        /** 边说边出草稿（R68）：每多说这么久重识别一次；太密手机一直满负荷，1 秒时云端量过原文平均只落后 2～3 秒 */
        const val DRAFT_STEP_SECONDS = 0.5f

        /**
         * 供自动化测试使用：不开麦克风，改从这里按真实速度读录音（每次一窗），说话检测、切段、提前识别、草稿整条链路照常走。
         * 用来在模拟器上证明“随着说话一直在出字”（RW14）。平时是 null。
         */
        @Volatile
        var testFeed: ((ShortArray, Int) -> Int)? = null

        /** 测试用（M2）：非 null 时当作系统把我们的录音静音了 / 放开了（真机由 AudioRecordingCallback 报） */
        @Volatile
        var testSilenced: Boolean? = null

        /** 麦克风断了（被来电、别的软件抢走）后，每隔多久试着重新打开一次 */
        const val MIC_RETRY_MS = 1000L
        /** 最多试多久；超过就停下来提示用户再点一次（一直占着的情况，比如一直在打电话） */
        const val MIC_RETRY_MAX_MS = 30 * 60_000L
        private const val DRAFT_STEP_SAMPLES = SAMPLE_RATE / 2
        /** 草稿间隔（采样数）：固定 0.5 秒 */
        // 发热时不再放慢草稿（用户 12-28 同意：提前防热改成“草稿只用小模型、不放慢刷新”，见 ThermalGuard.warm）
        private fun draftStep(): Int = DRAFT_STEP_SAMPLES
        private const val DRAFT_PRE_SAMPLES = SAMPLE_RATE * 3 / 4

        /** 把 AudioRecord.read 的错误码转成用户看得懂的话 */
        fun readErrorMessage(code: Int): String = when (code) {
            AudioRecord.ERROR_DEAD_OBJECT -> tr("麦克风连接中断（可能被其他应用或通话占用），请再点一次说话")
            AudioRecord.ERROR_INVALID_OPERATION -> tr("麦克风暂时不可用，请关闭其他正在录音的应用后再试")
            else -> tr("麦克风读取失败，可能被其他应用占用，请稍后再点一次说话")
        }
    }

    @Volatile var paused = false
    /** 排查清单第十节 M2：用来看系统有没有把我们的录音静音（来电、别的软件在前台录音）；由上层在创建时给 */
    @Volatile var audioManager: android.media.AudioManager? = null
    /** 耳机同传（D-001J）：下一次打开麦克风时指定这个输入设备；null = 系统默认 */
    @Volatile var preferredMic: android.media.AudioDeviceInfo? = null
    /** App 朗读声的时间轴（[EchoReference]）；null 时不做回声消除 */
    @Volatile var echo: EchoReference? = null
    /** 朗读期间继续收音、消回声（设置“朗读时继续听”打开且朗读能拿到声音数据时为 true） */
    @Volatile var cancelEcho = false
    /** 回声消除器跟着本对象，换说话方、重新开始收音都接着用（回声路径基本不变，学好了就一直好） */
    private val canceller = EchoCanceller()
    /** 录音太小声时自动放大（见 [AutoGain]）；跟着本对象，换说话方、重新开始收音接着用 */
    private val autoGain = AutoGain(keepHead = true)
    private val drafts = com.offlinetranslator.app.cut.DraftPace()

    /** 刚交出去的草稿认出字没有：没人说话的背景声少认几次（[com.offlinetranslator.app.cut.DraftPace]） */
    fun draftHeard(any: Boolean) = drafts.heard(any)

    private val lowCut = LowCut()
    /** 现在录音放大了几倍（1 = 没放大），诊断记录用 */
    val inputGain: Float get() = autoGain.gain
    /** 记着的放大倍数（停顿里不掉）：顶到 [AutoGain.MAX] 说明录音非常小声 */
    val inputBoost: Float get() = autoGain.boost
    /** 学好的回声滤波器存在这里，下次开 App 第一句朗读就能用（null 不存） */
    @Volatile var echoStore: java.io.File? = null
    private var echoLoaded = false

    private val lock = Any()
    /** 当前这一轮收音（stop 后置空） */
    private var job: Job? = null
    /** 最近启动的一轮（可能已停止但还没完全结束），下一轮要先等它结束 */
    private var last: Job? = null
    private var released = false

    /** 说话检测（权重在安装包里，读一次留着；只在收音协程里访问，各轮之间串行） */
    private var vad: com.offlinetranslator.app.cut.TenVad? = null

    /**
     * 上一次“停顿时提前切出一段”之后，说话检测有没有再听到说话（D-002H）。
     * 停止收音（按住说话松手、点一下结束）时交出的最后半句，常常 = 提前那段 + 一截安静；没再听到说话就说明
     * 多出来的只是安静，上层可以把它截到和提前那段一样长、直接用提前识别的结果（和停顿满了正式切句的结果一致）。
     */
    @Volatile var speechSinceEarly = true
        private set

    /** 按住说话开始的这一轮：第一段话从录音开头补起（[PreRoll.fromStart]，防按下后开头漏录）。开始收音前设 */
    @Volatile var holdStart = false

    /** 刚交出的这一段是停了多久（秒）切出来的：长段先切用短停顿，说完用正式停顿（耗时行显示）。在 onSegment 之前设好 */
    @Volatile var segmentPause = 0f
    /**
     * 刚交出（或提前交出）的这段录音开头有多少采样是上一段已经交过的（D-033L 切口重叠）：12 秒必切的切口两边的词常常丢或认错，
     * 紧接着必切点的下一段多带切口前 [SEAM_OVERLAP_SECONDS] 秒，识别后在文字上把重复的词去掉（[com.offlinetranslator.app.core.SeamMerge]）。
     * 0 = 没有重叠。回调 onSegment / onEarlySegment 时读。
     */
    @Volatile var segmentOverlap = 0
        private set
    /**
     * 交出这一段时，放大前、人声频段（300–3400 Hz）里“说话那么响”比“底噪”高多少 dB（最近 8 秒，见 [AutoGain.snrDb]）；还量不出时是 NaN。
     * 放大后的录音停顿处没放大，拿它估信噪比会虚高 20 dB（真机 4e3b1e7 因此把 11 段送给了不抗噪的小模型），选模型、提示都该看这个。
     */
    val segmentSnrRaw: Float get() = autoGain.snrDb

    /** 刚交出的这段是按意思切的（D-001D）：两侧多带的声音、为什么切；不是就是 null。回调 onSegment 时读 */
    @Volatile var smartPiece: SmartPiece? = null
        private set

    /** 正在停止收音、交出最后半句（不是停顿切出来的）：上层据此在耗时行里写“按键结束”而不是“停顿判断” */
    @Volatile var flushing = false
        private set

    val isRunning get() = synchronized(lock) { job?.isActive == true }

    @SuppressLint("MissingPermission")
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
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
        /** 长段先切的门槛（秒），按说话语言取 [longTurnCutSeconds] */
        longCutSeconds: Float = LONG_TURN_CUT_SECONDS,
        /**
         * 边说边出草稿（R68）：正在说、还没切出来的这段话，每多说 [DRAFT_STEP_SECONDS] 秒把目前为止的录音交一次。
         * 停顿满提前识别的时间后不再交（那时提前识别接手）。null = 不用。
         */
        onDraft: ((FloatArray) -> Unit)? = null,
        /**
         * 按意思切段（D-001D）：给了就用它代替停顿判断（[silence]、[earlySilence]、[longCutSeconds] 不起作用），
         * 切段要的快识别由 [hear] 做（在切段自己的线程里调）。每段照样走 [onSegment]，两侧多带的声音在 [smartPiece] 里。
         */
        smart: (() -> com.offlinetranslator.app.cut.CutKit?)? = null,
        /** 不知道是谁在说、两种语言轮流来时（连续对话）：边听边认语种的那套，见 [TwoWay]；[smart] 只是先当成哪种 */
        two: (() -> TwoWay?)? = null,
        hear: (FloatArray, enough: Int, alive: () -> Boolean) -> RawHeard? = { _, _, _ -> null },
        /**
         * M2：麦克风暂时听不到（系统静音了我们的录音，或麦克风连接断了正在重开）时回调 true，恢复后回调 false。
         * 期间收音不停、不报错，放开后自动接着听；断开超过 [MIC_RETRY_MAX_MS] 才走 onError。
         */
        onInterrupted: (Boolean) -> Unit = {},
        /** 停顿处只听声音判断说完没有（见 [SmartLine]）；null = 看文字 */
        turn: ((FloatArray) -> Float?)? = null,
    ) {
        synchronized(lock) {
            if (released || job?.isActive == true) return
            val prev = last
            // ATOMIC + 不可取消地等上一轮：这一轮刚排上就被停掉时也要等上一轮收完尾再结束，否则再下一轮只等到“已结束”的这一轮，
            // 就和还在交最后半句的上上轮同时用说话检测（两指同时按两个按钮：丢最后半句，停顿设置不同时还会原生闪退）；
            // 而且没来得及开始就被停掉时 onStopped 也照样回调（审查 A1）
            val j = scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
                try {
                    withContext(NonCancellable) { prev?.join() }
                    if (isActive) runLoop(silence, onLevel, onSpeechStart, onSegment, onError, onSpeechEnd, earlySilence, onEarlySegment, longCutSeconds, onDraft, smart, hear, turn, two, onInterrupted)
                } finally {
                    runCatching { onStopped() }
                }
            }
            job = j
            last = j
        }
    }

    @SuppressLint("MissingPermission")
    private fun newRecord(): AudioRecord {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            // 缓冲 1 秒：先开麦克风再准备说话检测（防按下后开头漏录，用户 12-22），准备期间的录音留在缓冲里不丢
            maxOf(minBuf, SAMPLE_RATE * 2),
        )
    }

    /**
     * M2：麦克风断了（读出错，多半是来电或别的软件把麦克风抢走）后每 [MIC_RETRY_MS] 重开一次，直到能录或超过 [MIC_RETRY_MAX_MS]。
     * 返回新的录音对象；测试喂录音时返回 [old]（null）表示接着读；放弃或收音被停掉返回 [GIVE_UP]。
     */
    private fun CoroutineScope.reopen(old: AudioRecord?, feed: ((ShortArray, Int) -> Int)?): Any? {
        runCatching { old?.stop() }
        runCatching { old?.release() }
        val until = System.currentTimeMillis() + MIC_RETRY_MAX_MS
        while (isActive && System.currentTimeMillis() < until) {
            try { Thread.sleep(MIC_RETRY_MS) } catch (e: InterruptedException) { return GIVE_UP }
            if (!isActive) break
            if (feed != null) return null
            val r = runCatching { newRecord() }.getOrNull() ?: continue
            if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); continue }
            preferredMic?.let { dev -> runCatching { r.preferredDevice = dev } }
            runCatching { r.startRecording() }
            if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) return r
            runCatching { r.stop() }
            r.release()
        }
        return GIVE_UP
    }

    private object GIVE_UP

    /** 系统现在是不是把我们这路录音静音了（安卓 10 起：来电、别的软件在前台录音时后台这一方收到的是静音） */
    private fun silencedNow(r: AudioRecord?): Boolean {
        testSilenced?.let { return it }
        if (r == null || android.os.Build.VERSION.SDK_INT < 29) return false
        val am = audioManager ?: return false
        val sid = r.audioSessionId
        return runCatching { am.activeRecordingConfigurations.any { it.clientAudioSessionId == sid && it.isClientSilenced } }.getOrDefault(false)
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
        longCutSeconds: Float,
        onDraft: ((FloatArray) -> Unit)?,
        smartKit: (() -> com.offlinetranslator.app.cut.CutKit?)?,
        hear: (FloatArray, enough: Int, alive: () -> Boolean) -> RawHeard?,
        turn: ((FloatArray) -> Float?)?,
        twoWay: (() -> TwoWay?)?,
        onInterrupted: (Boolean) -> Unit,
    ) {
        val feed = testFeed
        val record: AudioRecord? = if (feed != null) null else try {
            newRecord()
        } catch (e: SecurityException) {
            onError(tr("没有麦克风权限，请在系统设置里允许本应用使用麦克风")); return
        } catch (e: Exception) {
            onError(tr("无法打开麦克风，请稍后再试")); return
        }
        // 耳机同传（D-001J）：指定用哪个麦克风（默认手机自带的，连着蓝牙耳机也不切到耳机麦克风）
        preferredMic?.let { dev -> if (record != null && record.state == AudioRecord.STATE_INITIALIZED) runCatching { record.preferredDevice = dev } }
        if (record != null && record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onError(tr("无法打开麦克风，请在系统设置里允许本应用使用麦克风"))
            return
        }
        // 先让麦克风开始录（打开要几十到几百毫秒），再准备说话检测；按住说话按下就开口时开头不丢
        runCatching { record?.startRecording() }
        // 按意思切段（D-001D）：模型在安装包里，第一次用要读一下，录音在缓冲里等着；读不出来就照旧按停顿切
        val two = twoWay?.let { runCatching { it() }.getOrNull() }
        val smart = if (twoWay != null && two == null) null else smartKit?.let { runCatching { it() }.getOrNull() }
        // 最近交出去的一段到哪个采样为止（换路时用：新那一路正说到一半的段，前面已经交过的部分不重复交）
        var lastEnd = -1L
        // 提前那路建不起来不影响正常收音，只是不提前识别
        // 长段先切（D-007H）也用这一路：没开提前识别时按 [LONG_TURN_PAUSE_SECONDS] 建它，只用来切长段
        val earlyEnabled = earlySilence > 0f && earlySilence < silence
        val cutSilence = if (earlyEnabled) earlySilence else if (LONG_TURN_CUT && silence > LONG_TURN_PAUSE_SECONDS) LONG_TURN_PAUSE_SECONDS else 0f
        val preRoll = PreRoll(PRE_ROLL_SAMPLES).also { it.fromStart = holdStart }
        // 草稿、提前识别从这里截录音（按意思切段时不用）
        val history = if (smart == null && (cutSilence > 0f || onDraft != null)) SampleHistory(SAMPLE_RATE * HISTORY_SECONDS) else null
        // 没放大过的录音：说话本来就够响的段换回原声送识别（D-018D）
        val raw = SampleHistory(SAMPLE_RATE * HISTORY_SECONDS)
        fun back(from: Long, y: FloatArray): FloatArray {
            val r = raw.slice(from, from + y.size) ?: return y
            return ClipGain.scaled(r, ClipGain.loud(r) ?: return y)
        }
        // 每次开始收音从头量音量（D-029L：原来停了再开还沿用上一次的，换了环境头几秒倍数不对）
        autoGain.reset()
        // 交出一段前把开头那几秒补到和后面一样响，留着录音的几处一起换（D-005D 的按停顿切这条路）
        val level = { autoGain.head()?.also { preRoll.rewriteHead(it); history?.rewriteHead(it) } }
        // 按停顿切用的两路（说完的停顿、提前那路的短停顿），一份说话检测
        val tracks = if (smart != null) null else try {
            val m = vad ?: newVad().also { vad = it }
            SpeechTracks(m, silence, cutSilence, level, drafts).also { it.reset() }
        } catch (e: Throwable) {
            runCatching { record?.stop() }
            record?.release()
            onError(tr("说话检测模型加载失败，请重新安装本应用"))
            return
        }
        val v = tracks?.main
        val ev = tracks?.early
        val early = EarlyCut(SAMPLE_RATE)
        // 连着说太久还没等到停顿时先切开（D-027L，见 [ForceCut]）
        val force = if (history != null) ForceCut(SAMPLE_RATE, WINDOW) else null
        // 长段已经先切出去的部分到哪个采样为止（之后正式那路切出的整段要去掉这部分，免得重复）；-1 = 没有
        var cutUntil = -1L
        // 上一刀是 12 秒必切时它切在哪（紧接着从这里开始的下一段要多带切口前的录音）；不是必切就是 -1
        var hardEnd = -1L
        // 从 [from] 开始的一段实际从哪开始取：紧接着必切点就往回 SEAM_OVERLAP_SECONDS 秒（历史里还有才行）
        fun seamFrom(from: Long): Long {
            val h = history ?: return from
            if (!SEAM_OVERLAP || from != hardEnd) return from
            val back = maxOf(from - SAMPLE_RATE * SEAM_OVERLAP_SECONDS, h.fed - SAMPLE_RATE * HISTORY_SECONDS, 0L)
            return minOf(back, from)
        }
        // 草稿（R68）：没切出来的这段话从哪个采样开始、离上次交草稿又录了多少
        var draftFrom = 0L
        /** 这段话最早能从哪交起：认定开口时往前 1.25 秒（和正式那路往前补到的位置一样），按住说话这一轮第一段从录音开头起；不越过已交出的 */
        var openFrom = 0L
        var sinceDraft = 0
        speechSinceEarly = true
        flushing = false
        lowCut.reset()
        if (!echoLoaded) {
            echoLoaded = true
            echoStore?.takeIf { it.exists() }?.let { f -> runCatching { canceller.loadState(f.readBytes()) } }
        }
        val buf = ShortArray(WINDOW)
        val floats = FloatArray(WINDOW)
        val ecMic = FloatArray(EchoCanceller.BLOCK)
        val ecRef = FloatArray(WINDOW)
        var wasPaused = false
        var speaking = false
        smartPiece = null
        val line = smart?.let { kit ->
            SmartLine(kit, hear,
                onOpen = { speaking = true; speechSinceEarly = true; onSpeechStart() },
                onPiece = { p ->
                    segmentPause = p.waited
                    segmentOverlap = 0
                    smartPiece = p
                    diag.smart(p.why, p.samples.size, p.behind, p.keepOpen)
                    onSegment(p.samples)
                },
                onClosed = { speaking = false; onSpeechEnd() },
                onDraft = onDraft?.let { cb -> { x -> diag.draft(true); runCatching { cb(x) } } },
                fromStart = holdStart, turn = turn, two = two, head = autoGain::head, raw = raw, drafts = drafts)
        }
        var rec: AudioRecord? = record
        // M2：麦克风暂时听不到（被静音或断开重连中）
        var interrupted = false
        var silenceCheckAt = 0L
        fun setInterrupted(v: Boolean) {
            if (v == interrupted) return
            interrupted = v
            runCatching { com.offlinetranslator.app.diag.DiagJournal.record("mic", mapOf("interrupted" to v)) }
            runCatching { onInterrupted(v) }
        }
        try {
            if (record != null && record.recordingState != AudioRecord.RECORDSTATE_RECORDING) record.startRecording()
            if (record != null && record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                onError(tr("麦克风正被其他应用占用，请关闭其他录音或通话后再试"))
                return
            }
            diag.begin()
            diag.env(record)
            // 耗电记账（D-005S）：两次读录音之间处理这一窗花的时间（说话检测、放大、切段、草稿调度都在里面）
            var loopW = 0L
            var loopC = 0L
            while (isActive) {
                if (loopW != 0L) com.offlinetranslator.app.core.PowerStats.add("收音循环（每窗处理）", System.nanoTime() - loopW, com.offlinetranslator.app.core.PowerStats.cpuNow() - loopC, 0)
                val n = rec?.read(buf, 0, WINDOW) ?: feed!!(buf, WINDOW)
                loopW = System.nanoTime()
                loopC = com.offlinetranslator.app.core.PowerStats.cpuNow()
                if (n == 0) continue
                if (n < 0) {
                    // M2：麦克风断了（来电、别的软件抢走）：不报错停下，提示“暂时听不到”，每秒重开一次，能录了自动接着听
                    if (speaking) { speaking = false; onSpeechEnd() }
                    onLevel(0f)
                    setInterrupted(true)
                    val again = reopen(rec, feed)
                    if (again === GIVE_UP) {
                        rec = null
                        if (isActive) onError(readErrorMessage(n))
                        break
                    }
                    rec = again as AudioRecord?
                    setInterrupted(false)
                    wasPaused = true
                    continue
                }
                // M2：系统把我们的录音静音了（来电、别的软件在前台录音）：读到的全是静音，按暂停处理并告诉上层，放开后自动接着听
                val now = System.currentTimeMillis()
                if (now >= silenceCheckAt) {
                    silenceCheckAt = now + 500
                    setInterrupted(silencedNow(rec))
                }
                if (paused || interrupted) {
                    diag.paused(buf, n)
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
                    tracks?.reset()
                    lastEnd = -1L
                    preRoll.reset()
                    line?.reset()
                    autoGain.dropHead()
                    history?.reset()
                    raw.reset()
                    force?.reset()
                    early.reset()
                    diag.rebase()
                    cutUntil = -1L
                    hardEnd = -1L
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
                // 太小声的录音先放大（音量条仍按原始音量画）：说话检测、往前补的录音、草稿、交出去识别的段都用放大后的
                // 放大前（也在去低频之前）的音量和原始录音
                diag.raw(floats, n)
                if (LOW_CUT) lowCut.push(floats, n)
                raw.feed(floats, n)
                autoGain.push(floats, n)
                diag.amp(floats, n)
                // 满 1 秒：放大一步到位，头 1 秒补听一遍（D-017D）
                val again = autoGain.settle()
                if (line != null) {
                    if (again == null || !line.restart(again, autoGain.boost >= QUIET_GAIN, autoGain.need >= AutoGain.FAINT_NEED, autoGain.capped)) {
                        line.push(floats, n, autoGain.boost >= QUIET_GAIN, autoGain.need >= AutoGain.FAINT_NEED, autoGain.capped)
                    }
                    diag.window(n, autoGain.gain, line.detected, null)
                    continue
                }
                if (again != null && lastEnd < 0L && cutUntil < 0L) tracks!!.restart(again, autoGain.boost >= QUIET_GAIN, autoGain.capped)
                else tracks!!.push(floats, n, autoGain.boost >= QUIET_GAIN, autoGain.capped)
                preRoll.feed(floats, n)
                history?.feed(floats, n)
                if (again != null) { preRoll.rewriteHead(again); history?.rewriteHead(again) }
                force?.feed(floats, n)
                val detected = v!!.speaking
                diag.window(n, autoGain.gain, detected, ev?.speaking)
                if (detected && !speaking) {
                    speechSinceEarly = true
                    preRoll.onSpeechStart()
                    onSpeechStart()
                    // 说话检测要听到 0.25 秒才确认开始，再往前补一点，开头的字才在草稿里
                    draftFrom = ((history?.fed ?: 0L) - DRAFT_PRE_SAMPLES).coerceAtLeast(0L)
                    openFrom = maxOf((history?.fed ?: 0L) - (if (holdStart && lastEnd < 0L) PRE_ROLL_SAMPLES * 2 else PRE_ROLL_SAMPLES + SAMPLE_RATE / 4), lastEnd, 0L)
                    // 第一拍提前到确认开口后 0.25 秒（这时已有约 1 秒录音）：头几个字早半拍上屏（D-022L）
                    sinceDraft = DRAFT_STEP_SAMPLES / 2
                }
                val ended = speaking && !detected
                speaking = detected
                while (true) {
                    val front = v.next() ?: break
                    val seg = front.samples
                    early.onFinal(front.start, seg.size)
                    segmentPause = silence
                    // 已经交出去的声音不再交第二遍（D-030L）：不管是哪一路交的，都以“已交出到哪”为准
                    val rest = afterCut(front.start, seg, maxOf(cutUntil, lastEnd))
                    if (rest !== seg) {
                        // 前半已经按长段先切出去了：只交剩下的（不再往前补，前面那段已经交过）
                        // 剩下的只有旁边很轻的人声就不交（D-011D）
                        if (rest != null && rest.size > SAMPLE_RATE / 4 && (autoGain.capped || !BesideTail.only(seg, rest.size))) {
                            val at = front.start + seg.size - rest.size
                            val head = seamFrom(at).takeIf { it < at }?.let { history?.slice(it, at) }
                            segmentOverlap = head?.size ?: 0
                            diag.cut("rest", at, rest.size); onSegment(back(at - (head?.size ?: 0), if (head != null) head + rest else rest))
                        }
                    } else {
                        // 往前补一小段：说话检测常常晚半拍，不补会丢开头的词
                        val full = preRoll.extend(front.start, seg, PRE_ROLL_MIN_SEGMENT)
                        segmentOverlap = 0
                        if (seg.size > SAMPLE_RATE / 4) { diag.cut(if (detected) "hard" else "pause", front.start + seg.size - full.size, full.size); onSegment(back(front.start + seg.size - full.size, full)) }
                    }
                    if (!detected) cutUntil = -1L
                    draftFrom = front.start + seg.size
                    lastEnd = draftFrom
                    hardEnd = -1L
                    preRoll.deliveredTo(lastEnd)
                    sinceDraft = 0
                }
                if (ev != null && history != null) {
                    while (true) {
                        val front = ev.next() ?: break
                        val len = front.samples.size
                        // 正式那路已经认定说完了（停顿够长）就不用提前了；太短的正式那路也会丢掉
                        if (!detected || len <= SAMPLE_RATE / 4) continue
                        val start = front.start
                        val end = early.onEarly(start, len)
                        // 从本句第一段提前段起截（句中停顿把一句切成了几段时，正式那路是一整段）
                        val head = early.from()
                        val from0 = preRoll.fromFor(head, (start + len - head).toInt(), PRE_ROLL_MIN_SEGMENT)
                        // 起点不许早于“已交出到哪”（D-030L，真机 4e3b1e7：正式那路交完把 cutUntil 清掉后，这一路把 12 秒必切
                        // 已经交过的 25 秒整段又交了一遍，10 次共 125 秒重复识别、重复上屏）
                        // 起点也不晚于正式那路认定的这段话的开头（D-032L）：小声时正式那路用低门槛、这一路当时还是 0.5，它认定的开口更晚（D-020D 起小声时同一门槛），
                        // 直接从它的起点交会把两者之间的话跳过去（真机 4e3b1e7 后半场至少 22 处共 35 秒就是这么丢的）
                        val from = maxOf(cutUntil, if (EARLY_BACKFILL) minOf(from0, draftFrom) else from0, lastEnd)
                        if (end - from <= SAMPLE_RATE / 4) continue
                        if (LONG_TURN_CUT && end - from >= (SAMPLE_RATE * longCutSeconds).toLong()) {
                            // 长段：这一停就正式交出一段（D-007H），正式那路之后切出的整段会去掉这部分
                            history.slice(seamFrom(from), end)?.let { speechSinceEarly = true; cutUntil = end; lastEnd = end; hardEnd = -1L; preRoll.deliveredTo(end); segmentPause = cutSilence; segmentOverlap = (from - seamFrom(from)).toInt(); diag.cut("long", from, it.size); runCatching { onSegment(back(end - it.size, it)) } }
                            draftFrom = end
                            sinceDraft = 0
                            early.reset()
                        } else if (earlyEnabled) {
                            history.slice(seamFrom(from), end)?.let { speechSinceEarly = false; segmentOverlap = (from - seamFrom(from)).toInt(); runCatching { onEarlySegment(back(end - it.size, it)) } }
                        }
                    }
                }
                if (force != null && history != null && detected && FORCE_CUT) {
                    // 这段话连着说了 12 秒还没切出来：在最近声音最轻的地方正式交出一段，正式那路之后切出的整段会去掉这部分
                    // 这句话的第一刀就是必切时也带上开头补录（审查 A2：以前只回到认定开口前 0.75 秒，说话检测晚认定时开头的话就丢了，
                    // 按住说话“从录音开头补起”在这条路上也落空）。交过一段之后 cutUntil / lastEnd 都不早于 openFrom，和原来一样
                    val from = maxOf(cutUntil, minOf(draftFrom, openFrom), lastEnd)
                    val end = force.cutAt(from, history.fed)
                    if (end > from) {
                        level()
                        val from1 = seamFrom(from)
                        history.slice(from1, end)?.let {
                            speechSinceEarly = true; cutUntil = end; lastEnd = end; hardEnd = end; preRoll.deliveredTo(end); segmentPause = 0f
                            segmentOverlap = (from - from1).toInt()
                            draftFrom = end
                            // 提速（D-033L）：切点常常在一两秒之前，切点之后已经有半秒以上的话了就马上出下一小段的草稿，不再等满 0.5 秒
                            sinceDraft = if (history.fed - end >= draftStep()) draftStep() else 0
                            early.reset()
                            diag.cut("force", from, it.size)
                            runCatching { onSegment(back(from1, it)) }
                        }
                    }
                }
                // 小声时不看提前那路（它说完了判得早，句中轻的地方会以为停了，真机上约三成草稿节拍因此没打，D-032L）
                if (onDraft != null && history != null && detected && (ev == null || autoGain.boost >= QUIET_GAIN || ev.speaking)) {
                    sinceDraft += n
                    if (drafts.due(sinceDraft)) {
                        sinceDraft = 0
                        drafts.sent()
                        history.slice(draftFrom, history.fed)?.let { diag.draft(true); runCatching { onDraft(it) } }
                    }
                } else if (onDraft != null && detected) diag.draft(false)
                // 放在 onSegment 之后：上层先拿到这句话，再知道“说完了”
                if (ended) onSpeechEnd()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onError(tr("麦克风读取出错，请再点一次说话"))
        } finally {
            echoStore?.let { f -> canceller.saveState()?.let { b -> runCatching { f.writeBytes(b) } } }
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
            if (interrupted) runCatching { onInterrupted(false) }
            // 停止收音时，把还没说完的半句也交出去，不丢话
            flushing = true
            // 不到 1 秒就停下（按一下说“好的”）：这时才量得出该放大多少，从头补听一遍（D-017D）
            val short = autoGain.settle(last = true)
            if (line != null) runCatching {
                if (short != null) line.restart(short, autoGain.boost >= QUIET_GAIN, autoGain.need >= AutoGain.FAINT_NEED, autoGain.capped)
                line.finish()
            } else if (tracks != null) runCatching {
                if (short != null && lastEnd < 0L && cutUntil < 0L) {
                    tracks.restart(short, autoGain.boost >= QUIET_GAIN, autoGain.capped)
                    preRoll.rewriteHead(short)
                    history?.rewriteHead(short)
                    if (tracks.main.speaking && !speaking) {
                        speaking = true
                        preRoll.onSpeechStart()
                        onSpeechStart()
                    }
                }
                tracks.finish()
                while (true) {
                    val front = tracks.main.next() ?: break
                    val seg = front.samples
                    val rest = afterCut(front.start, seg, maxOf(cutUntil, lastEnd))
                    val full = if (rest !== seg) rest?.takeUnless { !autoGain.capped && BesideTail.only(seg, it.size) } else preRoll.extend(front.start, seg, PRE_ROLL_MIN_SEGMENT)
                    // 和平时切段一样只丢 0.25 秒以下的：按住说话松手立即停（D-004H），最后一句短话（“好的”“Yes”）不能丢
                    if (full != null && (if (rest !== seg) full.size else seg.size) > SAMPLE_RATE / 4) {
                        val at = front.start + seg.size - full.size
                        val head = if (rest !== seg) seamFrom(at).takeIf { it < at }?.let { history?.slice(it, at) } else null
                        segmentOverlap = head?.size ?: 0
                        diag.cut("stop", at, full.size)
                        onSegment(back(at - (head?.size ?: 0), if (head != null) head + full else full))
                    }
                }
                tracks.reset()
            }
            diag.end()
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

    /** 等已经停掉的收音收完尾（最后半句交出、麦克风释放、诊断记录写完关麦那行） */
    suspend fun awaitStopped() { synchronized(lock) { last }?.join() }

    /** 释放说话检测器。不阻塞：等最后一轮收音结束后在后台释放。 */
    fun release() {
        synchronized(lock) {
            released = true
            job?.cancel()
            job = null
            last = null
        }
    }
}
