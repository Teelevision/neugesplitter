package eu.teele.neugesplitter.domain.statistics

import eu.teele.neugesplitter.domain.value.Amount
import eu.teele.neugesplitter.domain.value.CategoryId

/** One side's node of [Flows]. */
sealed interface Node {
    val amount: Amount

    /** @property id null for no category. */
    data class Category(val id: CategoryId?, override val amount: Amount) : Node

    /** The categories beyond the limit, together. */
    data class Rest(override val amount: Amount) : Node

    /** What one side lacks to match the other: a deficit on the income side, a surplus opposite. */
    data class Balance(override val amount: Amount) : Node
}

/** A band from [income]'s node [from] to [expenses]' node [to]. */
data class Link(val from: Int, val to: Int, val amount: Amount)

/**
 * Income on one side, expenses on the other, and the bands between them (BA-14). The categories
 * shown on both sides lead both, in the same order, and the others follow largest first with the
 * balance always last.
 *
 * The bands show no real movement of money, which nothing records: a category on both sides flows
 * into itself as far as it can, and the rest is laid along the same total, each band where two
 * nodes overlap. Bands can cross only where more than one category is on both sides.
 */
data class Flows(val income: List<Node>, val expenses: List<Node>, val links: List<Link>) {

    companion object {
        /**
         * @param income and [expenses] positive, per category.
         * @param limit how many nodes a side has at most besides the balance; the smallest
         *   categories beyond it are one [Node.Rest].
         */
        fun of(
            income: List<Pair<CategoryId?, Amount>>,
            expenses: List<Pair<CategoryId?, Amount>>,
            limit: Int = Int.MAX_VALUE,
        ): Flows {
            require(limit > 0) { "a side has room for at least one node" }
            val left = nodes(income, limit)
            val right = nodes(expenses, limit)
            val spent = right.filterIsInstance<Node.Category>().associate { it.id to it.amount }
            val shared =
                left
                    .filterIsInstance<Node.Category>()
                    .filter { it.id in spent }
                    .sortedByDescending { maxOf(it.amount, spent.getValue(it.id)) }
                    .map { it.id }
            left.lead(shared)
            right.lead(shared)
            val difference =
                Amount.sum(right.map { it.amount }) - Amount.sum(left.map { it.amount })
            if (difference.isPositive) left += Node.Balance(difference)
            if (difference.isNegative) right += Node.Balance(-difference)
            return Flows(left, right, links(left, right, shared.size))
        }

        private fun MutableList<Node>.lead(ids: List<CategoryId?>) {
            val leading = ids.map { id -> first { it is Node.Category && it.id == id } }
            removeAll(leading)
            addAll(0, leading)
        }

        private fun nodes(sums: List<Pair<CategoryId?, Amount>>, limit: Int): MutableList<Node> {
            val sorted = sums.sortedByDescending { it.second }
            val shown = if (sorted.size > limit) limit - 1 else sorted.size
            val nodes =
                sorted.take(shown).mapTo(mutableListOf<Node>()) {
                    Node.Category(it.first, it.second)
                }
            if (shown < sorted.size)
                nodes += Node.Rest(Amount.sum(sorted.drop(shown).map { it.second }))
            return nodes
        }

        /** The first [shared] nodes of both sides are the same categories. */
        private fun links(left: List<Node>, right: List<Node>, shared: Int): List<Link> {
            val links = mutableListOf<Link>()
            val leftOver = left.mapTo(mutableListOf()) { it.amount }
            val rightOver = right.mapTo(mutableListOf()) { it.amount }
            fun link(i: Int, j: Int) {
                val amount = minOf(leftOver[i], rightOver[j])
                if (amount.isPositive) links += Link(i, j, amount)
                leftOver[i] -= amount
                rightOver[j] -= amount
            }
            for (k in 0 until shared) link(k, k)
            var i = 0
            var j = 0
            while (i < left.size && j < right.size) {
                link(i, j)
                if (leftOver[i].isZero) i++
                if (rightOver[j].isZero) j++
            }
            return links.sortedWith(compareBy({ it.from }, { it.to }))
        }
    }
}
