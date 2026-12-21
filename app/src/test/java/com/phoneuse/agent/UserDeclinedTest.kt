package com.phoneuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDeclinedTest {
    @Test fun theUsersNoIsReadFromTheResultLinesOnly() {
        assertTrue(UserDeclined.inOutput("CANCELLED by user"))
        assertTrue(UserDeclined.inOutput("DECLINED by user"))
        assertTrue(UserDeclined.inOutput("Route 3 stopped; carry on from this screen yourself.\n1. open_app: OK\n2. tap: CANCELLED by user\n\n# Screen\n[1] A"))
        assertFalse(UserDeclined.inOutput("OK\n\n# Screen\n[1] TextView \"Flight status: CANCELLED by user\""))
        assertFalse(UserDeclined.inOutput("OK: Flight status: CANCELLED"))
        assertFalse(UserDeclined.inOutput("ERROR: tap failed"))
    }

    @Test fun theNoteGoesBeforeTheScreen() {
        assertEquals("CANCELLED by user\n${UserDeclined.NOTE}", UserDeclined.withNote("CANCELLED by user"))
        assertEquals(
            "CANCELLED by user\n${UserDeclined.NOTE}\n\n# Screen\n[1] A",
            UserDeclined.withNote("CANCELLED by user\n\n# Screen\n[1] A"),
        )
    }
}
