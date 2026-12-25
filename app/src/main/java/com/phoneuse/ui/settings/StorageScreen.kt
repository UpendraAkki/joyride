package com.phoneuse.ui.settings

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AppGraph
import com.phoneuse.i18n.tr
import com.phoneuse.memory.AppRoute
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One kind of data the app keeps on the phone, its size, and whether it can be cleared. */
private data class Slice(val key: String, val name: String, val sub: String, val bytes: Long, val color: Color, val clear: (suspend () -> Unit)?)

/**
 * Settings › Storage, like Telegram's: one bar split by what takes the room, each kind with its size and a Clear,
 * how long cached data is kept, and the shortcuts the agent learned (run a task once, replay it later for almost no
 * AI cost) with their size, use count and a delete each.
 */
@Composable
fun StorageScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = pu
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var slices by remember { mutableStateOf<List<Slice>>(emptyList()) }
    var routes by remember { mutableStateOf<List<AppRoute>>(emptyList()) }
    var confirm by remember { mutableStateOf<Pair<String, suspend () -> Unit>?>(null) }
    val keepDays by StoragePrefs.keepDays(context)
    LaunchedEffect(tick) {
        slices = withContext(Dispatchers.IO) { measure(context) }
        routes = runCatching { AppGraph.memories.allRoutes() }.getOrDefault(emptyList())
    }
    val total = slices.sumOf { it.bytes }.coerceAtLeast(1)

    Column(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack)
            Text(tr("Storage", "저장 공간"), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, textAlign = TextAlign.Center)
            Spacer(Modifier.width(44.dp))
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // The total, then one bar split by kind.
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(size(slices.sumOf { it.bytes }), fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                Text(tr("used by DoThis bot on this phone", "DoThis bot가 이 폰에서 쓰는 공간"), fontSize = 13.sp, color = c.textSub)
            }
            Row(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(c.line)) {
                slices.filter { it.bytes > 0 }.forEach { s ->
                    val share by animateFloatAsState((s.bytes.toFloat() / total).coerceAtLeast(0.01f), tween(500), label = s.key)
                    Box(Modifier.weight(share).fillMaxHeight().background(s.color))
                }
            }
            Card {
                slices.forEachIndexed { i, s ->
                    if (i > 0) Divider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(s.color))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name, fontSize = 15.sp, color = c.text)
                            Text(s.sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 2)
                        }
                        Text(size(s.bytes), fontSize = 13.5.sp, color = c.textSub)
                        val clear = s.clear
                        if (clear != null && s.bytes > 0) {
                            Spacer(Modifier.width(8.dp))
                            SmallButton(tr("Clear", "비우기")) { confirm = s.name to clear }
                        }
                    }
                }
            }

            Label(tr("Keep cached data", "캐시 보관 기간"))
            Card {
                Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7 to tr("1 week", "1주"), 30 to tr("1 month", "1달"), 0 to tr("Forever", "계속")).forEach { (days, label) ->
                        val on = keepDays == days
                        Text(
                            label,
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) c.primary else Color.Transparent)
                                .clickable(role = Role.RadioButton) { StoragePrefs.setKeepDays(context, days) }
                                .padding(vertical = 10.dp),
                            color = if (on) c.onPrimary else c.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            Text(
                tr("Older map tiles, downloads and attachments are removed on their own. Chats stay until you delete them.", "오래된 지도, 다운로드, 첨부는 저절로 지워요. 대화는 직접 지울 때까지 남아요."),
                Modifier.padding(horizontal = 6.dp), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
            )

            Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 6.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Shortcuts", "바로 하기"), Modifier.weight(1f), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                if (routes.isNotEmpty()) {
                    Text(
                        tr("Delete all", "모두 삭제"),
                        Modifier.clip(CircleShape).clickable { confirm = tr("all shortcuts", "모든 바로 하기") to { deleteShortcuts(context) } }.padding(horizontal = 8.dp, vertical = 4.dp),
                        fontSize = 12.5.sp, color = c.danger, fontWeight = FontWeight.Medium,
                    )
                }
            }
            Text(
                tr(
                    "When a task works, I remember the taps so next time I can do it almost instantly, with hardly any AI. They're stored compactly on this phone only.",
                    "작업이 잘 되면 그 순서를 기억해 다음엔 AI를 거의 쓰지 않고 바로 해요. 이 폰에만 작게 저장돼요.",
                ),
                Modifier.padding(horizontal = 6.dp), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
            )
            Card {
                if (routes.isEmpty()) {
                    Text(
                        tr("None yet. Finish a task and it shows up here.", "아직 없어요. 작업을 마치면 여기 생겨요."),
                        Modifier.fillMaxWidth().padding(16.dp), fontSize = 14.sp, color = c.textSub, textAlign = TextAlign.Center,
                    )
                }
                routes.forEachIndexed { i, r ->
                    if (i > 0) Divider()
                    Row(Modifier.fillMaxWidth().animateContentSize().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.task, fontSize = 15.sp, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(
                                    if (r.uses == 1) tr("used once", "1번 씀") else tr("used ${r.uses} times", "${r.uses}번 씀"),
                                    size((r.actions.length + r.outline.length + r.task.length).toLong()),
                                ).joinToString(" · "),
                                fontSize = 12.5.sp, color = c.textSub,
                            )
                        }
                        IconBtn(PuIcons.Close, tr("Delete this shortcut", "이 바로 하기 삭제"), {
                            scope.launch {
                                AppGraph.memories.deleteRoute(r.id)
                                com.phoneuse.app.HostedPlan.shortcutDeleted(context, r.task)
                                tick++
                            }
                        })
                    }
                }
            }
        }
    }
    confirm?.let { (what, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(tr("Clear $what?", "$what 비울까요?")) },
            text = { Text(tr("This frees the space now. It can't be undone.", "지금 바로 공간을 비워요. 되돌릴 수 없어요.")) },
            confirmButton = {
                TextButton({
                    confirm = null
                    scope.launch {
                        action()
                        tick++
                    }
                }) { Text(tr("Clear", "비우기"), color = c.danger) }
            },
            dismissButton = { TextButton({ confirm = null }) { Text(tr("Cancel", "취소")) } },
        )
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(pu.surface).border(1.dp, pu.line, shape)) { content() }
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(pu.lineSoft))

