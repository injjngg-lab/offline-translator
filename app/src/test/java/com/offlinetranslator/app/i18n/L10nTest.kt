package com.offlinetranslator.app.i18n

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.history.HistoryFormat
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 界面语言（R57）：查表、占位符、找不到退回中文、语言名、英文出错说明识别 */
class L10nTest {
    @After fun reset() = L10n.set(Lang.ZH)

    @Test fun defaultIsChineseAndPlaceholdersFill() {
        assertEquals(Lang.ZH, L10n.lang)
        assertEquals("还缺 3 个模型，点这里去下载", tr("还缺 {0} 个模型，点这里去下载", 3))
        assertEquals("a-b-a", L10n.format("{0}-{1}-{0}", arrayOf("a", "b")))
    }

    @Test fun switchesLanguageAndFallsBackToChinese() {
        L10n.putTable(Lang.EN, mapOf("设置" to "Settings", "识别{0}文字" to "Read {0} text"))
        L10n.set(Lang.EN)
        assertEquals("Settings", tr("设置"))
        assertEquals("Read Thai text", tr("识别{0}文字", Lang.TH.label))
        assertEquals("没有这条", tr("没有这条"))   // 表里没有：显示中文，不空白
        assertEquals("English", Lang.EN.label)
    }

    /** 12-31 起 App 支持的语言都能当界面语言；阿拉伯/波斯/乌尔都整页右到左 */
    @Test fun everyLanguageIsAUiLanguage() {
        assertEquals(Lang.entries.toSet(), L10n.SUPPORTED.toSet())
        assertEquals(Lang.entries.size, L10n.SUPPORTED.size)
        L10n.set(Lang.AR)
        assertEquals(Lang.AR, L10n.lang)
        assertTrue(L10n.rtl)
        assertEquals("العربية", Lang.AR.label)
        L10n.set(Lang.FR)
        assertTrue(!L10n.rtl)
        L10n.set(Lang.ZH)
        assertEquals("阿拉伯语", Lang.AR.label)
        assertEquals(Lang.ID, Lang.fromCode("in"))
        assertEquals(Lang.TL, Lang.fromCode("fil"))
    }

    @Test fun languageNamesFollowUiLanguage() {
        for (ui in L10n.SUPPORTED) for (l in Lang.entries) assertTrue(L10n.langName(l, ui).isNotBlank())
        assertEquals("ພາສາລາວ", L10n.langName(Lang.LO, Lang.LO))
        assertEquals("Tiếng Thái", L10n.langName(Lang.TH, Lang.VI))
    }

    @Test fun englishFriendlyMessagesAreRecognised() {
        L10n.putTable(Lang.EN, mapOf("下载失败（HTTP {0}）" to "Download failed (HTTP {0})"))
        L10n.set(Lang.EN)
        assertTrue(L10n.looksFriendly("Download failed (HTTP 503)"))
        assertFalse(L10n.looksFriendly("java.net.SocketTimeoutException: timeout"))
        assertTrue(L10n.looksFriendly("下载失败"))
    }

    @Test fun historyDateLabelsUseUiLanguage() {
        L10n.putTable(Lang.EN, mapOf("今天" to "Today"))
        L10n.set(Lang.EN)
        val now = System.currentTimeMillis()
        assertEquals("Today", HistoryFormat.dayLabel(now, now))
    }

    /** 真的译文表（assets）：每种界面语言都能解析、每条都不空（键是否齐全由 i18n_check.py 查） */
    @Test fun bundledTablesParse() {
        val dir = listOf(File("src/main/assets/i18n"), File("app/src/main/assets/i18n")).first { it.isDirectory }
        for (l in L10n.SUPPORTED) {
            if (l == Lang.ZH) continue
            val json = JSONObject(File(dir, "${l.code}.json").readText())
            assertTrue("${l.code} 太少：${json.length()}", json.length() > 500)
            for (k in json.keys()) assertTrue("${l.code} 空译文：$k", json.getString(k).isNotBlank())
        }
    }
}
