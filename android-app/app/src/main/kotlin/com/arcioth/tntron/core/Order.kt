package com.arcioth.tntron.core

/** The order of a shuffled list: which song comes after which. Never changes itself, only makes new ones. */
class Order(val list: IntArray) {
    private val place = IntArray(list.size).also { for ((k, i) in list.withIndex()) it[i] = k }
    val size: Int get() = list.size
    fun next(i: Int): Int = list.getOrElse(place[i] + 1) { -1 }
    fun prev(i: Int): Int = list.getOrElse(place[i] - 1) { -1 }

    /**
     * Makes room for [n] songs at [at]. A song that was put behind another one also plays behind it, and what is
     * added at the end plays last. Only a whole new list is mixed.
     */
    fun insert(at: Int, n: Int): Order {
        if (size == 0) return mixed(n, -1)
        val moved = list.map { if (it >= at) it + n else it }
        val new = at until at + n
        val after = if (at >= size) moved.size else if (at == 0) 0 else moved.indexOf(at - 1) + 1
        return Order((moved.take(after) + new + moved.drop(after)).toIntArray())
    }

    fun remove(from: Int, to: Int): Order = Order(list.filter { it !in from until to }.map { if (it >= to) it - (to - from) else it }.toIntArray())

    companion object {
        /** [n] songs in a random order, starting with [first] unless that is -1. */
        fun mixed(n: Int, first: Int): Order {
            val rest = (0 until n).filter { it != first }.shuffled()
            return Order((if (first in 0 until n) listOf(first) + rest else rest).toIntArray())
        }
    }
}
