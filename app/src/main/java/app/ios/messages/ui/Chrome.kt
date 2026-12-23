package app.ios.messages.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import com.iosuite.core.glass.GlassSource
import kotlin.math.roundToInt

val LocalGlassSource = staticCompositionLocalOf<GlassSource?> { null }

@Stable
class ChromeLayer(
    val z: Int,
    val shift: () -> Float = { 0f },
    val covered: () -> Float = { 0f }
)

val MenuLayer = ChromeLayer(100)

class ChromeEntry(val layer: ChromeLayer, val content: @Composable () -> Unit)

@Stable
class ChromeHost {
    val bars = mutableStateListOf<ChromeEntry>()
    val menus = mutableStateListOf<ChromeEntry>()

    private fun listFor(e: ChromeEntry) = if (e.layer === MenuLayer) menus else bars

    fun add(e: ChromeEntry) {
        val list = listFor(e)
        val at = list.indexOfFirst { it.layer.z > e.layer.z }
        if (at < 0) list.add(e) else list.add(at, e)
    }

    fun remove(e: ChromeEntry) {
        listFor(e).remove(e)
    }
}

val LocalChromeHost = staticCompositionLocalOf<ChromeHost?> { null }
val LocalChromeLayer = staticCompositionLocalOf { ChromeLayer(0) }

@Composable
fun ChromePortal(layer: ChromeLayer = LocalChromeLayer.current, content: @Composable () -> Unit) {
    val host = LocalChromeHost.current
    if (host == null) {
        Box(Modifier.fillMaxSize()) { content() }
        return
    }
    val latest = rememberUpdatedState(content)
    val bubble = rememberUpdatedState(LocalBubbleStyle.current)
    val sent = rememberUpdatedState(LocalSentColor.current)
    val sims = rememberUpdatedState(LocalSims.current)
    val entry = remember(host, layer) {
        ChromeEntry(layer) {
            CompositionLocalProvider(
                LocalSims provides sims.value,
                LocalBubbleStyle provides bubble.value,
                LocalSentColor provides sent.value
            ) { latest.value() }
        }
    }
    DisposableEffect(host, entry) {
        host.add(entry)
        onDispose { host.remove(entry) }
    }
}

@Composable
fun ChromeEntries(entries: List<ChromeEntry>) {
    val dir = rtlSign()
    entries.forEach { e ->
        key(e) {
            val width = remember { mutableIntStateOf(0) }
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { width.intValue = it.width }
                    .drawWithContent {
                        val c = e.layer.covered().coerceIn(0f, 1f)
                        when {
                            c <= 0.001f -> drawContent()
                            c >= 0.999f -> Unit
                            dir > 0f -> clipRect(right = size.width * (1f - c)) { this@drawWithContent.drawContent() }
                            else -> clipRect(left = size.width * c) { this@drawWithContent.drawContent() }
                        }
                    }
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .absoluteOffset {
                            val x = if (e.layer.covered() >= 0.999f) 4f else e.layer.shift()
                            IntOffset((x * width.intValue).roundToInt(), 0)
                        }
                ) { e.content() }
            }
        }
    }
}
