package eu.teele.neugesplitter.domain.category

import eu.teele.neugesplitter.domain.ANNA
import eu.teele.neugesplitter.domain.BEN
import eu.teele.neugesplitter.domain.GROUP
import eu.teele.neugesplitter.domain.entry
import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.entry.Side
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.CategoryId
import eu.teele.neugesplitter.domain.value.Scale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LearnedCategoriesTest {

    private val groceries = BuiltInCategory.GROCERIES.id
    private val dining = BuiltInCategory.DINING_AND_CAFES.id
    private val health = BuiltInCategory.HEALTH.id
    private val climbing = CategoryId.parse("c1".repeat(16))

    private val learned =
        LearnedCategories(
            listOf(
                "Rewe" to groceries,
                "Edeka Wocheneinkauf" to groceries,
                "Pizza bei Luigi" to dining,
                "Kaffee und Kuchen" to dining,
                "Kletterhalle 10er-Karte" to climbing,
                "Apotheke" to health,
            )
        )

    @Test
    fun `a single entry is enough to file a description like it, in any case and form (EN-14)`() {
        assertEquals(groceries, learned.guess("REWE"))
        assertEquals(climbing, learned.guess("Kletterhalle"))
        assertEquals(dining, learned.guess("Kaffee bei Luigi"))
    }

    @Test
    fun `a description mostly new to the group is left to the shipped model (EN-14)`() {
        assertNull(learned.guess("Rewe Zahnarzt Termin"))
        assertNull(learned.guess("Zahnarzt"))
        assertNull(learned.guess("2026"))
        assertNull(learned.guess(""))
    }

    @Test
    fun `numbers say nothing, so a description of a known word and a number is guessed (EN-14)`() {
        assertEquals(health, learned.guess("Apotheke 12,50"))
    }

    @Test
    fun `a word filed under two categories alike is not guessed, but both are ranked (EN-14)`() {
        val split = LearnedCategories(listOf("Markt" to groceries, "Markt" to dining))
        assertNull(split.guess("Markt"))
        assertEquals(setOf(groceries, dining), split.rank("Markt", 3).toSet())
    }

    @Test
    fun `the category a word was filed under more often ranks first (EN-14)`() {
        val more =
            LearnedCategories(
                listOf("Bäcker" to groceries, "Bäcker" to groceries, "Bäcker Café" to dining)
            )
        assertEquals(listOf(groceries, dining), more.rank("Bäcker", 3))
        assertEquals(listOf(groceries), more.rank("Bäcker", 1))
        assertEquals(emptyList(), more.rank("Zahnarzt", 3))
    }

    @Test
    fun `a group teaches what its entries in a category still in use say, transfers aside (EN-14)`() {
        val gone = CategoryId.parse("90".repeat(16))
        val amount = Amount.ofUnits(1_000_000L)
        val side = Side.Equal(listOf(ANNA))
        fun filed(n: Int, description: String, category: CategoryId?, kind: Kind = Kind.EXPENSE) =
            entry(n, amount, side, Side.Equal(listOf(BEN)), kind, description)
                .copy(categoryId = category)
        val kept =
            listOf(
                filed(1, "Rewe", groceries),
                filed(2, "Gehalt", BuiltInCategory.WORK_AND_INCOME.id, Kind.INCOME),
                filed(3, "Kino", gone),
                filed(4, "Bargeld", BuiltInCategory.TRANSFER.id, Kind.TRANSFER),
                filed(5, "Bargeld", groceries, Kind.TRANSFER),
                filed(6, "Luigi", null),
            )
        val group =
            Group(
                GROUP,
                Scale.DEFAULT,
                "Test",
                entries = kept.associateBy { it.id },
                deleted = listOf(filed(7, "Apotheke", health)).associateBy { it.id },
                categories =
                    (defaultCategories() +
                            Category(gone, name = "Kino", emoji = "🎬", deleted = true))
                        .associateBy { it.id },
            )
        val learned = LearnedCategories.of(group)
        assertEquals(groceries, learned.guess("Rewe"))
        assertEquals(BuiltInCategory.WORK_AND_INCOME.id, learned.guess("Gehalt"))
        assertNull(learned.guess("Kino"))
        assertNull(learned.guess("Bargeld"))
        assertNull(learned.guess("Luigi"))
        assertNull(learned.guess("Apotheke"))
    }
}
