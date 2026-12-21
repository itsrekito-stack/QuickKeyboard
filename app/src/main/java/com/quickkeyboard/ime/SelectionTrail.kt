package com.quickkeyboard.ime

/** Tracks only cursor positions, never user text. Accepts coalesced IME acknowledgements. */
internal class SelectionTrail {
    private data class Move(val start: Int, val end: Int, val next: Int)
    private val moves = mutableListOf<Move>()

    fun record(start: Int, end: Int, next: Int) {
        if (start < 0 || end < 0) { clear(); return }
        moves.add(Move(start, end, next))
        if (moves.size > 64) moves.removeAt(0)
    }

    fun acknowledge(oldStart: Int, oldEnd: Int, start: Int, end: Int): Boolean {
        if (start != end) return false
        val first = moves.indexOfFirst { it.start == oldStart && it.end == oldEnd }
        if (first < 0) return false
        val last = (first until moves.size).firstOrNull { moves[it].next == start } ?: return false
        repeat(last + 1) { moves.removeAt(0) }
        return true
    }

    fun clear() = moves.clear()
}
