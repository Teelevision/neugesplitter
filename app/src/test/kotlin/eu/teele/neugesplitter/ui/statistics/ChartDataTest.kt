package eu.teele.neugesplitter.ui.statistics

import androidx.compose.ui.graphics.Color
import eu.teele.neugesplitter.domain.category.BuiltInCategory
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.statistics.Flows
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.GroupId
import eu.teele.neugesplitter.domain.value.Scale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ChartDataTest {

    @Test
    fun `a category on both sides of the flow chart has the same colour on both (BA-14)`() {
        val group = Group(GroupId.parse("0".repeat(32)), Scale.DEFAULT, "Flat")
        val insurance = BuiltInCategory.INSURANCE.id
        val flows =
            Flows.of(
                listOf(BuiltInCategory.WORK_AND_INCOME.id to amount(50), insurance to amount(10)),
                listOf(BuiltInCategory.HOUSING.id to amount(150), insurance to amount(1)),
            )

        val (income, expenses) = flowNodes(group, flows, Color.Gray, Color.LightGray)

        assertEquals(expenses[0].colour, income[0].colour)
        assertEquals(group.emoji(insurance), income[0].label)
        assertNotEquals(expenses[1].colour, income[1].colour)
    }

    private fun amount(units: Long) = Amount.ofUnits(units)
}
