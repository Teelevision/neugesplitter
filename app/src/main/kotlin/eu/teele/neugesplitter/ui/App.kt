package eu.teele.neugesplitter.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import eu.teele.neugesplitter.AppGraph
import eu.teele.neugesplitter.R
import eu.teele.neugesplitter.domain.balance.Transfer
import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.recurrence.Mode
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.CategoryId
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EntryId
import eu.teele.neugesplitter.domain.value.EventId
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.domain.value.SeriesId
import eu.teele.neugesplitter.secured
import eu.teele.neugesplitter.ui.activity.ActivityScreen
import eu.teele.neugesplitter.ui.activity.ActivityViewModel
import eu.teele.neugesplitter.ui.activity.dueTodos
import eu.teele.neugesplitter.ui.appsettings.AppSettingsScreen
import eu.teele.neugesplitter.ui.appsettings.AppSettingsViewModel
import eu.teele.neugesplitter.ui.backend.BackendSetupScreen
import eu.teele.neugesplitter.ui.backend.BackendSetupViewModel
import eu.teele.neugesplitter.ui.backend.Location
import eu.teele.neugesplitter.ui.category.CategorySettingsScreen
import eu.teele.neugesplitter.ui.category.CategorySettingsViewModel
import eu.teele.neugesplitter.ui.detail.EntryDetailScreen
import eu.teele.neugesplitter.ui.detail.EntryDetailViewModel
import eu.teele.neugesplitter.ui.editor.EntryEditorScreen
import eu.teele.neugesplitter.ui.editor.EntryEditorViewModel
import eu.teele.neugesplitter.ui.export.ExportScreen
import eu.teele.neugesplitter.ui.export.ExportViewModel
import eu.teele.neugesplitter.ui.export.ImportScreen
import eu.teele.neugesplitter.ui.export.ImportViewModel
import eu.teele.neugesplitter.ui.grouplist.GroupListScreen
import eu.teele.neugesplitter.ui.grouplist.GroupListViewModel
import eu.teele.neugesplitter.ui.history.EntryHistoryScreen
import eu.teele.neugesplitter.ui.history.EntryHistoryViewModel
import eu.teele.neugesplitter.ui.history.StepScreen
import eu.teele.neugesplitter.ui.history.StepViewModel
import eu.teele.neugesplitter.ui.invite.InviteScreen
import eu.teele.neugesplitter.ui.invite.InviteViewModel
import eu.teele.neugesplitter.ui.join.JoinScreen
import eu.teele.neugesplitter.ui.join.JoinViewModel
import eu.teele.neugesplitter.ui.licences.LicenceScreen
import eu.teele.neugesplitter.ui.licences.LicencesScreen
import eu.teele.neugesplitter.ui.newgroup.NewGroupScreen
import eu.teele.neugesplitter.ui.newgroup.NewGroupViewModel
import eu.teele.neugesplitter.ui.overview.EntryFilter
import eu.teele.neugesplitter.ui.overview.Listing
import eu.teele.neugesplitter.ui.overview.OverviewScreen
import eu.teele.neugesplitter.ui.overview.OverviewViewModel
import eu.teele.neugesplitter.ui.people.PeopleScreen
import eu.teele.neugesplitter.ui.people.PeopleViewModel
import eu.teele.neugesplitter.ui.series.SeriesListScreen
import eu.teele.neugesplitter.ui.series.SeriesListViewModel
import eu.teele.neugesplitter.ui.series.SeriesScreen
import eu.teele.neugesplitter.ui.series.SeriesViewModel
import eu.teele.neugesplitter.ui.settings.GroupSettingsScreen
import eu.teele.neugesplitter.ui.settings.GroupSettingsViewModel
import eu.teele.neugesplitter.ui.statistics.Chart
import eu.teele.neugesplitter.ui.statistics.ChartScreen
import eu.teele.neugesplitter.ui.statistics.StatisticsScreen
import eu.teele.neugesplitter.ui.statistics.StatisticsViewModel
import eu.teele.neugesplitter.ui.sync.SyncProblemScreen
import eu.teele.neugesplitter.ui.sync.SyncProblemViewModel
import eu.teele.neugesplitter.ui.tidy.TidyScreen
import eu.teele.neugesplitter.ui.tidy.TidyViewModel
import eu.teele.neugesplitter.ui.todo.TodoScreen
import eu.teele.neugesplitter.ui.todo.TodoViewModel
import java.io.IOException
import java.text.DecimalFormatSymbols
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.serialization.Serializable

