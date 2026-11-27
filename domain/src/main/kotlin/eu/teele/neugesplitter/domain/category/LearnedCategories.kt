package eu.teele.neugesplitter.domain.category

import eu.teele.neugesplitter.domain.entry.Kind
import eu.teele.neugesplitter.domain.group.Group
import eu.teele.neugesplitter.domain.value.CategoryId
import kotlin.math.exp
import kotlin.math.ln

/**
 * What a group's own entries say a description's category is (EN-14): naive Bayes over the words
 * its members filed under each category. Learned afresh from the group's entries wherever it is
 * asked, so nothing is kept or synced.
 */
class LearnedCategories(examples: List<Pair<String, CategoryId>>) {

    private val counts: Map<CategoryId, Map<String, Int>>
    private val totals: Map<CategoryId, Int>
    private val vocabulary: Int

    init {
        val counts = mutableMapOf<CategoryId, MutableMap<String, Int>>()
        for ((description, category) in examples) {
            val words = counts.getOrPut(category) { mutableMapOf() }
            for (word in features(description)) words.merge(word, 1, Int::plus)
        }
        this.counts = counts
        totals = counts.mapValues { it.value.values.sum() }
        vocabulary = counts.values.flatMapTo(mutableSetOf()) { it.keys }.size
    }

    /**
     * How likely the description is to be of each category the group has filed entries under, or
     * nothing if the group has seen fewer than half of its words.
     */
    fun probabilities(description: String): Map<CategoryId, Double> {
        val words = features(description)
        val known = words.filter { word -> counts.values.any { word in it } }
        if (known.isEmpty() || known.size * 2 < words.size) return emptyMap()
        val scores =
            counts.mapValues { (category, words) ->
                val total = ln(totals.getValue(category) + SMOOTHING * vocabulary)
                known.sumOf { ln((words[it] ?: 0) + SMOOTHING) - total }
            }
        val top = scores.values.max()
        val weights = scores.mapValues { exp(it.value - top) }
        val sum = weights.values.sum()
        return weights.mapValues { it.value / sum }
    }

    /** The category the group's entries make likely enough for the description, if any. */
    fun guess(description: String): CategoryId? =
        probabilities(description).maxByOrNull { it.value }?.takeIf { it.value >= THRESHOLD }?.key

    /** The categories the description most likely is of, most likely first, at most [count]. */
    fun rank(description: String, count: Int): List<CategoryId> =
        probabilities(description)
            .filterValues { it >= RANKED }
            .entries
            .sortedByDescending { it.value }
            .take(count)
            .map { it.key }

    companion object {
        /** As sure as the shipped model must be (decisions.md). */
        private const val THRESHOLD = 0.65

        /** Small, so that a single entry is enough to go on. */
        private const val SMOOTHING = 0.01

        private const val RANKED = 0.05

        /** Learned from the group's expenses and incomes that have a category still in use. */
        fun of(group: Group): LearnedCategories =
            LearnedCategories(
                group.entries.values.mapNotNull { entry ->
                    val category = entry.categoryId?.let(group.categories::get)
                    if (
                        category == null ||
                            category.deleted ||
                            category.builtin == BuiltInCategory.TRANSFER ||
                            entry.kind == Kind.TRANSFER
                    )
                        null
                    else entry.description to category.id
                }
            )
    }
}

/** Numbers say nothing about a category, so only words with a letter count. */
private fun features(description: String): List<String> =
    words(description).filter { word -> word.any(Char::isLetter) }
