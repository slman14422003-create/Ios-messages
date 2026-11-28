package app.ios.messages.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

@Composable
fun ChevronLeft(color: Color, modifier: Modifier = Modifier) {
    val flip = rtlSign()
    Canvas(modifier.size(width = 13.dp, height = 22.dp).graphicsLayer { scaleX = flip }) {
        val sw = 2.8.dp.toPx()
        val path = Path().apply {
            moveTo(size.width - sw / 2, sw / 2)
            lineTo(sw / 2, size.height / 2)
            lineTo(size.width - sw / 2, size.height - sw / 2)
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ChevronRight(color: Color, modifier: Modifier = Modifier, width: Int = 8, height: Int = 14, stroke: Float = 2f) {
    val flip = rtlSign()
    Canvas(modifier.size(width.dp, height.dp).graphicsLayer { scaleX = flip }) {
        val sw = stroke.dp.toPx()
        val path = Path().apply {
            moveTo(sw / 2, sw / 2)
            lineTo(size.width - sw / 2, size.height / 2)
            lineTo(sw / 2, size.height - sw / 2)
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PlusIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(18.dp)) {
        val sw = 2.2.dp.toPx()
        val m = size.width * 0.12f
        drawLine(color, Offset(m, size.height / 2), Offset(size.width - m, size.height / 2), sw, StrokeCap.Round)
        drawLine(color, Offset(size.width / 2, m), Offset(size.width / 2, size.height - m), sw, StrokeCap.Round)
    }
}

@Composable
fun SendArrow(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(28.dp)) {
        val w = size.width
        val h = size.height
        val sw = 2.4.dp.toPx()
        drawLine(color, Offset(w / 2, h * 0.76f), Offset(w / 2, h * 0.27f), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.31f, h * 0.45f)
            lineTo(w / 2, h * 0.26f)
            lineTo(w * 0.69f, h * 0.45f)
        }
        drawPath(head, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SearchIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(15.dp)) {
        val sw = 1.8.dp.toPx()
        val w = size.width
        drawCircle(color, radius = w * 0.31f, center = Offset(w * 0.42f, w * 0.42f), style = Stroke(sw))
        drawLine(color, Offset(w * 0.66f, w * 0.66f), Offset(w * 0.92f, w * 0.92f), sw, StrokeCap.Round)
    }
}

@Composable
fun ComposeIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val sw = 2.dp.toPx()
        val box = Path().apply {
            moveTo(w * 0.58f, h * 0.12f)
            lineTo(w * 0.30f, h * 0.12f)
            quadraticBezierTo(w * 0.12f, h * 0.12f, w * 0.12f, h * 0.30f)
            lineTo(w * 0.12f, h * 0.70f)
            quadraticBezierTo(w * 0.12f, h * 0.88f, w * 0.30f, h * 0.88f)
            lineTo(w * 0.70f, h * 0.88f)
            quadraticBezierTo(w * 0.88f, h * 0.88f, w * 0.88f, h * 0.70f)
            lineTo(w * 0.88f, h * 0.42f)
        }
        drawPath(box, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.45f, h * 0.56f), Offset(w * 0.86f, h * 0.15f), sw * 1.3f, StrokeCap.Round)
    }
}

