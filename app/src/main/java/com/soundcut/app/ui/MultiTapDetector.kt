package com.soundcut.app.ui

/**
 * Hidden multi-tap gesture detector:
 * triggers and resets once [requiredTaps] taps occur within [windowMs];
 * resets the counter if the elapsed interval exceeds [windowMs].
 */
class MultiTapDetector(
    private val requiredTaps: Int = 3,
    private val windowMs: Long = 1_200L,
) {
    private var firstTapMs = 0L
    private var count = 0

    fun onTap(nowMs: Long): Boolean {
        if (count == 0 || nowMs - firstTapMs > windowMs) {
            firstTapMs = nowMs
            count = 0
        }
        count++
        if (count >= requiredTaps) {
            count = 0
            return true
        }
        return false
    }
}
