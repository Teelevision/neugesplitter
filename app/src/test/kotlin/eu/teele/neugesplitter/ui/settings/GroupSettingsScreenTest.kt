package eu.teele.neugesplitter.ui.settings

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import eu.teele.neugesplitter.domain.event.Change
import eu.teele.neugesplitter.domain.event.Event
import eu.teele.neugesplitter.domain.event.GroupChanges
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.group.Member
import eu.teele.neugesplitter.domain.value.EntryDate
import eu.teele.neugesplitter.domain.value.EventId
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.MemberId
import eu.teele.neugesplitter.storage.Database
import eu.teele.neugesplitter.storage.GroupRepository
import eu.teele.neugesplitter.storage.settings.BackendSettings
import eu.teele.neugesplitter.ui.theme.GROUP_COLOURS
import eu.teele.neugesplitter.ui.theme.NeugesplitterTheme
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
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
class GroupSettingsScreenTest {

    @get:Rule val compose = createComposeRule()

    private val today = EntryDate.parse("2026-10-07")
    private val at = Instant.parse("2026-10-07T12:00:00Z")
    private var ids = 0
    private var deleted = false
    private var unshared: GroupId? = null
    private val forgotten = mutableListOf<GroupId>()
    private var backend = 0
    private var invite = 0
    private val intervals = mutableListOf<Duration>()
    private lateinit var viewModel: GroupSettingsViewModel

    private fun id(n: Int) = "%032x".format(n)

    private val anna = Member(MemberId.parse(id(1)), "Anna")
    private val ben = Member(MemberId.parse(id(2)), "Ben")
    private val clara = Member(MemberId.parse(id(3)), "Clara")
    private val trip = GroupId.parse(id(9))

    private val groups =
        GroupRepository(
            AndroidSqliteDriver(Database.Schema, RuntimeEnvironment.getApplication(), null)
        )

    private fun eventId() = EventId.parse(id(0x100 + ids++))

    /** Anna's group "Trip", with no description, emoji or colour, acted in as Anna. */
    private fun show(before: () -> Unit = {}) {
        val created =
            Group.create(trip, "Trip", null, null, null, listOf(anna, ben, clara), at, ::eventId)
        groups.create(created, today)
        before()
        viewModel =
            GroupSettingsViewModel(
                groups,
                trip,
                { id(0x100 + ids++) },
                { today },
                { at },
                forget = { forgotten += it },
                setInterval = { id, interval ->
                    intervals += interval
                    groups.backends.setInterval(id, interval)
                },
            )
        compose.setContent {
            NeugesplitterTheme {
                GroupSettingsScreen(
                    viewModel,
                    onBack = {},
                    onDeleted = { deleted = true },
                    onUnshared = { unshared = it },
                    onBackend = { backend++ },
                    onInvite = { invite++ },
                )
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Trip").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Waits for something the view model wrote on IO. */
    private fun await(condition: () -> Boolean) =
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }

    private fun awaitText(text: String) =
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitGone(text: String) =
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }

    private fun open(row: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(row))
        compose.onNodeWithText(row).performClick()
    }

    private fun typeInto(text: String) =
        compose.onNode(hasSetTextAction()).performTextReplacement(text)