@Composable
fun CheckMark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(16.dp)) {
        val sw = size.width * 0.14f
        val path = Path().apply {
            moveTo(size.width * 0.12f, size.height * 0.54f)
            lineTo(size.width * 0.40f, size.height * 0.80f)
            lineTo(size.width * 0.88f, size.height * 0.20f)
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun GearIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val c = center
        val w = size.width
        val sw = 1.8.dp.toPx()
        val tipR = w * 0.46f
        val rootR = w * 0.35f
        val path = Path()
        val teeth = 8
        val pts = listOf(-17f to rootR, -9f to tipR, 9f to tipR, 17f to rootR)
        for (k in 0 until teeth) {
            val base = k * 360f / teeth
            pts.forEachIndexed { idx, (d, r) ->
                val rad = Math.toRadians((base + d - 90f).toDouble())
                val x = c.x + (r * kotlin.math.cos(rad)).toFloat()
                val y = c.y + (r * kotlin.math.sin(rad)).toFloat()
                if (k == 0 && idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
        }
        path.close()
        drawPath(path, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawCircle(color, radius = w * 0.15f, center = c, style = Stroke(sw))
    }
}

@Composable
fun BellSlash(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(13.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.3.dp.toPx()
        val bell = Path().apply {
            moveTo(w * 0.18f, h * 0.74f)
            cubicTo(w * 0.30f, h * 0.64f, w * 0.28f, h * 0.50f, w * 0.30f, h * 0.40f)
            cubicTo(w * 0.32f, h * 0.20f, w * 0.68f, h * 0.20f, w * 0.70f, h * 0.40f)
            cubicTo(w * 0.72f, h * 0.50f, w * 0.70f, h * 0.64f, w * 0.82f, h * 0.74f)
            close()
        }
        drawPath(bell, color, style = Stroke(sw, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.08f, h * 0.10f), Offset(w * 0.92f, h * 0.92f), sw, StrokeCap.Round)
    }
}

@Composable
fun MicIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.6.dp.toPx()
        drawRoundRect(
            color,
            topLeft = Offset(w * 0.35f, h * 0.04f),
            size = androidx.compose.ui.geometry.Size(w * 0.30f, h * 0.52f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.15f),
            style = Stroke(sw)
        )
        drawArc(
            color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.2f, h * 0.22f),
            size = androidx.compose.ui.geometry.Size(w * 0.6f, h * 0.52f),
            style = Stroke(sw, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(w / 2, h * 0.74f), Offset(w / 2, h * 0.94f), sw, StrokeCap.Round)
    }
}

@Composable
fun EmojiIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val sw = 1.6.dp.toPx()
        val c = Offset(w / 2, w / 2)
        drawCircle(color, radius = w * 0.43f, center = c, style = Stroke(sw))
        drawCircle(color, radius = w * 0.055f, center = Offset(w * 0.37f, w * 0.40f))
        drawCircle(color, radius = w * 0.055f, center = Offset(w * 0.63f, w * 0.40f))
        drawArc(
            color,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(w * 0.27f, w * 0.30f),
            size = androidx.compose.ui.geometry.Size(w * 0.46f, w * 0.42f),
            style = Stroke(sw, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun BackspaceIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.6.dp.toPx()
        val body = Path().apply {
            moveTo(w * 0.34f, h * 0.22f)
            lineTo(w * 0.90f, h * 0.22f)
            lineTo(w * 0.90f, h * 0.78f)
            lineTo(w * 0.34f, h * 0.78f)
            lineTo(w * 0.08f, h * 0.50f)
            close()
        }
        drawPath(body, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.48f, h * 0.38f), Offset(w * 0.74f, h * 0.62f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.74f, h * 0.38f), Offset(w * 0.48f, h * 0.62f), sw, StrokeCap.Round)
    }
}

@Composable
fun BubbleIcon(color: Color, modifier: Modifier = Modifier, dot: Boolean = false) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.7.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.50f, h * 0.14f)
            cubicTo(w * 0.78f, h * 0.14f, w * 0.94f, h * 0.30f, w * 0.94f, h * 0.48f)
            cubicTo(w * 0.94f, h * 0.66f, w * 0.78f, h * 0.80f, w * 0.52f, h * 0.80f)
            cubicTo(w * 0.44f, h * 0.80f, w * 0.38f, h * 0.79f, w * 0.32f, h * 0.77f)
            cubicTo(w * 0.26f, h * 0.84f, w * 0.16f, h * 0.88f, w * 0.08f, h * 0.88f)
            cubicTo(w * 0.14f, h * 0.82f, w * 0.17f, h * 0.76f, w * 0.17f, h * 0.70f)
            cubicTo(w * 0.09f, h * 0.64f, w * 0.06f, h * 0.56f, w * 0.06f, h * 0.48f)
            cubicTo(w * 0.06f, h * 0.30f, w * 0.22f, h * 0.14f, w * 0.50f, h * 0.14f)
            close()
        }
        drawPath(path, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (dot) drawCircle(color, radius = w * 0.11f, center = Offset(w * 0.84f, h * 0.16f))
    }
}


