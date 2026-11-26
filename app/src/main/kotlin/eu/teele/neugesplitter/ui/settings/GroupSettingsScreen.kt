package eu.teele.neugesplitter.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.teele.neugesplitter.R
import eu.teele.neugesplitter.domain.group.Member
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.ui.ChoiceDialog
import eu.teele.neugesplitter.ui.ColourPicker
import eu.teele.neugesplitter.ui.EmojiPicker
import eu.teele.neugesplitter.ui.InlineEditor
import eu.teele.neugesplitter.ui.sync.GroupTitle
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private enum class Dialog {
    PARTICIPANTS,
    INTERVAL,
    DELAY,
    UNSHARE,
    DELETE,
}

/** What a group may poll at most every (SY-13); the shortest is Android's own (TR-10). */
private val INTERVALS = listOf(15.minutes, 1.hours, 6.hours, 24.hours)

/** How long a group's changes may have to stop before they go up (SY-14). */
private val DELAYS = listOf(Duration.ZERO, 5.seconds, 30.seconds, 1.minutes, 5.minutes, 15.minutes)

/** A row edited in place of itself. */
private enum class Field {
    NAME,
    DESCRIPTION,
}

/**
 * A group's name, look and default participants, where it is kept, and how it is removed from this
 * device (ui-design 4, GR-2, SP-8, GR-11). Name and description are edited in place; a new look
 * shows at once and is written on leaving the screen or the app.
 *
 * @param onDeleted called once the group is gone from this device.
 * @param onUnshared called with the local group that took the shared one's place (BE-17).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupSettingsScreen(
    viewModel: GroupSettingsViewModel,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    onUnshared: (GroupId) -> Unit = {},
    /** Opens backend setup: to share the group, or to give its location a new secret. */
    onBackend: () -> Unit = {},
    /** Exports the group to a file (DA-3). */
    onExport: () -> Unit = {},
    onCategories: () -> Unit = {},
    /** Shows the shared group's invitation as a QR code (BE-18). */
    onInvite: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    var editing by rememberSaveable { mutableStateOf<Field?>(null) }

    // Deleted while open, which this screen or another can do.
    LaunchedEffect(state) { if (state.loaded && state.title == null) onBack() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.commit() }
    DisposableEffect(viewModel) { onDispose { viewModel.commit() } }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { GroupTitle(state.title.orEmpty(), state.sync) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        if (state.title == null) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item(key = "name") {
                if (editing == Field.NAME) {
                    InlineEditor(
                        state.name,
                        stringResource(R.string.group_name),
                        onSave = {
                            viewModel.rename(it)
                            editing = null
                        },
                        onCancel = { editing = null },
                    )
                } else {
                    SettingRow(
                        stringResource(R.string.group_name),
                        state.name,
                        onClick = { editing = Field.NAME },
                    )
                }
            }
            item(key = "description") {
                if (editing == Field.DESCRIPTION) {
                    InlineEditor(
                        state.description.orEmpty(),
                        stringResource(R.string.group_description),
                        onSave = {
                            viewModel.describe(it)
                            editing = null
                        },
                        onCancel = { editing = null },
                        // A blank description is none, so it can always be saved.
                        allowBlank = true,
                        singleLine = false,
                        capitalization = KeyboardCapitalization.Sentences,
                    )
                } else {
                    SettingRow(
                        stringResource(R.string.group_description),
                        state.description ?: stringResource(R.string.none),
                        onClick = { editing = Field.DESCRIPTION },
                    )
                }
            }
            item(key = "emoji") {
                Looks(R.string.group_emoji) { EmojiPicker(state.emoji, viewModel::emoji) }
            }
            item(key = "colour") {
                Looks(R.string.group_colour) { ColourPicker(state.colour, viewModel::colour) }
            }
            item(key = "categories") {
                SettingRow(
                    stringResource(R.string.category_settings),
                    supporting = stringResource(R.string.category_settings_summary),
                    onClick = onCategories,
                )
            }
            item(key = "participants") {
                SettingRow(
                    stringResource(R.string.default_participants),
                    participants(state),
                    onClick = { dialog = Dialog.PARTICIPANTS },
                )
            }
            val backend = state.backend
            if (backend == null) {
                item(key = "local") {
                    SettingRow(
                        stringResource(R.string.storage_local),
                        stringResource(R.string.storage_local_share),
                        onClick = onBackend,
                    )
                }
            } else {
                item(key = "shared") {
                    SettingRow(
                        stringResource(R.string.storage_shared),
                        stringResource(
                            R.string.storage_shared_summary,
                            backend.host,
                            backend.bucket,
                        ),
                        onClick = onBackend,
                    )
                }
                item(key = "invite") {
                    SettingRow(
                        stringResource(R.string.invite),
                        stringResource(R.string.invite_summary),
                        onClick = onInvite,
                    )
                }
                item(key = "encryption") {
                    SettingRow(
                        stringResource(R.string.encryption),
                        stringResource(
                            if (backend.encrypted) R.string.encryption_on
                            else R.string.encryption_off
                        ),
                    )
                }
                item(key = "interval") {
                    SettingRow(
                        stringResource(R.string.poll_interval),
                        atMostEvery(backend.interval),
                        onClick = { dialog = Dialog.INTERVAL },
                    )
                }
                item(key = "delay") {
                    SettingRow(
                        stringResource(R.string.sync_delay),
                        afterTheLast(backend.delay),
                        onClick = { dialog = Dialog.DELAY },
                    )
                }
            }
            item(key = "export") {
                SettingRow(
                    stringResource(R.string.export_group),
                    stringResource(R.string.export_group_text),
                    onClick = onExport,
                )
            }
            if (state.backend != null) {
                item(key = "unshare") {
                    SettingRow(
                        stringResource(R.string.unshare),
                        stringResource(R.string.unshare_summary),
                        onClick = { dialog = Dialog.UNSHARE },
                        headlineColour = MaterialTheme.colorScheme.error,
                    )
                }
            }
            item(key = "delete") {
                SettingRow(
                    stringResource(R.string.delete_group_device),
                    supporting = null,
                    onClick = { dialog = Dialog.DELETE },
                    headlineColour = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        Dialog.PARTICIPANTS ->
            ParticipantsDialog(
                state.members,
                state.defaultParticipants,
                onSave = {
                    viewModel.defaultParticipants(it)
                    close()
                },
                onCancel = close,
            )
        Dialog.INTERVAL ->
            state.backend?.let { backend ->
                ChoiceDialog(
                    R.string.poll_interval,
                    INTERVALS.map { it to atMostEvery(it) },
                    backend.interval,
                    onChoose = {
                        viewModel.interval(it)
                        close()
                    },
                    onCancel = close,
                    note = stringResource(R.string.poll_interval_note),
                )
            }
        Dialog.DELAY ->
            state.backend?.let { backend ->
                ChoiceDialog(
                    R.string.sync_delay,
                    DELAYS.map { it to afterTheLast(it) },
                    backend.delay,
                    onChoose = {
                        viewModel.delay(it)
                        close()
                    },
                    onCancel = close,
                    note = stringResource(R.string.sync_delay_note),
                )
            }
        Dialog.UNSHARE ->
            AlertDialog(
                onDismissRequest = close,
                title = { Text(stringResource(R.string.unshare_title)) },
                text = { Text(stringResource(R.string.unshare_text)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            close()
                            viewModel.unshare(onUnshared)
                        }
                    ) {
                        Text(
                            stringResource(R.string.unshare),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                },
            )
        Dialog.DELETE ->
            AlertDialog(
                onDismissRequest = close,
                title = { Text(pluralStringResource(R.plurals.delete_groups_title, 1, 1)) },
                text = { Text(pluralStringResource(R.plurals.delete_groups_text, 1)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            close()
                            viewModel.delete(onDeleted)
                        }
                    ) {
                        Text(
                            stringResource(R.string.delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                },
            )
        null -> Unit
    }
}

/** Everyone, or the names of those new entries start with. */
@Composable
private fun participants(state: GroupSettingsState): String {
    val chosen = state.defaultParticipants ?: return stringResource(R.string.everyone)
    val names = state.members.filter { it.id in chosen }.joinToString(", ") { it.name }
    return names.ifEmpty { stringResource(R.string.none) }
}

/** A poll interval as the bound it is, not a promise (TR-10). */
@Composable
private fun atMostEvery(interval: Duration): String {
    val hours = interval.inWholeHours.toInt()
    if (interval == hours.hours) return pluralStringResource(R.plurals.poll_hours, hours, hours)
    val minutes = interval.inWholeMinutes.toInt()
    return pluralStringResource(R.plurals.poll_minutes, minutes, minutes)
}

/** How long changes wait after the last one before they go up (SY-14). */
@Composable
private fun afterTheLast(delay: Duration): String {
    if (delay == Duration.ZERO) return stringResource(R.string.sync_delay_now)
    val minutes = delay.inWholeMinutes.toInt()
    if (delay == minutes.minutes)
        return pluralStringResource(R.plurals.sync_delay_minutes, minutes, minutes)
    val seconds = delay.inWholeSeconds.toInt()
    return pluralStringResource(R.plurals.sync_delay_seconds, seconds, seconds)
}

/** A label and its value; a row with no [onClick] only informs. */
@Composable
private fun SettingRow(
    headline: String,
    supporting: String?,
    onClick: (() -> Unit)? = null,
    headlineColour: Color = Color.Unspecified,
) {
    ListItem(
        headlineContent = { Text(headline, color = headlineColour) },
        supportingContent = supporting?.let { { Text(it) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun Looks(label: Int, picker: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
        picker()
    }
}

/** A checkbox per member; at least one must stay checked (SP-8). */
@Composable
private fun ParticipantsDialog(
    members: List<Member>,
    current: List<MemberId>?,
    onSave: (Set<MemberId>) -> Unit,
    onCancel: () -> Unit,
) {
    var checked by rememberSaveable {
        mutableStateOf(members.filter { current == null || it.id in current }.map { it.id.hex })
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.default_participants)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (member in members) {
                    val on = member.id.hex in checked
                    Row(
                        modifier =
                            Modifier.fillMaxWidth()
                                .toggleable(
                                    value = on,
                                    onValueChange = {
                                        checked =
                                            if (it) checked + member.id.hex
                                            else checked - member.id.hex
                                    },
                                    role = Role.Checkbox,
                                )
                                .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = null)
                        Text(member.name, modifier = Modifier.padding(start = 16.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(members.filter { it.id.hex in checked }.map { it.id }.toSet()) },
                enabled = checked.isNotEmpty(),
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
