package com.phoneuse.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.phoneuse.i18n.tr

/**
 * The Quick Settings tile "Point and ask": from any app, pull down the shade and tap it, and the eyes cursor appears
 * over what you were looking at (see [PointMode]). Tap again to put it away.
 */
class PointTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (PointMode.on.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (PointMode.on.value) {
            PointMode.stop()
            onStartListening()
            return
        }
        when {
            PhoneUseAccessibilityService.instance == null ->
                Toast.makeText(this, tr("Turn on DoThis bot in Accessibility first", "먼저 접근성에서 DoThis bot을 켜 주세요"), Toast.LENGTH_LONG).show()
            !PointPicker.allowed(this) ->
                Toast.makeText(this, tr("Allow Point and ask in DoThis bot first (Settings)", "먼저 DoThis bot 설정에서 가리켜서 묻기를 켜 주세요"), Toast.LENGTH_LONG).show()
            else -> {
                // The shade closes first, so the cursor lands on the app underneath.
                PhoneUseAccessibilityService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                android.os.Handler(mainLooper).postDelayed({ PointMode.start(this) }, 350)
            }
        }
        qsTile?.apply { state = Tile.STATE_ACTIVE; updateTile() }
    }
}
