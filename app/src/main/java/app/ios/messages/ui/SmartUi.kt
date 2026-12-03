package app.ios.messages.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.ios.messages.data.Intel
import kotlinx.coroutines.delay

@Composable
fun SmartReplyBar(replies: List<String>, visible: Boolean, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    AnimatedVisibility(
        visible = visible && replies.isNotEmpty(),
        modifier = modifier,
        enter = fadeIn(Motion.fade(180)) + expandVertically(Motion.layout()),
        exit = fadeOut(Motion.fade(120)) + shrinkVertically(Motion.layout()),
    ) {
        Row(
            // Sits directly under the newest incoming bubble (it is a row of the message list, not a floating bar).
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val shape = RoundedCornerShape(50)
            replies.forEach { r ->
                Text(
                    r,
                    color = p.blue,
                    fontSize = 15.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(shape)
                        .background(p.fieldFill)
                        .iosClickable({ onPick(r) })
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** Phone number currently on the clipboard (re-read shortly after every resume), or null. */
@Composable
fun rememberClipboardNumber(): String? {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    var value by remember { mutableStateOf<String?>(null) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(tick) {
        delay(350)
        value = Intel.clipboardNumber(context)
    }
    return value
}
