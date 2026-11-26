package eu.teele.neugesplitter.domain.comment

import eu.teele.neugesplitter.domain.event.Change
import eu.teele.neugesplitter.domain.value.AttachmentName
import eu.teele.neugesplitter.domain.value.CommentId
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EntryId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.domain.value.SeriesId
import java.time.Instant

/** What a comment is on: an entry, or one due date of a series (EN-11). */
sealed interface Commented {
    /** The id it has in the entry list. */
    val entry: EntryId

    data class Entry(override val entry: EntryId) : Commented

    data class Occurrence(val series: SeriesId, val due: EntryDate) : Commented {
        override val entry: EntryId
            get() = EntryId.occurrence(series, due)
    }
}

/**
 * A file attached to a comment, stored apart from the log under [name] (format-spec 9).
 *
 * @property file the name it had where it was attached.
 * @property type its media type, as the sender's platform knew it.
 * @property preview a small image of it the sender made, or [name] itself for a small image.
 */
data class Attachment(
    val name: AttachmentName,
    val file: String,
    val type: String,
    val size: Long,
    val preview: AttachmentName? = null,
)

/** The `comment` payload of `comment.created` (format-spec 4.2). */
data class NewComment(
    val id: CommentId,
    val on: Commented,
    val text: String,
    val attachments: List<Attachment> = emptyList(),
)

/** The `comment` payload of `comment.updated`: the same fields, naming only what changed. */
data class CommentChanges(
    val text: Change<String> = Change.Unchanged,
    val attachments: Change<List<Attachment>> = Change.Unchanged,
) {
    val isEmpty: Boolean
        get() = this == CommentChanges()
}

/** A comment as the log has made it (EN-11): written by [by] at [at], the date it is shown with. */
data class Comment(
    val id: CommentId,
    val on: Commented,
    val by: MemberId,
    val at: Instant,
    val text: String,
    val attachments: List<Attachment> = emptyList(),
    val edited: Boolean = false,
)
