package app.ios.messages.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ios.messages.R
import app.ios.messages.data.Translator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Translation popover in the same glass card as the contact bubble: header, language chips, original, result, Copy. */
@Composable
fun TranslateSheet(text: String, visible: Boolean, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val clipboard = LocalClipboardManager.current
    val cfg = LocalConfiguration.current
    val density = LocalDensity.current
    var target by remember { mutableStateOf(Translator.defaultTarget()) }
    var loading by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<Translator.Result?>(null) }

    LaunchedEffect(visible, target) {
        if (!visible) return@LaunchedEffect
        loading = true
        result = withContext(Dispatchers.IO) { Translator.translate(text, target) }
        loading = false
    }

    val anchor = remember(cfg, density) {
        val w = with(density) { cfg.screenWidthDp.dp.toPx() }
        val y = with(density) { (cfg.screenHeightDp * 0.2f).dp.toPx() }
        Rect(0f, y, w, y)
    }

    IosPopover(expanded = visible, onDismissRequest = onDismiss, anchor = anchor, width = 320.dp) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                TranslateIcon(p.blue, Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.msg_translate),
                    color = p.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Translator.targets.forEach { (code, name) ->
                    val on = code == target
                    Text(
                        name,
                        color = if (on) Color.White else p.blue,
                        fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) p.blue else p.fieldFill)
                            .iosClickable(onClick = { target = code })
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.fieldFill).padding(14.dp)
            ) {
                Text(
                    text, color = p.secondary, style = IosType.footnote,
                    maxLines = 3, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                SelectionContainer {
                    Text(
                        when {
                            loading -> stringResource(R.string.translating)
                            result == null -> stringResource(R.string.translate_failed) + if (Translator.lastError.isNotEmpty()) "\n(" + Translator.lastError + ")" else ""
                            else -> result!!.text
                        },
                        color = if (!loading && result == null) Red else p.label,
                        style = IosType.body
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            ContactRow(onClick = {
                result?.let { clipboard.setText(AnnotatedString(it.text)) }
                onDismiss()
            }) {
                CopyIcon(p.blue, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.copy), color = p.blue, fontSize = 16.sp)
            }
        }
    }
}