@Composable
fun CameraIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val sw = 1.8.dp.toPx()
        val w = size.width
        val body = Path().apply {
            moveTo(w * 0.10f, w * 0.30f)
            lineTo(w * 0.30f, w * 0.30f)
            lineTo(w * 0.38f, w * 0.18f)
            lineTo(w * 0.62f, w * 0.18f)
            lineTo(w * 0.70f, w * 0.30f)
            lineTo(w * 0.90f, w * 0.30f)
            lineTo(w * 0.90f, w * 0.80f)
            lineTo(w * 0.10f, w * 0.80f)
            close()
        }
        drawPath(body, color, style = Stroke(sw, join = StrokeJoin.Round))
        drawCircle(color, radius = w * 0.17f, center = Offset(w * 0.5f, w * 0.55f), style = Stroke(sw))
    }
}

@Composable
fun PhotoIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val sw = 1.8.dp.toPx()
        val w = size.width
        drawRoundRect(
            color,
            topLeft = Offset(w * 0.10f, w * 0.14f),
            size = Size(w * 0.80f, w * 0.72f),
            cornerRadius = CornerRadius(w * 0.12f),
            style = Stroke(sw)
        )
        drawCircle(color, radius = w * 0.07f, center = Offset(w * 0.34f, w * 0.34f), style = Stroke(sw))
        val hills = Path().apply {
            moveTo(w * 0.10f, w * 0.72f)
            lineTo(w * 0.38f, w * 0.50f)
            lineTo(w * 0.58f, w * 0.66f)
            lineTo(w * 0.70f, w * 0.56f)
            lineTo(w * 0.90f, w * 0.72f)
        }
        drawPath(hills, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
    }
}

@Composable
fun ContactIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val sw = 1.8.dp.toPx()
        val w = size.width
        drawCircle(color, radius = w * 0.40f, center = center, style = Stroke(sw))
        drawCircle(color, radius = w * 0.11f, center = Offset(w * 0.5f, w * 0.42f), style = Stroke(sw))
        val sh = Path().apply {
            moveTo(w * 0.27f, w * 0.74f)
            cubicTo(w * 0.32f, w * 0.58f, w * 0.68f, w * 0.58f, w * 0.73f, w * 0.74f)
        }
        drawPath(sh, color, style = Stroke(sw, cap = StrokeCap.Round))
    }
}

@Composable
fun LocationIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val sw = 1.8.dp.toPx()
        val w = size.width
        val arrow = Path().apply {
            moveTo(w * 0.86f, w * 0.14f)
            lineTo(w * 0.14f, w * 0.44f)
            lineTo(w * 0.50f, w * 0.50f)
            lineTo(w * 0.56f, w * 0.86f)
            close()
        }
        drawPath(arrow, color, style = Stroke(sw, join = StrokeJoin.Round))
    }
}


@Composable
fun PhoneIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        val path = Path().apply {
            moveTo(w * 0.26f, w * 0.12f)
            cubicTo(w * 0.32f, w * 0.10f, w * 0.36f, w * 0.14f, w * 0.40f, w * 0.24f)
            cubicTo(w * 0.43f, w * 0.31f, w * 0.38f, w * 0.34f, w * 0.34f, w * 0.38f)
            cubicTo(w * 0.40f, w * 0.50f, w * 0.50f, w * 0.60f, w * 0.62f, w * 0.66f)
            cubicTo(w * 0.66f, w * 0.62f, w * 0.69f, w * 0.57f, w * 0.76f, w * 0.60f)
            cubicTo(w * 0.86f, w * 0.64f, w * 0.90f, w * 0.68f, w * 0.88f, w * 0.74f)
            cubicTo(w * 0.84f, w * 0.86f, w * 0.74f, w * 0.90f, w * 0.62f, w * 0.86f)
            cubicTo(w * 0.36f, w * 0.78f, w * 0.18f, w * 0.56f, w * 0.12f, w * 0.30f)
            cubicTo(w * 0.10f, w * 0.20f, w * 0.16f, w * 0.14f, w * 0.26f, w * 0.12f)
            close()
        }
        drawPath(path, color, style = Stroke(sw, join = StrokeJoin.Round))
    }
}

