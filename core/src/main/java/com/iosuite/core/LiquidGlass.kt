package com.iosuite.core

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp

/**
 * Design tokens that must be identical in Phone, Contacts and Messages. Each app used to carry its own copy of these
 * numbers (and of [liquidRim]); the copies had already started to drift. Change a value here and all three follow.
 *
 * Geometry follows the iOS 26/27 idea of concentric corners: a card's radius is its parent's radius minus the padding
 * between them, so nested shapes never look pinched.
 */
object IosDesign {
    /** Inset grouped lists and cards (call history, contact fields, settings groups). */
    val CardRadius = 26.dp

    /** Popup / context menus. */
    val MenuRadius = 26.dp

    /** Sheets that rise from the bottom (SIM picker, message options). */
    val SheetRadius = 38.dp

    /** Tiles and thumbnails inside a card: card radius minus the usual 8 dp gutter. */
    val TileRadius = 18.dp

    /** Rows: avatar, row height, and the hairline inset that lines up with the text. */
    val RowHeight = 72.dp
    val RowAvatar = 48.dp
    val ScreenPadding = 16.dp

    /** The glass fills (before the Liquid Glass slider scales their alpha). */
    fun glassFill(dark: Boolean): Color = if (dark) Color(0xB82C2C2E) else Color(0xD1FFFFFF)
    fun menuFill(dark: Boolean): Color = if (dark) Color(0xC7303034) else Color(0xCCF7F7F9)

    /** Slider value 0 (clear) .. 1 (tinted) as a multiplier of the fill alpha; one source for every app. */
    fun clarityFactor(): Float = SuiteGlass.factor()

    fun Color.scaledByClarity(): Color = copy(alpha = (alpha * clarityFactor()).coerceIn(0f, 0.97f))

    /** Shadow strengths of floating glass and of menus. */
    fun glassAmbient(dark: Boolean) = Color.Black.copy(alpha = if (dark) 0.35f else 0.08f)
    fun glassSpot(dark: Boolean) = Color.Black.copy(alpha = if (dark) 0.50f else 0.18f)
    fun menuAmbient(dark: Boolean) = Color.Black.copy(alpha = if (dark) 0.50f else 0.12f)
    fun menuSpot(dark: Boolean) = Color.Black.copy(alpha = if (dark) 0.60f else 0.22f)
}

/**
 * The Liquid Glass edge: a bright specular rim on the top-left and bottom-right that fades through the middle, a soft
 * sheen on the upper part, a hairline, and (new, closer to iOS 27's sharper glass layers) a faint inner shade on the
 * lower-right that gives the pane thickness. Cached per size, drawn behind the content.
 */
fun Modifier.liquidRim(shape: Shape, dark: Boolean, strength: Float = 1f): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return@drawWithCache onDrawBehind { }
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = when (outline) {
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Generic -> outline.path
    }
    val hi = (if (dark) 0.46f else 0.95f) * strength
    val lo = (if (dark) 0.05f else 0.12f) * strength
    val rim = Brush.linearGradient(
        0f to Color.White.copy(alpha = hi.coerceAtMost(1f)),
        0.32f to Color.White.copy(alpha = lo),
        0.68f to Color.White.copy(alpha = lo),
        1f to Color.White.copy(alpha = (hi * 0.72f).coerceAtMost(1f)),
        start = Offset(0f, 0f),
        end = Offset(w, h),
    )
    val sheen = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = (if (dark) 0.10f else 0.26f) * strength), Color.Transparent),
        startY = 0f,
        endY = h * 0.6f,
    )
    val shade = Brush.linearGradient(
        0f to Color.Transparent,
        0.55f to Color.Transparent,
        1f to (if (dark) Color.White.copy(alpha = 0.07f * strength) else Color.Black.copy(alpha = 0.05f * strength)),
        start = Offset(0f, 0f),
        end = Offset(w, h),
    )
    val lens = Brush.linearGradient(
        0f to Color.White.copy(alpha = ((if (dark) 0.20f else 0.42f) * strength).coerceAtMost(1f)),
        0.38f to Color.White.copy(alpha = (if (dark) 0.03f else 0.06f) * strength),
        0.62f to Color.Transparent,
        1f to Color.White.copy(alpha = ((if (dark) 0.12f else 0.26f) * strength).coerceAtMost(1f)),
        start = Offset(0f, 0f),
        end = Offset(w, h),
    )
    val lensStroke = Stroke(6.dp.toPx())
    val rimStroke = Stroke(1.1.dp.toPx())
    val shadeStroke = Stroke(3.dp.toPx())
    val hairStroke = Stroke(0.5.dp.toPx())
    val hair = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
    onDrawBehind {
        drawOutline(outline, brush = sheen)
        clipPath(path) { drawOutline(outline, brush = lens, style = lensStroke) }
        drawOutline(outline, brush = shade, style = shadeStroke)
        drawOutline(outline, color = hair, style = hairStroke)
        drawOutline(outline, brush = rim, style = rimStroke)
    }
}
