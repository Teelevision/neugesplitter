package eu.teele.neugesplitter.ui.detail

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.teele.neugesplitter.Attachments
import eu.teele.neugesplitter.domain.category.Category
import eu.teele.neugesplitter.domain.comment.Attachment
import eu.teele.neugesplitter.domain.comment.CommentChanges
import eu.teele.neugesplitter.domain.comment.Commented
import eu.teele.neugesplitter.domain.comment.NewComment
import eu.teele.neugesplitter.domain.entry.Entry
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.event.Change
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.AttachmentName
import eu.teele.neugesplitter.domain.value.CommentId
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EntryId
import eu.teele.neugesplitter.domain.value.EventId
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.Scale
import eu.teele.neugesplitter.domain.value.SeriesId
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.ui.editor.Recurrence
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One member's part of one side, unrounded (SP-7). */
data class Part(val name: String, val amount: Amount)

/** A comment as the entry shows it (EN-11); [author] is null for a member no longer known. */
data class ShownComment(
    val id: CommentId,
    val author: String?,
    val at: Instant,
    val text: String,
    val attachments: List<Attachment>,
    val edited: Boolean,
)

/**
 * A comment being written: [editing] is the one it changes, null for a new one, and [attaching]
 * counts the files still being kept; [failed] says one of them could not be read.
 */
data class Draft(
    val editing: CommentId? = null,
    val text: String = "",
    val attachments: List<Attachment> = emptyList(),
    val attaching: Int = 0,
    val failed: Boolean = false,
) {
    val savable: Boolean
        get() = attaching == 0 && (text.isNotBlank() || attachments.isNotEmpty())
}

/** An attachment being opened (EN-11): shown here if it is an image, else in another app. */
sealed interface Opening {
    data object Loading : Opening

    data class Image(val bitmap: Bitmap, val elsewhere: Elsewhere) : Opening

    data class Elsewhere(val uri: Uri, val type: String) : Opening

    /** Neither held nor to be fetched now. */
    data object Unavailable : Opening
}

/**
 * @property series the series the entry came from, if it did (RE-9).
 * @property recurrence how that series repeats on the occurrence's due date; null where it no
 *   longer does.
 * @property due the occurrence's due date.
 * @property scheduled whether the series makes [due] due (format-spec 4.2).
 * @property on what a comment written here is on.
 * @property comments the comments on it, oldest first (EN-11).
 */
data class Detail(
    val entry: Entry,
    val scale: Scale,
    val payers: List<Part>,
    val beneficiaries: List<Part>,
    val author: String?,
    val edited: Boolean,
    val category: Category? = null,
    val series: SeriesId? = null,
    val recurrence: Recurrence? = null,
    val due: EntryDate? = null,
    val scheduled: Boolean = true,
    val on: Commented? = null,
    val comments: List<ShownComment> = emptyList(),
)

/** @property detail null once loaded only if the entry is gone, deleted or with its group. */
data class EntryDetailState(val loaded: Boolean = false, val detail: Detail? = null)

/**
 * One entry, an occurrence due by [today] included, and the comments on it (EN-11); while it is
 * shown, every change to it counts as seen (HI-6).
 *
 * @param scope outlives the screen, so that a comment saved as it closes is still written.
 */
