package eu.teele.neugesplitter.ui.series

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.group.Member
import eu.teele.neugesplitter.domain.recurrence.Interval
import eu.teele.neugesplitter.domain.recurrence.Mode
import eu.teele.neugesplitter.domain.recurrence.Segment
import eu.teele.neugesplitter.domain.recurrence.Template
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EventId
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.domain.value.SeriesId
import eu.teele.neugesplitter.storage.Database
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.ui.theme.NeugesplitterTheme
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h1400dp")
class SeriesListScreenTest {

    @get:Rule val compose = createComposeRule()

    private val today = EntryDate.parse("2026-10-07")
    private val at = Instant.parse("2026-10-07T12:00:00Z")
    private var events = 0
    private var back = 0
    private val opened = mutableListOf<SeriesId>()

    private fun id(n: Int) = "%032x".format(n)

    private val anna = Member(MemberId.parse(id(1)), "Anna")
    private val ben = Member(MemberId.parse(id(2)), "Ben")
    private val trip = GroupId.parse(id(9))
    private val rent = SeriesId.parse(id(20))
    private val gym = SeriesId.parse(id(21))
    private val phone = SeriesId.parse(id(22))
    private val gone = SeriesId.parse(id(23))

    private val groups =
        GroupRepository(
            AndroidSqliteDriver(Database.Schema, RuntimeEnvironment.getApplication(), null)
        )

    private fun eventId() = EventId.parse(id(0x100 + events++))

    private fun date(text: String) = EntryDate.parse(text)

    private fun monthly(description: String, day: Int) =
        Segment(
            Interval.MonthlyOn(setOf(day)),
            Mode.AUTOMATIC,
            Template(
                Kind.EXPENSE,
                description,
                Amount.ofUnits(90_000_000_000L),
                Side.Equal(listOf(anna.id)),
                Side.Equal(listOf(anna.id, ben.id)),
            ),
        )

    private fun created(series: SeriesId, description: String, day: Int) =
        Event.SeriesCreated(
            eventId(),
            anna.id,
            at,
            series,
            date("2026-08-01"),
            monthly(description, day),
        )

    private fun show(vararg added: Event, awaited: String) {
        groups.create(
            Group.create(trip, "Trip", null, null, null, listOf(anna, ben), at, ::eventId),
            today,
        )
        if (added.isNotEmpty()) groups.append(trip, added.toList(), today)
        val viewModel = SeriesListViewModel(groups, trip) { today }
        compose.setContent {
            NeugesplitterTheme {
                SeriesListScreen(viewModel, onBack = { back++ }, onOpen = { opened += it })
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(awaited).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun top(text: String) =
        compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `every series is listed with how it repeats and when it is next due, soonest first and stopped ones last (RE-16)`() {
        show(
            created(rent, "Rent", 1),
            created(gym, "Gym", 15),
            created(phone, "Phone", 3),
            Event.SeriesStopped(eventId(), anna.id, at, phone, date("2026-09-10")),
            created(gone, "Gone", 5),
            Event.SeriesDeleted(eventId(), anna.id, at, gone),
            awaited = "Rent",
        )
        compose
            .onNodeWithText("Every month on the 15th\nNext due on Thursday, October 15, 2026")
            .assertExists()
        compose
            .onNodeWithText("Every month on the 1st\nNext due on Sunday, November 1, 2026")
            .assertExists()
        compose
            .onNodeWithText("Every month on the 3rd\nStopped since Thursday, September 10, 2026")
            .assertExists()
        compose.onNodeWithText("Gone").assertDoesNotExist()
        assertEquals(3, compose.onAllNodesWithText("900.00").fetchSemanticsNodes().size)
        assertTrue(top("Gym") < top("Rent"))
        assertTrue(top("Rent") < top("Phone"))
    }

    @Test
    fun `a series opens from the list (RE-16)`() {
        show(created(rent, "Rent", 1), awaited = "Rent")
        compose.onNodeWithText("Rent").performClick()
        assertEquals(listOf(rent), opened)
    }

    @Test
    fun `a group without series says so (RE-16)`() {
        show(awaited = "No recurring entries yet")
        assertEquals(0, back)
    }
}
