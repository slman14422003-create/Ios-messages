package app.ios.messages.ui

import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.stringResource
import app.ios.messages.R

import androidx.compose.ui.text.withStyle

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.roundToInt
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ios.messages.data.Conversation
import app.ios.messages.data.SimInfo

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationsScreen(
    conversations: List<Conversation>,
    sims: List<SimInfo> = emptyList(),
    pinned: Set<Long>,
    muted: Set<Long>,
    isDefault: Boolean,
    hasPermission: Boolean,
    onOpen: (Conversation) -> Unit,
    onCompose: () -> Unit,
    onSettings: () -> Unit,
    onDelete: (List<Long>) -> Unit,
    onMarkRead: (List<Long>) -> Unit,
    onMarkUnread: (List<Long>) -> Unit = {},
    trash: List<app.ios.messages.data.TrashItem> = emptyList(),
    onRestoreTrash: (String) -> Unit = {},
    onPurgeTrash: (String) -> Unit = {},
    onPurgeAllTrash: () -> Unit = {},
    onRestoreAllTrash: () -> Unit = {},
    onTogglePin: (Long) -> Unit,
    onToggleMute: (Long) -> Unit,
    loadPreview: suspend (Long) -> List<app.ios.messages.data.Message> = { emptyList() },
    onMakeDefault: () -> Unit,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val p = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var filterIdx by rememberSaveable { mutableIntStateOf(0) }
    var simFilter by rememberSaveable { mutableIntStateOf(-1) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var editMenu by remember { mutableStateOf(false) }
    var filterMenu by remember { mutableStateOf(false) }
    var rowMenu by remember { mutableStateOf<Long?>(null) }
    var trashSel by remember { mutableStateOf<app.ios.messages.data.TrashItem?>(null) }
    var confirmPurgeAll by remember { mutableStateOf(false) }
    val thud = rememberThud()
    val tick = rememberTick()
    var confirmDelete by remember { mutableStateOf<List<Long>?>(null) }
    val rowCoords = remember { HashMap<Long, androidx.compose.ui.layout.LayoutCoordinates>() }

    val filtered = remember(conversations, filterIdx, simFilter, query) {
        val nq = if (query.isBlank()) "" else app.ios.messages.data.Intel.normalize(query.trim())
        if (filterIdx == 4) emptyList() else conversations.filter { c ->
            val pass = when (filterIdx) {
                1 -> c.unread > 0
                2 -> !c.known
                3 -> c.subId == simFilter
                else -> true
            }
            val digits = query.filter { it.isDigit() }
            pass && (query.isBlank() || c.name.contains(query, true) || c.snippet.contains(query, true) ||
                (digits.length >= 3 && c.address.filter { it.isDigit() }.contains(digits)) ||
                (nq.isNotEmpty() && app.ios.messages.data.Intel.normalize(c.name).contains(nq)))
        }
    }
    val pins = remember(filtered, pinned, query) {
        if (query.isBlank()) filtered.filter { it.threadId in pinned } else emptyList()
    }
    val rest = remember(filtered, pinned, query) {
        if (query.isBlank()) filtered.filter { it.threadId !in pinned } else filtered
    }
    val title = when (filterIdx) {
        1 -> stringResource(R.string.unread_messages)
        2 -> stringResource(R.string.unknown_senders)
        3 -> sims.firstOrNull { it.subId == simFilter }?.label ?: stringResource(R.string.messages)
        4 -> stringResource(R.string.recently_deleted)
        else -> stringResource(R.string.messages)
    }

    val listState = rememberLazyListState()
    val collapsePx = with(LocalDensity.current) { 52.dp.toPx() }
    val collapse by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex >= 1) 1f
            else (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
        }
    }
    val barRampPx = with(LocalDensity.current) { 10.dp.toPx() }
    val barAmount by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex >= 1) 1f
            else (listState.firstVisibleItemScrollOffset / barRampPx).coerceIn(0f, 1f)
        }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val liveTop = remember { LiveBlur() }
    var headerH by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var selBarH by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val blurPx = with(LocalDensity.current) { 22.dp.toPx() }
    val fadeTail = with(LocalDensity.current) { 20.dp.toPx() }

    fun toggle(id: Long) {
        selected = if (id in selected) selected - id else selected + id
    }

    fun endSelecting() {
        selecting = false
        selected = emptySet()
    }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .liveBlurEdges(
                    liveTop,
                    { headerH + fadeTail }, { barAmount },
                    { selBarH }, { if (selecting) 1f else 0f },
                    p.bg, p.bar.copy(alpha = 0.7f), blurPx, fade = true
                ),
            contentPadding = PaddingValues(top = with(LocalDensity.current) { headerH.toDp() }.coerceAtLeast(top + 60.dp), bottom = bottom + if (selecting) 56.dp else 104.dp)
        ) {
            item(key = "top_gap") { Spacer(Modifier.height(2.dp)) }

            if (!hasPermission) {
                item(key = "perm") {
                    Banner(
                        stringResource(R.string.perm_banner),
                        stringResource(R.string.allow), onGrant, stringResource(R.string.open_app_settings), onOpenSettings
                    )
                }
            } else if (!isDefault) {
                item(key = "default") {
                    Banner(stringResource(R.string.default_banner), stringResource(R.string.set_default), onMakeDefault)
                }
            }

            if (pins.isNotEmpty()) {
                item(key = "pins") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        pins.chunked(3).forEach { rowItems ->
                            Row(Modifier.fillMaxWidth()) {
                                rowItems.forEach { c ->
                                    PinTile(
                                        c = c,
                                        modifier = Modifier.weight(1f),
                                        onClick = { if (selecting) toggle(c.threadId) else onOpen(c) },
                                        onLongClick = { if (!selecting) { thud(); rowMenu = c.threadId } },
                                        menu = {
                                            RowMenu(
                                                c, true, c.threadId in muted, isDefault, rowMenu == c.threadId,
                                                onDismiss = { rowMenu = null },
                                                onToggleMute = { onToggleMute(c.threadId) },
                                                onTogglePin = { onTogglePin(c.threadId) },
                                                onMarkRead = { onMarkRead(listOf(c.threadId)) },
                                                onDelete = { confirmDelete = listOf(c.threadId) }
                                            )
                                        }
                                    )
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                item(key = "pins_sep") { Hairline(Modifier.padding(start = 16.dp)) }
            }

            items(rest, key = { it.threadId }, contentType = { "conv" }) { c ->
                androidx.compose.runtime.DisposableEffect(c.threadId) { onDispose { rowCoords.remove(c.threadId) } }
                val state = rememberSwipeToDismissBoxState(
                    positionalThreshold = { it * 0.5f },
                    confirmValueChange = { v ->
                        when {
                            v == SwipeToDismissBoxValue.EndToStart -> {
                                if (isDefault) confirmDelete = listOf(c.threadId)
                                false
                            }
                            v == SwipeToDismissBoxValue.StartToEnd -> {
                                tick(); onTogglePin(c.threadId); false
                            }
                            else -> false
                        }
                    }
                )
                SwipeToDismissBox(
                    state = state,
                    modifier = Modifier.animateItemPlacement(Motion.layout()),
                    enableDismissFromStartToEnd = !selecting,
                    enableDismissFromEndToStart = !selecting,
                    backgroundContent = {
                        val toPin = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(if (toPin) PinOrange else Red)
                                .padding(horizontal = 24.dp),
                            contentAlignment = if (toPin) Alignment.CenterStart else Alignment.CenterEnd
                        ) {
                            Text(
                                if (toPin) (if (c.threadId in pinned) stringResource(R.string.unpin) else stringResource(R.string.pin)) else stringResource(R.string.delete),
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                ) {
                    Box(
                        Modifier
                            .background(p.bg)
                            .onPlaced { rowCoords[c.threadId] = it }
                    ) {
                        ConversationRow(
                            c = c,
                            selecting = selecting,
                            selected = c.threadId in selected,
                            muted = c.threadId in muted,
                            sims = sims,
                            onClick = { if (selecting) toggle(c.threadId) else onOpen(c) },
                            onLongClick = { if (!selecting) { thud(); rowMenu = c.threadId } }
                        )
                    }
                }
            }

            if (filterIdx == 4) {
                if (trash.isEmpty()) {
                    item(key = "trashEmpty") {
                        Text(
                            stringResource(R.string.no_recently_deleted),
                            color = p.secondary,
                            fontSize = 20.sp,
                            modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
                if (trash.isNotEmpty()) {
                    item(key = "trashActions") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                stringResource(R.string.recover_all),
                                color = p.blue,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { onRestoreAllTrash() }.padding(vertical = 8.dp)
                            )
                            Text(
                                stringResource(R.string.delete_all),
                                color = Red,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { confirmPurgeAll = true }.padding(vertical = 8.dp)
                            )
                        }
                    }
                }
                items(trash, key = { "t" + it.id }, contentType = { "trash" }) { t ->
                    TrashRow(t) { trashSel = t }
                }
            }

            if (filterIdx != 4 && filtered.isEmpty() && hasPermission) {
                item(key = "empty") {
                    Text(
                        if (query.isBlank()) stringResource(R.string.no_messages) else stringResource(R.string.no_results),
                        color = p.secondary,
                        fontSize = 20.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        if (confirmPurgeAll) {
            IosAlert(
                title = stringResource(R.string.delete_all),
                message = stringResource(R.string.delete_all_trash_msg),
                actions = listOf(
                    AlertAction(stringResource(R.string.delete_permanently), destructive = true, onClick = { confirmPurgeAll = false; onPurgeAllTrash() }),
                    AlertAction(stringResource(R.string.cancel), bold = true, onClick = { confirmPurgeAll = false })
                ),
                onDismiss = { confirmPurgeAll = false }
            )
        }

        trashSel?.let { t ->
            IosAlert(
                title = t.name,
                message = stringResource(R.string.trash_days_left, app.ios.messages.data.TrashStore.daysLeft(t)),
                actions = listOf(
                    AlertAction(stringResource(R.string.recover), bold = true, onClick = { trashSel = null; onRestoreTrash(t.id) }),
                    AlertAction(stringResource(R.string.delete_permanently), destructive = true, onClick = { trashSel = null; onPurgeTrash(t.id) }),
                    AlertAction(stringResource(R.string.cancel), onClick = { trashSel = null })
                ),
                onDismiss = { trashSel = null }
            )
        }

        // The preview is read BEFORE the overlay opens, so the card has its final size on the first frame
        // (it used to open with one bubble and jump to five while the menu was animating).
        var previewFor by remember { mutableStateOf<Long?>(null) }
        var previewMsgs by remember { mutableStateOf<List<app.ios.messages.data.Message>?>(null) }
        androidx.compose.runtime.LaunchedEffect(rowMenu) {
            val id = rowMenu
            previewMsgs = null
            if (id == null || id in pinned) {
                previewFor = null
            } else {
                // No waiting for the database: the menu opens on the very next frame and the bubbles appear
                // in the already fixed-size card as soon as they are read.
                previewFor = id
                if (id >= 0) {
                    previewMsgs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { loadPreview(id) }.getOrDefault(emptyList())
                    }
                }
            }
        }
        val menuConv = rowMenu?.let { id -> conversations.firstOrNull { it.threadId == id } }
        val menuBounds = remember(menuConv?.threadId) {
            menuConv?.takeIf { it.threadId !in pinned }
                ?.let { rowCoords[it.threadId] }
                ?.takeIf { it.isAttached }
                ?.boundsInWindow()
        }
        // Keep the last selected row around so the overlay can animate out (blur + menu fade) when it is let go.
        val lastMenu = remember { arrayOfNulls<Pair<Conversation, androidx.compose.ui.geometry.Rect>>(1) }
        val menuLive = menuConv != null && menuBounds != null
        if (menuConv != null && menuBounds != null) lastMenu[0] = menuConv to menuBounds
        val shown = lastMenu[0]
        if (shown != null) {
            val menuConv = shown.first
            val menuBounds = shown.second
            ContextOverlay(
                bounds = menuBounds,
                menuAtEnd = false,
                previewWidth = with(androidx.compose.ui.platform.LocalDensity.current) {
                    minOf(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 72, 300).dp.roundToPx()
                },
                centered = true,
                visible = menuLive && rowMenu == menuConv.threadId && previewFor == menuConv.threadId,
                onDismiss = { rowMenu = null },
                preview = { ThreadPreviewCard(menuConv, previewMsgs) }
            ) {
                IosActionRow(
                    label = if (menuConv.threadId in pinned) stringResource(R.string.unpin) else stringResource(R.string.pin),
                    icon = { PinIcon(it) },
                    onClick = {
                        rowCoords.remove(menuConv.threadId)
                        rowMenu = null
                        onTogglePin(menuConv.threadId)
                    }
                )
                IosActionRow(
                    label = if (menuConv.threadId in muted) stringResource(R.string.unmute_chat) else stringResource(R.string.mute_chat),
                    icon = { BellIcon(it, Modifier.size(22.dp), slashed = menuConv.threadId !in muted) },
                    onClick = {
                        rowMenu = null
                        onToggleMute(menuConv.threadId)
                    }
                )
                if (menuConv.unread > 0) {
                    IosActionRow(
                        label = stringResource(R.string.mark_as_read),
                        icon = { BubbleIcon(it, Modifier.size(22.dp)) },
                        onClick = {
                            rowMenu = null
                            onMarkRead(listOf(menuConv.threadId))
                        }
                    )
                } else if (isDefault && menuConv.threadId >= 0) {
                    IosActionRow(
                        label = stringResource(R.string.mark_as_unread),
                        icon = { BubbleIcon(it, Modifier.size(22.dp), dot = true) },
                        onClick = {
                            rowMenu = null
                            onMarkUnread(listOf(menuConv.threadId))
                        }
                    )
                }
                if (isDefault) {
                    IosGroupGap()
                    IosActionRow(
                        label = stringResource(R.string.delete),
                        destructive = true,
                        icon = { TrashIcon(it, Modifier.size(22.dp)) },
                        onClick = {
                            rowMenu = null
                            confirmDelete = listOf(menuConv.threadId)
                        }
                    )
                }
            }
        }

        confirmDelete?.let { ids ->
            IosConfirm(
                title = if (ids.size > 1) stringResource(R.string.delete_n_conversations, ids.size) else stringResource(R.string.delete_this_conversation),
                confirmLabel = stringResource(R.string.delete),
                onConfirm = {
                    onDelete(ids)
                    confirmDelete = null
                    endSelecting()
                },
                onDismiss = { confirmDelete = null }
            )
        }

        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { headerH = it.height.toFloat() }
                .statusBarsPadding()
        ) {
            Box(Modifier.fillMaxWidth().height(60.dp)) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    GlassPill(
                        Modifier.padding(start = 16.dp).height(44.dp),
                        onClick = { if (selecting) endSelecting() else editMenu = true }
                    ) {
                        Text(
                            if (selecting) stringResource(R.string.done) else stringResource(R.string.edit),
                            color = p.blue,
                            fontSize = 17.sp,
                            fontWeight = if (selecting) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                    IosMenu(expanded = editMenu, onDismissRequest = { editMenu = false }, originX = 0.1f) {
                        IosMenuItem(
                            text = { Text(stringResource(R.string.select_messages)) },
                            onClick = { editMenu = false; selecting = true; selected = emptySet() }
                        )
                    }
                }
                Text(
                    title,
                    color = p.label,
                    style = IosType.headline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).widthIn(max = 190.dp)
                )
                if (!selecting) {
                    Row(
                        Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            GlassCircle(44.dp, Modifier.padding(end = 16.dp), onClick = { filterMenu = true }) { FilterIcon(p.blue) }
                            IosMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }, originX = 0.9f) {
                                IosMenuRow(
                                    checked = filterIdx == 0,
                                    icon = { BubbleIcon(p.label) },
                                    onClick = { filterIdx = 0; filterMenu = false }
                                ) { Text(stringResource(R.string.messages)) }
                                IosMenuDivider()
                                IosMenuHeader(stringResource(R.string.filter_by))
                                IosMenuRow(
                                    checked = filterIdx == 1,
                                    icon = { BubbleIcon(p.label, dot = true) },
                                    onClick = { filterIdx = 1; filterMenu = false }
                                ) { Text(stringResource(R.string.unread_messages)) }
                                IosMenuRow(
                                    checked = filterIdx == 2,
                                    icon = { SimBadge("?", 22.dp) },
                                    onClick = { filterIdx = 2; filterMenu = false }
                                ) { Text(stringResource(R.string.unknown_senders)) }
                                if (sims.size > 1) sims.forEach { sm ->
                                    IosMenuRow(
                                        checked = filterIdx == 3 && simFilter == sm.subId,
                                        icon = { SimBadge(sm.label, 22.dp) },
                                        onClick = { simFilter = sm.subId; filterIdx = 3; filterMenu = false }
                                    ) { Text(sm.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                                IosMenuRow(
                                    checked = filterIdx == 4,
                                    icon = { TrashIcon(p.label, Modifier.size(22.dp)) },
                                    onClick = { filterIdx = 4; filterMenu = false }
                                ) { Text(stringResource(R.string.recently_deleted)) }
                                IosMenuDivider()
                                IosMenuRow(
                                    icon = { GearIcon(p.label, Modifier.size(22.dp)) },
                                    onClick = { filterMenu = false; onSettings() }
                                ) { Text(stringResource(R.string.settings)) }
                            }
                        }
                    }
                }
            }
        }

        if (selecting) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { selBarH = it.height.toFloat() }
                    .navigationBarsPadding()
            ) {
                Hairline()
                Row(
                    Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(R.string.read_all),
                        color = p.blue,
                        fontSize = 17.sp,
                        modifier = Modifier.plainClickable {
                            val ids = if (selected.isEmpty()) conversations.filter { it.unread > 0 }.map { it.threadId }
                            else selected.toList()
                            if (ids.isNotEmpty()) onMarkRead(ids)
                            endSelecting()
                        }
                    )
                    val canDelete = selected.isNotEmpty() && isDefault
                    Text(
                        stringResource(R.string.delete),
                        color = if (canDelete) Red else p.tertiary,
                        fontSize = 17.sp,
                        modifier = Modifier.plainClickable {
                            if (canDelete) confirmDelete = selected.toList()
                        }
                    )
                }
            }
        }

        if (!selecting) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(bottom + 104.dp)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, p.bg.copy(alpha = 0.92f))))
            )
            val listen = rememberVoiceInput { query = it }
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassSearchBar(query, { query = it }, Modifier.weight(1f), onMic = listen)
                GlassCircle(56.dp, Modifier, onClick = onCompose) { ComposeIcon(p.blue) }
            }
        }
    }
}

