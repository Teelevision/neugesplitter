package eu.teele.neugesplitter.format.json

import eu.teele.neugesplitter.domain.Malformed
import eu.teele.neugesplitter.domain.category.BuiltInCategory
import eu.teele.neugesplitter.domain.category.Category
import eu.teele.neugesplitter.domain.comment.Attachment
import eu.teele.neugesplitter.domain.comment.CommentChanges
import eu.teele.neugesplitter.domain.comment.Commented
import eu.teele.neugesplitter.domain.comment.NewComment
import eu.teele.neugesplitter.domain.entry.Entry
import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.event.CategoryChanges
import eu.teele.neugesplitter.domain.event.Change
import eu.teele.neugesplitter.domain.event.EntryChanges
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.event.GroupChanges
import eu.teele.neugesplitter.domain.event.GroupDetails
import eu.teele.neugesplitter.domain.event.TodoChanges
import eu.teele.neugesplitter.domain.group.Member
import eu.teele.neugesplitter.domain.recurrence.Interval
import eu.teele.neugesplitter.domain.recurrence.Mode
import eu.teele.neugesplitter.domain.recurrence.Segment
import eu.teele.neugesplitter.domain.recurrence.Template
import eu.teele.neugesplitter.domain.todo.Todo
import eu.teele.neugesplitter.domain.todo.TodoMove
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.AttachmentName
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
import eu.teele.neugesplitter.format.Unsupported
import java.time.DayOfWeek
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The events of format-spec 4 and their JSON.
 *
 * Decoding refuses what version 1 forbids and ignores what it does not define. Encoding writes the
 * fields in the order the specification lists them, which nothing depends on, and an update names
 * only the fields that changed (TR-47).
 */
internal object Events {

    fun decode(value: JsonElement): Event {
        val json = obj(value, "event")
        val id = json.required("id", eventId)
        val type = json.required("type", ::text)
        val by = json.required("by", memberId)
        val at = json.required("at", instant)
        return try {
            decode(json, type, id, by, at)
        } catch (e: Malformed) {
            throw Malformed("event $id, $type: ${e.message}")
        }
    }

