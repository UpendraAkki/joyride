package com.phoneuse.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserRecorderTest {
    @Test fun theKeyboardIsNeverAnAppTheTaskOpens() {
        // Gboard's window coming up, even when the list of keyboards could not be read.
        assertTrue(UserRecorder.isKeyboard("com.google.android.inputmethod.latin", "android.inputmethodservice.SoftInputWindow", emptySet()))
        assertTrue(UserRecorder.isKeyboard("com.samsung.android.honeyboard", "android.widget.FrameLayout", setOf("com.samsung.android.honeyboard")))
        assertFalse(UserRecorder.isKeyboard("com.android.chrome", "android.widget.FrameLayout", setOf("com.samsung.android.honeyboard")))
    }

    @Test fun cardNumbersCodesAndIdNumbersAreSecrets() {
        assertTrue(UserRecorder.isSecretTyping("Card number", "4111 1111 1111 1111"))
        assertTrue(UserRecorder.isSecretTyping("인증번호 입력", "123456"))
        assertTrue(UserRecorder.isSecretTyping("Enter OTP", "4821"))
        assertTrue(UserRecorder.isSecretTyping("CVC", "123"))
        assertTrue(UserRecorder.isSecretTyping("주민등록번호", "900101-1234567"))
    }

    @Test fun ordinaryTypingIsKept() {
        assertFalse(UserRecorder.isSecretTyping("Search", "pizza near me"))
        assertFalse(UserRecorder.isSecretTyping("Phone number", "01012345678"))
        assertFalse(UserRecorder.isSecretTyping("Promo code", "SAVE20"))
        assertFalse(UserRecorder.isSecretTyping("PIN", ""))
    }
}
