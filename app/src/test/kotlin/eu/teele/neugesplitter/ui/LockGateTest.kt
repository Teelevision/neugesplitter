package eu.teele.neugesplitter.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import eu.teele.neugesplitter.ui.theme.NeugesplitterTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class LockGateTest {

    @get:Rule val compose = createComposeRule()

    private var locked by mutableStateOf(true)
    private var asked = 0

    private fun show() {
        compose.setContent {
            NeugesplitterTheme {
                LockGate(locked, onUnlock = { asked++ }, onLeave = {}) { Text("Balances") }
            }
        }
    }

    @Test
    fun `locked, the app hides what it shows and asks to be unlocked once (PR-13)`() {
        show()
        compose
            .onNode(hasText("Neugesplitter is locked") and hasAnyAncestor(isDialog()))
            .assertExists()
        compose.onNodeWithText("Balances").assertDoesNotExist()
        compose.waitForIdle()
        assertEquals(1, asked)

        compose.onNodeWithText("Unlock").performClick()
        assertEquals(2, asked)
    }

    @Test
    fun `unlocked, what the app showed is back as it was (PR-13)`() {
        show()
        locked = false
        compose.onNodeWithText("Balances").assertExists()
        compose.onNodeWithText("Neugesplitter is locked").assertDoesNotExist()
    }
}
