package com.phoneuse.ui.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.phoneuse.chat.Attachment
import com.phoneuse.chat.AttachmentFiles
import com.phoneuse.files.AttachmentStore
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Long edge a picture is decoded to; the stored ones are not larger. */
private const val DECODE_PX = 1600

/** The screen as the task left it, under the reply: whole or a part, never cropped again here. A tap opens it large. */
@Composable
fun ReplyPicture(picture: Attachment, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, picture.file) {
        val file = AttachmentFiles.resolve(picture, File(context.filesDir, AttachmentFiles.DIR)) ?: return@produceState
        value = withContext(Dispatchers.IO) { AttachmentStore.thumbnail(file.path, DECODE_PX)?.asImageBitmap() }
    }
    var open by rememberSaveable(picture.id) { mutableStateOf(false) }
    val bitmap = image ?: return
    val shape = RoundedCornerShape(16.dp)
    Image(
        bitmap,
        contentDescription = tr("Picture of the result", "결과 화면"),
        contentScale = ContentScale.Fit,
        modifier = modifier
            .heightIn(max = 380.dp)
            .widthIn(max = 420.dp)
            .aspectRatio(bitmap.width.toFloat() / bitmap.height, matchHeightConstraintsFirst = bitmap.height > bitmap.width)
            .clip(shape)
            .border(1.dp, pu.line, shape)
            .clickable(role = Role.Button, onClickLabel = tr("Open large", "크게 보기")) { open = true },
    )
    if (open) LargePicture(bitmap) { open = false }
}

/** The picture over the whole screen: two fingers make it larger, a tap closes it. */
@Composable
private fun LargePicture(bitmap: ImageBitmap, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        var zoom by remember { mutableFloatStateOf(1f) }
        var moved by remember { mutableStateOf(Offset.Zero) }
        val touch = rememberTransformableState { by, pan, _ ->
            zoom = (zoom * by).coerceIn(1f, 5f)
            moved = if (zoom == 1f) Offset.Zero else moved + pan
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .pointerInput(Unit) { detectTapGestures { onClose() } }
                .transformable(touch),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap,
                contentDescription = tr("Picture of the result", "결과 화면"),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(12.dp).graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = moved.x
                    translationY = moved.y
                },
            )
        }
    }
}
