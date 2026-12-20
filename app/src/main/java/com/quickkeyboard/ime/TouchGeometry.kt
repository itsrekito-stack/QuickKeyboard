package com.quickkeyboard.ime

import kotlin.math.roundToInt

/** Pure geometry; all units are physical pixels, with dp converted by the caller. */
internal object TouchGeometry {
    enum class Zone { LETTER, SPACE, ACTION, LANGUAGE }

    fun edges(width: Int, weights: FloatArray): IntArray {
        require(width >= 0 && weights.isNotEmpty() && weights.all { it > 0 })
        val total = weights.sum()
        var cursor = 0f
        return IntArray(weights.size + 1) { index ->
            if (index == weights.size) width else {
                val edge = (width * cursor / total).roundToInt()
                cursor += weights[index]
                edge
            }
        }
    }

    /**
     * Letters own their entire logical cell, including the visual whitespace.
     * Space never accepts release slack. Other actions only accept inset bounds;
     * language is further separated to ensure a swipe from outside cannot trigger it.
     */
    fun contains(zone: Zone, left: Int, right: Int, height: Int, x: Float, y: Float,
                 gap: Int, languageHorizontalInset: Int, languageVerticalInset: Int,
                 releaseSlack: Int = 0): Boolean {
        return when (zone) {
            Zone.ACTION, Zone.LANGUAGE -> {
                val horizontal = gap + if (zone == Zone.LANGUAGE) languageHorizontalInset else 0
                val vertical = gap + if (zone == Zone.LANGUAGE) languageVerticalInset else 0
                x >= left + horizontal && x < right - horizontal && y >= vertical && y < height - vertical
            }
            Zone.LETTER, Zone.SPACE -> {
                val slack = if (zone == Zone.LETTER) releaseSlack else 0
                x >= left - slack && x < right + slack && y >= -slack && y < height + slack
            }
        }
    }
}
