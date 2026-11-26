package eu.teele.neugesplitter.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.teele.neugesplitter.domain.event.Change
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.event.GroupChanges
import eu.teele.neugesplitter.domain.event.or
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.group.Member
import eu.teele.neugesplitter.domain.value.Colour
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EventId
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.storage.settings.SyncState
import java.net.URI
import java.time.Instant
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * @property loaded false until the group has been read once.
 * @property title the group's emoji and name; null once loaded only if this device no longer holds
 *   the group.
 * @property members those not removed, in the order they joined.
 * @property defaultParticipants who a new entry starts with, without the removed; null for everyone
 *   (SP-8).
 * @property sync how the group's sync stands; null for a group kept only on this device.
 */
data class GroupSettingsState(
    val loaded: Boolean = false,
    val title: String? = null,
    val name: String = "",
    val description: String? = null,
    val emoji: String? = null,
    val colour: Colour? = null,
    val members: List<Member> = emptyList(),
    val defaultParticipants: List<MemberId>? = null,
    val backend: Shared? = null,
    val sync: SyncState? = null,
)

/** An emoji and colour chosen but not yet written; null for what is left as it is. */
private data class Looks(val emoji: Change<String?> = Change.Unchanged, val colour: Colour? = null)

/**
 * Where a shared group is kept, whether it is encrypted there (PR-11), the shortest wait between
 * its background polls (SY-13), and how long its changes have to stop before they go up (SY-14).
 */
data class Shared(
    val host: String,
    val bucket: String,
    val encrypted: Boolean,
    val interval: Duration,
    val delay: Duration,
)

/**
 * What a group is called and looks like, who entries start with, and where it is kept. A new emoji
 * or colour shows at once but is written only by [commit], so that trying a few writes one change.
 */
