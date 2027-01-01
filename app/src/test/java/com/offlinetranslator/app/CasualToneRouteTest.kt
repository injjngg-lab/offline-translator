package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.OfflineTranslator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-001KO：说话口气选“随意”时，中→韩、中→日定稿要交混元（小模型写不进口气要求）；默认“礼貌”和其他方向不改道 */
class CasualToneRouteTest {
    @Test fun casualZhToKoJaGoesToMain() {
        assertTrue(OfflineTranslator.casualNeedsMain(Lang.ZH, Lang.KO, "casual", adult = false))
        assertTrue(OfflineTranslator.casualNeedsMain(Lang.ZH, Lang.JA, "casual", adult = false))
    }

    @Test fun politeAndOtherDirectionsUnchanged() {
        assertFalse(OfflineTranslator.casualNeedsMain(Lang.ZH, Lang.KO, "polite", adult = false))
        assertFalse(OfflineTranslator.casualNeedsMain(Lang.ZH, Lang.JA, "polite", adult = false))
        assertFalse(OfflineTranslator.casualNeedsMain(Lang.KO, Lang.ZH, "casual", adult = false))
        assertFalse(OfflineTranslator.casualNeedsMain(Lang.ZH, Lang.EN, "casual", adult = false))
        assertFalse(OfflineTranslator.casualNeedsMain(Lang.ZH, Lang.VI, "casual", adult = false))
    }

    @Test fun intimateSentencesKeepTheirRoute() {
        assertFalse(OfflineTranslator.casualNeedsMain(Lang.ZH, Lang.KO, "casual", adult = true))
    }
}
