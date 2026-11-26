package eu.teele.neugesplitter.ui.detail

import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import eu.teele.neugesplitter.ATTACHMENTS
import eu.teele.neugesplitter.Attachments
import eu.teele.neugesplitter.domain.category.defaultCategories
import eu.teele.neugesplitter.domain.comment.Attachment
import eu.teele.neugesplitter.domain.comment.Commented
import eu.teele.neugesplitter.domain.comment.NewComment
import eu.teele.neugesplitter.domain.entry.Entry
import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.event.Change
import eu.teele.neugesplitter.domain.event.EntryChanges
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.group.Member
import eu.teele.neugesplitter.domain.recurrence.Interval
import eu.teele.neugesplitter.domain.recurrence.Mode
import eu.teele.neugesplitter.domain.recurrence.Segment
import eu.teele.neugesplitter.domain.recurrence.Template
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.CommentId
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EntryId
import eu.teele.neugesplitter.domain.value.EventId
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.domain.value.SeriesId
import eu.teele.neugesplitter.storage.Database
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.sync.AttachmentFiles
import eu.teele.neugesplitter.ui.receive
import eu.teele.neugesplitter.ui.theme.NeugesplitterTheme
import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class EntryDetailScreenTest {

    @get:Rule val compose = createComposeRule()

    private val today = EntryDate.parse("2026-10-07")
    private val at = Instant.parse("2026-10-07T12:00:00Z")
    private var events = 0

    private fun id(n: Int) = "%032x".format(n)

    private val anna = Member(MemberId.parse(id(1)), "Anna")
    private val ben = Member(MemberId.parse(id(2)), "Ben")
    private val clara = Member(MemberId.parse(id(3)), "Clara")
    private val trip = GroupId.parse(id(9))
    private val entryId = EntryId.parse(id(10))

    private val groups =
        GroupRepository(
            AndroidSqliteDriver(Database.Schema, RuntimeEnvironment.getApplication(), null)
        )

    private val calls = mutableListOf<String>()

    private fun eventId() = EventId.parse(id(0x100 + events++))

    private fun cents(value: Long) = Amount.ofUnits(value * 1_000_000L)

    private fun seed(entry: Entry? = null, edited: Boolean = false) {
        groups.create(
            Group.create(trip, "Trip", null, null, null, listOf(anna, ben, clara), at, ::eventId),
            today,
        )
        if (entry != null) {
            groups.append(trip, listOf(Event.EntryCreated(eventId(), anna.id, at, entry)), today)
        }
        if (edited) {
            val change = EntryChanges(description = Change.To("Supper"))
            groups.append(
                trip,
                listOf(Event.EntryUpdated(eventId(), ben.id, at, entryId, change)),
                today,
            )
        }
    }

    private fun dinner(kind: Kind = Kind.EXPENSE) =
        Entry(
            id = entryId,
            kind = kind,
            description = "Dinner",
            date = today,
            amount = cents(10000),
            payers = Side.Equal(listOf(anna.id)),
            beneficiaries = Side.Equal(listOf(anna.id, ben.id, clara.id)),
        )

    private val files by lazy {
        AttachmentFiles(File(RuntimeEnvironment.getApplication().filesDir, ATTACHMENTS))
    }

    private fun show(entry: EntryId = entryId, fromSeries: Boolean = false) {
        val viewModel =
            EntryDetailViewModel(
                groups,
                trip,
                entry,
                { today },
                { id(0x300 + events++) },
                { at },
                Attachments(RuntimeEnvironment.getApplication(), files) { _, _, _ -> null },
                CoroutineScope(SupervisorJob() + Dispatchers.IO),
            )
        compose.setContent {
            NeugesplitterTheme {
                EntryDetailScreen(
                    viewModel,
                    onBack = { calls += "back" },
                    onEdit = { calls += "edit" },
                    onDuplicate = { calls += "duplicate" },
                    onHistory = { calls += "history" },
                    onDelete = { calls += "delete" },
                    onSeries =
                        if (fromSeries) null
                        else {
                            { calls += "series ${it.hex}" }
                        },
                )
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun top(text: String) =
        compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `an expense shows who paid and who benefited with each part (EN-4, EN-5, HI-4)`() {
        seed(dinner())
        show()
        waitForText("Dinner")
        compose.onNodeWithText("🏷️").assertExists()
        compose.onNodeWithText("Wednesday, October 7, 2026").assertExists()
        compose.onNodeWithText("Paid by").assertExists()
        compose.onNodeWithText("For").assertExists()
        // Anna appears on both sides, Ben and Clara once.
        assertEquals(2, compose.onAllNodesWithText("Anna").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("Ben").fetchSemanticsNodes().size)
        assertEquals(2, compose.onAllNodesWithText("100.00").fetchSemanticsNodes().size)
        assertEquals(3, compose.onAllNodesWithText("33.33").fetchSemanticsNodes().size)
        compose.onNodeWithText("Created by Anna").assertExists()
        compose.onNodeWithText("Open its series").assertDoesNotExist()
    }

    @Test
    fun `an updated category appears in the open expense detail`() {
        val category = defaultCategories().first()
        seed(dinner())
        show()
        waitForText("Dinner")
        groups.append(
            trip,
            listOf(
                Event.EntryUpdated(
                    eventId(),
                    anna.id,
                    at,
                    entryId,
                    EntryChanges(categoryId = Change.To(category.id)),
                )
            ),
            today,
        )

        waitForText("Housing")
        compose.onNodeWithText(category.emoji).assertExists()
        compose.onNodeWithContentDescription("Expense").assertDoesNotExist()
        assertTrue(top("Dinner") < top("Housing"))
        assertTrue(top("Housing") < top("Wednesday, October 7, 2026"))
    }

    @Test
    fun `opening an entry sees every change to it (HI-6)`() {
        seed(dinner())
        val change = EntryChanges(description = Change.To("Supper"))
        groups.receive(trip, today, 1, Event.EntryUpdated(eventId(), ben.id, at, entryId, change))
        assertEquals(1, runBlocking { groups.unseen(trip).first() }.size)
        show()
        waitForText("Supper")
        compose.waitUntil(5_000) { runBlocking { groups.unseen(trip).first() }.isEmpty() }
    }

    @Test
    fun `income is signed and its sides are named for receiving (EN-8)`() {
        seed(dinner(Kind.INCOME))
        show()
        waitForText("Dinner")
        compose.onNodeWithText("+100.00").assertExists()
        compose.onNodeWithText("Received by").assertExists()
    }

    @Test
    fun `an edited entry says so and keeps its author (HI-4)`() {
        seed(dinner(), edited = true)
        show()
        waitForText("Supper")
        compose.onNodeWithText("Created by Anna · edited").assertExists()
    }

    @Test
    fun `edit, delete and duplicate report what was chosen (EN-9)`() {
        seed(dinner())
        show()
        waitForText("Dinner")
        compose.onNodeWithContentDescription("Edit").performClick()
        compose.onNodeWithContentDescription("Delete").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Duplicate").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("edit", "delete", "duplicate", "back"), calls)
    }

    @Test
    fun `history is offered in the overflow menu (HI-3)`() {
        seed(dinner())
        show()
        waitForText("Dinner")
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("History").performClick()
        assertEquals(listOf("history"), calls)
    }

    @Test
    fun `an occurrence shows how its series repeats, leads to it, and has no history of its own (RE-9)`() {
        seed()
        val rent = SeriesId.parse(id(20))
        val first = EntryDate.parse("2026-10-01")
        val segment =
            Segment(Interval.MonthlyOn(setOf(15, 1)), Mode.AUTOMATIC, Template.of(dinner()))
        groups.append(
            trip,
            listOf(Event.SeriesCreated(eventId(), anna.id, at, rent, first, segment)),
            today,
        )
        show(EntryId.occurrence(rent, first))
        waitForText("Dinner")
        compose.onNodeWithText("Thursday, October 1, 2026").assertExists()
        compose.onNodeWithText("Recurring · Every month on the 1st and 15th").assertExists()
        compose.onNodeWithText("Open its series").performClick()
        assertEquals(listOf("series ${rent.hex}"), calls)
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Duplicate").assertExists()
        compose.onNodeWithText("History").assertDoesNotExist()
        compose.onNodeWithText("Not a regular date of this series").assertDoesNotExist()
    }

    @Test
    fun `an occurrence opened from its series does not lead back to it (RE-9)`() {
        seed()
        val rent = SeriesId.parse(id(20))
        val first = EntryDate.parse("2026-10-01")
        val segment =
            Segment(Interval.MonthlyOn(setOf(15, 1)), Mode.AUTOMATIC, Template.of(dinner()))
        groups.append(
            trip,
            listOf(Event.SeriesCreated(eventId(), anna.id, at, rent, first, segment)),
            today,
        )
        show(EntryId.occurrence(rent, first), fromSeries = true)
        waitForText("Dinner")
        compose.onNodeWithText("Recurring · Every month on the 1st and 15th").assertExists()
        compose.onNodeWithText("Open its series").assertDoesNotExist()
    }

    /**
     * A series monthly on the 1st from September, whose September occurrence moved to today, and
     * which goes monthly on the 10th from its October one, kept on the 1st.
     */
    private fun moved(): SeriesId {
        seed()
        val rent = SeriesId.parse(id(20))
        val first = EntryDate.parse("2026-09-01")
        val second = EntryDate.parse("2026-10-01")
        val template = Template.of(dinner())
        val monthly = Segment(Interval.MonthlyOn(setOf(1)), Mode.AUTOMATIC, template)
        val tenth = Segment(Interval.MonthlyOn(setOf(10)), Mode.AUTOMATIC, template)
        groups.append(
            trip,
            listOf(
                Event.SeriesCreated(eventId(), anna.id, at, rent, first, monthly),
                Event.OccurrenceAmended(eventId(), anna.id, at, rent, first, today, template),
                Event.SeriesAmended(eventId(), anna.id, at, rent, second, tenth),
                Event.OccurrenceAmended(eventId(), anna.id, at, rent, second, second, template),
            ),
            today,
        )
        return rent
    }

    @Test
    fun `an occurrence moved off its due date says so (RE-6)`() {
        val rent = moved()
        show(EntryId.occurrence(rent, EntryDate.parse("2026-09-01")))
        waitForText("Moved from its due date, Tuesday, September 1, 2026")
        compose.onNodeWithText("Wednesday, October 7, 2026").assertExists()
    }

    @Test
    fun `an occurrence due off its series' dates says so (RE-6)`() {
        val rent = moved()
        show(EntryId.occurrence(rent, EntryDate.parse("2026-10-01")))
        waitForText("Not a regular date of this series")
        compose.onNodeWithText("Thursday, October 1, 2026").assertExists()
    }

    @Test
    fun `a comment is written on an entry and shown with who wrote it (EN-11)`() {
        seed(dinner())
        show()
        waitForText("Dinner")
        compose.onNodeWithText("Add a comment").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("The receipt is in the drawer")
        compose.onNodeWithText("Save").performClick()

        waitForText("The receipt is in the drawer")
        compose.onNodeWithText("Comments").assertExists()
        val comment = assertNotNull(groups.load(trip)).comments.values.single()
        assertEquals(Commented.Entry(entryId), comment.on)
        assertEquals(anna.id, comment.by)
        assertEquals(3, compose.onAllNodesWithText("Anna").fetchSemanticsNodes().size)
    }

    @Test
    fun `a comment on an occurrence can be edited and deleted by another member (EN-11)`() {
        seed()
        val rent = SeriesId.parse(id(20))
        val first = EntryDate.parse("2026-10-01")
        val segment = Segment(Interval.MonthlyOn(setOf(1)), Mode.AUTOMATIC, Template.of(dinner()))
        val note = CommentId.parse(id(30))
        groups.append(
            trip,
            listOf(
                Event.SeriesCreated(eventId(), anna.id, at, rent, first, segment),
                Event.CommentCreated(
                    eventId(),
                    ben.id,
                    at,
                    NewComment(note, Commented.Occurrence(rent, first), "Paid late"),
                ),
            ),
            today,
        )
        show(EntryId.occurrence(rent, first))
        waitForText("Paid late")
        // Ben benefits from the occurrence, and wrote the comment.
        assertEquals(2, compose.onAllNodesWithText("Ben").fetchSemanticsNodes().size)

        val commentMenu =
            hasContentDescription("More options") and hasAnyAncestor(hasScrollAction())
        compose.onNode(commentMenu).performScrollTo().performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Paid on time")
        compose.onNodeWithText("Save").performClick()
        waitForText("Paid on time")
        assertTrue(assertNotNull(groups.load(trip)).comments.getValue(note).edited)

        compose.onNode(commentMenu).performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Paid on time").fetchSemanticsNodes().isEmpty()
        }
        assertTrue(assertNotNull(groups.load(trip)).comments.isEmpty())
    }

    @Test
    fun `an attachment held on the device opens in another app under its own name (EN-11)`() {
        seed(dinner())
        val kept = files.of(trip).keep(unsend = false) { it.write("Brot 3,20".toByteArray()) }
        val receipt = Attachment(kept.name, "receipt.txt", "text/plain", kept.size)
        groups.append(
            trip,
            listOf(
                Event.CommentCreated(
                    eventId(),
                    anna.id,
                    at,
                    NewComment(
                        CommentId.parse(id(30)),
                        Commented.Entry(entryId),
                        "",
                        listOf(receipt),
                    ),
                )
            ),
            today,
        )
        show()
        waitForText("receipt.txt")
        compose.onNodeWithText("receipt.txt").performScrollTo().performClick()

        val application = shadowOf(RuntimeEnvironment.getApplication())
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            application.peekNextStartedActivity() != null
        }
        val opened = application.nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("text/plain", opened.type)
        assertEquals("receipt.txt", opened.data?.getQueryParameter("name"))
    }

    @Test
    fun `an entry that no longer exists takes the user back (EN-9)`() {
        seed()
        show()
        // The state arrives from IO; nothing in the tree changes, so the looper is drained here.
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            "back" in calls
        }
        assertEquals(0, compose.onAllNodesWithText("Dinner").fetchSemanticsNodes().size)
    }
}
