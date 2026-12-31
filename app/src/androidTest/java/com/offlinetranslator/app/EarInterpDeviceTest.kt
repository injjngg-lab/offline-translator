package com.offlinetranslator.app

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 耳机同传（R89，D-001J，用户 12-24：“戴着耳机对方一边说，耳朵里一边听译好的中文”“旧的跳过不行”“屏幕上可以稍微牺牲一点点时间，但完整准确”）：
 * 旁听模式 + 当作戴着耳机（模拟器没有耳机），对方英语连着说约 1 分钟，录音按真实速度从“麦克风”进来。
 * 看三件事：① 对方还在说就开始念（不等整段说完）；② 念出去的文字覆盖最后屏幕上的全部译文（不跳过）；
 * ③ 每一小段从屏幕上出现到交去念隔了多久、说完后多久念完最后一段（只记录，云端机器快慢不稳）；
 * ④ 点结束：马上停声、排队清空，最后半句处理完也不再念（用户 12-24 真机：“点击结束还在继续念”）。
 */
@RunWith(AndroidJUnit4::class)
class EarInterpDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun wav(name: String) = File(File(app.filesDir, "ci"), "testdata/$name.wav")
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "EAR $msg")

    /** 上一次 [longSpeech] 里那句话说了几遍 */
    private var reps = 0

    private fun longSpeech(one: FloatArray, seconds: Int): ShortArray {
        val out = ArrayList<Short>(16000 * (seconds + 10))
        repeat(8000) { out.add(0) }
        var k = 0
        while (out.size < 16000 * seconds) {
            for (v in one) out.add((v * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            k++
            repeat(if (k % 3 == 0) 11200 else 3200) { out.add(0) }
        }
        reps = k
        return out.toShortArray()
    }

    /** 只留字母数字（中文按字），比覆盖率时不管标点空格 */
    private fun core(s: String) = s.filter { it.isLetterOrDigit() }

    /** 最长公共子序列长度（念出的文字按顺序覆盖了最终译文多少字） */
    private fun lcs(a: String, b: String): Int {
        val prev = IntArray(b.length + 1)
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            for (j in 1..b.length) cur[j] = if (a[i - 1] == b[j - 1]) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[b.length]
    }

    @Test
    fun englishLongSpeechIsReadWhileTalkingAndCompletely() {
        val f = wav("en")
        assumeTrue("没有测试录音", f.exists())
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.manualStop = false
        s.autoDetect = false
        s.speakEnabled = false
        // 用户手机上“区分说话人”默认开着（D-044L 12-31：原来这里关着测，没走到真机那条并句路）
        s.listenDiarize = true
        s.earInterp = true
        val c = app.controller
        c.earRoute.forceHeadphones = true
        c.clear()
        log("区分说话人=${c.hasSpeakerModel()}")
        val one = OnDeviceTest.readWav16k(f)
        val pcm = longSpeech(one, 60)
        var pos = 0
        var t0 = 0L
        // 对方说完以后录音里是静音，麦克风一直开着（点结束会停声，要量念全没有就不能点）
        val feed: (ShortArray, Int) -> Int = { buf, n ->
            if (t0 == 0L) t0 = System.nanoTime()
            for (i in 0 until n) buf[i] = if (pos + i < pcm.size) pcm[pos + i] else 0
            pos += n
            val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            n
        }
        // 屏幕上对方消息的正式译文（不含草稿）随时间的样子
        val screens = ArrayList<Pair<Double, String>>()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(1500)
                sc.onActivity { c.setListenMode(true) }
                Thread.sleep(300)
                // 热身：识别、翻译模型各跑一遍
                c.submitAudio(Side.PARTNER, one)
                val warm = System.currentTimeMillis() + 120_000
                while (System.currentTimeMillis() < warm && c.state.value.messages.none { it.status == MsgStatus.DONE }) Thread.sleep(100)
                Thread.sleep(2000)
                // 单说一遍的译文字数：测试录音同一句反复说，准确版会把重复的合掉，屏幕最终译文偏短；另按“遍数 × 单句译文”再算一个比
                val oneTr = core(c.state.value.messages.filter { it.status == MsgStatus.DONE }.joinToString("") { it.translation }).length
                sc.onActivity { c.clear() }
                Thread.sleep(500)
                c.earLog.clear()
                AudioCapture.testFeed = feed
                sc.onActivity { c.toggle(Side.PARTNER) }
                Thread.sleep(300)
                assertTrue("戴着耳机、开关开着，耳机同传应当生效", c.state.value.earInterp)
                var firstDraft = -1.0
                fun look() {
                    if (t0 == 0L) return
                    val st0 = c.state.value
                    if (firstDraft < 0 && (st0.messages.any { it.side == Side.PARTNER && core(it.tailTranslation).isNotEmpty() } ||
                            st0.preview?.let { it.side == Side.PARTNER && core(it.translation).isNotEmpty() } == true))
                        firstDraft = (System.nanoTime() - t0) / 1e9
                    val tr = c.state.value.messages.filter { it.side == Side.PARTNER && !it.draft }.joinToString("") { it.translation }
                    if (screens.lastOrNull()?.second != tr) screens.add((System.nanoTime() - t0) / 1e9 to tr)
                }
                while (pos < pcm.size) { look(); Thread.sleep(100) }
                val spokeFor = (System.nanoTime() - t0) / 1e9
                Thread.sleep(3000)   // 等停顿判断把最后一段切出来
                val end = System.currentTimeMillis() + 300_000
                while (System.currentTimeMillis() < end) {
                    look()
                    val st = c.state.value
                    if (!st.busy && st.messages.isNotEmpty() &&
                        st.messages.all { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED || it.status == MsgStatus.UNCLEAR }) break
                    Thread.sleep(100)
                }
                Thread.sleep(2500)
                look()
                val finalTr = core(screens.lastOrNull()?.second ?: "")
                val pieces = c.earLog.map { Triple((it.first * 1_000_000 - t0) / 1e9, it.second, it.third) }
                for ((t, p, r) in pieces) log("t=%.1f 语速=%.2f 念：%s".format(t, r, p))
                val spoken = core(pieces.joinToString("") { it.second })
                val cover = if (finalTr.isEmpty()) 0.0 else lcs(spoken, finalTr).toDouble() / finalTr.length
                val extra = if (spoken.isEmpty()) 0.0 else 1.0 - lcs(spoken, finalTr).toDouble() / spoken.length
                for ((t, tr) in screens) log("屏幕 t=%.1f 译文=%d 字".format(t, core(tr).length))
                // 每个气泡最后的样子（查“草稿在旧气泡念过、新气泡又念一遍”用）
                for (m in c.state.value.messages.filter { it.side == Side.PARTNER })
                    log("气泡 %d 原文=%d 字 译文：%s".format(m.id, core(m.source).length, m.translation))
                // 每一小段：屏幕上的译文第一次长到“念到这段为止”那么多字的时刻，到交去念的秒数（测试录音是同一句反复说，不能按内容找）
                var acc = 0
                val lags = pieces.mapNotNull { (t, p, _) ->
                    acc += core(p).length
                    screens.firstOrNull { core(it.second).length >= acc }?.let { t - it.first }
                }.sorted()
                val firstScreen = screens.firstOrNull { core(it.second).isNotEmpty() }?.first ?: -1.0
                val firstSpeak = pieces.firstOrNull()?.first ?: -1.0
                val lastSpeak = pieces.lastOrNull()?.first ?: -1.0
                // 草稿先念以后措辞和最后的准确版不一样，逐字覆盖率会低；不漏不重复看念出的字数和最终译文字数之比
                val ratio = if (finalTr.isEmpty()) 0.0 else spoken.length.toDouble() / finalTr.length
                log("汇总 屏幕第一次出草稿译文=%.1fs 念出字数/最终译文字数=%.2f".format(firstDraft - 0.5, ratio))
                log("汇总 同一句说了 %d 遍、单句译文 %d 字，念出字数/(遍数×单句)=%.2f（只记录）".format(reps, oneTr, if (reps * oneTr > 0) spoken.length.toDouble() / (reps * oneTr) else 0.0))
                log(("汇总 说了=%.1fs 念了%d段 屏幕第一次出译文=%.1fs 开口后第一声=%.1fs 说完后最后一段=%.1fs 覆盖最终译文=%.1f%% 多念/念错=%.1f%% " +
                    "屏幕出字到交去念 中位=%.1fs 最大=%.1fs 最高语速=%.2f").format(
                    spokeFor, pieces.size, firstScreen - 0.5, firstSpeak - 0.5, lastSpeak - spokeFor, cover * 100, extra * 100,
                    lags.getOrElse(lags.size / 2) { -1.0 }, lags.lastOrNull() ?: -1.0, pieces.maxOfOrNull { it.third } ?: 0f))
                assertTrue("屏幕上没有译文", finalTr.length > 20)
                assertTrue("对方说的时候一句都没念（第一声 $firstSpeak 秒，说了 $spokeFor 秒）", firstSpeak in 0.0..spokeFor)
                assertTrue("说到一半还没开始念（第一声 $firstSpeak 秒）", firstSpeak <= spokeFor / 2)
                assertTrue("念出的字数只有最终译文的 %.0f%%（不许跳过）".format(ratio * 100), ratio >= 0.9)
                assertTrue("念出的字数是最终译文的 %.0f%%（重复念太多）".format(ratio * 100), ratio <= 1.3)
                assertTrue("念出的和最终译文逐字只对上 %.1f%%".format(cover * 100), cover >= 0.6)
                assertTrue("语速超过上限", (pieces.maxOfOrNull { it.third } ?: 0f) <= 1.5f)

                // ④ 再说一遍，正在念的时候点结束
                sc.onActivity { c.toggle(Side.PARTNER) }
                Thread.sleep(1500)
                pos = 0; t0 = 0L
                val had = c.earLog.size
                sc.onActivity { c.toggle(Side.PARTNER) }
                val dl = System.currentTimeMillis() + 50_000
                while (System.currentTimeMillis() < dl && c.earLog.size < had + 2) Thread.sleep(20)
                assertTrue("第二遍没开始念", c.earLog.size > had)
                val was = c.speaker.isSpeaking.value
                sc.onActivity { c.toggle(Side.PARTNER) }
                val n0 = c.earLog.size
                Thread.sleep(100)
                assertTrue("点了结束 0.1 秒后还在念或还有排队", !c.speaker.isSpeaking.value)
                val quiet = System.currentTimeMillis() + 12_000
                var again = false
                while (System.currentTimeMillis() < quiet) { if (c.speaker.isSpeaking.value) again = true; Thread.sleep(50) }
                log("汇总 点结束时正在念=$was 之后又念=$again 又交去念=${c.earLog.size - n0} 段")
                assertTrue("点了结束以后又念了", !again && c.earLog.size == n0)
                assertTrue("点了结束，字幕应当照常留着", c.state.value.messages.any { it.side == Side.PARTNER && it.translation.isNotBlank() })
            }
        } finally {
            AudioCapture.testFeed = null
            c.stopListening()
            c.stopSpeaking()
            c.earRoute.forceHeadphones = null
            c.setListenMode(false)
            c.refreshEar()
            c.clear()
            // 设置是 apply() 异步写盘，测试一结束进程就被杀，“退出旁听”可能没写进去，下一个测试（SmoothnessTest）就会开在旁听页：
            // 这里同步写回默认值
            app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit()
                .putBoolean("listenMode", false).putBoolean("listenDiarize", true).commit()
        }
    }

    /**
     * 对话模式自动朗读（朗读开关开、不是耳机同传）：对方英语连着说约 1 分钟（点一下说话），看念出去的有没有重复、漏掉。
     * 用户 12-30 看了耳机同传“多念 44%”说“不够”，要求对话朗读也查同样的问题。先只记录（第一次量），数出来再定门槛。
     */
    @Test
    fun englishLongSpeechConversationReadsEachOnce() {
        val f = wav("en")
        assumeTrue("没有测试录音", f.exists())
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.manualStop = false
        s.autoDetect = false
        s.speakEnabled = true
        s.earInterp = false
        val c = app.controller
        c.onLanguagesChanged()
        c.clear()
        val one = OnDeviceTest.readWav16k(f)
        val pcm = longSpeech(one, 60)
        var pos = 0
        var t0 = 0L
        val feed: (ShortArray, Int) -> Int = { buf, n ->
            if (t0 == 0L) t0 = System.nanoTime()
            for (i in 0 until n) buf[i] = if (pos + i < pcm.size) pcm[pos + i] else 0
            pos += n
            val wait = t0 + pos * 1_000_000_000L / 16000 - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            n
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { sc ->
                Thread.sleep(1500)
                c.submitAudio(Side.PARTNER, one)
                val warm = System.currentTimeMillis() + 120_000
                while (System.currentTimeMillis() < warm && c.state.value.messages.none { it.status == MsgStatus.DONE }) Thread.sleep(100)
                Thread.sleep(2000)
                val oneTr = core(c.state.value.messages.filter { it.status == MsgStatus.DONE }.joinToString("") { it.translation }).length
                c.speaker.stopNow()
                sc.onActivity { c.clear() }
                Thread.sleep(500)
                c.sayLog.clear()
                AudioCapture.testFeed = feed
                sc.onActivity { c.pressStart(Side.PARTNER) }
                Thread.sleep(150)
                sc.onActivity { c.pressEnd(Side.PARTNER, 150) }
                while (pos < pcm.size) Thread.sleep(100)
                sc.onActivity { c.pressStart(Side.PARTNER) }   // 再点一下：结束
                val end = System.currentTimeMillis() + 300_000
                while (System.currentTimeMillis() < end) {
                    val st = c.state.value
                    if (!st.busy && st.preview == null && st.messages.isNotEmpty() &&
                        st.messages.all { it.status == MsgStatus.DONE || it.status == MsgStatus.FAILED || it.status == MsgStatus.UNCLEAR }) break
                    Thread.sleep(100)
                }
                Thread.sleep(4000)
                val said = c.sayLog.map { (it.first * 1_000_000 - t0) / 1e9 to it.second }
                for ((t, p) in said) log("对话朗读 t=%.1f 念：%s".format(t, p))
                for (m in c.state.value.messages.filter { it.side == Side.PARTNER })
                    log("对话朗读 气泡 %d 译文：%s".format(m.id, m.translation))
                val finalTr = core(c.state.value.messages.filter { it.side == Side.PARTNER }.joinToString("") { it.translation })
                val spoken = core(said.joinToString("") { it.second })
                val cover = if (finalTr.isEmpty()) 0.0 else lcs(spoken, finalTr).toDouble() / finalTr.length
                log(("汇总 对话朗读 念了%d段 念出=%d 字 最终译文=%d 字 比=%.2f 覆盖最终译文=%.1f%% " +
                    "同一句说了 %d 遍、单句译文 %d 字，念出/(遍数×单句)=%.2f（只记录）").format(
                    said.size, spoken.length, finalTr.length, if (finalTr.isEmpty()) 0.0 else spoken.length.toDouble() / finalTr.length,
                    cover * 100, reps, oneTr, if (reps * oneTr > 0) spoken.length.toDouble() / (reps * oneTr) else 0.0))
                assertTrue("屏幕上没有译文", finalTr.length > 20)
            }
        } finally {
            AudioCapture.testFeed = null
            c.stopListening()
            c.stopSpeaking()
            s.speakEnabled = false
            c.clear()
            app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit().putBoolean("speakEnabled", false).commit()
        }
    }
}