@Composable
fun CopyIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        drawRoundRect(color, Offset(w * 0.30f, w * 0.30f), Size(w * 0.56f, w * 0.56f), CornerRadius(w * 0.10f), style = Stroke(sw))
        val back = Path().apply {
            moveTo(w * 0.20f, w * 0.66f)
            lineTo(w * 0.20f, w * 0.20f)
            lineTo(w * 0.66f, w * 0.20f)
        }
        drawPath(back, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
    }
}


@Composable
fun TrashIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        drawLine(color, Offset(w * 0.14f, w * 0.26f), Offset(w * 0.86f, w * 0.26f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.38f, w * 0.26f), Offset(w * 0.40f, w * 0.14f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.62f, w * 0.26f), Offset(w * 0.60f, w * 0.14f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.40f, w * 0.14f), Offset(w * 0.60f, w * 0.14f), sw, StrokeCap.Round)
        val body = Path().apply {
            moveTo(w * 0.22f, w * 0.26f)
            lineTo(w * 0.27f, w * 0.84f)
            lineTo(w * 0.73f, w * 0.84f)
            lineTo(w * 0.78f, w * 0.26f)
        }
        drawPath(body, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
        drawLine(color, Offset(w * 0.42f, w * 0.40f), Offset(w * 0.43f, w * 0.70f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.58f, w * 0.40f), Offset(w * 0.57f, w * 0.70f), sw, StrokeCap.Round)
    }
}

@Composable
fun PencilIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val sw = 1.8.dp.toPx()
        val w = size.width
        val body = Path().apply {
            moveTo(w * 0.18f, w * 0.82f)
            lineTo(w * 0.24f, w * 0.60f)
            lineTo(w * 0.66f, w * 0.18f)
            lineTo(w * 0.82f, w * 0.34f)
            lineTo(w * 0.40f, w * 0.76f)
            close()
        }
        drawPath(body, color, style = Stroke(sw, join = StrokeJoin.Round))
        drawLine(color, Offset(w * 0.58f, w * 0.26f), Offset(w * 0.74f, w * 0.42f), strokeWidth = sw)
    }
}


/** Bell (optionally crossed out): mute / unmute a conversation. */
@Composable
fun BellIcon(color: Color, modifier: Modifier = Modifier, slashed: Boolean = false) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.7.dp.toPx()
        val body = Path().apply {
            moveTo(w * 0.22f, h * 0.72f)
            cubicTo(w * 0.31f, h * 0.65f, w * 0.30f, h * 0.56f, w * 0.30f, h * 0.44f)
            cubicTo(w * 0.30f, h * 0.27f, w * 0.40f, h * 0.18f, w * 0.50f, h * 0.18f)
            cubicTo(w * 0.60f, h * 0.18f, w * 0.70f, h * 0.27f, w * 0.70f, h * 0.44f)
            cubicTo(w * 0.70f, h * 0.56f, w * 0.69f, h * 0.65f, w * 0.78f, h * 0.72f)
            close()
        }
        drawPath(body, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val clapper = Path().apply {
            moveTo(w * 0.42f, h * 0.80f)
            quadraticBezierTo(w * 0.50f, h * 0.90f, w * 0.58f, h * 0.80f)
        }
        drawPath(clapper, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (slashed) {
            drawLine(color, Offset(w * 0.16f, h * 0.12f), Offset(w * 0.84f, h * 0.88f), sw * 1.2f, cap = StrokeCap.Round)
        }
    }
}
