// SPDX-License-Identifier: GPL-3.0-only
// Persian Dictation: the letter keys of a HeliBoard keyboard, as the internal swipe engine sees them.
package helium314.keyboard.latin.gesture

import helium314.keyboard.keyboard.Keyboard

object SwipeKeys {
    /** Letter keys only (no space, shift, half-space or symbols), with lower-case codes, in keyboard coordinates
     *  (the same ones the gesture's pointers use). */
    fun of(keyboard: Keyboard): List<SwipeKey> = keyboard.sortedKeys.mapNotNull { key ->
        val code = key.code
        if (code <= 0 || !Character.isLetter(code) || key.width <= 0 || key.height <= 0) return@mapNotNull null
        SwipeKey(Character.toLowerCase(code), key.x + key.width / 2f, key.y + key.height / 2f,
            key.width.toFloat(), key.height.toFloat())
    }

    /** Identifies a key geometry, so a layout index can be reused while the keyboard doesn't change. */
    fun signature(keys: List<SwipeKey>): Long {
        var h = 1125899906842597L
        for (k in keys) {
            h = 31 * h + k.code
            h = 31 * h + k.centerX.toInt()
            h = 31 * h + k.centerY.toInt()
            h = 31 * h + k.width.toInt()
        }
        return h
    }
}
