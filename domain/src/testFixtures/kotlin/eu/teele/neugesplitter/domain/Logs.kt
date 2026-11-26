package eu.teele.neugesplitter.domain

import eu.teele.neugesplitter.domain.comment.Attachment
import eu.teele.neugesplitter.domain.comment.CommentChanges
import eu.teele.neugesplitter.domain.comment.NewComment
import eu.teele.neugesplitter.domain.entry.Entry
import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.event.EntryChanges
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.event.GroupChanges
import eu.teele.neugesplitter.domain.event.GroupDetails
import eu.teele.neugesplitter.domain.event.TodoChanges
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.group.Member
import eu.teele.neugesplitter.domain.recurrence.Interval
import eu.teele.neugesplitter.domain.recurrence.Mode
import eu.teele.neugesplitter.domain.recurrence.Segment
import eu.teele.neugesplitter.domain.recurrence.Template
import eu.teele.neugesplitter.domain.todo.Todo
import eu.teele.neugesplitter.domain.todo.TodoMove
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.AttachmentName
import eu.teele.neugesplitter.domain.value.CommentId
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EntryId
import eu.teele.neugesplitter.domain.value.EventId
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.domain.value.Scale
import eu.teele.neugesplitter.domain.value.SeriesId
import eu.teele.neugesplitter.domain.value.TodoId
import java.time.Instant

val GROUP: GroupId = GroupId.parse("%032x".format(0xc0a1))

val AT: Instant = Instant.parse("2026-08-31T18:04:11Z")

val TODAY: EntryDate = EntryDate.parse("2026-08-31")

fun entryId(n: Int): EntryId = EntryId.parse("%032x".format(0xe000 + n))

val RENT: SeriesId = SeriesId.parse("%032x".format(0x5e1))

fun todoId(n: Int): TodoId = TodoId.parse("%032x".format(0x7000 + n))

fun todo(n: Int, description: String = "Todo $n"): Todo = Todo(todoId(n), description)

fun commentId(n: Int): CommentId = CommentId.parse("%032x".format(0xc000 + n))

fun attachmentName(n: Int): AttachmentName = AttachmentName.parse("%064x".format(0xa000 + n))

fun attachment(n: Int, preview: AttachmentName? = null): Attachment =
    Attachment(attachmentName(n), "file-$n.pdf", "application/pdf", 1000L + n, preview)

fun date(text: String): EntryDate = EntryDate.parse(text)

fun template(
    amount: Amount,
    payers: Side,
    beneficiaries: Side,
    description: String = "Rent",
): Template = Template(Kind.EXPENSE, description, amount, payers, beneficiaries)

fun segment(interval: Interval, template: Template, mode: Mode = Mode.AUTOMATIC) =
    Segment(interval, mode, template)

fun entry(
    n: Int,
    amount: Amount,
    payers: Side,
    beneficiaries: Side,
    kind: Kind = Kind.EXPENSE,
    description: String = "Entry $n",
): Entry = Entry(entryId(n), kind, description, TODAY, amount, payers, beneficiaries)

/**
 * A log in the order it was written, with event identifiers handed in rather than drawn, because
 * the domain may not draw one itself (development.md 1).
 */
class Log(private val by: MemberId = ANNA, private val group: GroupId = GROUP) {

    private val events = mutableListOf<Event>()
    private var serial = 0

    private fun id(): EventId = EventId.parse("%032x".format(++serial))

    fun create(name: String = "Test", scale: Scale = Scale.DEFAULT) = apply {
        events += Event.GroupCreated(id(), by, AT, GroupDetails(group, scale, name))
    }

    fun update(changes: GroupChanges) = apply {
        events += Event.GroupUpdated(id(), by, AT, changes)
    }

    fun add(member: MemberId, name: String) = apply {
        events += Event.MemberAdded(id(), by, AT, Member(member, name))
    }

    fun rename(target: MemberId, name: String) = apply {
        events += Event.MemberRenamed(id(), by, AT, target, name)
    }

    fun remove(target: MemberId) = apply { events += Event.MemberRemoved(id(), by, AT, target) }

    fun record(entry: Entry) = apply { events += Event.EntryCreated(id(), by, AT, entry) }

    fun update(target: EntryId, changes: EntryChanges) = apply {
        events += Event.EntryUpdated(id(), by, AT, target, changes)
    }

    fun delete(target: EntryId) = apply { events += Event.EntryDeleted(id(), by, AT, target) }

    fun start(series: SeriesId, from: String, segment: Segment) = apply {
        events += Event.SeriesCreated(id(), by, AT, series, date(from), segment)
    }

    fun amend(target: SeriesId, from: String, segment: Segment) = apply {
        events += Event.SeriesAmended(id(), by, AT, target, date(from), segment)
    }

    fun stop(target: SeriesId, from: String, until: String? = null) = apply {
        events += Event.SeriesStopped(id(), by, AT, target, date(from), until?.let(::date))
    }

    fun resume(target: SeriesId, from: String, until: String? = null) = apply {
        events += Event.SeriesContinued(id(), by, AT, target, date(from), until?.let(::date))
    }

    fun delete(target: SeriesId) = apply { events += Event.SeriesDeleted(id(), by, AT, target) }

    // Occurrence events take the derived id, as format-spec 6 requires, not the next serial.
    fun confirm(series: SeriesId, due: String) = apply {
        events +=
            Event.OccurrenceConfirmed(
                EventId.occurrence(series, date(due)),
                by,
                AT,
                series,
                date(due),
            )
    }

    fun decline(series: SeriesId, due: String) = apply {
        events +=
            Event.OccurrenceDeleted(
                EventId.occurrence(series, date(due)),
                by,
                AT,
                series,
                date(due),
            )
    }

    fun amend(series: SeriesId, due: String, on: String, entry: Template) = apply {
        events +=
            Event.OccurrenceAmended(
                EventId.occurrence(series, date(due)),
                by,
                AT,
                series,
                date(due),
                date(on),
                entry,
            )
    }

    fun events(): List<Event> = events.toList()

    fun todo(todo: Todo) = apply { events += Event.TodoCreated(id(), by, AT, todo) }

    fun update(target: TodoId, changes: TodoChanges) = apply {
        events += Event.TodoUpdated(id(), by, AT, target, changes)
    }

    fun move(target: TodoId, position: Int) = moves(TodoMove(target, position))

    fun moves(vararg moves: TodoMove) = apply {
        events += Event.TodoMoved(id(), by, AT, moves.toList())
    }

    fun complete(target: TodoId) = complete(listOf(target))

    fun complete(targets: List<TodoId>) = apply {
        events += Event.TodoCompleted(id(), by, AT, targets)
    }

    fun reopen(target: TodoId) = reopen(listOf(target))

    fun reopen(targets: List<TodoId>) = apply {
        events += Event.TodoReopened(id(), by, AT, targets)
    }

    fun delete(target: TodoId) = apply { events += Event.TodoDeleted(id(), by, AT, target) }

    fun comment(comment: NewComment, at: Instant = AT, by: MemberId = this.by) = apply {
        events += Event.CommentCreated(id(), by, at, comment)
    }

    fun update(target: CommentId, changes: CommentChanges) = apply {
        events += Event.CommentUpdated(id(), by, AT, target, changes)
    }

    fun delete(target: CommentId) = apply { events += Event.CommentDeleted(id(), by, AT, target) }

    fun replay(): Group = Group.replay(events)
}
