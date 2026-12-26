package com.offlinetranslator.app.core

import com.offlinetranslator.app.i18n.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

/**
 * 联网优先、离线兜底，而且兜底不用等：
 * 1. 联网和离线**同时开跑**，离线的译文先藏着不显示；
 * 2. 联网出了第一个字 → 停掉离线（省电），之后只显示联网译文；
 * 3. 联网失败（断网、超时、拒译、被拦、密钥错）→ 马上换成离线译文：离线已经跑了一段甚至跑完，
 *    用户最多多等“联网等待时间”，不会先等联网超时再从头离线翻。
 *    联网已经出过字才失败的，离线已被停掉，就从头离线重翻（[onSwitch] 里清掉已显示/已朗读的联网译文）。
 *
 * 两路的回调来自不同线程，显示由锁保证同一时刻只有一路在出字。
 */
class OnlineFirst {
    data class Result(val text: String, val viaOnline: Boolean, val error: Throwable?)

    suspend fun run(
        online: suspend (onPartial: (String) -> Unit) -> String,
        offline: suspend (onPartial: (String) -> Unit) -> String,
        onPartial: (String) -> Unit,
        onSwitch: () -> Unit,
    ): Result = coroutineScope {
        val lock = Any()
        var useOffline = false
        var onlineStarted = false
        var latestOffline = ""

        // 离线失败（比如模型没下载）不能连带打断联网：先把结果包起来，真要用离线时再抛
        val shadow: Deferred<kotlin.Result<String>> = async {
            runCatching {
                offline { p ->
                    synchronized(lock) {
                        latestOffline = p
                        if (useOffline) onPartial(p)
                    }
                }
            }
        }

        val onlineText = try {
            online { p ->
                val stopShadow = synchronized(lock) {
                    if (useOffline) {
                        false
                    } else {
                        val firstTime = !onlineStarted
                        onlineStarted = true
                        onPartial(p)
                        firstTime
                    }
                }
                if (stopShadow) shadow.cancel()
            }.takeIf { it.isNotBlank() } ?: throw java.io.IOException(tr("联网没有返回译文"))
        } catch (e: Throwable) {
            if (e is CancellationException) ensureActive() // 整体被取消就照常取消；联网自己的超时取消当失败
            // 联网失败：切到离线
            val s = shadow
            // 在锁里切换：先清掉已显示的联网译文，再放行离线（避免离线刚出的字被清掉）
            val reuse = synchronized(lock) {
                val r = !onlineStarted && !s.isCancelled
                onSwitch()
                useOffline = true
                if (r && latestOffline.isNotEmpty()) onPartial(latestOffline)
                r
            }
            val text = if (reuse) {
                s.await().getOrThrow()
            } else {
                runCatching { s.cancelAndJoin() }
                offline { p -> onPartial(p) }
            }
            return@coroutineScope Result(text, false, e)
        }
        shadow.cancelAndJoin()
        Result(onlineText, true, null)
    }
}