@Serializable data object GroupList : NavKey

@Serializable data object NewGroup : NavKey

@Serializable data object JoinGroup : NavKey

@Serializable data object AppSettings : NavKey

@Serializable data object Licences : NavKey

/** @property name the notice's name. */
@Serializable data class Licence(val name: String) : NavKey

/**
 * @property group the group's id, as hex.
 * @property activity whether it opens on Activity, as a notification about it does (SY-10).
 */
@Serializable data class GroupOverview(val group: String, val activity: Boolean = false) : NavKey

/**
 * A new entry, or a change to [entry]; with [duplicate], a new entry copied from it. With [from],
 * [to] and [amount] (in 10⁻⁸ units), a new entry recording that transfer. With [series], a change
 * to that series from a date on. Ids are hex.
 */
@Serializable
data class EntryEditor(
    val group: String,
    val entry: String? = null,
    val duplicate: Boolean = false,
    val from: String? = null,
    val to: String? = null,
    val amount: Long? = null,
    val series: String? = null,
) : NavKey {
    val settling: Transfer?
        get() =
            if (from == null || to == null || amount == null) null
            else Transfer(MemberId.parse(from), MemberId.parse(to), Amount.ofUnits(amount))
}

@Serializable
data class EntryDetail(val group: String, val entry: String, val fromSeries: Boolean = false) :
    NavKey

@Serializable data class CategorySettings(val group: String) : NavKey

/** @property chart the name of a [Chart]. */
@Serializable data class StatisticsChart(val group: String, val chart: String) : NavKey

/**
 * The entries a part of a chart counts (BA-16), headed by [title] and [subtitle]; the rest is an
 * [EntryFilter] that leaves transfers out. Ids are hex, dates ISO, and [kind] a [Kind]'s name.
 */
@Serializable
data class ChartEntries(
    val group: String,
    val title: String,
    val subtitle: String,
    val from: String? = null,
    val until: String? = null,
    val kind: String? = null,
    val categories: List<String> = emptyList(),
    val uncategorized: Boolean = false,
    val beneficiaries: List<String> = emptyList(),
) : NavKey {
    val filter: EntryFilter
        get() =
            EntryFilter(
                kind = kind?.let(Kind::valueOf),
                beneficiaries = beneficiaries.mapTo(HashSet(), MemberId::parse),
                categories = categories.mapTo(HashSet(), CategoryId::parse),
                uncategorized = uncategorized,
                from = from?.let(EntryDate::parse),
                until = until?.let(EntryDate::parse),
                transfers = false,
            )

    companion object {
        fun of(group: String, listing: Listing, filter: EntryFilter) =
            ChartEntries(
                group,
                listing.title,
                listing.subtitle,
                filter.from?.toString(),
                filter.until?.toString(),
                filter.kind?.name,
                filter.categories.map { it.hex },
                filter.uncategorized,
                filter.beneficiaries.map { it.hex },
            )
    }
}

@Serializable data class EntryHistory(val group: String, val entry: String) : NavKey

/**
 * Ids are hex.
 *
 * @property fromEntry whether it was opened from the history of the entry it names.
 * @property fromSeries whether it was opened from the series it names.
 */
@Serializable
data class HistoryStep(
    val group: String,
    val event: String,
    val fromEntry: Boolean = false,
    val fromSeries: Boolean = false,
) : NavKey

@Serializable data class TidyUp(val group: String) : NavKey

/** Ids are hex. */
@Serializable data class RecurringSeries(val group: String, val series: String) : NavKey

/** @property group the group's id, as hex. */
@Serializable data class AllSeries(val group: String) : NavKey

/** @property group the group's id, as hex. */
@Serializable data class BackendSetup(val group: String) : NavKey

/** @property group the group's id, as hex. */
@Serializable data class Invite(val group: String) : NavKey

/** @property group the group's id, as hex. */
@Serializable data class SyncProblem(val group: String) : NavKey

