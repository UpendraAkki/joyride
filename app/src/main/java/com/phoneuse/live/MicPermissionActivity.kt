package com.phoneuse.live

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step

/** Asks for the microphone once, for Live mode, from places that cannot ask themselves (the overlay). */
class MicPermissionActivity : ComponentActivity() {
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Stats.count(if (granted) Step.MIC_ALLOWED else Step.MIC_REFUSED)
        if (granted) LiveVoice.turnOn(applicationContext)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) ask.launch(Manifest.permission.RECORD_AUDIO)
    }
}
