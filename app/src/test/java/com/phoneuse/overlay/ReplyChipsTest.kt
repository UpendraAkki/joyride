package com.phoneuse.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyChipsTest {
    @Test fun aYesNoQuestionGetsAYes() {
        assertEquals("Yes", ReplyChips.yes("Would you like the full ingredient list for this recipe?"))
        assertEquals("Yes", ReplyChips.yes("Should I turn Wi-Fi on?"))
        assertEquals("Yes", ReplyChips.yes("Done. Want me to set a reminder too?"))
    }

    @Test fun aChoiceOrAnOpenQuestionGetsNone() {
        assertNull(ReplyChips.yes("Do you want it in Hindi or English?"))
        assertNull(ReplyChips.yes("Which size should I pick?"))
        assertNull(ReplyChips.yes("What time works for you?"))
        assertNull(ReplyChips.yes("Would you like the list"))
        assertNull(ReplyChips.yes(null))
        assertNull(ReplyChips.yes(""))
    }
}
