package eu.teele.neugesplitter.domain.group

import eu.teele.neugesplitter.domain.Malformed
import eu.teele.neugesplitter.domain.balance.Settlement
import eu.teele.neugesplitter.domain.category.Category
import eu.teele.neugesplitter.domain.category.defaultCategories
import eu.teele.neugesplitter.domain.comment.Comment
import eu.teele.neugesplitter.domain.comment.Commented
import eu.teele.neugesplitter.domain.entry.Entry
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.event.EntryChanges
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.event.GroupChanges
import eu.teele.neugesplitter.domain.event.GroupDetails
import eu.teele.neugesplitter.domain.event.or
import eu.teele.neugesplitter.domain.recurrence.Decision
import eu.teele.neugesplitter.domain.recurrence.Occurrence
import eu.teele.neugesplitter.domain.recurrence.Series
import eu.teele.neugesplitter.domain.recurrence.Stop
import eu.teele.neugesplitter.domain.recurrence.Template
import eu.teele.neugesplitter.domain.todo.Todo
import eu.teele.neugesplitter.domain.todo.moved
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.CategoryId
import eu.teele.neugesplitter.domain.value.Colour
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
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap

/**
 * A group, which is the only aggregate: one group is one consistency boundary and nothing refers
 * across groups (development.md 1, GR-1, ID-2).
 *
 * This is the state a log produces, not the log itself. Nothing is ever deleted from the log, so
 * removal is a flag and a deleted entry is kept here too — an `entry.updated` after a deletion
 * resurrects it, which is how HI-9 works without a second mechanism (event-model 4).
 */