@Composable
private fun RowMenu(
    c: Conversation,
    isPinned: Boolean,
    isMuted: Boolean,
    isDefault: Boolean,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onToggleMute: () -> Unit,
    onTogglePin: () -> Unit,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit
) {
    val menuCtx = androidx.compose.ui.platform.LocalContext.current
    IosMenu(expanded = expanded, onDismissRequest = onDismiss) {
        IosActionRow(
            label = if (isPinned) stringResource(R.string.unpin) else stringResource(R.string.pin),
            icon = { PinIcon(it) },
            onClick = { onTogglePin(); onDismiss() }
        )
        IosActionRow(
            label = if (isMuted) stringResource(R.string.unmute_chat) else stringResource(R.string.mute_chat),
            icon = { BellIcon(it, Modifier.size(22.dp), slashed = !isMuted) },
            onClick = { onToggleMute(); onDismiss() }
        )
        if (c.unread > 0) {
            IosActionRow(
                label = stringResource(R.string.mark_as_read),
                icon = { BubbleIcon(it, Modifier.size(22.dp)) },
                onClick = { onMarkRead(); onDismiss() }
            )
        }
        if (c.address.count { it.isDigit() } >= 3) {
            IosActionRow(
                label = stringResource(R.string.copy_number),
                icon = { CopyIcon(it) },
                onClick = { app.ios.messages.data.Intel.copy(menuCtx, app.ios.messages.data.Intel.digits(c.address)); onDismiss() }
            )
            if (c.known) {
                IosActionRow(
                    label = stringResource(R.string.copy_contact),
                    icon = { ContactIcon(it) },
                    onClick = {
                        app.ios.messages.data.Intel.copy(menuCtx, c.name + "\n" + app.ios.messages.data.Intel.digits(c.address))
                        onDismiss()
                    }
                )
            }
        }
        if (isDefault) {
            IosGroupGap()
            IosActionRow(
                label = stringResource(R.string.delete),
                destructive = true,
                icon = { TrashIcon(it, Modifier.size(22.dp)) },
                onClick = { onDelete(); onDismiss() }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinTile(
    c: Conversation,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menu: @Composable () -> Unit
) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    Column(
        modifier
            .padding(vertical = 6.dp)
            .pressScale(src, 0.92f)
            .combinedClickable(
                interactionSource = src,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Avatar(c.name, 76.dp, c.photo)
            if (c.unread > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(p.blue)
                )
            }
            menu()
        }
        Text(
            c.name,
            color = p.label,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp)
        )
    }
}

/** The phone app's bottom search pill: 62dp glass capsule floating above the list. */
@Composable
private fun GlassSearchBar(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, onMic: () -> Unit = {}) {
    val p = LocalPalette.current
    val dark = LocalDark.current
    Row(
        modifier
            .height(56.dp)
            .liquidGlass(RoundedCornerShape(28.dp), glassFill(dark), dark)
            .padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SearchIcon(p.secondary, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = IosType.body.copy(color = p.label),
            cursorBrush = SolidColor(p.blue),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(stringResource(R.string.search), color = p.secondary, style = IosType.body)
                    inner()
                }
            }
        )
        if (value.isNotEmpty()) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .plainClickable { onChange("") },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(20.dp).clip(CircleShape).background(p.secondary.copy(alpha = 0.7f)),
                    contentAlignment = Alignment.Center
                ) { Text("\u2715", color = p.bg, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        } else {
            Box(Modifier.size(40.dp).clip(CircleShape).plainClickable(onMic), contentAlignment = Alignment.Center) {
                MicIcon(p.secondary)
            }
        }
    }
}