    private fun decode(json: JsonObject, type: String, id: EventId, by: MemberId, at: Instant) =
        when (type) {
            "group.created" -> Event.GroupCreated(id, by, at, json.required("group", groupDetails))
            "group.updated" -> Event.GroupUpdated(id, by, at, json.required("group", groupChanges))
            "member.added" -> Event.MemberAdded(id, by, at, json.required("member", member))
            "member.renamed" ->
                Event.MemberRenamed(
                    id,
                    by,
                    at,
                    json.required("target", memberId),
                    json.required("name", ::text),
                )
            "member.removed" -> Event.MemberRemoved(id, by, at, json.required("target", memberId))
            "entry.created" -> Event.EntryCreated(id, by, at, json.required("entry", entry))
            "entry.updated" ->
                Event.EntryUpdated(
                    id,
                    by,
                    at,
                    json.required("target", entryId),
                    json.required("entry", entryChanges),
                )
            "entry.deleted" -> Event.EntryDeleted(id, by, at, json.required("target", entryId))
            "category.created" -> {
                val category = json.required("category", category)
                if (category.builtin != null) {
                    throw Malformed("'category.created' cannot create a built-in category")
                }
                Event.CategoryCreated(id, by, at, category)
            }
            "category.updated" ->
                Event.CategoryUpdated(
                    id,
                    by,
                    at,
                    json.required("target", categoryId),
                    json.required("category", categoryChanges),
                )
            "category.deleted" ->
                Event.CategoryDeleted(id, by, at, json.required("target", categoryId))
            "category.restored" ->
                Event.CategoryRestored(id, by, at, json.required("target", categoryId))
            "series.created" -> {
                val series = json.required("series", ::obj)
                Event.SeriesCreated(
                    id,
                    by,
                    at,
                    series.required("id", seriesId),
                    series.required("from", date),
                    series.required("segment", segment),
                )
            }
            "series.amended" ->
                Event.SeriesAmended(
                    id,
                    by,
                    at,
                    json.required("target", seriesId),
                    json.required("from", date),
                    json.required("segment", segment),
                )
            "series.stopped" ->
                Event.SeriesStopped(
                    id,
                    by,
                    at,
                    json.required("target", seriesId),
                    json.required("from", date),
                    json.optional("until", date),
                )
            "series.continued" ->
                Event.SeriesContinued(
                    id,
                    by,
                    at,
                    json.required("target", seriesId),
                    json.required("from", date),
                    json.optional("until", date),
                )
            "series.deleted" -> Event.SeriesDeleted(id, by, at, json.required("target", seriesId))
            "occurrence.confirmed" ->
                Event.OccurrenceConfirmed(
                    id,
                    by,
                    at,
                    json.required("series", seriesId),
                    json.required("due", date),
                )
            "occurrence.deleted" ->
                Event.OccurrenceDeleted(
                    id,
                    by,
                    at,
                    json.required("series", seriesId),
                    json.required("due", date),
                )
            "occurrence.amended" -> {
                val entry = json.required("entry", ::obj)
                entry.forbid("id", "an occurrence")
                Event.OccurrenceAmended(
                    id,
                    by,
                    at,
                    json.required("series", seriesId),
                    json.required("due", date),
                    entry.required("date", date),
                    template(entry),
                )
            }
            "todo.created" -> Event.TodoCreated(id, by, at, json.required("todo", todo))
            "todo.updated" ->
                Event.TodoUpdated(
                    id,
                    by,
                    at,
                    json.required("target", todoId),
                    json.required("todo", todoChanges),
                )
            "todo.moved" -> Event.TodoMoved(id, by, at, json.required("moves", moves))
            "todo.completed" -> Event.TodoCompleted(id, by, at, json.required("targets", targets))
            "todo.reopened" -> Event.TodoReopened(id, by, at, json.required("targets", targets))
            "todo.deleted" -> Event.TodoDeleted(id, by, at, json.required("target", todoId))
            "comment.created" -> Event.CommentCreated(id, by, at, json.required("comment", comment))
            "comment.updated" ->
                Event.CommentUpdated(
                    id,
                    by,
                    at,
                    json.required("target", commentId),
                    json.required("comment", commentChanges),
                )
            "comment.deleted" ->
                Event.CommentDeleted(id, by, at, json.required("target", commentId))
            else -> throw Unsupported("event type '$type'")
        }

