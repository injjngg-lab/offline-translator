package com.offlinetranslator.app

import com.offlinetranslator.app.asr.LaoScriptFixer
import org.junit.Assert.assertEquals
import org.junit.Test

/** 期望值由 tests/bench/th2lo.py 生成，两边必须一致 */
class LaoScriptFixerTest {
    @Test
    fun thaiScriptToLao() {
        assertEquals("ຮຽນ", LaoScriptFixer.fix("เรียน"))
        assertEquals("ເປັນ", LaoScriptFixer.fix("เป็น"))
        assertEquals("ຕົວ", LaoScriptFixer.fix("ตัว"))
        assertEquals("ຫລັງຈາກ ທີ່ ກະຈາຍ", LaoScriptFixer.fix("หลังจาก ที่ กระจาย"))
        assertEquals("ທານ 1963 ໑໙", LaoScriptFixer.fix("ทาน 1963 ๑๙"))
        assertEquals("ປະເທສ", LaoScriptFixer.fix("ประเทศ"))
        assertEquals("ພ້ອມ", LaoScriptFixer.fix("พร้อม"))
        assertEquals("ເພາະ", LaoScriptFixer.fix("เพราะ"))
        assertEquals("ທ່ານ ເລຕອນ", LaoScriptFixer.fix("ທ່ານ ເລຕອນ"))
        assertEquals("ພາສາລາວດີມາກ", LaoScriptFixer.fix("ภาษาลาวดีมาก์"))
    }
}
