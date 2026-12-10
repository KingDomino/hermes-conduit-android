package app.conduit.android.ui

import app.conduit.android.data.trf
import app.conduit.android.data.tr
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.conduit.android.data.BotCategorySection
import app.conduit.android.data.BotDrop
import app.conduit.android.data.BotPortraitStatus
import app.conduit.android.proto.BotProfile
import app.conduit.android.proto.StarterFace
import app.conduit.android.ui.theme.ConduitColors
import app.conduit.android.ui.theme.botFaceShape
import java.util.Calendar

/**
 * Bots Home (iOS `V2BotsView` + `BotsHomeList`): the bots as portraits on a
 * grid or as rows, search once there are three bots, category headings, and a
 * tap that opens the bot's persistent Bot Chat.
 */
@Composable
fun BotsScreen(
    viewModel: BotsViewModel,
    /** A bot's chat opens: its stored id, in the bot's own profile. */
    onOpenChat: (String, String?) -> Unit,
    /** Opens Group Chats (iOS Bots Home's "Group Chats" heading). */
    onOpenGroups: (() -> Unit)? = null,
    /** Opens New Bot (iOS Bots Home's "+"). */
    onNewBot: (() -> Unit)? = null,
    /** Opens Edit Bot for a bot (its menu's Edit). */
    onEditBot: ((BotProfile) -> Unit)? = null,
    /** Opens Reorder Bots. */
    onReorder: (() -> Unit)? = null,
    /** Opens a bot's entries in the bot directory (its Holds). */
    onDirectory: ((BotProfile) -> Unit)? = null,
    onScreen: ((BotProfile) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The pills follow the plugin's workstreams while Bots Home is open (iOS reads them per tile on appear).
    LaunchedEffect(state.roster) {
        while (true) {
            viewModel.refreshStatuses()
            kotlinx.coroutines.delay(20_000)
        }
    }
    var layout by rememberSaveable { mutableStateOf(BotsLayout.Grid) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<BotProfile?>(null) }
    var deleteFor by remember { mutableStateOf<BotProfile?>(null) }
    var renamingCategory by remember { mutableStateOf<String?>(null) }
    var deletingCategory by remember { mutableStateOf<String?>(null) }
    var categoryFor by remember { mutableStateOf<BotProfile?>(null) }
    val drag = remember { BotDragState() }
    val actions = BotMenuActions(
        onOpenMenu = { menuFor = it },
        onToggleFold = viewModel::toggleFold,
        onRenameCategory = { renamingCategory = it },
        onMoveCategory = viewModel::moveCategory,
        onDeleteCategory = { deletingCategory = it },
        drag = drag,
        onDrop = { moved, key -> dropPortrait(viewModel, state, moved, key) },
    )

    Column(Modifier.fillMaxSize()) {
        BotsBar(
            layout = layout,
            onLayout = { layout = it },
            showSearchButton = state.offersSearch && !searchOpen && state.query.isEmpty(),
            onSearch = { searchOpen = true },
            hasBots = state.visible.isNotEmpty(),
            onOpenGroups = onOpenGroups,
            onNewBot = onNewBot,
        )
        if (searchOpen || state.query.isNotEmpty()) {
            BotSearchField(
                query = state.query,
                onQuery = viewModel::setQuery,
                onCancel = { viewModel.setQuery(""); searchOpen = false },
            )
        }
        state.notice?.let { message ->
            Text(
                text = tr(message),
                color = ConduitColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.clearNotice() }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        state.error?.let { message ->
            Text(
                text = tr(message),
                color = ConduitColors.Attention,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.clearError() }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.unsupported -> BotsMessage("This Hermes has no Bot Mode yet.")
                state.loadFailed -> BotsMessage("Couldn't load your bots.", retry = viewModel::reload)
                state.visible.isEmpty() -> BotsMessage("No bots yet.")
                state.shown.isEmpty() -> BotsMessage("No bots match “${state.query.trim()}”.")
                else -> {
                    val open: (BotProfile) -> Unit = { bot -> viewModel.openChat(bot, onOpenChat) }
                    if (layout == BotsLayout.Grid) {
                        BotsGrid(state, open, actions)
                    } else {
                        BotsList(state, open, actions)
                    }
                }
            }
        }
    }

    menuFor?.let { bot ->
        BotMenu(
            bot = bot,
            canDelete = viewModel.canDelete(bot),
            canEdit = onEditBot != null,
            canReorder = onReorder != null && state.visible.size > 1,
            onDismiss = { menuFor = null },
            onEdit = { menuFor = null; onEditBot?.invoke(bot) },
            onPin = { menuFor = null; viewModel.setPinned(bot, !bot.isPinned) },
            onHide = { menuFor = null; viewModel.setHidden(bot, true) },
            onDuplicate = { menuFor = null; viewModel.duplicate(bot) },
            onReorder = { menuFor = null; onReorder?.invoke() },
            onDirectory = onDirectory?.let { open -> { menuFor = null; open(bot) } },
            onScreen = onScreen?.let { open -> { menuFor = null; open(bot) } },
            onCategory = { menuFor = null; categoryFor = bot },
            onDelete = { menuFor = null; deleteFor = bot },
        )
    }
    renamingCategory?.let { old ->
        CategoryNameDialog(
            title = tr("Rename Category"),
            initial = old,
            confirm = tr("Rename"),
            onDismiss = { renamingCategory = null },
            onConfirm = { name -> renamingCategory = null; viewModel.renameCategory(old, name) },
        )
    }
    deletingCategory?.let { name ->
        AlertDialog(
            onDismissRequest = { deletingCategory = null },
            title = { Text(trf("Delete %s?", name)) },
            text = { Text(tr("Its bots go back to Other. Nothing else changes.")) },
            confirmButton = {
                TextButton(onClick = { deletingCategory = null; viewModel.deleteCategory(name) }) {
                    Text(tr("Delete"), color = ConduitColors.Attention)
                }
            },
            dismissButton = { TextButton(onClick = { deletingCategory = null }) { Text(tr("Cancel")) } },
        )
    }
    categoryFor?.let { bot ->
        BotCategoryDialog(
            bot = bot,
            names = viewModel.categoryNames(),
            onDismiss = { categoryFor = null },
            onPick = { name -> categoryFor = null; viewModel.fileBot(bot, name) },
        )
    }
    deleteFor?.let { bot ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text(trf("Delete %s?", bot.displayLabel)) },
            text = {
                Text(tr("This permanently deletes the bot's Hermes profile, with its chats, memory and skills. This can't be undone."))
            },
            confirmButton = {
                TextButton(onClick = { deleteFor = null; viewModel.delete(bot) }) {
                    Text(tr("Delete"), color = ConduitColors.Attention)
                }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text(tr("Cancel")) } },
        )
    }
}

