package com.phoneuse.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.phoneuse.BuildConfig
import java.io.File
import java.time.Instant

/**
 * The last crash, kept on the phone and nowhere else: which error it was and where in the code, never the error's
 * message, which can quote a chat or a screen. The next start offers to send it by email, where the person reads all of
 * it before it goes.
 */
object CrashLog {
    private const val FILE = "crash.txt"
    private const val EMAIL = "support@dothis.bot"
    private const val MAX_FRAMES = 40
    private const val MAX_CAUSES = 4

    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)

    /** Call first thing in the app: writes the note, then lets Android close the app as it always does. */
    fun install(context: Context) {
        val note = file(context)
        val about = "DoThis bot ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), Android ${Build.VERSION.RELEASE}, " +
            "${Build.MANUFACTURER} ${Build.MODEL}"
        val android = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { note.writeText(describe(error, "$about\n${Instant.now()}")) }
            android?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? = runCatching { file(context).takeIf { it.isFile }?.readText() }.getOrNull()?.takeIf { it.isNotBlank() }

    fun clear(context: Context) {
        file(context).delete()
    }

    internal fun describe(error: Throwable, about: String): String = buildString {
        appendLine(about)
        var e: Throwable? = error
        repeat(MAX_CAUSES) { i ->
            val now = e ?: return@repeat
            appendLine((if (i > 0) "Caused by: " else "") + now.javaClass.name)
            now.stackTrace.take(MAX_FRAMES).forEach { appendLine("  at $it") }
            e = now.cause?.takeIf { it !== now }
        }
    }

    /** Opens the person's email app with the note written out; the share sheet when there is none. */
    fun send(context: Context, note: String) {
        val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$EMAIL"))
            .putExtra(Intent.EXTRA_SUBJECT, "DoThis bot stopped")
            .putExtra(Intent.EXTRA_TEXT, note)
        try {
            context.startActivity(mail)
        } catch (e: ActivityNotFoundException) {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, note)
            context.startActivity(Intent.createChooser(share, null))
        }
    }
}
