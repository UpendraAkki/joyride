package com.phoneuse.service

import android.app.Notification
import android.content.Context
import com.phoneuse.app.AppGraph
import com.phoneuse.i18n.tr
import com.phoneuse.notify.Notifier
import com.phoneuse.risk.RiskGuard

/**
 * Some payment and banking apps refuse to open while any accessibility service is on. Nothing we declare changes
 * that, so the way through is a break: the first time such an app comes to the front, a notification offers to switch
 * the bot off with one tap ([pause]), and the same is in Settings > Phone permissions. An accessibility service can
 * switch itself off but never on, so afterwards the app's own "switch me on" page is the way back.
 */
object PayBreak {
    const val TAG = "pay_break"
    private const val PREFS = "pay_break"
    private const val OFFERED = "offered"

    /** The app in front the last time the screen changed, so the same one is looked at once. */
    @Volatile
    private var last: String? = null

    /** Stores sell things but open with the bot on; this is about apps that refuse to. */
    private val opens = setOf("com.android.vending")

    /** Whether [packageName] gets the offer now: a pay or bank app, and never offered for it before. */
    internal fun offers(packageName: String, offered: Set<String>, working: Boolean): Boolean =
        !working && packageName !in opens && packageName !in offered && RiskGuard.isPayPackage(packageName)

    /** Called for every new screen: cheap unless the app in front changed. */
    fun seen(context: Context, packageName: CharSequence?) {
        val pkg = packageName?.toString() ?: return
        if (pkg == last) return
        last = pkg
        if (pkg == context.packageName) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val offered = prefs.getStringSet(OFFERED, emptySet()).orEmpty()
        if (!offers(pkg, offered, AppGraph.runner.running.value)) return
        val text = tr(
            "Some payment and banking apps won't work while I'm switched on. Switch me off for now, and on again in DoThis bot afterwards.",
            "일부 결제·은행 앱은 제가 켜져 있으면 열리지 않아요. 잠시 저를 끄고, 끝나면 DoThis bot에서 다시 켜 주세요.",
        )
        val notification = Notifier.builder(context, Notifier.Channel.TIPS)
            .setContentTitle(tr("This app won't open?", "이 앱이 안 열리나요?"))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .addAction(Notifier.pauseAction(context))
            .build()
        // Offered once per app, and only counted as offered when it was really shown.
        if (Notifier.post(context, TAG, 0, notification)) prefs.edit().putStringSet(OFFERED, offered + pkg).apply()
    }

    /** Switches the bot off until the person switches it on again. False when it was off already. */
    fun pause(context: Context): Boolean {
        Notifier.cancel(context, TAG, 0)
        val service = PhoneUseAccessibilityService.instance ?: return false
        AppGraph.runner.stop()
        service.disableSelf()
        return true
    }
}