/** What opens a bot's menu (a long press on its portrait or row). */
class BotMenuActions(
    val onOpenMenu: (BotProfile) -> Unit,
    val onToggleFold: (String) -> Unit = {},
    val onRenameCategory: (String) -> Unit = {},
    val onMoveCategory: (String, Int) -> Unit = { _, _ -> },
    val onDeleteCategory: (String) -> Unit = {},
    /** The drag in progress, and what a drop does ([app.conduit.android.data.BotDrop] key of its target). */
    val drag: BotDragState? = null,
    val onDrop: (moved: String, targetKey: String?) -> Unit = { _, _ -> },
)

/** A bot's menu, as Desktop's row menu (iOS `BotRosterMenu`): Edit, Pin, Hide, Duplicate, Reorder, Delete. */
@Composable
private fun BotMenu(
    bot: BotProfile,
    canDelete: Boolean,
    canEdit: Boolean,
    canReorder: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onPin: () -> Unit,
    onHide: () -> Unit,
    onDuplicate: () -> Unit,
    onReorder: () -> Unit,
    onDirectory: (() -> Unit)?,
    onScreen: (() -> Unit)? = null,
    onCategory: () -> Unit,
    onDelete: () -> Unit,
) {
    // A dialog-style menu, so it needs no anchor of its own.
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(bot.displayLabel)) },
        text = {
            Column {
                if (canEdit) MenuLine(tr("Edit Bot"), onEdit)
                MenuLine(if (bot.isPinned) tr("Unpin") else tr("Pin"), onPin)
                MenuLine(tr("Hide"), onHide)
                MenuLine(tr("Duplicate"), onDuplicate)
                if (canReorder) MenuLine(tr("Reorder Bots"), onReorder)
                MenuLine(tr("Category"), onCategory)
                if (onScreen != null) MenuLine(tr("Bot Screen"), onScreen)
                if (onDirectory != null) MenuLine(tr("Bot directory"), onDirectory)
                if (canDelete) MenuLine(tr("Delete"), onDelete, destructive = true)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

@Composable
private fun MenuLine(title: String, onClick: () -> Unit, destructive: Boolean = false) {
    Text(
        tr(title),
        color = if (destructive) ConduitColors.Attention else ConduitColors.TextPrimary,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
    )
}

/** How Bots Home draws its bots: portraits on a grid, or rows (iOS `BotsHomeLayoutChoice`). */
enum class BotsLayout(private val titleEn: String) { Grid("Grid"), List("List");
    val title: String get() = tr(titleEn)
}

@Composable
private fun BotsBar(
    layout: BotsLayout,
    onLayout: (BotsLayout) -> Unit,
    showSearchButton: Boolean,
    onSearch: () -> Unit,
    hasBots: Boolean,
    onOpenGroups: (() -> Unit)? = null,
    onNewBot: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        if (onOpenGroups != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(ConduitColors.Surface.copy(alpha = 0.78f))
                    .border(1.dp, ConduitColors.overlay(0.16f), RoundedCornerShape(22.dp))
                    .clickable(onClick = onOpenGroups)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(ConduitIcons.People, null, tint = ConduitColors.Accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Group Chats"), color = ConduitColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.weight(1f))
        }
        if (hasBots) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = ConduitColors.Surface.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, ConduitColors.overlay(0.16f)),
            ) {
                Row(Modifier.padding(horizontal = 3.dp)) {
                    BotsLayout.entries.forEach { option ->
                        val on = layout == option
                        Box(
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .size(width = 38.dp, height = 36.dp)
                                .clip(CircleShape)
                                .background(if (on) ConduitColors.Accent.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable { onLayout(option) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (option == BotsLayout.Grid) ConduitIcons.Grid else ListGlyph,
                                contentDescription = tr(option.title),
                                tint = if (on) ConduitColors.Accent else ConduitColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
        if (onNewBot != null) {
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(ConduitColors.Surface.copy(alpha = 0.78f))
                    .border(1.dp, ConduitColors.overlay(0.16f), CircleShape)
                    .clickable(onClick = onNewBot),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ConduitIcons.Add, tr("New Bot"), tint = ConduitColors.TextPrimary, modifier = Modifier.size(20.dp))
            }
        }
        if (showSearchButton) {
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(ConduitColors.Surface.copy(alpha = 0.78f))
                    .border(1.dp, ConduitColors.overlay(0.16f), CircleShape)
                    .clickable(onClick = onSearch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ConduitIcons.Search, tr("Search bots"), tint = ConduitColors.TextPrimary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun BotSearchField(query: String, onQuery: (String) -> Unit, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(ConduitColors.Surface)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ConduitIcons.Search, null, tint = ConduitColors.TextSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(tr("Search bots"), color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ConduitColors.TextPrimary),
                    cursorBrush = SolidColor(ConduitColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    ConduitIcons.Xmark,
                    tr("Clear search"),
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.size(16.dp).clickable { onQuery("") },
                )
            }
        }
        Text(
            tr("Cancel"),
            color = ConduitColors.Accent,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.clickable(onClick = onCancel).padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
        )
    }
}

@Composable
private fun BotsMessage(text: String, retry: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = ConduitColors.TextSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        if (retry != null) {
            Text(
                tr("Try again"),
                color = ConduitColors.Accent,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clickable(onClick = retry).padding(top = 12.dp),
            )
        }
    }
}

/**
 * A category heading (iOS `BotCategoryHeading`): a tap folds it, and a folded one shows how
 * many bots it holds and how many of them wait on you; its menu renames, moves or deletes it
 * (Other has no menu).
 */
@Composable
private fun CategoryHeading(section: BotCategorySection<BotProfile>, state: BotsUiState, actions: BotMenuActions) {
    val folded = section.id in state.folded
    val waiting = if (folded) section.items.sumOf { (state.statuses[it.name] as? BotPortraitStatus.NeedsYou)?.count ?: 0 } else 0
    var menuOpen by remember { mutableStateOf(false) }
    val names = remember(state.sections) { app.conduit.android.data.BotCategoryOps.names(state.sections) }
    val index = names.indexOfFirst { app.conduit.android.data.BotCategories.same(it, section.name) }
    val hot = actions.drag?.targetKey == BotDrop.headingKey(section.id)
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (hot) ConduitColors.Accent.copy(alpha = 0.18f) else Color.Transparent)
            .botDropTarget(BotDrop.headingKey(section.id), actions.drag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).clickable { actions.onToggleFold(section.id) }.padding(top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (folded) "▸" else "▾", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(18.dp))
            Text(
                text = section.name ?: tr("Other"),
                color = ConduitColors.TextSecondary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = section.items.size.toString(),
                color = ConduitColors.TextTertiary,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 6.dp),
            )
            if (waiting > 0) {
                Text(
                    text = waiting.toString(), color = Color.Black, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(ConduitColors.Attention).padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        val name = section.name
        if (name != null) {
            Box {
                Text(
                    "⋯", color = ConduitColors.TextSecondary, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.clickable { menuOpen = true }.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(tr("Rename")) },
                        onClick = { menuOpen = false; actions.onRenameCategory(name) },
                    )
                    if (index > 0) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(tr("Move Earlier")) },
                            onClick = { menuOpen = false; actions.onMoveCategory(name, -1) },
                        )
                    }
                    if (index in 0 until names.lastIndex) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(tr("Move Later")) },
                            onClick = { menuOpen = false; actions.onMoveCategory(name, 1) },
                        )
                    }
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(tr("Delete"), color = ConduitColors.Attention) },
                        onClick = { menuOpen = false; actions.onDeleteCategory(name) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BotsGrid(state: BotsUiState, onOpen: (BotProfile) -> Unit, actions: BotMenuActions) {
    val sections = state.sections
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (sections == null) {
            items(state.shown, key = { it.name }) { bot -> BotPortrait(bot, state, onOpen, actions) }
        } else {
            sections.forEach { section ->
                item(key = "h:${section.id}", span = { GridItemSpan(maxLineSpan) }) { CategoryHeading(section, state, actions) }
                if (section.id !in state.folded) {
                    items(section.items, key = { "${section.id}/${it.name}" }) { bot ->
                        BotPortrait(bot, state, onOpen, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun BotsList(state: BotsUiState, onOpen: (BotProfile) -> Unit, actions: BotMenuActions) {
    val sections = state.sections
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (sections == null) {
            items(state.shown, key = { it.name }) { bot -> BotRow(bot, state, onOpen, actions) }
        } else {
            sections.forEach { section ->
                item(key = "h:${section.id}") { CategoryHeading(section, state, actions) }
                if (section.id !in state.folded) {
                    items(section.items, key = { "${section.id}/${it.name}" }) { bot ->
                        BotRow(bot, state, onOpen, actions)
                    }
                }
            }
        }
    }
}

/** One portrait on the grid: its face and whole name (iOS `BotPortrait`). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotPortrait(bot: BotProfile, state: BotsUiState, onOpen: (BotProfile) -> Unit, actions: BotMenuActions) {
    val opening = state.opening == bot.name
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (actions.drag?.targetKey == BotDrop.botKey(bot.name)) ConduitColors.Accent.copy(alpha = 0.25f)
                else ConduitColors.Surface.copy(alpha = 0.6f),
            )
            .botDropTarget(BotDrop.botKey(bot.name), actions.drag)
            .clickable { onOpen(bot) }
            // A long press then a drag moves it (or files it on a heading); a long press alone opens its menu.
            .botDragSource(
                bot = bot.name,
                drag = actions.drag,
                onMenu = { actions.onOpenMenu(bot) },
                onDrop = { key -> actions.onDrop(bot.name, key) },
            )
            .padding(vertical = 16.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            BotFace(bot, size = 72.dp, picture = state.pictures[bot.name])
            if (opening) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            if (bot.isPinned) {
                Icon(
                    ConduitIcons.Pin, tr("Pinned"),
                    tint = ConduitColors.TextSecondary,
                    modifier = Modifier.align(Alignment.TopEnd).size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            tr(bot.displayLabel),
            color = ConduitColors.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        state.statuses[bot.name]?.let { BotStatusPill(it, Modifier.padding(top = 6.dp)) }
    }
}

/** One bot as a row: face, whole name, when it last talked, its last message (iOS `BotsHomeListRow`). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotRow(bot: BotProfile, state: BotsUiState, onOpen: (BotProfile) -> Unit, actions: BotMenuActions) {
    val opening = state.opening == bot.name
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { onOpen(bot) }, onLongClick = { actions.onOpenMenu(bot) })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BotFace(bot, size = 44.dp, picture = state.pictures[bot.name])
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The name takes what room it needs on the left and ellipsizes; the time sits at the row's trailing edge.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr(bot.displayLabel),
                        color = ConduitColors.TextPrimary,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (bot.isPinned) {
                        Icon(ConduitIcons.Pin, tr("Pinned"), tint = ConduitColors.TextSecondary, modifier = Modifier.padding(start = 6.dp).size(12.dp))
                    }
                }
                BotsListTime.label(bot.lastActivity)?.let {
                    Text(
                        it,
                        color = ConduitColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            // Always present, even when empty, so every row is the same height.
            Text(
                bot.canonicalSession?.preview?.trim().orEmpty().ifEmpty { " " },
                color = ConduitColors.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            state.statuses[bot.name]?.let { BotStatusPill(it, Modifier.padding(top = 4.dp)) }
        }
        if (opening) CircularProgressIndicator(Modifier.padding(start = 8.dp).size(20.dp), strokeWidth = 2.dp)
    }
}

/** When a bot last talked as a chat list says it: now, 14m, 3h, Yesterday, a weekday, else the date (iOS `BotsHomeListTime`). */
object BotsListTime {
    /** Hermes' `last_active`, in seconds or milliseconds; null when unset. */
    fun millis(lastActive: Double?): Long? {
        if (lastActive == null || lastActive <= 0) return null
        return if (lastActive > 10_000_000_000.0) lastActive.toLong() else (lastActive * 1000).toLong()
    }

    fun label(lastActive: Double?, nowMillis: Long = System.currentTimeMillis()): String? {
        val at = millis(lastActive) ?: return null
        val seconds = (nowMillis - at) / 1000
        if (seconds < 60) return "now"
        val then = Calendar.getInstance().apply { timeInMillis = at }
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        fun sameDay(a: Calendar, b: Calendar) =
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (seconds < 12 * 3600 || sameDay(then, now)) {
            return if (seconds < 3600) "${maxOf(seconds, 60) / 60}m" else "${seconds / 3600}h"
        }
        val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        if (sameDay(then, yesterday)) return tr("Yesterday")
        return if (seconds < 6 * 86_400) {
            java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(at))
        } else {
            java.text.SimpleDateFormat("M/d", java.util.Locale.getDefault()).format(java.util.Date(at))
        }
    }
}

/** A bot's face: its picture when it has one, else its starter face on its color (iOS `BotMonogramView`). */
@Composable
internal fun BotFace(bot: BotProfile, size: Dp, picture: ImageBitmap? = null) {
    val face = bot.faceLook
    val background = botColorOf(bot.shownColor) ?: face?.let { toColor(it.rgb) } ?: ConduitColors.SurfaceVariant
    Box(
        modifier = Modifier.size(size).clip(botFaceShape()).background(background),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) {
            Image(
                bitmap = picture,
                contentDescription = bot.displayLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
        } else if (face != null) {
            Canvas(Modifier.size(size)) { drawStarterFace(face) }
        } else {
            Text(
                bot.displayLabel.take(1).uppercase(),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.42f).sp,
            )
        }
    }
}

/** iOS `StarterFaceView`: a robot head drawn on a 100-unit square (Services/StarterFaces.swift). */
internal fun DrawScope.drawStarterFace(face: StarterFace) {
    val unit = minOf(this.size.width, this.size.height) / 100f
    val head = toColor(face.headRgb)
    val ink = toColor(face.inkRgb)
    fun rounded(x: Float, y: Float, w: Float, h: Float, r: Float, color: Color) = drawRoundRect(
        color = color,
        topLeft = Offset(x * unit, y * unit),
        size = Size(w * unit, h * unit),
        cornerRadius = CornerRadius(r * unit),
    )
    fun circle(x: Float, y: Float, r: Float, color: Color) =
        drawCircle(color, radius = r * unit, center = Offset(x * unit, y * unit))

    val width = if (face.head == StarterFace.Head.Wide) 54f else 46f
    val height = 40f
    val x = 50f - width / 2
    val y = 34f
    when (face.antenna) {
        StarterFace.Antenna.None -> Unit
        StarterFace.Antenna.Pair -> {
            drawLine(head, Offset(43 * unit, (y + 1) * unit), Offset(38 * unit, (y - 10) * unit), 3.4f * unit, StrokeCap.Round)
            drawLine(head, Offset(57 * unit, (y + 1) * unit), Offset(62 * unit, (y - 10) * unit), 3.4f * unit, StrokeCap.Round)
        }
        StarterFace.Antenna.Ball -> {
            drawLine(head, Offset(50 * unit, y * unit), Offset(50 * unit, (y - 9) * unit), 3.2f * unit, StrokeCap.Round)
            circle(50f, y - 12, 4f, head)
        }
        StarterFace.Antenna.Nub -> rounded(46f, y - 6, 8f, 8f, 2.5f, head)
    }
    if (face.bolts) {
        rounded(x - 5, y + 12, 8f, 16f, 3.5f, ink)
        rounded(x + width - 3, y + 12, 8f, 16f, 3.5f, ink)
    }
    rounded(x, y, width, height, if (face.head == StarterFace.Head.Round) 18f else 13f, head)

    val eyeY = y + height / 2 + 1
    val gap = if (face.eyes == StarterFace.Eyes.WideDots) 11f else 8.5f
    when (face.eyes) {
        StarterFace.Eyes.Dots, StarterFace.Eyes.WideDots -> {
            circle(50 - gap, eyeY, 4.6f, ink)
            circle(50 + gap, eyeY, 4.6f, ink)
        }
        StarterFace.Eyes.Pills -> {
            rounded(50 - gap - 3.6f, eyeY - 6, 7.2f, 12f, 3.6f, ink)
            rounded(50 + gap - 3.6f, eyeY - 6, 7.2f, 12f, 3.6f, ink)
        }
        StarterFace.Eyes.BigDots -> {
            circle(50 - gap - 0.5f, eyeY, 6f, ink)
            circle(50 + gap + 0.5f, eyeY, 6f, ink)
            circle(50 - gap + 1.5f, eyeY - 2, 1.7f, Color.White)
            circle(50 + gap + 2.5f, eyeY - 2, 1.7f, Color.White)
        }
    }
}

internal fun toColor(rgb: Triple<Double, Double, Double>): Color =
    Color(rgb.first.toFloat(), rgb.second.toFloat(), rgb.third.toFloat())

/** A bot's color from ui_meta: a hex or an `hsl(...)` string as Desktop writes it; null when it is neither. */
internal fun botColorOf(raw: String?): Color? {
    val css = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val rgb = app.conduit.android.data.BotAvatarColor.rgb(css) ?: return null
    return Color(rgb.red.toFloat(), rgb.green.toFloat(), rgb.blue.toFloat())
}

/** A bot's color from ui_meta: `#rrggbb` or `rrggbb`; null when it isn't one. */
internal fun parseHexColor(raw: String?): Color? {
    val hex = raw?.trim()?.removePrefix("#") ?: return null
    val digits = if (hex.length == 3) hex.map { "$it$it" }.joinToString("") else hex
    if (digits.length != 6) return null
    val value = digits.toLongOrNull(16) ?: return null
    return Color(0xFF000000 or value)
}

/** `list.bullet`: three dots, three lines. */
private val ListGlyph: ImageVector = ImageVector.Builder(
    name = "ListBullet",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        stroke = SolidColor(Color.White),
        strokeLineWidth = 2.2f,
        strokeLineCap = StrokeCap.Round,
    ) {
        moveTo(9f, 6f); lineTo(20f, 6f)
        moveTo(9f, 12f); lineTo(20f, 12f)
        moveTo(9f, 18f); lineTo(20f, 18f)
        moveTo(4f, 6f); lineTo(4.01f, 6f)
        moveTo(4f, 12f); lineTo(4.01f, 12f)
        moveTo(4f, 18f); lineTo(4.01f, 18f)
    }
}.build()

/** A category's name field in a dialog (Rename Category, New Category). */
@Composable
private fun CategoryNameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ConduitColors.Surface).padding(12.dp)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = text, onValueChange = { text = it.take(app.conduit.android.data.BotCategories.MAX_NAME_LENGTH) }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ConduitColors.TextPrimary),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(ConduitColors.Accent), modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text) }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** A bot's Category menu (iOS bot menu's Category submenu): an existing category, none, or a new one. */
@Composable
private fun BotCategoryDialog(bot: BotProfile, names: List<String>, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        CategoryNameDialog(
            title = tr("New Category"), initial = "", confirm = tr("Create"),
            onDismiss = onDismiss, onConfirm = { onPick(it) },
        )
        return
    }
    val current = bot.category?.name
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Category")) },
        text = {
            Column {
                names.forEach { name ->
                    val on = app.conduit.android.data.BotCategories.same(name, current)
                    MenuLine((if (on) "✓ " else "") + name, { onPick(name) })
                }
                MenuLine(tr("New Category…"), { creating = true })
                if (current != null) MenuLine(tr("No Category"), { onPick(null) })
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** What dropping [moved] on [key] does: before another portrait, or filed under a heading (Other takes it out). */
private fun dropPortrait(viewModel: BotsViewModel, state: BotsUiState, moved: String, key: String?) {
    when (val drop = BotDrop.of(key) ?: return) {
        is BotDrop.Before -> viewModel.moveBot(moved, drop.bot, state.shown.map { it.name })
        is BotDrop.File -> {
            val bot = state.roster.firstOrNull { it.name == moved } ?: return
            val (found, name) = BotDrop.categoryFor(drop.sectionId, state.sections)
            if (found) viewModel.fileBot(bot, name)
        }
    }
}
