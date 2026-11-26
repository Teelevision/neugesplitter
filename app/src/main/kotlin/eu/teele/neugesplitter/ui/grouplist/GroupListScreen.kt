package eu.teele.neugesplitter.ui.grouplist

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.teele.neugesplitter.R
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.storage.ListedGroup
import eu.teele.neugesplitter.ui.GroupAvatar
import eu.teele.neugesplitter.ui.UnseenDot
import eu.teele.neugesplitter.ui.position
import eu.teele.neugesplitter.ui.sync.SyncIcon

/** The root screen: every group on this device (GR-1, ui-design 3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupListScreen(
    viewModel: GroupListViewModel,
    onNewGroup: () -> Unit,
    onJoin: () -> Unit,
    onOpen: (GroupId) -> Unit,
    onSettings: () -> Unit,
    /** Exports the groups chosen, in the order of the list (DA-3). */
    onExport: (List<GroupId>) -> Unit = {},
    /** Imports groups from a file (DA-3). */
    onImport: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selecting = state.selecting
    var confirming by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    var showArchived by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = selecting) { viewModel.clearSelection() }

    Scaffold(
        topBar = {
            if (selecting) {
                val count = state.selected.size
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.groups_selected, count, count)) },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(
                                painterResource(R.drawable.ic_close),
                                stringResource(R.string.clear_selection),
                            )
                        }
                    },
                    actions = {
                        if (state.exporting) {
                            TextButton(
                                onClick = { onExport(viewModel.export()) },
                                enabled = count > 0,
                            ) {
                                Text(stringResource(R.string.export_action))
                            }
                        } else {
                            if (count == 1) {
                                val resources = LocalResources.current
                                IconButton(
                                    onClick = {
                                        naming =
                                            viewModel.copyName { name, number ->
                                                if (number == null) {
                                                    resources.getString(R.string.group_copy, name)
                                                } else {
                                                    resources.getString(
                                                        R.string.group_copy_numbered,
                                                        name,
                                                        number,
                                                    )
                                                }
                                            }
                                    }
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_content_copy),
                                        stringResource(R.string.duplicate),
                                    )
                                }
                            }
                            val unarchiving =
                                state.groups.orEmpty().all {
                                    it.id !in state.selected || it.archived
                                }
                            IconButton(onClick = viewModel::archiveSelected) {
                                if (unarchiving) {
                                    Icon(
                                        painterResource(R.drawable.ic_unarchive),
                                        stringResource(R.string.unarchive),
                                    )
                                } else {
                                    Icon(
                                        painterResource(R.drawable.ic_archive),
                                        stringResource(R.string.archive),
                                    )
                                }
                            }
                            IconButton(onClick = { confirming = true }) {
                                Icon(
                                    painterResource(R.drawable.ic_delete),
                                    stringResource(R.string.delete),
                                )
                            }
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name)) },
                    actions = {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(
                                    painterResource(R.drawable.ic_more_vert),
                                    stringResource(R.string.more_options),
                                )
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.export_action)) },
                                    enabled = !state.groups.isNullOrEmpty(),
                                    onClick = {
                                        menu = false
                                        viewModel.startExport()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.destination_settings)) },
                                    onClick = {
                                        menu = false
                                        onSettings()
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!selecting) {
                Box {
                    FloatingActionButton(onClick = { adding = true }) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.new_group))
                    }
                    DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.new_group)) },
                            onClick = {
                                adding = false
                                onNewGroup()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.join_shared)) },
                            onClick = {
                                adding = false
                                onJoin()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.import_from_file)) },
                            onClick = {
                                adding = false
                                onImport()
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        val groups = state.groups
        when {
            groups == null -> Unit
            groups.isEmpty() -> Empty(onNewGroup, onJoin, onImport, Modifier.padding(padding))
            else -> {
                val (archived, active) = groups.partition { it.archived }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding =
                        PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    fun cards(groups: List<ListedGroup>) =
                        items(groups, key = { it.id.hex }) { group ->
                            GroupCard(
                                group = group,
                                selected = group.id in state.selected,
                                onClick = {
                                    if (selecting) viewModel.toggle(group.id) else onOpen(group.id)
                                },
                                onLongClick = { viewModel.toggle(group.id) },
                            )
                        }
                    cards(active)
                    if (archived.isNotEmpty()) {
                        item(key = "archived") {
                            ArchivedHeader(archived.size, showArchived) {
                                showArchived = !showArchived
                            }
                        }
                        if (showArchived) cards(archived)
                    }
                }
            }
        }
    }

    if (state.duplicating) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.duplicate_group)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.duplicating))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
        )
    } else {
        naming?.let { prefilled ->
            val field = rememberTextFieldState(prefilled)
            AlertDialog(
                onDismissRequest = { naming = null },
                title = { Text(stringResource(R.string.duplicate_group)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.duplicate_group_text))
                        OutlinedTextField(
                            field,
                            label = { Text(stringResource(R.string.group_name)) },
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            naming = null
                            viewModel.duplicateSelected(field.text.toString())
                        },
                        enabled = field.text.isNotBlank(),
                    ) {
                        Text(stringResource(R.string.duplicate))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { naming = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
    }

    if (confirming && selecting && !state.exporting) {
        val count = state.selected.size
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(pluralStringResource(R.plurals.delete_groups_title, count, count)) },
            text = { Text(pluralStringResource(R.plurals.delete_groups_text, count)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        viewModel.deleteSelected()
                    }
                ) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun Empty(
    onNewGroup: () -> Unit,
    onJoin: () -> Unit,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier.size(72.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_branch),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.group_list_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onNewGroup, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.new_group))
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onJoin, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.join_shared))
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.import_from_file))
        }
    }
}

/** The fold the groups archived on this installation are kept under (GR-13). */
@Composable
private fun ArchivedHeader(count: Int, expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.archived_groups, count),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * One group: its emoji and colour, its name, where the user stands in it (GR-2, BA-7), whether it
 * holds unseen changes (HI-5) and, if it is shared, how its sync stands (SY-6, SY-15).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupCard(
    group: ListedGroup,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val colours = MaterialTheme.colorScheme
    OutlinedCard(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(CardDefaults.outlinedShape)
                .then(
                    if (onClick != null) {
                        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    } else Modifier
                )
                // The check mark says so only to the eye (UX-6).
                .then(if (selected) Modifier.semantics { this.selected = true } else Modifier),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor =
                    if (selected) colours.primaryContainer else colours.surfaceContainerLow
            ),
        border = CardDefaults.outlinedCardBorder().copy(width = if (selected) 2.dp else 1.dp),
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            GroupAvatar(group.name, group.emoji, group.colour)
            Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                Text(
                    group.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                summary(group)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colours.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = colours.primary,
                )
            } else {
                if (group.unseen) UnseenDot(Modifier.padding(start = 8.dp))
                group.sync?.let { SyncIcon(it, Modifier.padding(start = 12.dp)) }
            }
        }
    }
}

/** Where the user stands in [group], or that nothing has happened in it yet (BA-7). */
@Composable
private fun summary(group: ListedGroup): AnnotatedString? {
    if (group.entries == 0L) return AnnotatedString(stringResource(R.string.group_no_entries))
    return group.own?.let { position(it, group.scale) }
}