    /** Opens [row]'s inline editor, replaces its text and saves with the check button. */
    private fun saveText(row: String, text: String) {
        open(row)
        typeInto(text)
        compose.onNodeWithContentDescription("Save").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun stored() = groups.load(trip)!!

    private fun count() = groups.events(trip).size

    private fun lastChange() = (groups.events(trip).last() as Event.GroupUpdated).group

    private fun scrollTo(text: String) =
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))

    @Test
    fun `renaming stores only the name, trimmed, and the same name writes nothing (GR-2)`() {
        show()
        saveText("Name", " Holiday ")
        await { stored().name == "Holiday" }
        assertEquals(GroupChanges(name = Change.To("Holiday")), lastChange())
        awaitText("Holiday")

        val written = count()
        saveText("Name", "  Holiday ")
        assertEquals(written, count())
    }

    @Test
    fun `a blank name cannot be saved (GR-2)`() {
        show()
        open("Name")
        typeInto("   ")
        compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty()
        }
        assertEquals("Trip", stored().name)
    }

    @Test
    fun `a description can be set and cleared, and blank means none (GR-2)`() {
        show()
        compose.onNodeWithText("None").assertExists()
        saveText("Description", " Lake and mountains ")
        await { stored().description == "Lake and mountains" }
        assertEquals(GroupChanges(description = Change.To("Lake and mountains")), lastChange())
        awaitText("Lake and mountains")

        saveText("Description", "   ")
        await { stored().description == null }
        assertEquals(GroupChanges(description = Change.To(null)), lastChange())
        awaitText("None")
    }

    @Test
    fun `the same description writes nothing (GR-2)`() {
        show()
        val written = count()
        saveText("Description", "")
        assertEquals(written, count())
    }

    @Test
    fun `an emoji shows at once, is written on leaving, and choosing it again clears it (GR-2)`() {
        show()
        val written = count()
        compose.onNodeWithText("🏠").performClick()
        awaitText("🏠 Trip")
        assertEquals(written, count())
        viewModel.commit()
        await { stored().emoji == "🏠" }
        assertEquals(GroupChanges(emoji = Change.To("🏠")), lastChange())

        compose.onNodeWithText("🏠").performClick()
        awaitGone("🏠 Trip")
        viewModel.commit()
        await { stored().emoji == null }
        assertEquals(GroupChanges(emoji = Change.To(null)), lastChange())
    }

    @Test
    fun `any other emoji can be typed, and only its first is taken (GR-2)`() {
        show()
        compose.onNodeWithContentDescription("Other emoji").performClick()
        typeInto("🦊🐻")
        compose.onNodeWithContentDescription("Save").performClick()
        awaitText("🦊 Trip")
        viewModel.commit()
        await { stored().emoji == "🦊" }
    }

    @Test
    fun `trying several colours writes only the last, and the one the group has writes nothing (GR-2)`() {
        show()
        val written = count()
        compose.onNodeWithContentDescription("Berry").performClick()
        compose.onNodeWithContentDescription("Blue").performClick()
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithContentDescription("Blue").assertIsSelected() }
                .isSuccess
        }
        assertEquals(written, count())
        viewModel.commit()
        await { stored().colour == GROUP_COLOURS[2] }
        assertEquals(written + 1, count())
        assertEquals(GroupChanges(colour = Change.To(GROUP_COLOURS[2])), lastChange())

        compose.onNodeWithContentDescription("Blue").performClick()
        viewModel.commit()
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(written + 1, count())
    }

    @Test
    fun `any other colour can be mixed (GR-2)`() {
        show()
        compose.onNodeWithContentDescription("Other colour").performClick()
        compose.onNodeWithContentDescription("Saturation").performSemanticsAction(
            SemanticsActions.SetProgress
        ) {
            it(1f)
        }
        compose.onNodeWithContentDescription("Other colour").assertIsSelected()
        viewModel.commit()
        await { stored().colour.let { it != null && it !in GROUP_COLOURS } }
    }

    @Test
    fun `default participants are everyone until some are unchecked, and all checked is everyone again (SP-8)`() {
        show()
        compose.onNodeWithText("Everyone").assertExists()
        open("Default participants")
        compose.onNodeWithText("Clara").performClick()
        compose.onNodeWithText("Save").performClick()
        await { stored().defaultParticipants == listOf(anna.id, ben.id) }
        assertEquals(
            GroupChanges(defaultParticipants = Change.To(listOf(anna.id, ben.id))),
            lastChange(),
        )
        awaitText("Anna, Ben")

        open("Default participants")
        compose.onNodeWithText("Clara").performClick()
        compose.onNodeWithText("Save").performClick()
        await { stored().defaultParticipants == null }
        assertEquals(GroupChanges(defaultParticipants = Change.To(null)), lastChange())
        awaitText("Everyone")
    }

    @Test
    fun `at least one participant must stay checked, and unchanged ones write nothing (SP-8)`() {
        show()
        val written = count()
        open("Default participants")
        compose.onNodeWithText("Save").performClick()
        awaitGone("Save")
        assertEquals(written, count())

        open("Default participants")
        for (member in listOf("Anna", "Ben", "Clara")) compose.onNodeWithText(member).performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        awaitGone("Cancel")
        assertEquals(written, count())
        assertNull(stored().defaultParticipants)
    }

    @Test
    fun `a group kept only here says what that risks, and the row sets up sharing (DA-1)`() {
        show()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Only on this device"))
        compose
            .onNodeWithText(
                "This group is lost if the device is lost. Tap to set up shared storage."
            )
            .assertExists()
        compose.onNodeWithText("Set up shared storage").assertDoesNotExist()
        compose.onNodeWithText("Invite with a QR code").assertDoesNotExist()
        open("Only on this device")
        assertEquals(1, backend)
    }

    @Test
    fun `a shared group names its location and encryption, and opens setup for a new secret (BE-1, PR-11)`() {
        show {
            groups.backends.connect(
                trip,
                BackendSettings("https://s3.example", "splits", "", "auto", false, "AK"),
            )
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Encryption"))
        compose.onNodeWithContentDescription("Changes waiting").assertExists()
        compose.onNodeWithText("S3 · s3.example · splits").assertExists()
        compose.onNodeWithText("Off").assertExists()
        compose.onNodeWithText("Only on this device").assertDoesNotExist()
        open("Shared storage (S3)")
        assertEquals(1, backend)
    }

    @Test
    fun `a shared group offers its invitation (BE-18)`() {
        show {
            groups.backends.connect(
                trip,
                BackendSettings("https://s3.example", "splits", "", "auto", false, "AK"),
            )
        }
        open("Invite with a QR code")
        assertEquals(1, invite)
    }

    @Test
    fun `a shared group polls at most as often as chosen, which says what it costs (SY-13, TR-10)`() {
        show {
            groups.backends.connect(
                trip,
                BackendSettings("https://s3.example", "splits", "", "auto", false, "AK"),
            )
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Check for changes"))
        compose.onNodeWithText("At most every 6 hours").assertExists()

        open("Check for changes")
        compose.onNodeWithText("which its owner pays for", substring = true).assertExists()
        compose.onNodeWithText("At most every 15 minutes").performClick()

        awaitText("At most every 15 minutes")
        assertEquals(listOf(15.minutes), intervals)
    }

    @Test
    fun `a shared group uploads as long after the last change as chosen on this device (SY-14)`() {
        show {
            groups.backends.connect(
                trip,
                BackendSettings("https://s3.example", "splits", "", "auto", false, "AK"),
            )
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Upload changes"))
        compose.onNodeWithText("5 seconds after the last one").assertExists()

        open("Upload changes")
        compose.onNodeWithText("Pull down to sync any time", substring = true).assertExists()
        compose.onNodeWithText("15 minutes after the last one").performClick()

        awaitText("15 minutes after the last one")
        assertEquals(15.minutes, runBlocking { groups.backends.delay(trip).first() })
    }

    @Test
    fun `deleting asks first, then removes the group from this device (GR-11)`() {
        show()
        open("Delete group from this device")
        compose.onNodeWithText("Delete group?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        awaitGone("Delete group?")
        assertTrue(groups.load(trip) != null)
        assertTrue(!deleted)

        open("Delete group from this device")
        compose.onNodeWithText("Delete").performClick()
        await { deleted }
        assertNull(groups.load(trip))
    }

    @Test
    fun `a shared group stops being shared after a warning, as a new local group (BE-17)`() {
        show {
            groups.backends.connect(
                trip,
                BackendSettings("https://s3.example", "splits", "", "auto", false, "AK"),
            )
        }
        open("Stop sharing")
        compose
            .onNodeWithText("The others keep syncing without it", substring = true)
            .assertExists()
        compose
            .onNodeWithText("cannot be connected to the shared storage again", substring = true)
            .assertExists()
        compose.onNodeWithText("join the group anew", substring = true).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        awaitGone("Stop sharing this group?")
        assertTrue(groups.backends.settings(trip) != null)

        open("Stop sharing")
        compose.onNode(hasText("Stop sharing") and hasAnyAncestor(isDialog())).performClick()
        await { unshared != null }
        val copy = unshared!!
        assertEquals(listOf(trip), forgotten)
        assertNull(groups.load(trip))
        assertEquals("Trip", groups.load(copy)?.name)
        assertNull(groups.backends.settings(copy))
    }

    @Test
    fun `a group kept only here cannot stop being shared (BE-17)`() {
        show()
        scrollTo("Delete group from this device")
        compose.onNodeWithText("Stop sharing").assertDoesNotExist()
    }
}
