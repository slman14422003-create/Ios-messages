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
private fun Modifier.glassCard(shape: androidx.compose.ui.graphics.Shape = CardShape) = clip(shape)
    .background(Color.White.copy(alpha = 0.10f))
    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(0.18f), Color.White.copy(0.04f))), shape)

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
    onDismiss: () -> Unit
) {
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = visible
    if (!shown.currentState && !shown.targetState) return
    BackHandler(enabled = visible, onBack = onDismiss)
    ChromePortal(MenuLayer) {
        AnimatedVisibility(shown, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            // This screen is always dark, whatever the app theme is.
            CompositionLocalProvider(
                LocalDark provides true,
                LocalPalette provides DarkPalette,
                LocalGlassSource provides null
            ) {
                InfoBody(name, address, photo, contactUri, messages, muted, onToggleMute,
                    chatTheme, onChatTheme, onSearch, onImage, onDismiss)
            }
        }
    }
}

@Composable
private fun InfoBody(
    name: String, address: String, photo: String?, contactUri: Uri?, messages: List<Message>,
    muted: Boolean, onToggleMute: () -> Unit, chatTheme: String, onChatTheme: (String) -> Unit,
    onSearch: () -> Unit, onImage: (String) -> Unit, onDismiss: () -> Unit
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val cfg = LocalBubbleConfig.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var tab by remember { mutableIntStateOf(0) }
    var confirmBlock by remember { mutableStateOf(false) }
    var canBlock by remember { mutableStateOf(false) }
    var blocked by remember(address) { mutableStateOf(false) }
    LaunchedEffect(address) {
        withContext(Dispatchers.IO) { Blocking.canBlock(ctx) to Blocking.isBlocked(ctx, address) }
            .let { canBlock = it.first; blocked = it.second }
    }
    val collapse = with(LocalDensity.current) { (scroll.value / 120.dp.toPx()).coerceIn(0f, 1f) }
    val isPhone = address.any { it.isDigit() } && address.none { it.isLetter() }

    // Light status bar icons while the dark sheet is up.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        val wasLight = bars?.isAppearanceLightStatusBars ?: false
        bars?.isAppearanceLightStatusBars = false
        onDispose { bars?.isAppearanceLightStatusBars = wasLight }
    }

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
    fun dial(video: Boolean) {
        runCatching {
            if (!video) app.ios.messages.PhoneLink.call(ctx, address)
            else ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", address, null))
                .putExtra("android.telecom.extra.START_CALL_WITH_VIDEO_STATE", 3))
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).plainClickable {}) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(20.dp))
            Column(Modifier.alpha(1f - collapse), horizontalAlignment = Alignment.CenterHorizontally) {
                Monogram(name, photo, 84)
                Spacer(Modifier.height(10.dp))
                Text(name, color = p.label, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (name != address) Text(address, color = p.secondary, fontSize = 15.sp)
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action(stringResource(R.string.call), isPhone, { PhoneIcon(it) }) { dial(false) }
                Action(stringResource(R.string.ci_video), isPhone, { VideoGlyph(it) }) { dial(true) }
                Action(stringResource(R.string.ci_info), true, { ContactIcon(it) }) {
                    if (contactUri != null) viewContact() else createContact()
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.ci_info, R.string.ci_backgrounds, R.string.ci_photos, R.string.ci_links, R.string.ci_documents)
                    .forEachIndexed { i, label ->
                        Box(
                            Modifier.height(36.dp)
                                .then(if (tab == i) Modifier.glassCard(CircleShape) else Modifier.clip(CircleShape))
                                .plainClickable { tab = i }.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(stringResource(label), color = if (tab == i) p.label else p.secondary,
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
            }
            Spacer(Modifier.height(16.dp))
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
                            if (contactUri == null) {
                                Line(stringResource(R.string.ci_create), p.blue, ::createContact)
                                Hairline()
                                Line(stringResource(R.string.ci_add_existing), p.blue, ::addToExisting)
                            } else Line(stringResource(R.string.contact_view), p.blue, ::viewContact)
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

        // Pinned bar: fades to a solid scrim and takes over the avatar and title as the header scrolls away.
        Box(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(0.96f * collapse), Color.Black.copy(0.80f * collapse))))
                .statusBarsPadding().height(60.dp).padding(horizontal = 12.dp)
        ) {
            GlassCircle(44.dp, Modifier.align(Alignment.CenterStart), onClick = onDismiss) { ChevronLeft(p.label) }
            Row(Modifier.align(Alignment.Center).padding(horizontal = 56.dp).alpha(collapse), verticalAlignment = Alignment.CenterVertically) {
                Monogram(name, photo, 30)
                Spacer(Modifier.width(8.dp))
                Text(name, color = p.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlassCircle(44.dp, Modifier.align(Alignment.CenterEnd), onClick = { if (contactUri != null) viewContact() else createContact() }) {
                Text("+", color = p.label, fontSize = 28.sp, fontWeight = FontWeight.Light)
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
private fun RowScope.Action(label: String, enabled: Boolean, icon: @Composable (Color) -> Unit, onClick: () -> Unit) {
    val tint = if (enabled) LocalPalette.current.blue else LocalPalette.current.tertiary
    Column(
        Modifier.weight(1f).height(60.dp).glassCard(CircleShape)
            .then(if (enabled) Modifier.iosClickable(onClick) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon(tint)
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun VideoGlyph(color: Color) = Canvas(Modifier.size(24.dp, 18.dp)) {
    drawRoundRect(color, size = size.copy(width = size.width * 0.66f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
    drawPath(androidx.compose.ui.graphics.Path().apply {
        moveTo(size.width * 0.70f, size.height * 0.5f)
        lineTo(size.width, size.height * 0.12f)
        lineTo(size.width, size.height * 0.88f)
        close()
    }, color)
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
