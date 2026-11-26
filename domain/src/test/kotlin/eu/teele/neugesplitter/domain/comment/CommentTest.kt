package eu.teele.neugesplitter.domain.comment

import eu.teele.neugesplitter.domain.ANNA
import eu.teele.neugesplitter.domain.AT
import eu.teele.neugesplitter.domain.BEN
import eu.teele.neugesplitter.domain.Log
import eu.teele.neugesplitter.domain.Malformed
import eu.teele.neugesplitter.domain.RENT
import eu.teele.neugesplitter.domain.attachment
import eu.teele.neugesplitter.domain.attachmentName
import eu.teele.neugesplitter.domain.commentId
import eu.teele.neugesplitter.domain.date
import eu.teele.neugesplitter.domain.entry
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.entryId
import eu.teele.neugesplitter.domain.event.Change
import eu.teele.neugesplitter.domain.history.CommentChange
import eu.teele.neugesplitter.domain.history.Happened
import eu.teele.neugesplitter.domain.history.history
import eu.teele.neugesplitter.domain.recurrence.Interval
import eu.teele.neugesplitter.domain.segment
import eu.teele.neugesplitter.domain.template
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.EntryId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CommentTest {

    private val thirty = Amount.parse("3000000000")

    private fun recorded() =
        Log()
            .create()
            .add(ANNA, "Anna")
            .add(BEN, "Ben")
            .record(
                entry(
                    1,
                    thirty,
                    Side.Equal(listOf(ANNA)),
                    Side.Equal(listOf(ANNA, BEN)),
                    description = "Dinner",
                )
            )

    private val onDinner = Commented.Entry(entryId(1))

    @Test
    fun `a comment has its author, its date, its text and its files (EN-11)`() {
        val group =
            recorded()
                .comment(
                    NewComment(commentId(1), onDinner, "Receipt", listOf(attachment(1))),
                    by = BEN,
                )
                .replay()
        assertEquals(
            listOf(Comment(commentId(1), onDinner, BEN, AT, "Receipt", listOf(attachment(1)))),
            group.comments(entryId(1)),
        )
    }

    @Test
    fun `comments are sorted by the date they were written, not by log order (EN-11)`() {
        val group =
            recorded()
                .comment(NewComment(commentId(1), onDinner, "Later"), at = AT.plusSeconds(60))
                .comment(NewComment(commentId(2), onDinner, "Earlier"), at = AT)
                .replay()
        assertEquals(listOf("Earlier", "Later"), group.comments(entryId(1)).map { it.text })
    }

    @Test
    fun `any member edits a comment, which keeps its author and date and is marked (EN-11)`() {
        val group =
            recorded()
                .comment(NewComment(commentId(1), onDinner, "Receipt"), by = BEN)
                .update(
                    commentId(1),
                    CommentChanges(
                        attachments = Change.To(listOf(attachment(2, attachmentName(3))))
                    ),
                )
                .replay()
        val comment = group.comments(entryId(1)).single()
        assertEquals(BEN to AT, comment.by to comment.at)
        assertEquals("Receipt", comment.text)
        assertEquals(listOf(attachment(2, attachmentName(3))), comment.attachments)
        assertTrue(comment.edited)
    }

    @Test
    fun `a deleted comment goes, deleting twice is no contradiction, and an edit restores it (EN-11)`() {
        val log =
            recorded()
                .comment(NewComment(commentId(1), onDinner, "Receipt"))
                .delete(commentId(1))
                .delete(commentId(1))
        assertEquals(emptyList(), log.replay().comments(entryId(1)))
        val restored = log.update(commentId(1), CommentChanges(text = Change.To("Again"))).replay()
        assertEquals(listOf("Again"), restored.comments(entryId(1)).map { it.text })
    }

    @Test
    fun `an occurrence is commented on by its series and due date, a series is not (EN-11)`() {
        val rent =
            segment(
                Interval.EveryDays(30),
                template(thirty, Side.Equal(listOf(ANNA)), Side.Equal(listOf(ANNA, BEN))),
            )
        val on = Commented.Occurrence(RENT, date("2026-08-31"))
        val group =
            recorded()
                .start(RENT, "2026-08-01", rent)
                .comment(NewComment(commentId(1), on, "Paid late"))
                .replay()
        val occurrence = EntryId.occurrence(RENT, date("2026-08-31"))
        assertEquals(listOf("Paid late"), group.comments(occurrence).map { it.text })
    }

    @Test
    fun `a comment names something in the group, a new id, and says or carries something (EN-11)`() {
        val unknown = Commented.Entry(entryId(9))
        assertFailsWith<Malformed> {
            recorded().comment(NewComment(commentId(1), unknown, "?")).replay()
        }
        assertFailsWith<Malformed> {
            recorded()
                .comment(
                    NewComment(commentId(1), Commented.Occurrence(RENT, date("2026-08-31")), "?")
                )
                .replay()
        }
        assertFailsWith<Malformed> {
            recorded()
                .comment(NewComment(commentId(1), onDinner, "One"))
                .comment(NewComment(commentId(1), onDinner, "Two"))
                .replay()
        }
        assertFailsWith<Malformed> {
            recorded().comment(NewComment(commentId(1), onDinner, " ")).replay()
        }
        assertFailsWith<Malformed> {
            recorded().update(commentId(1), CommentChanges(text = Change.To("?"))).replay()
        }
        recorded().comment(NewComment(commentId(1), onDinner, "", listOf(attachment(1)))).replay()
    }

    @Test
    fun `a comment on a deleted entry is kept with it (EN-11)`() {
        val group =
            recorded()
                .delete(entryId(1))
                .comment(NewComment(commentId(1), onDinner, "Why?"))
                .replay()
        assertEquals(listOf("Why?"), group.comments(entryId(1)).map { it.text })
    }

    @Test
    fun `the history tells comments written, edited and deleted, by what they are on (EN-11)`() {
        val log =
            recorded()
                .comment(NewComment(commentId(1), onDinner, "Receipt"))
                .update(commentId(1), CommentChanges(text = Change.To("The receipt")))
                .delete(commentId(1))
                .delete(commentId(1))
        val comments = history(log.events()).mapNotNull { it.happened as? Happened.Comment }
        assertEquals(listOf("Dinner"), comments.map { it.description }.distinct())
        assertEquals(
            listOf("Receipt", "The receipt", "The receipt"),
            comments.map {
                when (val change = it.change) {
                    is CommentChange.Written -> change.after.text
                    is CommentChange.Edited -> change.after.text
                    is CommentChange.Deleted -> change.before.text
                }
            },
        )
    }
}
