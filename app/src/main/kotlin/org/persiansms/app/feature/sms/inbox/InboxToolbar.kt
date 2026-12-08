package org.persiansms.app.feature.sms.inbox

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.glassSurface
import org.persiansms.app.design.lightFloatingShadow
import org.persiansms.app.feature.sms.InboxFilterMenu
import org.persiansms.app.feature.sms.InboxFolderNameSheet
import org.persiansms.app.feature.sms.LocalInboxPresentationActive
import org.persiansms.app.feature.sms.MarkAllReadState
import org.persiansms.app.feature.sms.MessageSearchField
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsIconButton
import org.persiansms.app.feature.sms.SpamListControls
import org.persiansms.app.feature.sms.inboxOverlayActive
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.feature.sms.simLabel
import org.persiansms.app.feature.sms.title
import org.persiansms.app.sms.SmsSim

internal data class InboxTabNavigation(
    val sims: List<SmsSim>,
    val folders: List<String>,
    val selectedIndex: Int,
) {
    fun actionAt(index: Int): SmsAction? = when (index) {
        0 -> SmsAction.SelectInboxSim(null)
        1 -> SmsAction.SelectContactsTab
        else -> sims.getOrNull(index - 2)?.let { SmsAction.SelectInboxSim(it.id) }
            ?: folders.getOrNull(index - 2 - sims.size)?.let { SmsAction.SelectInboxFolder(it) }
    }
}

@Composable
internal fun rememberInboxTabNavigation(state: InboxControlsState): InboxTabNavigation {
    val sims = remember(state.sims) { state.sims.filter { it.slot >= 0 }.distinctBy { it.id }.sortedBy { it.slot } }
    val folders = state.folderNames
    val sim = state.inboxFilters.sim
    val folder = state.inboxFolder
    return remember(sims, folders, sim, folder, state.contactsTab) {
        val folderIndex = folders.indexOf(folder)
        val simIndex = sims.indexOfFirst { it.id == sim }
        val selected = when {
            state.contactsTab -> 1
            folderIndex >= 0 -> 2 + sims.size + folderIndex
            simIndex >= 0 -> 2 + simIndex
            else -> 0
        }
        InboxTabNavigation(sims, folders, selected)
    }
}