    fun encode(event: Event): JsonObject = buildJsonObject {
        put("id", event.id.hex)
        put("type", event.type)
        put("by", event.by.hex)
        // Second precision, whatever the clock gave (format-spec 3.2).
        put("at", DateTimeFormatter.ISO_INSTANT.format(event.at.truncatedTo(ChronoUnit.SECONDS)))
        when (event) {
            is Event.GroupCreated -> put("group", detailsJson(event.group))
            is Event.GroupUpdated -> put("group", changesJson(event.group))
            is Event.MemberAdded ->
                put(
                    "member",
                    buildJsonObject {
                        put("id", event.member.id.hex)
                        put("name", event.member.name)
                    },
                )
            is Event.MemberRenamed -> {
                put("target", event.target.hex)
                put("name", event.name)
            }
            is Event.MemberRemoved -> put("target", event.target.hex)
            is Event.EntryCreated -> put("entry", entryJson(event.entry))
            is Event.EntryUpdated -> {
                put("target", event.target.hex)
                put("entry", changesJson(event.entry))
            }
            is Event.EntryDeleted -> put("target", event.target.hex)
            is Event.CategoryCreated -> {
                if (event.category.builtin != null) {
                    throw Malformed("'category.created' cannot create a built-in category")
                }
                put("category", categoryJson(event.category))
            }
            is Event.CategoryUpdated -> {
                put("target", event.target.hex)
                put("category", categoryChangesJson(event.category))
            }
            is Event.CategoryDeleted -> put("target", event.target.hex)
            is Event.CategoryRestored -> put("target", event.target.hex)
            is Event.SeriesCreated ->
                put(
                    "series",
                    buildJsonObject {
                        put("id", event.series.hex)
                        put("from", event.from.toString())
                        put("segment", segmentJson(event.segment))
                    },
                )
            is Event.SeriesAmended -> {
                put("target", event.target.hex)
                put("from", event.from.toString())
                put("segment", segmentJson(event.segment))
            }
            is Event.SeriesStopped -> {
                put("target", event.target.hex)
                put("from", event.from.toString())
                event.until?.let { put("until", it.toString()) }
            }
            is Event.SeriesContinued -> {
                put("target", event.target.hex)
                put("from", event.from.toString())
                event.until?.let { put("until", it.toString()) }
            }
            is Event.SeriesDeleted -> put("target", event.target.hex)
            is Event.OccurrenceConfirmed -> {
                put("series", event.series.hex)
                put("due", event.due.toString())
            }
            is Event.OccurrenceDeleted -> {
                put("series", event.series.hex)
                put("due", event.due.toString())
            }
            is Event.OccurrenceAmended -> {
                put("series", event.series.hex)
                put("due", event.due.toString())
                put("entry", templateJson(event.entry, date = event.date))
            }
            is Event.TodoCreated -> put("todo", todoJson(event.todo))
            is Event.TodoUpdated -> {
                put("target", event.target.hex)
                put("todo", changesJson(event.todo))
            }
            is Event.TodoMoved ->
                put(
                    "moves",
                    buildJsonArray {
                        event.moves.forEach { move ->
                            add(
                                buildJsonObject {
                                    put("target", move.target.hex)
                                    put("position", move.position)
                                }
                            )
                        }
                    },
                )
            is Event.TodoCompleted -> put("targets", idsJson(event.targets))
            is Event.TodoReopened -> put("targets", idsJson(event.targets))
            is Event.TodoDeleted -> put("target", event.target.hex)
            is Event.CommentCreated -> put("comment", commentJson(event.comment))
            is Event.CommentUpdated -> {
                put("target", event.target.hex)
                put("comment", changesJson(event.comment))
            }
            is Event.CommentDeleted -> put("target", event.target.hex)
        }
    }
}

// --- Primitives (format-spec 3) ------------------------------------------------------------------

private val eventId: Decoder<EventId> = parsed(EventId::parse)
private val categoryId: Decoder<CategoryId> = parsed(CategoryId::parse)
private val memberId: Decoder<MemberId> = parsed(MemberId::parse)
private val entryId: Decoder<EntryId> = parsed(EntryId::parse)
private val seriesId: Decoder<SeriesId> = parsed(SeriesId::parse)
private val todoId: Decoder<TodoId> = parsed(TodoId::parse)
private val commentId: Decoder<CommentId> = parsed(CommentId::parse)
private val groupId: Decoder<GroupId> = parsed(GroupId::parse)
private val date: Decoder<EntryDate> = parsed(EntryDate::parse)
private val colour: Decoder<Colour> = parsed(Colour::parse)
private val attachmentName: Decoder<AttachmentName> = parsed(AttachmentName::parse)
private val amount: Decoder<Amount> = parsed(Amount::parse)

