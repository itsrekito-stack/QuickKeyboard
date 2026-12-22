package com.quickkeyboard.ime

/** Local, deliberately short-lived editor snapshots. No persisted typing history. */
internal data class EditorSnapshot(
    val start: Int,
    val end: Int,
    val before: String,
    val selected: String?,
    val after: String,
    val absolutePosition: Boolean = true
) {
    val collapsed: Boolean get() = start == end
}

internal object OwnedText {
    const val CONTEXT_LIMIT = 512
    const val MAX_OWNED = 240
    const val AFTER_LIMIT = 32

    fun append(old: String, before: String, added: String): String {
        // An existing (non-owned) partial word must never be treated as ours.
        val startsInsideWord = old.isEmpty() && before.lastOrNull()?.let {
            !it.isWhitespace()
        } == true
        var combined = if (startsInsideWord) {
            val boundary = added.indexOfFirst { it.isWhitespace() }
            if (boundary < 0) return ""
            added.substring(boundary + 1)
        } else old + added

        // Prune at a delimiter rather than inside a word or surrogate pair.
        if (combined.length > MAX_OWNED) {
            val first = combined.length - MAX_OWNED
            val boundary = (first until combined.length).firstOrNull { combined[it].isWhitespace() }
                ?: return ""
            combined = combined.substring(boundary + 1)
        }
        return combined
    }

    /** At idle, verify the first token begins at a genuinely owned boundary. */
    fun safeSuffix(snapshot: EditorSnapshot, owned: String): String {
        if (!matchesOwned(snapshot, owned)) return ""
        // Do not change a partial word inserted ahead of someone else's text.
        if (snapshot.after.firstOrNull()?.isWhitespace() == false &&
            owned.lastOrNull()?.isWhitespace() == false) return ""
        val precedingLength = snapshot.before.length - owned.length
        val startsAtDocument = snapshot.start == owned.length
        val boundaryKnown = startsAtDocument || (precedingLength > 0 &&
            snapshot.before[precedingLength - 1].isWhitespace()) ||
            owned.firstOrNull()?.isWhitespace() == true
        if (boundaryKnown) return owned
        val firstBoundary = owned.indexOfFirst { it.isWhitespace() }
        return if (firstBoundary < 0) "" else owned.substring(firstBoundary + 1)
    }

    /** Candidate strings from Rust are plain single words, not complete sentences. */
    fun withLastWordCandidate(original: String, candidate: String): String {
        if (candidate.isEmpty() || candidate.any { !it.isLetter() }) return original
        var end = original.length
        while (end > 0 && !original[end - 1].isLetter()) end--
        var start = end
        while (start > 0 && original[start - 1].isLetter()) start--
        if (start == end) return original
        return original.substring(0, start) + candidate + original.substring(end)
    }

    fun matchesInsertion(previous: EditorSnapshot, next: EditorSnapshot, text: String): Boolean {
        if (!previous.collapsed || !next.collapsed) return false
        if (next.start != previous.start + text.length) return false
        return next.before.endsWith((previous.before + text).takeLast(CONTEXT_LIMIT)) &&
            next.after == previous.after
    }

    fun matchesOwned(snapshot: EditorSnapshot, owned: String): Boolean =
        snapshot.collapsed && owned.isNotEmpty() &&
            snapshot.before.endsWith(owned) && snapshot.start >= owned.length

    fun matchesSelection(original: EditorSnapshot, selection: EditorSnapshot, owned: String): Boolean =
        matchesOwned(original, owned) &&
            selection.start == original.start - owned.length &&
            selection.end == original.end &&
            selection.selected == owned &&
            selection.before.endsWith(original.before.dropLast(owned.length)) &&
            selection.after == original.after

    fun matchesReplacement(original: EditorSnapshot, next: EditorSnapshot, owned: String, replacement: String): Boolean =
        matchesOwned(original, owned) && next.collapsed &&
            next.start == original.start - owned.length + replacement.length &&
            next.before.endsWith((original.before.dropLast(owned.length) + replacement).takeLast(CONTEXT_LIMIT)) &&
            next.after == original.after
}