@Composable
internal fun InboxToolbar(
    state: InboxControlsState,
    tabs: InboxTabNavigation,
    listState: LazyListState,
    updatingResults: Boolean,
    spam: Boolean,
    floating: Boolean,
    onMenu: () -> Unit,
    searching: Boolean,
    query: String,
    focusSearch: Boolean,
    searchFocused: MutableState<Boolean>,
    onSearch: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    var creatingFolder by rememberSaveable { mutableStateOf(false) }
    var renamingFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val pinnedProgress = if (spam) null else animateFloatAsState(
        targetValue = if (floating) 1f else 0f,
        animationSpec = tween(AppMotion.feedbackMillis, easing = AppMotion.standard),
        label = "pinned toolbar opacity",
    )
    val actions: @Composable () -> Unit = {
        InboxFilterMenu(
            state.inboxFilters, state.foldersEnabled, onAction,
            markAllRead = when {
                state.markAllReadRunning -> MarkAllReadState.Running
                state.hasRole -> MarkAllReadState.Available
                else -> MarkAllReadState.Unavailable
            },
        )
        SmsIconButton(
            if (searching) R.drawable.ic_close else R.drawable.ic_search,
            if (searching) R.string.sms_close_search else R.string.sms_search,
            onSearch,
        )
        SmsIconButton(
            R.drawable.ic_settings,
            R.string.tab_settings,
            {
                focusManager.clearFocus()
                onMenu()
            },
        )
    }
    val toolbarBackground = remember(spam, colors.background, pinnedProgress) {
        if (spam) {
            Modifier
        } else {
            Modifier.drawWithCache {
                val gradient = Brush.verticalGradient(
                    0f to colors.background,
                    0.22f to colors.background.copy(alpha = 0.76f),
                    0.5f to colors.background.copy(alpha = 0.35f),
                    0.8f to colors.background.copy(alpha = 0.08f),
                    1f to colors.background.copy(alpha = 0f),
                )
                onDrawBehind {
                    val alpha = pinnedProgress?.value ?: 0f
                    if (alpha > 0f) drawRect(gradient, alpha = alpha)
                }
            }
        }
    }
    val sizeMotion = remember { Modifier.animateContentSize(tween(AppMotion.layoutMillis, easing = AppMotion.standard)) }
    Column(
        Modifier.fillMaxWidth().then(toolbarBackground)
            .then(if (spam) Modifier.background(colors.background) else sizeMotion)
            .padding(top = if (spam) 0.dp else Space.medium, bottom = Space.small),
        verticalArrangement = Arrangement.spacedBy(if (spam) 0.dp else Space.small),
    ) {
        if (spam) {
            SpamListControls(state, listState, searching, onSearch, {
                focusManager.clearFocus()
                onMenu()
            }, onAction)
        } else {
            val dark = LocalAppDarkTheme.current
            val tint = if (dark) colors.surfaceContainerHigh else colors.surfaceContainerLow
            val floatingSurface = Modifier.lightFloatingShadow { pinnedProgress?.value ?: 0f }
                .glassSurface(CircleShape, tint) { pinnedProgress?.value ?: 0f }
            val openFolderDialog = {
                focusManager.clearFocus()
                creatingFolder = true
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = if (dark) 0.dp else Space.tiny),
                horizontalArrangement = Arrangement.spacedBy(Space.tiny),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InboxTabs(
                    tabs, state.foldersEnabled, openFolderDialog, onAction, Modifier.weight(1f).then(floatingSurface),
                    onRenameFolder = {
                        focusManager.clearFocus()
                        renamingFolder = it
                    },
                    onDeleteFolder = {
                        focusManager.clearFocus()
                        deletingFolder = it
                    },
                )
                Surface(modifier = floatingSurface, shape = CircleShape, color = Color.Transparent) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) { actions() }
                }
            }
        }
        if (spam || searching) {
            Box(if (spam) sizeMotion else Modifier) {
                if (searching) {
                    Box(Modifier.fillMaxWidth().padding(top = if (spam) Space.small else 0.dp).clip(CircleShape)) {
                        val active = LocalInboxPresentationActive.current
                        val enabled = active?.value != false
                        DisposableEffect(searchFocused) {
                            onDispose { searchFocused.value = false }
                        }
                        MessageSearchField(
                            query,
                            { if (active?.value != false) onAction(SmsAction.Search(it)) },
                            modifier = Modifier.onFocusChanged { searchFocused.value = it.isFocused }
                                .focusProperties { canFocus = active?.value != false }.fillMaxWidth(),
                            autoFocus = enabled && focusSearch,
                        )
                        InlineLoadingProgress(updatingResults, Modifier.align(Alignment.BottomCenter), delayMillis = INBOX_LOADING_DELAY_MILLIS)
                    }
                }
            }
        }
    }
    val folderToRename = renamingFolder
    if (!spam && (creatingFolder || folderToRename != null) && inboxOverlayActive {
        creatingFolder = false
        renamingFolder = null
    }) {
        InboxFolderNameSheet(
            original = folderToRename,
            folders = state.folderNames,
            close = {
                creatingFolder = false
                renamingFolder = null
            },
            save = {
                onAction(
                    if (folderToRename == null) SmsAction.CreateInboxFolder(it)
                    else SmsAction.RenameInboxFolder(folderToRename, it),
                )
            },
        )
    }
    val folderToDelete = deletingFolder
    if (!spam && folderToDelete != null && inboxOverlayActive { deletingFolder = null }) {
        AppAlertDialog(
            onDismissRequest = { deletingFolder = null },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_inbox_delete_folder)) },
            text = { Text(stringResource(R.string.sms_inbox_delete_folder_confirm, folderToDelete)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingFolder = null
                    onAction(SmsAction.DeleteInboxFolder(folderToDelete))
                }) {
                    Text(stringResource(R.string.sms_inbox_delete_confirm_button), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingFolder = null }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
}

