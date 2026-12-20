package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.CursorBubble
import kotlinx.coroutines.delay

/**
 * The touch layer over the cursor's pill. Closed, it only listens for a long-press. Open, it shows everything the
 * agent said this run as a column of the same dark pills rising above the newest one, with no panel behind them:
 * scroll it, tap anywhere to close. Any touch here also tells the agent to wait for the person's hands.
 */
@Composable
fun SpeechHistory(open: Boolean, log: List<String>, onOpen: () -> Unit, onClose: () -> Unit) {
    if (!open) {
        Box(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = tr("What I said. Touch and hold to see everything.", "제가 한 말. 길게 눌러 전체 보기")
                    onLongClick { onOpen(); true }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = { UserHands.touched() },
                        onLongPress = { onOpen() },
                    )
                },
        )
        return
    }
    val list = rememberLazyListState()
    LaunchedEffect(log.size) { if (log.isNotEmpty()) list.scrollToItem(0) }
    // Quiet after a while: the history closes itself if left open.
    LaunchedEffect(Unit) {
        delay(15_000)
        onClose()
    }
    LazyColumn(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onPress = { UserHands.touched() }, onTap = { onClose() }) },
        state = list,
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.Bottom),
    ) {
        val newestFirst = log.asReversed()
        itemsIndexed(newestFirst) { i, line ->
            // Each older line rises into place a beat after the one below it.
            val rise = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                delay((i.coerceAtMost(8) * 35).toLong())
                rise.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
            }
            Box(
                Modifier
                    .padding(start = 4.dp, end = 4.dp)
                    .graphicsLayer {
                        alpha = rise.value
                        translationY = (1f - rise.value) * 24.dp.toPx()
                    },
            ) {
                CursorBubble(line, maxLines = 12)
            }
        }
    }
}
