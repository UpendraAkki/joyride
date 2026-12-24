package com.phoneuse.plans

import android.app.Activity
import android.os.Bundle
import com.phoneuse.ui.MainActivity

/**
 * "Back to DoThis bot", on the page a payment on the web ends on (dothis://paid). It closes that page and shows the app as
 * it was, which then asks our server how the payment went: the link itself says nothing, so anyone may open it.
 */
class PaidActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MainActivity.closeTab(this)
        finish()
    }
}