@Composable
private fun InboxTabs(
    navigation: InboxTabNavigation,
    enabled: Boolean,
    onAddFolder: () -> Unit,
    onAction: (SmsAction) -> Unit,
    modifier: Modifier,
    onRenameFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
) {
    val folders = navigation.folders
    val sims = navigation.sims
    val tabs = rememberLazyListState()
    val selectedIndex = navigation.selectedIndex
    LaunchedEffect(selectedIndex) {
        val layout = tabs.layoutInfo
        val selected = layout.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
        if (selected == null || selected.offset < layout.viewportStartOffset ||
            selected.offset + selected.size > layout.viewportEndOffset
        ) {
            tabs.animateScrollToItem(selectedIndex)
        }
    }
    Surface(modifier = modifier, shape = CircleShape, color = Color.Transparent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                modifier = Modifier.weight(1f).selectableGroup(),
                state = tabs,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item("all", "tab") {
                    val label = stringResource(R.string.sms_sim_tab_all)
                    InboxTab(
                        label, label,
                        selected = selectedIndex == 0,
                        enabled = enabled,
                    ) { onAction(SmsAction.SelectInboxSim(null)) }
                }
                item("contacts", "tab") {
                    val label = stringResource(R.string.sms_contacts_tab)
                    InboxTab(label, label, selected = selectedIndex == 1, enabled = enabled) { onAction(SmsAction.SelectContactsTab) }
                }
                itemsIndexed(sims, key = { _, sim -> "sim-${sim.id}" }, contentType = { _, _ -> "tab" }) { index, sim ->
                    InboxTab(
                        stringResource(R.string.sms_sim_tab_slot, localizedNumber(sim.slot + 1)),
                        simLabel(sim), selected = selectedIndex == 2 + index, enabled = enabled,
                    ) { onAction(SmsAction.SelectInboxSim(sim.id)) }
                }
                itemsIndexed(folders, key = { _, folder -> "folder-$folder" }, contentType = { _, _ -> "folder" }) { index, folder ->
                    InboxFolderTab(
                        folder,
                        selected = selectedIndex == 2 + sims.size + index,
                        enabled = enabled,
                        onSelect = { onAction(SmsAction.SelectInboxFolder(folder)) },
                        onAdd = { onAction(SmsAction.OpenFolderPicker(folder)) },
                        onRename = { onRenameFolder(folder) },
                        onDelete = { onDeleteFolder(folder) },
                    )
                }
            }
            SmsIconButton(R.drawable.ic_add, R.string.sms_inbox_new_folder, onAddFolder, enabled = enabled)
        }
    }
}

@Composable
private fun InboxFolderTab(
    folder: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onAdd: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        InboxTab(
            folder, folder, selected, enabled, Modifier.widthIn(max = 144.dp),
            onLongClick = { menuOpen = true }, onClick = onSelect,
        )
        val folderMenuActive = !menuOpen || inboxOverlayActive { menuOpen = false }
        if (folderMenuActive) AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            Text(
                folder,
                modifier = Modifier.padding(horizontal = Space.medium, vertical = Space.small).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_folder_add_conversations)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onAdd()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_inbox_rename_folder)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onRename()
                },
            )
            HorizontalDivider(Modifier.padding(horizontal = Space.medium, vertical = Space.tiny), color = colors.outlineVariant)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_inbox_delete_folder), color = colors.error) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = colors.error) },
                onClick = {
                    menuOpen = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun InboxTab(
    label: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background = if (selected) colors.tertiaryContainer else Color.Transparent
    val shape = RoundedCornerShape(16.dp)
    val interactions = remember { MutableInteractionSource() }
    val interaction = if (onLongClick == null) {
        Modifier.selectable(
            selected, interactionSource = interactions, indication = null,
            enabled = enabled, role = Role.Tab, onClick = onClick,
        )
    } else {
        Modifier.combinedClickable(
            interactionSource = interactions,
            indication = null,
            enabled = enabled,
            role = Role.Tab,
            onLongClickLabel = stringResource(R.string.sms_inbox_folder_actions),
            onLongClick = onLongClick,
            onClick = onClick,
        ).semantics { this.selected = selected }
    }
    Box(
        modifier = modifier.widthIn(min = 54.dp).heightIn(min = Space.touch)
            .then(interaction)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.matchParentSize().padding(horizontal = 1.dp, vertical = Space.small)
                .clip(shape).background(background).indication(interactions, ripple()),
        )
        Text(
            label,
            modifier = Modifier.padding(horizontal = Space.small, vertical = Space.compact).clearAndSetSemantics {},
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) colors.onTertiaryContainer else colors.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