/** @property groups the ids of the groups to export, as hex. */
@Serializable data class Export(val groups: List<String>) : NavKey

/** @property file the content URI of the file to import from. */
@Serializable data class Import(val file: String) : NavKey

/**
 * An empty location joining found, for the new group to be shared at. It holds the secret key, so
 * it stays in memory and out of the saved navigation state.
 */
private class Handover {
    var location: Location? = null
}

/** How long a screen takes to slide in or out, in milliseconds. */
private const val SLIDE = 250

/**
 * What a fresh start shows: the group list, and over it the group last opened if this device still
 * holds it. A screen left in the background is returned to as it was instead.
 */
private fun opening(graph: AppGraph): Array<NavKey> {
    val last =
        graph.preferences.lastGroup?.takeIf { graph.groups.actingAs(GroupId.parse(it)) != null }
    return listOfNotNull(GroupList, last?.let { GroupOverview(it) }).toTypedArray()
}

/**
 * Every screen, and how one leads to the next (ui-design 2).
 *
 * @param notified the group a tapped notification told about, as hex, to open on Activity.
 */
@Composable
fun App(graph: AppGraph, notified: String? = null, onNotifiedTaken: () -> Unit = {}) {
    val stack = rememberNavBackStack(*remember { opening(graph) })
    LaunchedEffect(notified) {
        if (notified == null) return@LaunchedEffect
        onNotifiedTaken()
        // A group open on top gives way; anything else, such as an editor, stays underneath.
        while (stack.size > 1 && stack.last() is GroupOverview) stack.removeAt(stack.lastIndex)
        stack.add(GroupOverview(notified, activity = true))
    }
    // Several screens may react to one deletion, so a pop can arrive when only the root is left.
    val pop = { if (stack.size > 1) stack.removeLastOrNull() }
    // An entry deleted from its detail screen, for the overview under it to offer undo for.
    var deleting by remember { mutableStateOf<String?>(null) }
    val handover = remember { Handover() }
    val focus = LocalFocusManager.current
    NavDisplay(
        backStack = stack,
        onBack = { pop() },
        // Each screen covers the last rather than fading through it, which showed the background.
        transitionSpec = {
            slideInHorizontally(tween(SLIDE)) { it } togetherWith
                slideOutHorizontally(tween(SLIDE)) { -it / 4 }
        },
        popTransitionSpec = {
            slideInHorizontally(tween(SLIDE)) { -it / 4 } togetherWith
                slideOutHorizontally(tween(SLIDE)) { it }
        },
        predictivePopTransitionSpec = {
            slideInHorizontally(tween(SLIDE)) { -it / 4 } togetherWith
                slideOutHorizontally(tween(SLIDE)) { it }
        },
        // A tap nothing else takes, on the background, puts the keyboard away.
        modifier = Modifier.pointerInput(Unit) { detectTapGestures { focus.clearFocus() } },
        entryDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        entryProvider =
            entryProvider {
                entry<GroupList> {
                    val file =
                        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                            uri ->
                            if (uri != null) stack.add(Import(uri.toString()))
                        }
                    GroupListScreen(
                        viewModel {
                            GroupListViewModel(
                                graph.groups,
                                graph::identifier,
                                graph::today,
                                graph::now,
                                graph.syncing::archive,
                            ) {
                                graph.syncing.forget(it)
                                graph.notifications.forget(it)
                            }
                        },
                        onNewGroup = { stack.add(NewGroup) },
                        onJoin = { stack.add(JoinGroup) },
                        onOpen = { stack.add(GroupOverview(it.hex)) },
                        onSettings = { stack.add(AppSettings) },
                        onExport = { ids -> stack.add(Export(ids.map { it.hex })) },
                        // Some providers name a zip file otherwise, so any file can be chosen.
                        onImport = {
                            file.launch(
                                arrayOf(
                                    "application/zip",
                                    "text/csv",
                                    "text/comma-separated-values",
                                    "*/*",
                                )
                            )
                        },
                    )
                }
                entry<Export> { key ->
                    val locale = LocalConfiguration.current.locales[0]
                    ExportScreen(
                        viewModel {
                            ExportViewModel(
                                graph.groups,
                                key.groups.map(GroupId::parse),
                                graph::today,
                                locale,
                                graph.attachments::file,
                            )
                        },
                        onClose = { pop() },
                    )
                }
                entry<Import> { key ->
                    val resolver = LocalContext.current.contentResolver
                    val correction = stringResource(R.string.import_correction_entry)
                    ImportScreen(
                        viewModel {
                            ImportViewModel(
                                graph.groups,
                                {
                                    resolver.openInputStream(key.file.toUri())
                                        ?: throw IOException("no stream for ${key.file}")
                                },
                                graph::identifier,
                                graph::today,
                                graph::now,
                                correction,
                                graph.attachmentFiles,
                            )
                        },
                        onClose = { pop() },
                        onDone = {
                            pop()
                            it.singleOrNull()?.let { id -> stack.add(GroupOverview(id.hex)) }
                        },
                    )
                }
                entry<AppSettings> {
                    val context = LocalContext.current
                    val version =
                        remember(context) {
                            context.packageManager
                                .getPackageInfo(context.packageName, 0)
                                .versionName
                                .orEmpty()
                        }
                    AppSettingsScreen(
                        viewModel {
                            AppSettingsViewModel(
                                graph.groups,
                                graph.preferences,
                                graph.languages,
                                {
                                    graph.syncing.forgetAll()
                                    graph.notifications.forgetAll()
                                },
                                context.applicationContext::secured,
                            )
                        },
                        version = version,
                        onBack = { pop() },
                        onLicences = { stack.add(Licences) },
                        onDeleted = { pop() },
                    )
                }
                entry<Licences> {
                    LicencesScreen(onBack = { pop() }, onOpen = { stack.add(Licence(it)) })
                }
                entry<Licence> { key -> LicenceScreen(key.name, onBack = { pop() }) }
                entry<NewGroup> {
                    NewGroupScreen(
                        viewModel {
                            NewGroupViewModel(
                                graph.groups,
                                graph::identifier,
                                graph::today,
                                graph::now,
                                shared = handover.location != null,
                            )
                        },
                        onClose = {
                            handover.location = null
                            pop()
                        },
                        onCreated = { id, shared ->
                            if (!shared) handover.location = null
                            pop()
                            stack.add(GroupOverview(id.hex))
                            if (shared) stack.add(BackendSetup(id.hex))
                        },
                    )
                }
                entry<JoinGroup> {
                    JoinScreen(
                        viewModel {
                            JoinViewModel(
                                graph.groups,
                                graph.stores,
                                graph.syncing,
                                graph::identifier,
                                graph::now,
                            )
                        },
                        onClose = { pop() },
                        onDone = {
                            pop()
                            stack.add(GroupOverview(it.hex))
                        },
                        onCreateHere = {
                            handover.location = it
                            pop()
                            stack.add(NewGroup)
                        },
                    )
                }
                entry<BackendSetup> { key ->
                    val locale = LocalConfiguration.current.locales[0]
                    BackendSetupScreen(
                        viewModel {
                            BackendSetupViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph::today,
                                locale,
                                graph.stores,
                                graph.syncing::newKey,
                                graph.syncing::connect,
                                graph.syncing::unlockKept,
                                prefilled = handover.location.also { handover.location = null },
                            )
                        },
                        onClose = { pop() },
                        onDone = { pop() },
                    )
                }
                entry<Invite> { key ->
                    InviteScreen(
                        viewModel {
                            InviteViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph.syncing::secretKey,
                                graph.syncing::passphrase,
                            )
                        },
                        onBack = { pop() },
                    )
                }
                entry<GroupOverview> { key ->
                    val group = GroupId.parse(key.group)
                    LaunchedEffect(key.group) { graph.preferences.lastGroup = key.group }
                    val context = LocalContext.current
                    val permission =
                        rememberLauncherForActivityResult(
                            ActivityResultContracts.RequestPermission()
                        ) {}
                    val scope = rememberCoroutineScope()
                    // Read once for both uses below.
                    val syncState =
                        remember(group) {
                            graph.groups.backends
                                .state(group)
                                .shareIn(scope, SharingStarted.WhileSubscribed(), replay = 1)
                        }
                    val shared by
                        remember(syncState) { syncState.map { it != null } }
                            .collectAsStateWithLifecycle(false)
                    val suggests by
                        remember(group) {
                                graph.groups.group(group).map { replayed ->
                                    replayed?.series?.values.orEmpty().any { series ->
                                        !series.deleted &&
                                            series.segments.any { it.second.mode == Mode.SUGGESTED }
                                    }
                                }
                            }
                            .collectAsStateWithLifecycle(false)
                    // Others' changes are told about once a group is shared (SY-10), suggestions
                    // waiting once it has a series that suggests (RE-12).
                    LaunchedEffect(shared || suggests) {
                        val notify = Manifest.permission.POST_NOTIFICATIONS
                        if (
                            (shared || suggests) &&
                                !graph.preferences.askedToNotify &&
                                context.checkSelfPermission(notify) !=
                                    PackageManager.PERMISSION_GRANTED
                        ) {
                            graph.preferences.askedToNotify = true
                            permission.launch(notify)
                        }
                    }
                    val attention by
                        remember(syncState) {
                                combine(
                                    graph.groups.unseen(group),
                                    syncState,
                                    graph.groups.pending(group, graph::today),
                                    graph.groups.group(group),
                                ) { unseen, sync, pending, replayed ->
                                    unseen.isNotEmpty() ||
                                        sync?.halted != null ||
                                        pending > 0 ||
                                        replayed
                                            ?.let { dueTodos(it, graph.today()) }
                                            .orEmpty()
                                            .any()
                                }
                            }
                            .collectAsStateWithLifecycle(false)
                    var addingTodo by remember { mutableStateOf(false) }
                    GroupScreen(
                        onBack = { pop() },
                        onNew = {
                            if (it == Destination.TODOS) addingTodo = true
                            else stack.add(EntryEditor(key.group))
                        },
                        attention = attention,
                        start = if (key.activity) Destination.ACTIVITY else Destination.OVERVIEW,
                    ) { destination, back, go, modifier ->
                        when (destination) {
                            Destination.OVERVIEW ->
                                OverviewScreen(
                                    viewModel {
                                        OverviewViewModel(
                                            graph.groups,
                                            group,
                                            graph::identifier,
                                            graph::today,
                                            graph::now,
                                            graph.scope,
                                            graph.syncing::poll,
                                        )
                                    },
                                    deleteRequested = deleting?.let(EntryId::parse),
                                    onDeleteTaken = { deleting = null },
                                    onBack = back,
                                    onOpen = { stack.add(EntryDetail(key.group, it.hex)) },
                                    onEdit = { stack.add(EntryEditor(key.group, it.hex)) },
                                    onDuplicate = {
                                        stack.add(EntryEditor(key.group, it.hex, duplicate = true))
                                    },
                                    onHistory = { stack.add(EntryHistory(key.group, it.hex)) },
                                    onSyncProblem = { stack.add(SyncProblem(key.group)) },
                                    onActivity = { go(Destination.ACTIVITY) },
                                    onBalances = { go(Destination.PEOPLE) },
                                    onTodos = { go(Destination.TODOS) },
                                    onSettings = { go(Destination.SETTINGS) },
                                    modifier = modifier,
                                    onTidy = { stack.add(TidyUp(key.group)) },
                                    onSeries = { stack.add(AllSeries(key.group)) },
                                )
                            Destination.STATISTICS ->
                                StatisticsScreen(
                                    viewModel {
                                        StatisticsViewModel(graph.groups, group, graph::today)
                                    },
                                    onBack = back,
                                    onOpen = { stack.add(StatisticsChart(key.group, it.name)) },
                                    onSettings = { go(Destination.SETTINGS) },
                                    modifier = modifier,
                                )
                            Destination.TODOS ->
                                TodoScreen(
                                    viewModel {
                                        TodoViewModel(
                                            graph.groups,
                                            group,
                                            graph::identifier,
                                            graph::today,
                                            graph::now,
                                            graph.scope,
                                        )
                                    },
                                    newRequested = addingTodo,
                                    onNewTaken = { addingTodo = false },
                                    onBack = back,
                                    modifier = modifier,
                                )
                            Destination.PEOPLE ->
                                PeopleScreen(
                                    viewModel {
                                        PeopleViewModel(
                                            graph.groups,
                                            group,
                                            graph::identifier,
                                            graph::today,
                                            graph::now,
                                            graph.syncing::poll,
                                        )
                                    },
                                    onBack = back,
                                    onRecord = {
                                        stack.add(
                                            EntryEditor(
                                                key.group,
                                                from = it.from.hex,
                                                to = it.to.hex,
                                                amount = it.amount.units,
                                            )
                                        )
                                    },
                                    onSettings = { go(Destination.SETTINGS) },
                                    modifier = modifier,
                                    onInvite = { stack.add(Invite(key.group)) },
                                )
                            Destination.ACTIVITY ->
                                ActivityScreen(
                                    viewModel {
                                        ActivityViewModel(
                                            graph.groups,
                                            group,
                                            graph::today,
                                            graph::now,
                                            graph.syncing::now,
                                            graph.syncing::poll,
                                            graph.syncing::pause,
                                            graph.syncing::discardUnsynced,
                                        )
                                    },
                                    // The same one as the todo list's, which shares the group's
                                    // store.
                                    viewModel {
                                        TodoViewModel(
                                            graph.groups,
                                            group,
                                            graph::identifier,
                                            graph::today,
                                            graph::now,
                                            graph.scope,
                                        )
                                    },
                                    onBack = back,
                                    onEdit = { stack.add(EntryEditor(key.group, it.hex)) },
                                    onStep = { stack.add(HistoryStep(key.group, it.hex)) },
                                    onShare = { stack.add(BackendSetup(key.group)) },
                                    onSyncProblem = { stack.add(SyncProblem(key.group)) },
                                    onTodos = { go(Destination.TODOS) },
                                    onSettings = { go(Destination.SETTINGS) },
                                    modifier = modifier,
                                )
                            Destination.SETTINGS ->
                                GroupSettingsScreen(
                                    viewModel {
                                        GroupSettingsViewModel(
                                            graph.groups,
                                            group,
                                            graph::identifier,
                                            graph::today,
                                            graph::now,
                                            {
                                                graph.syncing.forget(it)
                                                graph.notifications.forget(it)
                                            },
                                            graph.syncing::unshare,
                                            graph.syncing::interval,
                                            graph.scope,
                                        )
                                    },
                                    onBack = back,
                                    onBackend = { stack.add(BackendSetup(key.group)) },
                                    onExport = { stack.add(Export(listOf(key.group))) },
                                    onCategories = { stack.add(CategorySettings(key.group)) },
                                    onInvite = { stack.add(Invite(key.group)) },
                                    onDeleted = { while (stack.size > 1) pop() },
                                    modifier = modifier,
                                )
                        }
                    }
                }
                entry<CategorySettings> { key ->
                    CategorySettingsScreen(
                        viewModel {
                            CategorySettingsViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph::identifier,
                                graph::today,
                                graph::now,
                                graph.scope,
                            )
                        },
                        onBack = pop,
                    )
                }
                entry<TidyUp> { key ->
                    TidyScreen(
                        viewModel {
                            TidyViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph::identifier,
                                graph::today,
                                graph::now,
                                rank = { graph.rank(it) },
                                guess = graph::guess,
                                scope = graph.scope,
                            )
                        },
                        onBack = pop,
                    )
                }
                entry<StatisticsChart> { key ->
                    ChartScreen(
                        viewModel {
                            StatisticsViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph::today,
                            )
                        },
                        Chart.valueOf(key.chart),
                        onBack = { pop() },
                        onEntries = { listing, filter ->
                            stack.add(ChartEntries.of(key.group, listing, filter))
                        },
                    )
                }
                entry<ChartEntries> { key ->
                    OverviewScreen(
                        viewModel {
                            OverviewViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph::identifier,
                                graph::today,
                                graph::now,
                                graph.scope,
                                graph.syncing::poll,
                                key.filter,
                            )
                        },
                        deleteRequested = deleting?.let(EntryId::parse),
                        onDeleteTaken = { deleting = null },
                        onBack = { pop() },
                        onOpen = { stack.add(EntryDetail(key.group, it.hex)) },
                        onEdit = { stack.add(EntryEditor(key.group, it.hex)) },
                        onDuplicate = {
                            stack.add(EntryEditor(key.group, it.hex, duplicate = true))
                        },
                        onHistory = { stack.add(EntryHistory(key.group, it.hex)) },
                        onSyncProblem = {},
                        onActivity = {},
                        onBalances = {},
                        onTodos = {},
                        onSettings = {},
                        listing = Listing(key.title, key.subtitle),
                    )
                }
                entry<EntryEditor> { key ->
                    val separator =
                        DecimalFormatSymbols.getInstance(LocalConfiguration.current.locales[0])
                            .decimalSeparator
                    val settlement = stringResource(R.string.settle_description)
                    val transferDescription = stringResource(R.string.kind_transfer)
                    EntryEditorScreen(
                        viewModel {
                            EntryEditorViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                key.entry?.let(EntryId::parse),
                                key.duplicate,
                                key.settling,
                                settlement,
                                transferDescription,
                                separator,
                                graph::identifier,
                                graph::today,
                                graph::now,
                                key.series?.let(SeriesId::parse),
                                guess = graph::guess,
                            )
                        },
                        onClose = { pop() },
                    )
                }
                entry<EntryDetail> { key ->
                    EntryDetailScreen(
                        viewModel {
                            EntryDetailViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                EntryId.parse(key.entry),
                                graph::today,
                                graph::identifier,
                                graph::now,
                                graph.attachments,
                                graph.scope,
                            )
                        },
                        onBack = { pop() },
                        onEdit = { stack.add(EntryEditor(key.group, key.entry)) },
                        onDuplicate = {
                            stack.add(EntryEditor(key.group, key.entry, duplicate = true))
                        },
                        onHistory = { stack.add(EntryHistory(key.group, key.entry)) },
                        onDelete = {
                            pop()
                            deleting = key.entry
                        },
                        onSeries =
                            if (key.fromSeries) null
                            else {
                                { stack.add(RecurringSeries(key.group, it.hex)) }
                            },
                    )
                }
                entry<RecurringSeries> { key ->
                    SeriesScreen(
                        viewModel {
                            SeriesViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                SeriesId.parse(key.series),
                                graph::identifier,
                                graph::today,
                                graph::now,
                            )
                        },
                        onBack = { pop() },
                        onChange = { stack.add(EntryEditor(key.group, series = key.series)) },
                        onOpen = { stack.add(EntryDetail(key.group, it.hex, fromSeries = true)) },
                        onStep = { stack.add(HistoryStep(key.group, it.hex, fromSeries = true)) },
                    )
                }
                entry<AllSeries> { key ->
                    SeriesListScreen(
                        viewModel {
                            SeriesListViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph::today,
                            )
                        },
                        onBack = { pop() },
                        onOpen = { stack.add(RecurringSeries(key.group, it.hex)) },
                    )
                }
                entry<EntryHistory> { key ->
                    EntryHistoryScreen(
                        viewModel {
                            EntryHistoryViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                EntryId.parse(key.entry),
                            )
                        },
                        onBack = { pop() },
                        onStep = { stack.add(HistoryStep(key.group, it.hex, fromEntry = true)) },
                    )
                }
                entry<HistoryStep> { key ->
                    StepScreen(
                        viewModel {
                            StepViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                EventId.parse(key.event),
                            )
                        },
                        onBack = { pop() },
                        onEntry =
                            if (key.fromEntry) null
                            else {
                                { stack.add(EntryDetail(key.group, it.hex)) }
                            },
                        onEntryHistory =
                            if (key.fromEntry) null
                            else {
                                { stack.add(EntryHistory(key.group, it.hex)) }
                            },
                        onSeries =
                            if (key.fromSeries) null
                            else {
                                { stack.add(RecurringSeries(key.group, it.hex)) }
                            },
                    )
                }
                entry<SyncProblem> { key ->
                    SyncProblemScreen(
                        viewModel {
                            SyncProblemViewModel(
                                graph.groups,
                                GroupId.parse(key.group),
                                graph.syncing::now,
                            )
                        },
                        onBack = { pop() },
                    )
                }
            },
    )
}