data class Group(
    val id: GroupId,
    val scale: Scale,
    val name: String,
    val description: String? = null,
    val emoji: String? = null,
    val colour: Colour? = null,
    /** Null is not "none" but "everyone", and is where every group starts (format-spec 4.2). */
    val defaultParticipants: List<MemberId>? = null,
    val members: Map<MemberId, Member> = emptyMap(),
    val removed: Set<MemberId> = emptySet(),
    val entries: Map<EntryId, Entry> = emptyMap(),
    val deleted: Map<EntryId, Entry> = emptyMap(),
    /** Every entry ever created, deleted ones included, in the order of creation (HI-4). */
    val authors: Map<EntryId, Authorship> = emptyMap(),
    /** Deleted ones included, because an occurrence amended after the deletion still stands. */
    val series: Map<SeriesId, Series> = emptyMap(),
    /** The todo list in its order, done ones included (TD-1, TD-5). */
    val todos: List<Todo> = emptyList(),
    /** Every todo deleted, which a later event may still name and then leaves alone. */
    val binned: Map<TodoId, Todo> = emptyMap(),
    val categories: Map<CategoryId, Category> = defaultCategories().associateBy { it.id },
    /** On entries and occurrences, deleted entries' included (EN-11). */
    val comments: Map<CommentId, Comment> = emptyMap(),
    /** Every comment deleted, which a `comment.updated` restores. */
    val uncommented: Map<CommentId, Comment> = emptyMap(),
) {

    /**
     * This group with [event] applied (format-spec 4.2).
     *
     * @throws Malformed if the event contradicts the state before it.
     */
    operator fun plus(event: Event): Group =
        when (event) {
            is Event.GroupCreated ->
                throw Malformed("group.created is the first event of a group and appears once")

            is Event.GroupUpdated -> merged(event.group)

            is Event.MemberAdded -> {
                if (event.member.id in members) {
                    throw Malformed("member ${event.member.id} is added twice")
                }
                copy(members = members + (event.member.id to event.member))
            }

            is Event.MemberRenamed -> {
                val member = known(event.target)
                copy(members = members + (event.target to member.copy(name = event.name)))
            }

            // Removing twice is not a contradiction: two installations may do it independently.
            is Event.MemberRemoved -> {
                known(event.target)
                copy(removed = removed + event.target)
            }

            is Event.EntryCreated -> {
                if (event.entry.id in entries || event.entry.id in deleted) {
                    throw Malformed("entry ${event.entry.id} is created twice")
                }
                copy(
                    entries = entries.with(event.entry.id, checked(event.entry)),
                    authors = authors.with(event.entry.id, Authorship(event.by)),
                )
            }

            is Event.EntryUpdated -> {
                val entry = checked(known(event.target).merged(event.entry))
                copy(
                    entries = entries.with(entry.id, entry),
                    deleted = deleted.without(entry.id),
                    authors = authors.with(entry.id, authors.getValue(entry.id).copy(edited = true)),
                )
            }

            is Event.EntryDeleted -> {
                val entry = known(event.target)
                copy(entries = entries.without(entry.id), deleted = deleted.with(entry.id, entry))
            }

            is Event.CategoryCreated -> {
                if (event.category.id in categories) {
                    throw Malformed("category ${event.category.id} is created twice")
                }
                if (event.category.builtin != null) {
                    throw Malformed("a built-in category cannot be created by an event")
                }
                copy(categories = categories.with(event.category.id, event.category))
            }

            is Event.CategoryUpdated -> {
                val category = categories[event.target]
                if (category == null) {
                    this
                } else {
                    val changes = event.category
                    val name = changes.name.or(category.name)
                    val emoji = changes.emoji.or(category.emoji)
                    if (category.builtin == null && name.isNullOrBlank()) {
                        throw Malformed("custom category ${category.id} must have a name")
                    }
                    if (emoji.isBlank())
                        throw Malformed("category ${category.id} must have an emoji")
                    val updated = category.copy(name = name, emoji = emoji)
                    copy(categories = categories.with(updated.id, updated))
                }
            }

            is Event.CategoryDeleted -> {
                categories[event.target]?.let { category ->
                    copy(categories = categories.with(category.id, category.copy(deleted = true)))
                } ?: this
            }

            is Event.CategoryRestored -> {
                categories[event.target]?.let { category ->
                    copy(categories = categories.with(category.id, category.copy(deleted = false)))
                } ?: this
            }

            is Event.SeriesCreated -> {
                if (event.series in series) {
                    throw Malformed("series ${event.series} is created twice")
                }
                val template = checked(event.segment.template, "series ${event.series}")
                val segment = event.segment.copy(template = template)
                val created = Series(event.series, listOf(event.from to segment))
                copy(series = series.with(event.series, created))
            }

            is Event.SeriesAmended -> {
                val template = checked(event.segment.template, "series ${event.target}")
                val segment = event.segment.copy(template = template)
                revised(event.target) { it.from(event.from, segment).restored() }
            }

            is Event.SeriesStopped ->
                revised(event.target) { it.stopped(span(event.from, event.until, event.type)) }

            is Event.SeriesContinued ->
                revised(event.target) { it.continued(span(event.from, event.until, event.type)) }

            is Event.SeriesDeleted -> revised(event.target) { it.removed() }

            is Event.OccurrenceConfirmed ->
                revised(event.series) { it.decided(event.due, Decision.Confirmed) }

            is Event.OccurrenceDeleted ->
                revised(event.series) { it.decided(event.due, Decision.Deleted) }

            is Event.OccurrenceAmended -> {
                val entry =
                    checked(event.entry, "occurrence ${event.due} of series ${event.series}")
                revised(event.series) { it.decided(event.due, Decision.Amended(event.date, entry)) }
            }

            is Event.TodoCreated -> {
                val todo = event.todo
                if (todo.id in binned || todos.any { it.id == todo.id }) {
                    throw Malformed("todo ${todo.id} is created twice")
                }
                todo.assignees.forEach { known(it) }
                copy(todos = todos.toPersistentList().add(todo.copy(done = false)))
            }

            is Event.TodoUpdated ->
                todo(event.target) { todo ->
                    val changes = event.todo
                    todo.copy(
                        description = changes.description.or(todo.description),
                        due = changes.due.or(todo.due),
                        assignees =
                            changes.assignees.or(todo.assignees).orEmpty().onEach { known(it) },
                    )
                }

            is Event.TodoMoved -> {
                if (event.moves.isEmpty()) throw Malformed("todo.moved names no move")
                event.moves.fold(this) { group, move ->
                    if (move.position < 0) throw Malformed("todo.moved to a negative position")
                    if (group.todos.none { it.id == move.target }) group.unlisted(move.target)
                    else group.copy(todos = group.todos.moved(move))
                }
            }

            is Event.TodoCompleted -> done(event.targets, true)

            is Event.TodoReopened -> done(event.targets, false)

            is Event.TodoDeleted -> {
                val index = todos.indexOfFirst { it.id == event.target }
                if (index < 0) {
                    unlisted(event.target)
                } else {
                    copy(
                        todos = todos.toPersistentList().removeAt(index),
                        binned = binned.with(event.target, todos[index]),
                    )
                }
            }

            is Event.CommentCreated -> {
                val new = event.comment
                if (new.id in comments || new.id in uncommented) {
                    throw Malformed("comment ${new.id} is created twice")
                }
                when (val on = new.on) {
                    is Commented.Entry -> known(on.entry)
                    is Commented.Occurrence ->
                        if (on.series !in series) throw Malformed("no series ${on.series} in $id")
                }
                val comment = Comment(new.id, new.on, event.by, event.at, new.text, new.attachments)
                copy(comments = comments.with(new.id, checked(comment)))
            }

            is Event.CommentUpdated -> {
                val comment =
                    comments[event.target]
                        ?: uncommented[event.target]
                        ?: throw Malformed("no comment ${event.target} in group $id")
                if (event.comment.isEmpty) throw Malformed("comment.updated changes nothing")
                val updated =
                    comment.copy(
                        text = event.comment.text.or(comment.text),
                        attachments = event.comment.attachments.or(comment.attachments),
                        edited = true,
                    )
                copy(
                    comments = comments.with(updated.id, checked(updated)),
                    uncommented = uncommented.without(updated.id),
                )
            }

            // Deleting twice is not a contradiction, as with entries.
            is Event.CommentDeleted -> {
                val comment = comments[event.target]
                when {
                    comment != null ->
                        copy(
                            comments = comments.without(comment.id),
                            uncommented = uncommented.with(comment.id, comment),
                        )
                    event.target in uncommented -> this
                    else -> throw Malformed("no comment ${event.target} in group $id")
                }
            }
        }

    /** The comments on [entry], an entry's or an occurrence's id, oldest first (EN-11). */
    fun comments(entry: EntryId): List<Comment> =
        comments.values.filter { it.on.entry == entry }.sortedWith(compareBy({ it.at }, { it.id }))

    /**
     * Every occurrence due by [today], the installation's local date, pending ones included
     * (RE-14).
     */
    fun occurrences(today: EntryDate): List<Occurrence> =
        series.values.flatMap { it.occurrences(today) }

    /** The occurrence shown as [entry] by [today], if [entry] is one (format-spec 6). */
    fun occurrence(entry: EntryId, today: EntryDate): Occurrence? =
        occurrences(today).find { it.entry.id == entry }

    /**
     * This group as it would be with [entry] deleted: an occurrence goes, its series stays (RE-15).
     */
    fun without(entry: EntryId, today: EntryDate): Group {
        val occurrence = occurrence(entry, today) ?: return copy(entries = entries - entry)
        return revised(occurrence.series) { it.decided(occurrence.due, Decision.Deleted) }
    }

    /** Every member's exact balance in 10⁻⁸ units, zero included (format-spec 7.1). */
    fun balances(today: EntryDate): Map<MemberId, Amount> {
        val totals = members.keys.associateWithTo(mutableMapOf()) { Amount.ZERO }
        val due = occurrences(today).filterNot { it.pending }.map { it.entry }
        for (entry in entries.values + due) {
            for ((member, contribution) in entry.contributions()) {
                totals[member] = (totals[member] ?: Amount.ZERO) + contribution
            }
        }
        return totals
    }

    /** The balances as they are shown and settled, at this group's scale (BA-2). */
    fun settlement(today: EntryDate): Map<MemberId, Amount> =
        Settlement.rounded(balances(today), scale)

    /** Who a new entry starts out with: everyone, unless the group says otherwise (SP-8, GR-8). */
    fun participants(): List<MemberId> =
        (defaultParticipants ?: members.keys.toList()).filterNot { it in removed }

    private fun merged(changes: GroupChanges) =
        copy(
            scale = changes.scale.or(scale),
            name = changes.name.or(name),
            description = changes.description.or(description),
            emoji = changes.emoji.or(emoji),
            colour = changes.colour.or(colour),
            defaultParticipants =
                changes.defaultParticipants.or(defaultParticipants)?.onEach { known(it) },
        )

    private fun Entry.merged(changes: EntryChanges) =
        copy(
            kind = changes.kind.or(kind),
            description = changes.description.or(description),
            date = changes.date.or(date),
            amount = changes.amount.or(amount),
            payers = changes.payers.or(payers),
            beneficiaries = changes.beneficiaries.or(beneficiaries),
            note = changes.note.or(note),
            categoryId = changes.categoryId.or(categoryId),
        )

    private fun known(target: MemberId): Member =
        members[target] ?: throw Malformed("no member $target in group $id")

    private fun known(target: EntryId): Entry =
        entries[target] ?: deleted[target] ?: throw Malformed("no entry $target in group $id")

    private fun revised(target: SeriesId, change: (Series) -> Series): Group {
        val known = series[target] ?: throw Malformed("no series $target in group $id")
        return copy(series = series.with(target, change(known)))
    }

    private fun todo(target: TodoId, change: (Todo) -> Todo): Group {
        val index = todos.indexOfFirst { it.id == target }
        if (index < 0) return unlisted(target)
        return copy(todos = todos.toPersistentList().set(index, change(todos[index])))
    }

    private fun done(targets: List<TodoId>, done: Boolean): Group {
        if (targets.isEmpty()) throw Malformed("a todo event names no todo")
        return targets.fold(this) { group, target -> group.todo(target) { it.copy(done = done) } }
    }

    /** A deleted todo is left alone by what names it later, which may race its deletion. */
    private fun unlisted(target: TodoId): Group {
        if (target !in binned) throw Malformed("no todo $target in group $id")
        return this
    }

    private fun span(from: EntryDate, until: EntryDate?, type: String): Stop {
        if (until != null && until <= from) throw Malformed("$type ends on or before $from")
        return Stop(from, until)
    }

    /** An entry is checked when it enters the state, so that a stored one can always be split. */
    private fun checked(entry: Entry): Entry {
        requireSplittable("entry ${entry.id}", entry.amount, entry.payers, entry.beneficiaries)
        return entry.copy(categoryId = entry.categoryId?.takeIf(categories::containsKey))
    }

    /** A comment says something or carries a file. */
    private fun checked(comment: Comment): Comment {
        if (comment.text.isBlank() && comment.attachments.isEmpty()) {
            throw Malformed("comment ${comment.id} is empty")
        }
        if (comment.attachments.any { it.size < 0 }) {
            throw Malformed("comment ${comment.id} has an attachment of negative size")
        }
        return comment
    }

    private fun checked(template: Template, what: String): Template {
        requireSplittable(what, template.amount, template.payers, template.beneficiaries)
        return template.copy(categoryId = template.categoryId?.takeIf(categories::containsKey))
    }

    private fun requireSplittable(what: String, amount: Amount, payers: Side, beneficiaries: Side) {
        for (member in payers.members + beneficiaries.members) {
            if (member !in members) {
                throw Malformed("$what names $member, who is not a member of group $id")
            }
        }
        payers.parts(amount)
        beneficiaries.parts(amount)
    }

    companion object {
        /**
         * The group a log produces, in log order (TR-19).
         *
         * @throws Malformed if the log does not begin with `group.created`, or if any event
         *   contradicts the state before it.
         */
        fun replay(events: List<Event>): Group {
            val created = events.firstOrNull() ?: throw Malformed("a group's log cannot be empty")
            if (created !is Event.GroupCreated) {
                throw Malformed("a group's log begins with group.created, not ${created.type}")
            }
            val group =
                with(created.group) {
                    Group(
                        id = id,
                        scale = scale,
                        name = name,
                        description = description,
                        emoji = emoji,
                        colour = colour,
                        categories = defaultCategories().associateBy { it.id },
                    )
                }
            return events.drop(1).fold(group) { state, event -> state + event }
        }

        /**
         * [waiting], written on top of [from], as they are to follow [onto] instead (sync-design
         * 4). An `entry.updated` that no longer applies is restated to name every field of the
         * split (amount, payers, beneficiaries) in which the entry it produced on top of [from]
         * differs from the one in [onto], since those are all [requireSplittable] reads; its other
         * fields, and every other event, are kept as they are.
         *
         * @param from null when [waiting] begin with the group's `group.created`.
         * @throws Malformed if an event other than `entry.updated` no longer applies.
         */
        fun rebase(waiting: List<Event>, from: Group?, onto: Group): List<Event> {
            var seen = from
            var state = onto
            return waiting.map { event ->
                seen = seen?.plus(event) ?: replay(listOf(event))
                val kept =
                    try {
                        state + event
                        event
                    } catch (e: Malformed) {
                        if (event !is Event.EntryUpdated) throw e
                        val intended = seen!!.entries.getValue(event.target)
                        val split = EntryChanges.between(state.known(event.target), intended)
                        event.copy(
                            entry =
                                event.entry.copy(
                                    amount = split.amount,
                                    payers = split.payers,
                                    beneficiaries = split.beneficiaries,
                                )
                        )
                    }
                state += kept
                kept
            }
        }

        /**
         * The events that create a group: its `group.created`, then a `member.added` for each of
         * [members] in order. The first member is the person creating it, who writes all of them
         * (GR-1, GR-2, ID-2). Decimal places start at two and are not asked for (AM-7).
         *
         * @param ids draws a fresh event identifier each time it is called.
         * @throws IllegalArgumentException if there are no members, two share an identifier, or the
         *   group or a member has a blank name.
         */
        fun create(
            id: GroupId,
            name: String,
            description: String?,
            emoji: String?,
            colour: Colour?,
            members: List<Member>,
            at: Instant,
            ids: () -> EventId,
        ): List<Event> {
            require(name.isNotBlank()) { "a group has a name (GR-2)" }
            require(members.isNotEmpty()) { "a group is created by one of its members (ID-2)" }
            require(members.all { it.name.isNotBlank() }) { "a member has a name (ID-2)" }
            require(members.distinctBy { it.id }.size == members.size) { "a member is added twice" }
            val by = members.first().id
            val details = GroupDetails(id, Scale.DEFAULT, name, description, emoji, colour)
            return listOf(Event.GroupCreated(ids(), by, at, details)) +
                members.map { Event.MemberAdded(ids(), by, at, it) }
        }
    }
}

// Persistent and ordered, so that an event shares the map before it rather than copying it.
private fun <K, V> Map<K, V>.with(key: K, value: V): Map<K, V> =
    toPersistentMap().putting(key, value)

private fun <K, V> Map<K, V>.without(key: K): Map<K, V> = toPersistentMap().removing(key)
