package com.phoneuse.i18n

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ArabicTest {
    @Test fun followsArabicLocalesAndKeepsUnknownStrings() {
        assertTrue(Lang.isArabic(Locale.forLanguageTag("ar-EG")))
        assertFalse(Lang.isArabic(Locale.KOREA))
        assertEquals("الإعدادات", ArabicStrings.translate("Settings"))
        assertEquals("ثانيتان", ArabicStrings.translate("2 seconds"))
        assertEquals("999999999999 seconds", ArabicStrings.translate("999999999999 seconds"))
        assertEquals("OpenPhoneUse", ArabicStrings.translate("OpenPhoneUse"))
    }

    @Test fun textsWithNumbersAreTranslatedToo() {
        assertEquals("استخدمت 1 من 3 مهام مجانية", ArabicStrings.translate("1 of 3 free tasks used"))
        assertEquals("بقي 2 مجاناً", ArabicStrings.translate("2 free left"))
        assertEquals("تمّت خلال 41 ثانية", ArabicStrings.translate("Done in 41 seconds"))
        // Asked again, it comes back the same (the second time from what was kept).
        assertEquals("تمّت خلال 41 ثانية", ArabicStrings.translate("Done in 41 seconds"))
    }

    @Test fun theConsentAndTheFirstRunAreInArabic() {
        for (en in listOf(
            "One switch first", "I read the screen and tap for you", "Say it once, and I'll use your phone for you",
            "What I read goes to the AI you chose, to decide each step. It is never sold or used for ads.",
            "Payments and security changes always wait for your tap. Messages wait for your yes, unless you choose Full Access or let a routine send its own message. I also ask before I delete anything you didn't clearly ask for.",
            "Let me read your notifications?",
            "Agree and open Settings", "Pick one.\nWatch me do it.", "Get my free key",
        )) assertNotEquals(en, ArabicStrings.translate(en))
    }
}
