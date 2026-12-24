package app.ios.messages.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.ios.messages.R
import app.ios.messages.data.Blocking
import app.ios.messages.data.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Danger = Color(0xFFFF453A)
private val CardShape = RoundedCornerShape(20.dp)
@Composable
private fun Modifier.glassCard(shape: androidx.compose.ui.graphics.Shape = CardShape): Modifier {
    val dark = LocalDark.current
    return clip(shape)
        .background(if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.05f))
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(if (dark) 0.20f else 0.90f), Color.White.copy(if (dark) 0.04f else 0.30f))), shape)
}

@Composable
internal fun ContactInfoScreen(
    visible: Boolean,
    name: String,
    address: String,
    photo: String?,
    contactUri: Uri?,
    messages: List<Message>,
    muted: Boolean,
    onToggleMute: () -> Unit,
    chatTheme: String,
    onChatTheme: (String) -> Unit,
    onSearch: () -> Unit,
    onImage: (String) -> Unit,
    autoTr: MutableState<String>,
    onDismiss: () -> Unit
) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = visible
    if (!shown.currentState && !shown.targetState) return
    ScreenBlurEffect(visible) // real blur of the chat behind the glass
    BackHandler(enabled = visible, onBack = onDismiss)
    ChromePortal(MenuLayer) {
        AnimatedVisibility(shown, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            CompositionLocalProvider(LocalGlassSource provides null) {
                InfoBody(name, address, photo, contactUri, messages, muted, onToggleMute,
                    chatTheme, onChatTheme, onSearch, onImage, autoTr, onDismiss)
            }
        }
    }
}

