package com.quickkeyboard.ime

import org.junit.Test

class TouchGeometryTest {
    private val g = TouchGeometry

    @Test
    fun edgeLettersOwnTheirWholeLogicalCellsWithoutOverlap() {
        val row = g.edges(361, FloatArray(12) { 1f })
        check(row.first() == 0 && row.last() == 361)
        check(row.asList().zipWithNext().all { (left, right) -> right > left })
        check(g.contains(TouchGeometry.Zone.LETTER, row[0], row[1], 52, 0f, 0f, 2, 3, 2))
        check(g.contains(TouchGeometry.Zone.LETTER, row[11], row[12], 52, 360f, 51f, 2, 3, 2))
        check(!g.contains(TouchGeometry.Zone.LETTER, row[0], row[1], 52, row[1].toFloat(), 24f, 2, 3, 2))
        check(g.contains(TouchGeometry.Zone.LETTER, row[1], row[2], 52, row[1].toFloat(), 24f, 2, 3, 2))
    }

    @Test
    fun languageHasStrictIntentionalTargetAndNoReleaseSlack() {
        check(!g.contains(TouchGeometry.Zone.LANGUAGE, 30, 65, 52, 34f, 25f, 2, 3, 2))
        check(g.contains(TouchGeometry.Zone.LANGUAGE, 30, 65, 52, 45f, 25f, 2, 3, 2))
        check(!g.contains(TouchGeometry.Zone.LANGUAGE, 30, 65, 52, 62f, 25f, 2, 3, 2))
        check(!g.contains(TouchGeometry.Zone.LANGUAGE, 30, 65, 52, 45f, 2f, 2, 3, 2, 5))
        check(!g.contains(TouchGeometry.Zone.LANGUAGE, 30, 65, 52, 66f, 25f, 2, 3, 2, 5))
    }

    @Test
    fun spaceAndActionsHaveNoReleaseSlackUnlikeLetters() {
        check(g.contains(TouchGeometry.Zone.SPACE, 85, 235, 52, 85f, 0f, 2, 3, 2, 5))
        check(!g.contains(TouchGeometry.Zone.SPACE, 85, 235, 52, 84f, 25f, 2, 3, 2, 5))
        check(g.contains(TouchGeometry.Zone.LETTER, 65, 85, 52, 86f, 25f, 2, 3, 2, 5))
        check(!g.contains(TouchGeometry.Zone.ACTION, 235, 270, 52, 236f, 25f, 2, 3, 2, 5))
    }
}