class GroupSettingsViewModel(
    private val repository: GroupRepository,
    private val group: GroupId,
    private val identifier: () -> String,
    private val today: () -> EntryDate,
    private val now: () -> Instant,
    /** Stops syncing a deleted group and forgets its secrets. */
    private val forget: (GroupId) -> Unit = {},
    /** Has a group polled at most this often (SY-13). */
    private val setInterval: (GroupId, Duration) -> Unit = { _, _ -> },
    /** Where [commit] writes, which must outlive this view model. */
    private val scope: CoroutineScope? = null,
) : ViewModel() {

    private val looks = MutableStateFlow(Looks())

    private val stored: Flow<GroupSettingsState> =
        combine(
                repository.group(group),
                repository.backends.state(group),
                repository.backends.interval(group),
                repository.backends.delay(group),
            ) { log, sync, interval, delay ->
                if (log == null) return@combine GroupSettingsState(loaded = true)
                val shared =
                    sync?.let {
                        repository.backends.settings(group)?.let { at ->
                            Shared(
                                URI(at.endpoint).host ?: at.endpoint,
                                at.bucket,
                                repository.backends.root(group) != null,
                                interval ?: return@let null,
                                delay ?: return@let null,
                            )
                        }
                    }
                settings(log).copy(backend = shared, sync = sync)
            }
            .flowOn(Dispatchers.IO)

    val state: StateFlow<GroupSettingsState> =
        combine(stored, looks) { stored, looks ->
                if (stored.title == null) return@combine stored
                val emoji = looks.emoji.or(stored.emoji)
                stored.copy(
                    title = listOfNotNull(emoji, stored.name).joinToString(" "),
                    emoji = emoji,
                    colour = looks.colour ?: stored.colour,
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GroupSettingsState())

    /** Writes nothing if the name is blank or is the one the group has (GR-2). */
    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == state.value.name) return
        write(GroupChanges(name = Change.To(trimmed)))
    }

    /** A blank description is none. Writes nothing if it is the one the group has (GR-2). */
    fun describe(description: String) {
        val trimmed = description.trim().ifEmpty { null }
        if (trimmed == state.value.description) return
        write(GroupChanges(description = Change.To(trimmed)))
    }

    /**
     * Chooses [emoji], or clears it if it was the one chosen, as the new-group flow does (GR-2).
     * Written by [commit].
     */
    fun emoji(emoji: String) {
        val chosen = emoji.takeIf { state.value.emoji != it }
        looks.update { it.copy(emoji = Change.To(chosen)) }
    }

    /** Chooses [colour] (GR-2). Written by [commit]. */
    fun colour(colour: Colour) {
        looks.update { it.copy(colour = colour) }
    }

    /**
     * Writes the emoji and colour chosen since the last commit as one change, leaving out what the
     * group already has; nothing if that is all (GR-2). Called on leaving the screen or the app.
     */
    fun commit() {
        val chosen = looks.value
        if (chosen == Looks()) return
        (scope ?: viewModelScope).launch(Dispatchers.IO) {
            val current = repository.load(group)
            val emoji = chosen.emoji
            val colour = chosen.colour
            val changes =
                GroupChanges(
                    emoji =
                        if (emoji is Change.To && emoji.value != current?.emoji) emoji
                        else Change.Unchanged,
                    colour =
                        if (colour != null && colour != current?.colour) Change.To(colour)
                        else Change.Unchanged,
                )
            if (current != null && changes != GroupChanges()) {
                val by = repository.actingAs(group)
                if (by != null) {
                    val event = Event.GroupUpdated(EventId.parse(identifier()), by, now(), changes)
                    repository.append(group, listOf(event), today())
                }
            }
            looks.compareAndSet(chosen, Looks())
        }
    }

    override fun onCleared() {
        commit()
    }

    /**
     * Starts new entries with [chosen] of the members. All of them is stored as everyone, so that
     * members added later are included (SP-8). Writes nothing for none, or for what the group has.
     */
    fun defaultParticipants(chosen: Set<MemberId>) {
        val current = state.value
        val picked = current.members.map { it.id }.filter { it in chosen }
        if (picked.isEmpty()) return
        val change = picked.takeIf { it.size < current.members.size }
        val before = current.defaultParticipants
        if (
            change == before ||
                (change != null && before != null && change.toSet() == before.toSet())
        )
            return
        write(GroupChanges(defaultParticipants = Change.To(change)))
    }

    /** Polls at most every [interval] (SY-13); changes nothing for the one the group has. */
    fun interval(interval: Duration) {
        if (interval == state.value.backend?.interval) return
        viewModelScope.launch(Dispatchers.IO) { setInterval(group, interval) }
    }

    /**
     * Syncs once changes have stopped for [delay], on this device only (SY-14); changes nothing for
     * the one the group has.
     */
    fun delay(delay: Duration) {
        if (delay == state.value.backend?.delay) return
        viewModelScope.launch(Dispatchers.IO) { repository.backends.setDelay(group, delay) }
    }

    /** Removes the group from this device (GR-11), then runs [then]. The screen has asked first. */
    fun delete(then: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                forget(group)
                repository.delete(group)
            }
            then()
        }
    }

    /**
     * Stops sharing the group: this device keeps it as a new local group, and nothing of its
     * backend (BE-17). Runs [then] with the new group. The screen has asked first.
     */
    fun unshare(then: (GroupId) -> Unit) {
        val copy = GroupId.parse(identifier())
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                forget(group)
                repository.unshare(group, copy, today())
            }
            then(copy)
        }
    }

    private fun write(changes: GroupChanges) {
        viewModelScope.launch(Dispatchers.IO) {
            val by = repository.actingAs(group) ?: return@launch
            val event = Event.GroupUpdated(EventId.parse(identifier()), by, now(), changes)
            repository.append(group, listOf(event), today())
        }
    }
}

private fun settings(group: Group): GroupSettingsState =
    GroupSettingsState(
        loaded = true,
        title = listOfNotNull(group.emoji, group.name).joinToString(" "),
        name = group.name,
        description = group.description,
        emoji = group.emoji,
        colour = group.colour,
        members = group.members.values.filter { it.id !in group.removed },
        defaultParticipants = group.defaultParticipants?.filter { it !in group.removed },
    )
