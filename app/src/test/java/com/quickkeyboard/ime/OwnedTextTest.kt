package com.quickkeyboard.ime

import org.junit.Assert.*
import org.junit.Test

class OwnedTextTest {
    @Test fun tracksOnlyOwnedWords() {
        assertEquals("язвк ", OwnedText.append("язвк", "Привет язвк", " "))
        assertEquals("", OwnedText.append("", "a", "bc"))
        assertEquals("new", OwnedText.append("", "existing", " new"))
    }

    @Test fun boundsMemoryAtWhitespace() {
        val result = OwnedText.append("word ".repeat(48), "", " new word")
        assertTrue(result.length <= OwnedText.MAX_OWNED)
        assertTrue(result.startsWith("word"))
        assertEquals("", OwnedText.append("", "", "x".repeat(300)))
    }

    @Test fun idleNeverCorrectsUnownedPartialWord() {
        val existing = EditorSnapshot(15, 15, "prefixязвк test", "", "")
        assertEquals("test", OwnedText.safeSuffix(existing, "язвк test"))
        assertEquals("", OwnedText.safeSuffix(existing.copy(start = 10, end = 10,
            before = "prefixязвк"), "язвк"))
        val owned = EditorSnapshot(4, 4, "язвк", "", "")
        assertEquals("язвк", OwnedText.safeSuffix(owned, "язвк"))
        assertEquals("", OwnedText.safeSuffix(owned.copy(after = "abc"), "язвк"))
        assertEquals("язвк", OwnedText.safeSuffix(owned.copy(after = " abc"), "язвк"))
        assertEquals("", OwnedText.safeSuffix(owned.copy(start = 40, end = 40), "язвк"))
    }

    @Test fun manualWeightedCandidatePreservesSeparators() {
        assertEquals("ну hello!  ", OwnedText.withLastWordCandidate("ну helo!  ", "hello"))
        assertEquals("ну helo!", OwnedText.withLastWordCandidate("ну helo!", "bad phrase"))
    }

    @Test fun verifiesExactAbsolutePositionAndContext() {
        val before = EditorSnapshot(6, 6, "hello ", "", " World")
        val after = EditorSnapshot(10, 10, "hello test", "", " World")
        assertTrue(OwnedText.matchesInsertion(before, after, "test"))
        assertFalse(OwnedText.matchesInsertion(before, after.copy(start = 11, end = 11), "test"))
        assertFalse(OwnedText.matchesInsertion(before, after.copy(after = " changed"), "test"))
        assertFalse(OwnedText.matchesOwned(after.copy(start = 8, end = 10), "test"))
    }

    @Test fun selectionMustMatchExactlyBeforeAtomicCommit() {
        val before = EditorSnapshot(11, 11, "hi менчется", "", "!")
        val selected = EditorSnapshot(3, 11, "hi ", "менчется", "!")
        assertTrue(OwnedText.matchesSelection(before, selected, "менчется"))
        assertFalse(OwnedText.matchesSelection(before, selected.copy(selected = "wrong"), "менчется"))
        assertFalse(OwnedText.matchesSelection(before, selected.copy(after = "?"), "менчется"))
        val corrected = EditorSnapshot(11, 11, "hi меняется", "", "!")
        assertTrue(OwnedText.matchesReplacement(before, corrected, "менчется", "меняется"))
        assertTrue(OwnedText.matchesReplacement(corrected, before, "меняется", "менчется"))
    }
}