@Composable
private fun Banner(text: String, action: String, onClick: () -> Unit, second: String? = null, onSecond: (() -> Unit)? = null) {
    val p = LocalPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(p.fieldFill)
            .padding(14.dp)
    ) {
        Text(text, color = p.label, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            action,
            color = p.blue,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.plainClickable(onClick)
        )
        if (second != null && onSecond != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                second,
                color = p.blue,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.plainClickable(onSecond)
            )
        }
    }
}

@Composable
private fun SelectCircle(selected: Boolean) {
    val p = LocalPalette.current
    val base = Modifier.size(22.dp).clip(CircleShape)
    Box(
        if (selected) base.background(p.blue) else base.border(1.5.dp, p.tertiary, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (selected) CheckMark(Color.White, Modifier.size(12.dp))
    }
}

@Composable
private fun ConversationRow(
    c: Conversation,
    selecting: Boolean,
    selected: Boolean,
    muted: Boolean,
    sims: List<SimInfo> = emptyList(),
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().iosClickable(onClick, onLongClick)) {
        Row(
            Modifier.fillMaxWidth().padding(end = 12.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(Modifier.width(26.dp).height(50.dp), contentAlignment = Alignment.Center) {
                if (selecting) SelectCircle(selected)
                else if (c.unread > 0) Box(Modifier.size(10.dp).clip(CircleShape).background(p.blue))
            }
            Avatar(c.name, 50.dp, c.photo)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        c.name,
                        color = p.label,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (muted) {
                        BellSlash(p.tertiary)
                        Spacer(Modifier.width(6.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    val dateCtx = androidx.compose.ui.platform.LocalContext.current
                    val dateText = remember(c.date) { DateFmt.list(dateCtx, c.date) }
                    Text(dateText, color = p.secondary, fontSize = 15.sp, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    ChevronRight(p.tertiary)
                }
                if (!c.draft.isNullOrBlank()) {
                    val draftPrefix = stringResource(R.string.draft_prefix)
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(androidx.compose.ui.text.SpanStyle(color = Red, fontWeight = FontWeight.Medium)) {
                                append(draftPrefix)
                            }
                            append(c.draft)
                        },
                        color = p.secondary,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    val rowSim = if (sims.size > 1) sims.firstOrNull { it.subId == c.subId } else null
                    Row(verticalAlignment = Alignment.Top) {
                        if (rowSim != null) {
                            SimBadge(rowSim.label, 14.dp, p.secondary, Modifier.padding(top = 3.dp, end = 5.dp))
                        }
                        Text(
                            c.snippet,
                            color = p.secondary,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        Hairline(Modifier.align(Alignment.BottomStart).padding(start = 88.dp))
    }
}

private val PinOrange = Color(0xFFFF9F0A)



@Composable
private fun TrashRow(t: app.ios.messages.data.TrashItem, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().iosClickable(onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 26.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.Top
        ) {
            Avatar(t.name, 50.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        t.name,
                        color = p.label,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        stringResource(R.string.trash_days_short, app.ios.messages.data.TrashStore.daysLeft(t)),
                        color = p.secondary,
                        fontSize = 15.sp
                    )
                }
                Text(t.snippet, color = p.secondary, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Hairline(Modifier.align(Alignment.BottomStart).padding(start = 88.dp))
    }
}


/** What iOS shows when a conversation is long-pressed: the latest messages of the thread as bubbles, above the menu. */
@Composable
private fun ThreadPreviewCard(c: Conversation, loaded: List<app.ios.messages.data.Message>?) {
    val p = LocalPalette.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cfg = LocalBubbleConfig.current
    val style = remember(cfg, c.address) { cfg.style(app.ios.messages.data.Prefs(ctx).chatTheme(c.address)) }
    // The messages arrive already read; with none (draft-only or MMS-only thread) the last snippet is shown as one bubble.
    val shown = remember(loaded, c.snippet, c.date) {
        loaded?.takeIf { it.isNotEmpty() }
            ?: listOf(app.ios.messages.data.Message(id = -1L, body = c.snippet, date = c.date, mine = false, read = true))
    }
    val shape = RoundedCornerShape(30.dp)
    val dark = LocalDark.current
    // A surface that stands out from the blurred, dimmed screen behind it (pure black melted into it).
    val cardBg = remember(p, dark) {
        if (dark) androidx.compose.ui.graphics.lerp(p.bg, Color.White, 0.10f) else p.bg
    }
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(20.dp, shape, clip = false)
            .clip(shape)
            .background(cardBg)
            .border(0.5.dp, if (dark) Color(0x26FFFFFF) else Color(0x14000000), shape)
    ) {
        Text(
            c.name,
            color = p.label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )
        Box(Modifier.height(230.dp), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier
                    .heightIn(max = 230.dp)
                    .verticalScroll(rememberScrollState(), enabled = false, reverseScrolling = true)
                    .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                shown.forEachIndexed { i, m ->
                    val tail = i == shown.lastIndex || shown[i + 1].mine != m.mine
                    PreviewBubble(m, style, tail)
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(14.dp)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(cardBg, Color.Transparent)))
            )
        }
    }
}

@Composable
private fun PreviewBubble(m: app.ios.messages.data.Message, style: BubbleStyle, tail: Boolean) {
    val p = LocalPalette.current
    val shape = remember(m.mine, tail, style.tails) { BubbleShape(m.mine, tail && style.tails) }
    val text = if (m.body.isBlank() && m.images.isNotEmpty()) "\uD83D\uDCF7" else m.body
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start
    ) {
        Text(
            text,
            color = if (m.mine) Color.White else p.receivedText,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = 230.dp)
                .bubbleFill(style, m.mine, shape)
                .padding(
                    start = if (m.mine) 10.dp else 14.dp,
                    end = if (m.mine) 14.dp else 10.dp,
                    top = 5.dp,
                    bottom = 5.dp
                )
        )
    }
}