class EntryDetailViewModel(
    private val repository: GroupRepository,
    private val group: GroupId,
    entry: EntryId,
    private val today: () -> EntryDate,
    private val identifier: () -> String,
    private val now: () -> Instant,
    private val attachments: Attachments,
    private val scope: CoroutineScope,
) : ViewModel() {

    private val drafted = MutableStateFlow<Draft?>(null)
    private val opened = MutableStateFlow<Opening?>(null)
    private var loading: Job? = null
    private val previews = ConcurrentHashMap<AttachmentName, Bitmap>()

    val draft: StateFlow<Draft?> = drafted
    val opening: StateFlow<Opening?> = opened

    val state: StateFlow<EntryDetailState> =
        repository
            .group(group)
            .map { EntryDetailState(loaded = true, detail = it?.detail(entry)) }
            .onEach { if (it.detail != null) repository.seen(group, entry) }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EntryDetailState())

    /** Starts a new comment. */
    fun write() {
        drafted.value = Draft()
    }

    fun edit(comment: ShownComment) {
        drafted.value = Draft(comment.id, comment.text, comment.attachments)
    }

    fun type(text: String) {
        drafted.update { it?.copy(text = text.take(TEXT)) }
    }

    /** Keeps the files at [uris] on the device and adds them to the draft as each is kept. */
    fun attach(uris: List<Uri>) {
        if (uris.isEmpty() || drafted.value == null) return
        drafted.update { it?.copy(attaching = it.attaching + uris.size, failed = false) }
        viewModelScope.launch {
            for (uri in uris) {
                val attached =
                    try {
                        attachments.attach(group, uri)
                    } catch (_: IOException) {
                        null
                    } catch (_: SecurityException) {
                        null
                    }
                drafted.update { draft ->
                    draft?.copy(
                        attaching = draft.attaching - 1,
                        attachments =
                            if (attached == null || attached in draft.attachments) draft.attachments
                            else draft.attachments + attached,
                        failed = draft.failed || attached == null,
                    )
                }
            }
        }
    }

    fun detach(attachment: Attachment) {
        drafted.update { it?.copy(attachments = it.attachments - attachment) }
    }

    fun discard() {
        drafted.value = null
    }

    /** Writes the draft, a new comment or only what changed of the one edited, and closes it. */
    fun save() {
        val draft = drafted.value?.takeIf { it.savable } ?: return
        val on = state.value.detail?.on ?: return
        drafted.value = null
        val text = draft.text.trim()
        scope.launch(Dispatchers.IO) {
            val by = repository.actingAs(group) ?: return@launch
            val event =
                if (draft.editing == null) {
                    val id = CommentId.parse(identifier())
                    Event.CommentCreated(
                        eventId(),
                        by,
                        now(),
                        NewComment(id, on, text, draft.attachments),
                    )
                } else {
                    val current = repository.load(group) ?: return@launch
                    val before =
                        current.comments[draft.editing]
                            ?: current.uncommented[draft.editing]
                            ?: return@launch
                    val changes =
                        CommentChanges(
                            text = if (before.text == text) Change.Unchanged else Change.To(text),
                            attachments =
                                if (before.attachments == draft.attachments) Change.Unchanged
                                else Change.To(draft.attachments),
                        )
                    if (changes.isEmpty) return@launch
                    Event.CommentUpdated(eventId(), by, now(), draft.editing, changes)
                }
            // Up before the event that names them (format-spec 9).
            attachments.unsend(group, draft.attachments)
            repository.append(group, listOf(event), today())
        }
    }

    fun delete(comment: CommentId) {
        scope.launch(Dispatchers.IO) {
            val by = repository.actingAs(group) ?: return@launch
            if (repository.load(group)?.comments?.containsKey(comment) != true) return@launch
            repository.append(
                group,
                listOf(Event.CommentDeleted(eventId(), by, now(), comment)),
                today(),
            )
        }
    }

    /** [attachment]'s preview, if it has one that can be had and shown. */
    suspend fun preview(attachment: Attachment): Bitmap? {
        val name = attachment.preview ?: return null
        previews[name]?.let {
            return it
        }
        return attachments.preview(group, attachment)?.also { previews[name] = it }
    }

    /**
     * Fetches [attachment] if it is not held, and shows it no larger than [side] if it is an image
     * that decodes, else has it opened elsewhere.
     */
    fun open(attachment: Attachment, side: Int) {
        loading?.cancel()
        opened.value = Opening.Loading
        loading =
            viewModelScope.launch {
                val file = attachments.file(group, attachment)
                opened.value =
                    if (file == null) Opening.Unavailable
                    else {
                        val elsewhere =
                            Opening.Elsewhere(attachments.uri(file, attachment), attachment.type)
                        val image =
                            if (attachment.type.startsWith("image/")) attachments.image(file, side)
                            else null
                        image?.let { Opening.Image(it, elsewhere) } ?: elsewhere
                    }
            }
    }

    /** Closes what [open] showed, or stops it. */
    fun close() {
        loading?.cancel()
        opened.value = null
    }

    private fun eventId() = EventId.parse(identifier())

    private fun Group.detail(id: EntryId): Detail? {
        val occurrence = if (id in entries) null else occurrence(id, today())
        val entry = entries[id] ?: occurrence?.entry ?: return null
        fun parts(side: Side) =
            side.parts(entry.amount).map { (member, part) ->
                Part(members.getValue(member).name, part)
            }
        val authorship = authors[id]
        return Detail(
            entry = entry,
            scale = scale,
            payers = parts(entry.payers),
            beneficiaries = parts(entry.beneficiaries),
            author = authorship?.let { members[it.by]?.name },
            edited = authorship?.edited == true,
            category = entry.categoryId?.let(categories::get),
            series = occurrence?.series,
            recurrence =
                occurrence
                    ?.let { series[it.series]?.segment(it.due) }
                    ?.let { Recurrence(it.interval, it.mode) },
            due = occurrence?.due,
            scheduled = occurrence?.let { series[it.series]?.scheduled(it.due) } != false,
            on =
                if (occurrence == null) Commented.Entry(id)
                else Commented.Occurrence(occurrence.series, occurrence.due),
            comments =
                comments(id).map {
                    ShownComment(
                        it.id,
                        members[it.by]?.name,
                        it.at,
                        it.text,
                        it.attachments,
                        it.edited,
                    )
                },
        )
    }

    companion object {
        /** Well within the format's longest string (format-spec 4.1). */
        const val TEXT = 10_000
    }
}
