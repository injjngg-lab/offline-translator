package com.offlinetranslator.app

import com.offlinetranslator.app.model.DownloadErrors
import com.offlinetranslator.app.model.HttpStatusException
import com.offlinetranslator.app.model.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketException
import java.net.UnknownHostException

class DownloadErrorsTest {
    @Test
    fun connectionAbortIsRetriedAndExplainedInChinese() {
        // 2026-12-13 真机：下载翻译模型时 “Software caused connection abort”
        val e = SocketException("Software caused connection abort")
        assertTrue(DownloadErrors.retryable(e))
        assertEquals("网络连接中断", DownloadErrors.friendly(e))
    }

    @Test
    fun failureSaysWhatToDoNext() {
        // 清单第二轮 E3：出错提示要告诉用户接下来怎么办
        assertEquals("网络连接中断。检查网络后点“重试”，已下载的部分会保留", DownloadErrors.withNext(SocketException("reset")))
        assertTrue(DownloadErrors.withNext(HttpStatusException(404)).contains("更新到最新版"))
        assertTrue(DownloadErrors.withNext(HttpStatusException(503)).contains("过几分钟"))
        assertTrue(DownloadErrors.withNext(HttpStatusException(403)).contains("换个网络"))
        assertTrue(DownloadErrors.withNext(IOException("x")).contains("重试"))
    }

    @Test
    fun httpErrors() {
        assertFalse(DownloadErrors.retryable(HttpStatusException(404)))
        assertTrue(DownloadErrors.friendly(HttpStatusException(404)).contains("失效"))
        assertTrue(DownloadErrors.retryable(HttpStatusException(503)))
        assertTrue(DownloadErrors.retryable(HttpStatusException(429)))
        assertTrue(DownloadErrors.retryable(UnknownHostException("huggingface.co")))
    }

    /** 12-25 复查：压缩包坏了要删掉重下（以前留着，每次重试都解同一个坏包）；空间不够、用户取消不能删已下好的 */
    @Test
    fun onlyBrokenArchiveIsThrownAway() {
        assertTrue(DownloadErrors.badArchive(IOException("crc error")))
        assertTrue(DownloadErrors.badArchive(IllegalStateException("bad block")))
        assertFalse(DownloadErrors.badArchive(IOException("write failed: ENOSPC (No space left on device)")))
        assertFalse(DownloadErrors.badArchive(kotlinx.coroutines.CancellationException("paused")))
    }

    @Test
    fun noSpaceIsNotRetried() {
        val e = IOException("write failed: ENOSPC (No space left on device)")
        assertFalse(DownloadErrors.retryable(e))
        assertTrue(DownloadErrors.friendly(e).contains("存储空间"))
    }

    @Test
    fun standardTranslatorHasReleaseMirror() {
        val name = com.offlinetranslator.app.core.Settings.DEFAULT_MT_URL.substringAfterLast('/')
        assertTrue("标准档翻译模型应有仓库镜像", name in ModelCatalog.RELEASE_MIRRORED_FILES)
        assertTrue(ModelCatalog.RELEASE_MIRROR_BASE.startsWith("https://github.com/"))
    }

    /** 上次其实下完了（416 里的总长 = 手里的长度）就不重下 */
    @Test
    fun completeLengthFrom416() {
        org.junit.Assert.assertEquals(123456L, DownloadErrors.completeLength("bytes */123456"))
        org.junit.Assert.assertNull(DownloadErrors.completeLength("bytes 0-9/100"))
        org.junit.Assert.assertNull(DownloadErrors.completeLength(null))
    }
}
