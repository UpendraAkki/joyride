package com.phoneuse.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.phoneuse.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import java.net.URLEncoder

/**
 * Tasks shared as links: https://thee.bot/do?t=<task>. Opening one puts the task in the composer of a new chat; it
 * never runs by itself, since anyone can make a link. The person reads it and taps Send.
 */
object TaskLinks {
    const val HOST = "thee.bot"
    const val PATH = "/do"
    const val MAX = 500

    /** Whether https://thee.bot/do is online. Until it is, a shared task is only its words: the link would open nothing. */
    private const val PAGE_ONLINE = false

    /** A shared task waiting for the chat to pick it up. */
    val pending = MutableStateFlow<String?>(null)

    fun link(task: String): String =
        "https://$HOST$PATH?t=" + URLEncoder.encode(task.trim().take(MAX), "UTF-8").replace("+", "%20")

    /** The task in a shared link, cleaned of control characters; null for any other intent. */
    fun taskOf(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri: Uri = intent.data ?: return null
        if (uri.scheme != "https" || uri.host?.removePrefix("www.") != HOST || uri.path?.trimEnd('/') != PATH) return null
        val t = uri.getQueryParameter("t")?.filter { !it.isISOControl() || it == '\n' }?.trim()?.take(MAX)
        return t?.takeIf { it.isNotEmpty() }
    }

    /** Opens the share sheet with the task and, once its page is online, the link that opens it. */
    fun share(context: Context, task: String) {
        com.phoneuse.stats.Stats.count(com.phoneuse.stats.Step.TASK_SHARED)
        val words = task.trim().take(if (PAGE_ONLINE) 120 else MAX)
        val text = tr("Try this with DoThis bot: “$words”", "DoThis bot으로 해 보세요: “$words”") + if (PAGE_ONLINE) "\n" + link(task) else ""
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, tr("Share task", "작업 공유")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