@Composable
private fun Label(text: String) =
    Text(text, Modifier.padding(start = 6.dp, top = 8.dp), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = pu.textSub)

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(CircleShape).background(pu.chip).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        fontSize = 13.sp, fontWeight = FontWeight.Medium, color = pu.text,
    )
}

private fun size(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    else -> "%.2f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
}

private fun File.bytes(): Long = if (!exists()) 0 else walkBottomUp().filter { it.isFile }.sumOf { it.length() }

private suspend fun measure(context: Context): List<Slice> {
    val files = context.filesDir
    val cache = context.cacheDir
    val maps = File(cache, "osmdroid")
    val attachments = File(files, "attachments")
    val dbs = context.getDatabasePath("chat.db").parentFile ?: files
    val otherCache = (cache.listFiles() ?: emptyArray()).filter { it.name != "osmdroid" }.sumOf { it.bytes() }
    val routes = runCatching { AppGraph.memories.allRoutes() }.getOrDefault(emptyList())
    val routeBytes = routes.sumOf { (it.actions.length + it.outline.length + it.task.length).toLong() }
    return listOf(
        Slice("chats", tr("Chats and memory", "대화와 기억"), tr("Your conversations, what I remember, app tips", "대화, 기억, 앱 사용 팁"), (dbs.bytes() - routeBytes).coerceAtLeast(0), Color(0xFF347AFF), null),
        Slice("routes", tr("Shortcuts", "바로 하기"), tr("${routes.size} learned tasks", "배운 작업 ${routes.size}개"), routeBytes, Color(0xFF14BD79)) { deleteShortcuts(context) },
        Slice("attachments", tr("Attachments", "첨부"), tr("Photos and files you sent", "보낸 사진과 파일"), attachments.bytes(), Color(0xFFFE6A20)) {
            withContext(Dispatchers.IO) { attachments.listFiles()?.forEach { it.deleteRecursively() } }
        },
        Slice("maps", tr("Map tiles", "지도"), tr("Downloaded again when a map needs them", "지도가 필요할 때 다시 받아요"), maps.bytes(), Color(0xFF5C4CDB)) {
            withContext(Dispatchers.IO) { maps.deleteRecursively() }
        },
        Slice("cache", tr("Other cache", "기타 캐시"), tr("Temporary files", "임시 파일"), otherCache, Color(0xFFA1A1A6)) {
            withContext(Dispatchers.IO) { cache.listFiles()?.filter { it.name != "osmdroid" }?.forEach { it.deleteRecursively() } }
        },
    ).sortedByDescending { it.bytes }
}

/** How long cached data is kept, and the cleanup that applies it (run at app start). */
object StoragePrefs {
    private const val PREFS = "storage"
    private const val KEEP = "keep_days"
    private val keep = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)

    @Composable
    fun keepDays(context: Context): androidx.compose.runtime.State<Int> {
        val saved = androidx.compose.runtime.remember { savedDays(context) }
        return androidx.compose.runtime.produceState(saved) { keep.collect { if (it != null) value = it } }
    }

    /** The choice made in this run of the app, or the stored one. */
    private fun savedDays(context: Context): Int = keep.value ?: prefs(context).getInt(KEEP, 30)

    fun setKeepDays(context: Context, days: Int) {
        prefs(context).edit().putInt(KEEP, days).apply()
        keep.value = days
        cleanup(context)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Removes what is past the keep period (map tiles, attachments, temporary files) and the voice files left from the
     * text-to-speech the app no longer has. Chats and shortcuts are never touched here.
     */
    fun cleanup(context: Context) {
        Thread {
            runCatching {
                File(context.filesDir, "voices").deleteRecursively()
                val days = prefs(context).getInt(KEEP, 30)
                if (days <= 0) return@runCatching
                val before = System.currentTimeMillis() - days * 86_400_000L
                listOf(context.cacheDir, File(context.filesDir, "attachments")).forEach { dir ->
                    dir.walkBottomUp().filter { it.isFile && it.lastModified() < before }.forEach { it.delete() }
                }
            }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }
}

/** Every shortcut goes, and with them their names: the free ones can be saved anew. */
private suspend fun deleteShortcuts(context: Context) {
    AppGraph.memories.deleteAllRoutes()
    com.phoneuse.app.HostedPlan.shortcutDeleted(context, null)
}