@Composable
private fun InfoBody(
    name: String, address: String, photo: String?, contactUri: Uri?, messages: List<Message>,
    muted: Boolean, onToggleMute: () -> Unit, chatTheme: String, onChatTheme: (String) -> Unit,
    onSearch: () -> Unit, onImage: (String) -> Unit, autoTr: MutableState<String>, onDismiss: () -> Unit
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val cfg = LocalBubbleConfig.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var tab by remember { mutableIntStateOf(0) }
    var pickTarget by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    var canBlock by remember { mutableStateOf(false) }
    var blocked by remember(address) { mutableStateOf(false) }
    LaunchedEffect(address) {
        withContext(Dispatchers.IO) { Blocking.canBlock(ctx) to Blocking.isBlocked(ctx, address) }
            .let { canBlock = it.first; blocked = it.second }
    }
    val collapse = with(LocalDensity.current) { (scroll.value / 120.dp.toPx()).coerceIn(0f, 1f) }
    val isPhone = address.any { it.isDigit() } && address.none { it.isLetter() }

    fun setBlocked(value: Boolean) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (value) Blocking.block(ctx, address) else Blocking.unblock(ctx, address)
            }
            if (ok) blocked = value
        }
    }
    fun createContact() {
        onDismiss()
        runCatching {
            if (app.ios.messages.ContactsLink.installed(ctx)) app.ios.messages.ContactsLink.create(ctx, address, null)
            else ctx.startActivity(Intent(ContactsContract.Intents.Insert.ACTION).apply {
                type = ContactsContract.RawContacts.CONTENT_TYPE
                putExtra(if (isPhone) ContactsContract.Intents.Insert.PHONE else ContactsContract.Intents.Insert.NAME, address)
            })
        }
    }
    fun addToExisting() {
        onDismiss()
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
                type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
                if (isPhone) putExtra(ContactsContract.Intents.Insert.PHONE, address)
            })
        }
    }
    fun viewContact() {
        val uri = contactUri ?: return
        onDismiss()
        runCatching {
            if (app.ios.messages.ContactsLink.installed(ctx)) app.ios.messages.ContactsLink.view(ctx, uri, null)
            else ctx.startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
    // More opaque on low-end phones, where the backdrop blur is switched off.
    val glass = p.bg.copy(alpha = if (com.iosuite.core.Tier.low(ctx)) 0.97f else if (LocalDark.current) 0.66f else 0.76f)
    fun edit() { if (contactUri != null) viewContact() else createContact() }

    Box(Modifier.fillMaxSize().background(glass).plainClickable {}) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp)) {
                GlassCircle(44.dp, Modifier.align(Alignment.TopStart), onClick = onDismiss) { ChevronLeft(p.label) }
                Column(Modifier.align(Alignment.TopCenter).padding(horizontal = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Monogram(name, photo, 84 - (32 * collapse).toInt())
                    Spacer(Modifier.height(6.dp))
                    Text(name, color = p.label, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.align(Alignment.TopEnd).height(44.dp).glassCard(CircleShape).plainClickable { edit() }.padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) { Text(stringResource(R.string.ci_edit), color = p.label, fontSize = 16.sp) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.align(Alignment.CenterHorizontally).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.ci_info, R.string.ci_backgrounds, R.string.ci_links, R.string.ci_photos, R.string.ci_documents)
                    .forEachIndexed { index, label ->
                        val page = intArrayOf(0, 1, 3, 2, 4)[index]
                        Box(
                            Modifier.height(36.dp)
                                .then(if (tab == page) Modifier.glassCard(CircleShape) else Modifier.clip(CircleShape))
                                .plainClickable { tab = page }.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(stringResource(label), color = if (tab == page) p.label else p.secondary,
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).navigationBarsPadding().padding(horizontal = 16.dp)) {
            // A minimum height keeps enough room to scroll, so the header can always collapse.
            Column(Modifier.fillMaxWidth().heightIn(min = 600.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (tab) {
                    0 -> {
                        Card {
                            Line(stringResource(R.string.ci_hide_alerts), p.label, onToggleMute) {
                                IosSwitch(muted) { onToggleMute() }
                            }
                        }
                        Card {
                            val on = autoTr.value.isNotEmpty()
                            val toggle = {
                                autoTr.value = if (on) "" else app.ios.messages.data.Translator.defaultTarget()
                                app.ios.messages.data.Prefs(ctx).setAutoTranslate(address, autoTr.value)
                            }
                            Line(stringResource(R.string.ci_auto_translate), p.label, toggle) { IosSwitch(on) { toggle() } }
                            if (on) {
                                Hairline()
                                Line(stringResource(R.string.ci_from), p.label, {}) {
                                    Text(stringResource(R.string.ci_auto), color = p.secondary, fontSize = 17.sp)
                                }
                                Hairline()
                                Line(stringResource(R.string.ci_to), p.label, { pickTarget = !pickTarget }) {
                                    val current = app.ios.messages.data.Translator.targets.firstOrNull { it.first == autoTr.value }?.second.orEmpty()
                                    Text("$current  \u203A", color = p.secondary, fontSize = 17.sp)
                                }
                                if (pickTarget) app.ios.messages.data.Translator.targets.forEach { (code, label) ->
                                    Hairline()
                                    Line(label, p.blue, {
                                        autoTr.value = code
                                        app.ios.messages.data.Prefs(ctx).setAutoTranslate(address, code)
                                        pickTarget = false
                                    })
                                }
                            }
                        }
                        Card {
                            if (isPhone) {
                                Line(stringResource(R.string.call), p.blue, { runCatching { app.ios.messages.PhoneLink.call(ctx, address) } })
                                Hairline()
                            }
                            if (contactUri == null) {
                                Line(stringResource(R.string.ci_create), p.blue, ::createContact)
                                Hairline()
                                Line(stringResource(R.string.ci_add_existing), p.blue, ::addToExisting)
                            } else Line(stringResource(R.string.ci_show_contacts), p.blue, ::viewContact)
                        }
                        Card {
                            Line(stringResource(R.string.search_in_chat), p.blue, { onDismiss(); onSearch() })
                            Hairline()
                            Line(stringResource(R.string.copy_number), p.blue, { clipboard.setText(AnnotatedString(address)) })
                        }
                        if (canBlock) Card {
                            Line(
                                stringResource(if (blocked) R.string.unblock_caller else R.string.ci_block),
                                if (blocked) p.blue else Danger,
                                { if (blocked) setBlocked(false) else confirmBlock = true }
                            )
                        }
                    }
                    1 -> Card {
                        ThemeSwatches(chatTheme, cfg.hue, onChatTheme)
                        Hairline()
                        Line(stringResource(R.string.chat_theme_default), p.blue, { onChatTheme("") })
                    }
                    2 -> {
                        val images = remember(messages) { messages.asReversed().flatMap { it.images } }
                        if (images.isEmpty()) Empty(R.string.ci_no_photos)
                        else Card {
                            images.take(30).forEachIndexed { i, uri ->
                                if (i > 0) Hairline()
                                Line(stringResource(R.string.ci_photo_n, i + 1), p.blue, { onDismiss(); onImage(uri) })
                            }
                        }
                    }
                    3 -> {
                        val links = remember(messages) {
                            messages.asReversed().flatMap { m ->
                                val found = android.util.Patterns.WEB_URL.matcher(m.body)
                                buildList { while (found.find()) add(found.group()) }
                            }.distinct().take(50)
                        }
                        if (links.isEmpty()) Empty(R.string.ci_no_links)
                        else Card {
                            links.forEachIndexed { i, url ->
                                if (i > 0) Hairline()
                                Line(url, p.blue, {
                                    val full = if (url.contains("://")) url else "https://$url"
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(full))) }
                                })
                            }
                        }
                    }
                    else -> Empty(R.string.ci_no_documents)
                }
            }
        }

        }

        if (confirmBlock) IosAlert(
            title = stringResource(R.string.ci_block),
            message = name,
            actions = listOf(
                AlertAction(stringResource(R.string.cancel), bold = true, onClick = { confirmBlock = false }),
                AlertAction(stringResource(R.string.ci_block), destructive = true, onClick = { confirmBlock = false; setBlocked(true) })
            ),
            onDismiss = { confirmBlock = false }
        )
    }
}

@Composable
private fun Monogram(name: String, photo: String?, size: Int) {
    if (photo != null) Avatar(name, size.dp, photo)
    else Box(Modifier.size(size.dp).glassCard(CircleShape), contentAlignment = Alignment.Center) {
        val letter = name.firstOrNull { it.isLetter() }?.uppercase() ?: "#"
        Text(letter, color = Color.White, fontSize = (size * 0.45f).sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().glassCard(), content = content)

@Composable
private fun Line(text: String, color: Color, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).iosClickable(onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = color, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun Hairline() = Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.6.dp).background(LocalPalette.current.separator))

@Composable
private fun Empty(text: Int) = Text(
    stringResource(text), color = LocalPalette.current.secondary, fontSize = 15.sp,
    modifier = Modifier.fillMaxWidth().padding(top = 32.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center
)
