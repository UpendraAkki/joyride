package com.phoneuse.live

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AppGraph
import com.phoneuse.app.FontSize
import com.phoneuse.app.ThemeMode
import com.phoneuse.i18n.tr
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.ui.theme.PhoneUseTheme
import com.phoneuse.ui.theme.TextLink
import com.phoneuse.ui.theme.isDark
import com.phoneuse.ui.theme.pu

/**
 * Asks for the microphone, for Live mode, from places that cannot ask themselves (the overlay). After two refusals
 * Android answers no without asking: then this says so, and leads to the page where it is allowed.
 */
class MicPermissionActivity : ComponentActivity() {
    private var askedAt = 0L

    /** They were told where to allow it, and may be back from there. */
    private var told = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Stats.count(if (granted) Step.MIC_ALLOWED else Step.MIC_REFUSED)
        // Nobody reads and answers a question this fast: Android didn't show one.
        val neverAsked = !shouldShowRequestPermissionRationale(MIC) && askedAt > 0 && SystemClock.elapsedRealtime() - askedAt < NOT_ASKED_MS
        when {
            granted -> on()
            neverAsked -> tell()
            else -> finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState?.getBoolean(TOLD) == true) return tell()
        if (savedInstanceState == null) {
            askedAt = SystemClock.elapsedRealtime()
            ask.launch(MIC)
        }
    }

    override fun onResume() {
        super.onResume()
        if (told && checkSelfPermission(MIC) == PackageManager.PERMISSION_GRANTED) on()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(TOLD, told)
    }

    private fun on() {
        LiveVoice.turnOn(applicationContext)
        finish()
    }

    private fun tell() {
        told = true
        setContent {
            val mode by AppGraph.settings.themeMode.collectAsState(null)
            val size by AppGraph.settings.fontSize.collectAsState(null)
            PhoneUseTheme(isDark(mode ?: ThemeMode.SYSTEM), (size ?: FontSize.DEFAULT).scale) {
                AlertDialog(
                    onDismissRequest = ::finish,
                    containerColor = pu.surface,
                    shape = RoundedCornerShape(26.dp),
                    title = { Text(tr("I need the microphone to hear you", "말씀을 들으려면 마이크가 필요해요"), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = pu.text) },
                    text = {
                        Text(
                            tr("Android doesn't let me ask again. In the settings, tap Permissions, then Microphone, and allow it.", "Android가 다시 묻지 못하게 해요. 설정에서 권한, 마이크를 차례로 눌러 허용해 주세요."),
                            fontSize = 15.sp, lineHeight = 21.sp, color = pu.text2,
                        )
                    },
                    confirmButton = { TextLink(tr("Open settings", "설정 열기"), ::openSettings, color = pu.accentText) },
                    dismissButton = { TextLink(tr("Not now", "나중에"), ::finish) },
                )
            }
        }
    }

    private fun openSettings() {
        val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        if (runCatching { startActivity(page) }.isFailure) finish()
    }

    private companion object {
        const val MIC = Manifest.permission.RECORD_AUDIO
        const val TOLD = "told"
        const val NOT_ASKED_MS = 700L
    }
}