private val INSTANT = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z""")

private val instant: Decoder<Instant> = parsed {
    require(INSTANT.matches(it))
    Instant.parse(it)
}

/** An entry's or a template's amount, which carries no sign of its own (format-spec 3.3). */
private val positive: Decoder<Amount> = { value, name ->
    amount(value, name).also { if (!it.isPositive) throw Malformed("'$name' is not positive") }
}

private val scale: Decoder<Scale> = { value, name ->
    val digits = integer(value, name)
    if (digits !in 0..Amount.UNIT_DIGITS) throw Malformed("'$name' is not 0 to 8")
    Scale.of(digits.toInt())
}

private val members: Decoder<List<MemberId>> = { value, name ->
    array(value, name).map { memberId(it, name) }
}

private fun <T> enumeration(vararg values: Pair<String, T>): Decoder<T> = { value, name ->
    val content = text(value, name)
    values.firstOrNull { it.first == content }?.second
        ?: throw Malformed("'$name' is none of ${values.joinToString { it.first }}")
}

private val KINDS =
    listOf("expense" to Kind.EXPENSE, "income" to Kind.INCOME, "transfer" to Kind.TRANSFER)
private val kind: Decoder<Kind> = enumeration(*KINDS.toTypedArray())

private val builtInCategory: Decoder<BuiltInCategory> =
    enumeration(*BuiltInCategory.entries.map { it.key to it }.toTypedArray())

private val MODES = listOf("automatic" to Mode.AUTOMATIC, "suggested" to Mode.SUGGESTED)
private val mode: Decoder<Mode> = enumeration(*MODES.toTypedArray())

private val DAYS = listOf("mo", "tu", "we", "th", "fr", "sa", "su").zip(DayOfWeek.entries)
private val day: Decoder<DayOfWeek> = enumeration(*DAYS.toTypedArray())

private fun <T> wire(pairs: List<Pair<String, T>>, value: T): String =
    pairs.first { it.second == value }.first

// --- Group and member ----------------------------------------------------------------------------

private val groupDetails: Decoder<GroupDetails> = { value, name ->
    val json = obj(value, name)
    json.forbid("defaultParticipants", "group.created")
    json.forbid("categories", "group.created")
    GroupDetails(
        json.required("id", groupId),
        json.required("scale", scale),
        json.required("name", ::text),
        json.optional("description", ::text),
        json.optional("emoji", ::text),
        json.optional("colour", colour),
    )
}

private val category: Decoder<Category> = { value, name ->
    val json = obj(value, name)
    val builtin = json.optional("builtin", builtInCategory)
    val categoryName = json.optional("name", ::text)
    val emoji = json.required("emoji", ::text)
    if (builtin == null && categoryName.isNullOrBlank()) {
        throw Malformed("a custom category must have a nonblank name")
    }
    if (categoryName != null && categoryName.isBlank()) {
        throw Malformed("a category name is blank")
    }
    if (emoji.isBlank()) throw Malformed("a category emoji is blank")
    Category(json.required("id", categoryId), builtin, categoryName, emoji)
}

private val categoryChanges: Decoder<CategoryChanges> = { value, name ->
    val json = obj(value, name)
    json.forbid("id", "an update")
    CategoryChanges(name = json.clearable("name", ::text), emoji = json.change("emoji", ::text))
}

private val groupChanges: Decoder<GroupChanges> = { value, name ->
    val json = obj(value, name)
    json.forbid("id", "an update")
    GroupChanges(
        json.change("scale", scale),
        json.change("name", ::text),
        json.clearable("description", ::text),
        json.clearable("emoji", ::text),
        json.clearable("colour", colour),
        json.clearable("defaultParticipants", members),
    )
}

private val member: Decoder<Member> = { value, name ->
    val json = obj(value, name)
    Member(json.required("id", memberId), json.required("name", ::text))
}

private fun detailsJson(group: GroupDetails) = buildJsonObject {
    put("id", group.id.hex)
    put("scale", group.scale.digits)
    put("name", group.name)
    group.description?.let { put("description", it) }
    group.emoji?.let { put("emoji", it) }
    group.colour?.let { put("colour", it.text) }
}

private fun categoryJson(category: Category) = buildJsonObject {
    put("id", category.id.hex)
    category.builtin?.let { put("builtin", it.key) }
    category.name?.let { put("name", it) }
    put("emoji", category.emoji)
}

private fun categoryChangesJson(category: CategoryChanges) = buildJsonObject {
    put("name", category.name) { JsonPrimitive(it) }
    put("emoji", category.emoji) { JsonPrimitive(it) }
}

private fun changesJson(group: GroupChanges) = buildJsonObject {
    put("scale", group.scale) { JsonPrimitive(it.digits) }
    put("name", group.name) { JsonPrimitive(it) }
    put("description", group.description) { JsonPrimitive(it) }
    put("emoji", group.emoji) { JsonPrimitive(it) }
    put("colour", group.colour) { JsonPrimitive(it.text) }
    put("defaultParticipants", group.defaultParticipants) { ids ->
        buildJsonArray { ids.forEach { add(it.hex) } }
    }
}

/** Only what changed (format-spec 4.2): nothing for [Change.Unchanged], `null` to clear. */
private fun <T> JsonObjectBuilder.put(
    name: String,
    change: Change<T>,
    encode: (T & Any) -> JsonElement,
) {
    if (change is Change.To) put(name, change.value?.let(encode) ?: JsonNull)
}

// --- Entries and sides ---------------------------------------------------------------------------

private val side: Decoder<Side> = { value, name ->
    val json = obj(value, name)
    when (val scheme = json.required("scheme", ::text)) {
        "equal" -> Side.Equal(json.required("input", members))
        "shares" -> Side.Shares(json.required("input", keyed(::integer)))
        "adjustments" -> Side.Adjustments(json.required("input", keyed(amount)))
        "absolute" -> Side.Absolute(json.required("input", keyed(amount)))
        else -> throw Unsupported("scheme '$scheme'")
    }
}

/** An object keyed by member identifier, whose keys [restricted] has already kept distinct. */
private fun <T> keyed(decode: Decoder<T>): Decoder<Map<MemberId, T>> = { value, name ->
    obj(value, name).entries.associate { (key, input) ->
        memberId(JsonPrimitive(key), name) to decode(input, name)
    }
}

private val entry: Decoder<Entry> = { value, name ->
    val json = obj(value, name)
    template(json).on(json.required("id", entryId), json.required("date", date))
}

private val entryChanges: Decoder<EntryChanges> = { value, name ->
    val json = obj(value, name)
    json.forbid("id", "an update")
    EntryChanges(
        json.change("kind", kind),
        json.change("description", ::text),
        json.change("date", date),
        json.change("amount", positive),
        json.change("payers", side),
        json.change("beneficiaries", side),
        json.clearable("note", ::text),
        json.clearable("categoryId", categoryId),
    )
}

/** The fields an entry shares with a template; whether `id` and `date` belong is the caller's. */
private fun template(json: JsonObject) =
    Template(
        json.required("kind", kind),
        json.required("description", ::text),
        json.required("amount", positive),
        json.required("payers", side),
        json.required("beneficiaries", side),
        json.optional("note", ::text),
        json.optional("categoryId", categoryId),
    )

private fun entryJson(entry: Entry) =
    templateJson(Template.of(entry), id = entry.id, date = entry.date)

private fun templateJson(template: Template, id: EntryId? = null, date: EntryDate? = null) =
    buildJsonObject {
        id?.let { put("id", it.hex) }
        put("kind", wire(KINDS, template.kind))
        put("description", template.description)
        date?.let { put("date", it.toString()) }
        put("amount", template.amount.toString())
        put("payers", sideJson(template.payers))
        put("beneficiaries", sideJson(template.beneficiaries))
        template.note?.let { put("note", it) }
        template.categoryId?.let { put("categoryId", it.hex) }
    }

private fun changesJson(entry: EntryChanges) = buildJsonObject {
    put("kind", entry.kind) { JsonPrimitive(wire(KINDS, it)) }
    put("description", entry.description) { JsonPrimitive(it) }
    put("date", entry.date) { JsonPrimitive(it.toString()) }
    put("amount", entry.amount) { JsonPrimitive(it.toString()) }
    put("payers", entry.payers) { sideJson(it) }
    put("beneficiaries", entry.beneficiaries) { sideJson(it) }
    put("note", entry.note) { JsonPrimitive(it) }
    put("categoryId", entry.categoryId) { JsonPrimitive(it.hex) }
}

// --- Comments and attachments (format-spec 4.2, 9) -----------------------------------------------

private val attachment: Decoder<Attachment> = { value, name ->
    val json = obj(value, name)
    val size = json.required("size", ::integer)
    if (size < 0) throw Malformed("'size' is negative")
    Attachment(
        json.required("name", attachmentName),
        json.required("file", ::text),
        json.required("type", ::text),
        size,
        json.optional("preview", attachmentName),
    )
}

private val attachments: Decoder<List<Attachment>> = { value, name ->
    array(value, name).map { attachment(it, name) }
}

private val comment: Decoder<NewComment> = { value, name ->
    val json = obj(value, name)
    val entry = json.optional("entry", entryId)
    val series = json.optional("series", seriesId)
    val on =
        when {
            entry != null && series == null -> {
                json.forbid("due", "a comment on an entry")
                Commented.Entry(entry)
            }
            entry == null && series != null ->
                Commented.Occurrence(series, json.required("due", date))
            else -> throw Malformed("a comment names either 'entry' or 'series' and 'due'")
        }
    NewComment(
        json.required("id", commentId),
        on,
        json.required("text", ::text),
        json.optional("attachments", attachments).orEmpty(),
    )
}

private val commentChanges: Decoder<CommentChanges> = { value, name ->
    val json = obj(value, name)
    json.forbid("id", "an update")
    json.forbid("entry", "an update")
    json.forbid("series", "an update")
    CommentChanges(json.change("text", ::text), json.change("attachments", attachments))
}

private fun attachmentJson(attachment: Attachment) = buildJsonObject {
    put("name", attachment.name.hex)
    put("file", attachment.file)
    put("type", attachment.type)
    put("size", attachment.size)
    attachment.preview?.let { put("preview", it.hex) }
}

private fun attachmentsJson(attachments: List<Attachment>) = buildJsonArray {
    attachments.forEach { add(attachmentJson(it)) }
}

private fun commentJson(comment: NewComment) = buildJsonObject {
    put("id", comment.id.hex)
    when (val on = comment.on) {
        is Commented.Entry -> put("entry", on.entry.hex)
        is Commented.Occurrence -> {
            put("series", on.series.hex)
            put("due", on.due.toString())
        }
    }
    put("text", comment.text)
    if (comment.attachments.isNotEmpty()) put("attachments", attachmentsJson(comment.attachments))
}

private fun changesJson(comment: CommentChanges) = buildJsonObject {
    put("text", comment.text) { JsonPrimitive(it) }
    put("attachments", comment.attachments) { attachmentsJson(it) }
}

private fun sideJson(side: Side) = buildJsonObject {
    put("scheme", side.scheme.name.lowercase())
    when (side) {
        is Side.Equal -> put("input", buildJsonArray { side.members.forEach { add(it.hex) } })
        is Side.Shares ->
            put("input", buildJsonObject { side.input.forEach { (id, n) -> put(id.hex, n) } })
        is Side.Adjustments ->
            put(
                "input",
                buildJsonObject { side.input.forEach { (id, a) -> put(id.hex, a.toString()) } },
            )
        is Side.Absolute ->
            put(
                "input",
                buildJsonObject { side.input.forEach { (id, a) -> put(id.hex, a.toString()) } },
            )
    }
}

// --- Todos ---------------------------------------------------------------------------------------

/** A place in the todo list; beyond its end it means the end, which races make legal. */
private val position: Decoder<Int> = { value, name ->
    val number = integer(value, name)
    if (number < 0) throw Malformed("'$name' is negative")
    number.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

private val moves: Decoder<List<TodoMove>> = { value, name ->
    array(value, name)
        .map {
            val json = obj(it, name)
            TodoMove(json.required("target", todoId), json.required("position", position))
        }
        .ifEmpty { throw Malformed("'$name' is empty") }
}

private val targets: Decoder<List<TodoId>> = { value, name ->
    distinct(todoId)(value, name).ifEmpty { throw Malformed("'$name' is empty") }
}

private val assignees: Decoder<List<MemberId>> = distinct(memberId)

private val todo: Decoder<Todo> = { value, name ->
    val json = obj(value, name)
    Todo(
        json.required("id", todoId),
        json.required("description", ::text),
        json.optional("due", date),
        json.optional("assignees", assignees).orEmpty(),
    )
}

private val todoChanges: Decoder<TodoChanges> = { value, name ->
    val json = obj(value, name)
    json.forbid("id", "an update")
    TodoChanges(
        json.change("description", ::text),
        json.clearable("due", date),
        json.clearable("assignees", assignees),
    )
}

private fun idsJson(ids: List<TodoId>) = buildJsonArray { ids.forEach { add(it.hex) } }

private fun todoJson(todo: Todo) = buildJsonObject {
    put("id", todo.id.hex)
    put("description", todo.description)
    todo.due?.let { put("due", it.toString()) }
    if (todo.assignees.isNotEmpty()) {
        put("assignees", buildJsonArray { todo.assignees.forEach { add(it.hex) } })
    }
}

private fun changesJson(todo: TodoChanges) = buildJsonObject {
    put("description", todo.description) { JsonPrimitive(it) }
    put("due", todo.due) { JsonPrimitive(it.toString()) }
    put("assignees", todo.assignees) { ids -> buildJsonArray { ids.forEach { add(it.hex) } } }
}

// --- Recurrence ----------------------------------------------------------------------------------

private val INTERVALS = listOf("everyDays", "everyMonths", "monthlyOn", "weeklyOn")

private fun monthDays(days: List<Long>, name: String): Set<Int> {
    if (days.any { it !in 1..31 }) throw Malformed("'$name' is outside 1 to 31")
    return days.map { it.toInt() }.toSet()
}

private val interval: Decoder<Interval> = { value, name ->
    val json = obj(value, name)
    val known = INTERVALS.filter { it in json }
    if (known.isEmpty()) throw Unsupported("an interval naming none of $INTERVALS")
    if (known.size > 1) throw Malformed("'$name' is $known at once")
    when (known.single()) {
        "everyDays" -> {
            val days = json.required("everyDays", ::integer)
            if (days < 1) throw Malformed("'everyDays' is not positive")
            // Past Int.MAX_VALUE days the second date is millions of years out: the same series.
            Interval.EveryDays(minOf(days, Int.MAX_VALUE.toLong()).toInt())
        }
        "monthlyOn" ->
            Interval.MonthlyOn(
                monthDays(json.required("monthlyOn", distinct(::integer)), "monthlyOn")
            )
        "everyMonths" -> {
            val every = json.required("everyMonths", ::obj)
            val months = every.required("months", ::integer)
            if (months < 1) throw Malformed("'months' is not positive")
            Interval.MonthlyOn(
                monthDays(every.required("days", distinct(::integer)), "days"),
                // Past Int.MAX_VALUE months the second date is millions of years out, as above.
                minOf(months, Int.MAX_VALUE.toLong()).toInt(),
            )
        }
        else -> Interval.WeeklyOn(json.required("weeklyOn", distinct(day)).toSet())
    }
}

private val segment: Decoder<Segment> = { value, name ->
    val json = obj(value, name)
    Segment(
        json.required("interval", interval),
        json.required("mode", mode),
        json.required("template", ::obj).let { fields ->
            fields.forbid("id", "a template")
            fields.forbid("date", "a template")
            template(fields)
        },
    )
}

private fun segmentJson(segment: Segment) = buildJsonObject {
    put(
        "interval",
        buildJsonObject {
            when (val interval = segment.interval) {
                is Interval.EveryDays -> put("everyDays", interval.days)
                is Interval.MonthlyOn -> {
                    val days = buildJsonArray { interval.days.sorted().forEach { add(it) } }
                    // Every month stays monthlyOn, which installations before everyMonths read.
                    if (interval.months == 1) put("monthlyOn", days)
                    else
                        put(
                            "everyMonths",
                            buildJsonObject {
                                put("months", interval.months)
                                put("days", days)
                            },
                        )
                }
                is Interval.WeeklyOn ->
                    put(
                        "weeklyOn",
                        buildJsonArray { interval.days.sorted().forEach { add(wire(DAYS, it)) } },
                    )
            }
        },
    )
    put("mode", wire(MODES, segment.mode))
    put("template", templateJson(segment.template))
}
