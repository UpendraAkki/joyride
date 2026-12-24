package com.phoneuse.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The policy's text between its title and its end, without the web page around it. */
internal fun privacyBody(page: String): String =
    page.substringAfter("</h1>").substringBefore("</main>")

/** The privacy policy, kept in the app so it opens without a connection (the same file is on the website). */
@Composable
internal fun PrivacyText() {
    val c = pu
    val context = LocalContext.current
    val text by produceState<AnnotatedString?>(null, c) {
        value = withContext(Dispatchers.IO) {
            val page = context.assets.open("privacy.html").bufferedReader().use { it.readText() }
            AnnotatedString.fromHtml(privacyBody(page).replace("<h2", "<br><h2"), TextLinkStyles(SpanStyle(color = c.accentText)))
        }
    }
    val id = remember { HostedPlan.installId(context) }
    Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
        text?.let { Text(it, fontSize = 15.sp, lineHeight = 23.sp, color = c.text) }
        if (id != null) {
            Text(
                tr("Your install ID: $id (tap to copy)", "설치 ID: $id (눌러서 복사)"),
                Modifier
                    .padding(top = 14.dp)
                    .clickable(role = Role.Button) {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("ID", id))
                        Toast.makeText(context, tr("Copied", "복사했어요"), Toast.LENGTH_SHORT).show()
                    }
                    .padding(vertical = 10.dp),
                fontSize = 13.sp, lineHeight = 19.sp, color = c.textSub,
            )
        }
    }
}
