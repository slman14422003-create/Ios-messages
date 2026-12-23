package app.ios.messages.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Menu row in the iOS 26/27 context-menu style: icon first, then the label, no hairlines inside a group.
 * Groups are separated with [IosGroupGap].
 */
@Composable
fun IosActionRow(
    label: String,
    destructive: Boolean = false,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit
) {
    val p = LocalPalette.current
    val c = if (destructive) Red else p.label
    Row(
        Modifier
            .fillMaxWidth()
            .menuClickable(onClick)
            .heightIn(min = 50.dp)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = c, style = IosType.body, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(14.dp))
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { icon(c) }
    }
}

/** Thick band between two groups of a menu (the gap in front of "Ask Siri" in iOS). */
@Composable
fun IosGroupGap() {
    val dark = LocalDark.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(7.dp)
            .background((if (dark) Color.White else Color.Black).copy(alpha = 0.06f))
    )
}

private val ReactionEmojis = listOf(
    "\u2764\uFE0F", "\uD83D\uDC4D", "\uD83D\uDC4E", "\uD83D\uDE02", "\u203C\uFE0F", "\u2753"
)

/** The row of quick reactions that floats above a long-pressed message. */
@Composable
fun ReactionBar(onPick: (String) -> Unit) {
    val dark = LocalDark.current
    Row(
        Modifier
            .menuSurface(RoundedCornerShape(50), dark)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ReactionEmojis.forEach { e ->
            val src = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .size(42.dp)
                    .springPress(src, 0.78f)
                    .clip(CircleShape)
                    .clickable(interactionSource = src, indication = null) { onPick(e) },
                contentAlignment = Alignment.Center
            ) { Text(e, fontSize = 25.sp) }
        }
    }
}

/** Starts the system speech recogniser and hands back what was said. Returns the function that opens it. */
@Composable
fun rememberVoiceInput(onText: (String) -> Unit): () -> Unit {
    val cb by rememberUpdatedState(onText)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val t = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == android.app.Activity.RESULT_OK && !t.isNullOrBlank()) cb(t)
    }
    return remember(launcher) {
        {
            runCatching {
                launcher.launch(
                    Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                    }
                )
            }
            Unit
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Icons (drawn, 22-24dp), colours come from the caller so destructive rows can tint them.
// ---------------------------------------------------------------------------------------------

@Composable
fun ReplyIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.9.dp.toPx()
        val head = Path().apply {
            moveTo(w * 0.40f, h * 0.18f)
            lineTo(w * 0.12f, h * 0.46f)
            lineTo(w * 0.40f, h * 0.74f)
        }
        val tail = Path().apply {
            moveTo(w * 0.14f, h * 0.46f)
            lineTo(w * 0.56f, h * 0.46f)
            quadraticBezierTo(w * 0.90f, h * 0.46f, w * 0.90f, h * 0.84f)
        }
        val st = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(head, color, style = st)
        drawPath(tail, color, style = st)
    }
}

@Composable
fun TranslateIcon(color: Color, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(modifier.size(24.dp)) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .size(16.dp)
                .border(1.6.dp, color, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) { Text("A", color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(color),
            contentAlignment = Alignment.Center
        ) { Text("\u6587", color = p.bg, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
    }
}

/** Two crossing corner brackets, the "Select" glyph of the iOS menu. */
@Composable
fun SelectIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.9.dp.toPx()
        val st = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(
            Path().apply {
                moveTo(w * 0.28f, h * 0.06f)
                lineTo(w * 0.28f, h * 0.72f)
                lineTo(w * 0.94f, h * 0.72f)
            }, color, style = st
        )
        drawPath(
            Path().apply {
                moveTo(w * 0.06f, h * 0.28f)
                lineTo(w * 0.72f, h * 0.28f)
                lineTo(w * 0.72f, h * 0.94f)
            }, color, style = st
        )
    }
}

@Composable
fun MoreCircleIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.7.dp.toPx()
        drawCircle(color, radius = w * 0.46f, center = Offset(w / 2, h / 2), style = Stroke(sw))
        val r = 1.5.dp.toPx()
        drawCircle(color, r, Offset(w * 0.30f, h / 2))
        drawCircle(color, r, Offset(w * 0.50f, h / 2))
        drawCircle(color, r, Offset(w * 0.70f, h / 2))
    }
}

@Composable
fun PinIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.8.dp.toPx()
        rotate(45f) {
            drawRoundRect(
                color,
                topLeft = Offset(w * 0.34f, h * 0.0f),
                size = Size(w * 0.32f, h * 0.40f),
                cornerRadius = CornerRadius(w * 0.08f),
                style = Stroke(sw)
            )
            drawLine(color, Offset(w * 0.20f, h * 0.40f), Offset(w * 0.80f, h * 0.40f), sw, StrokeCap.Round)
            drawLine(color, Offset(w * 0.50f, h * 0.40f), Offset(w * 0.50f, h * 0.96f), sw, StrokeCap.Round)
        }
    }
}

/** Three shortening lines inside the round filter button (iOS 26 Messages). */
@Composable
fun FilterIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 2.2.dp.toPx()
        fun line(y: Float, len: Float) =
            drawLine(color, Offset(w * (0.5f - len / 2), y), Offset(w * (0.5f + len / 2), y), sw, StrokeCap.Round)
        line(h * 0.26f, 0.86f)
        line(h * 0.50f, 0.58f)
        line(h * 0.74f, 0.30f)
    }
}

/** The audio waveform that sits in the empty message field. */
@Composable
fun WaveformIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = 22.dp, height = 22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 2.2.dp.toPx()
        val heights = floatArrayOf(0.30f, 0.62f, 0.94f, 0.62f, 0.30f)
        heights.forEachIndexed { i, f ->
            val x = w * (0.10f + 0.20f * i)
            drawLine(color, Offset(x, h * (0.5f - f / 2)), Offset(x, h * (0.5f + f / 2)), sw, StrokeCap.Round)
        }
    }
}
