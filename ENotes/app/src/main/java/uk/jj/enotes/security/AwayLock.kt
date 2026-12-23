// SPDX-License-Identifier: GPL-3.0-only
// ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.enotes.security

/**
 * Decides when leaving ENotes locks it. Picking a file, sharing or printing takes the user out of the app for a moment,
 * so [hold] excuses one trip. It only counts if the trip starts straight away, and only for a few minutes: a picker that
 * never opened, or a share that turned into half an hour elsewhere, does not leave the notebook open.
 */
class AwayLock(
    private val now: () -> Long,
    private val autoLockMs: () -> Long,
    private val later: (Long, () -> Unit) -> Unit,
    private val lock: () -> Unit,
) {
    @Volatile private var heldAt = -1L
    private var leftAt = -1L
    private var excused = false
    private var trip = 0

    val holding get() = heldAt >= 0

    fun hold() { heldAt = now() }
    fun release() { heldAt = -1 }

    fun left() {
        leftAt = now()
        excused = heldAt >= 0 && leftAt - heldAt <= HOLD_STARTS
        heldAt = -1
        val me = ++trip
        if (limit() == 0L) lock()
        else if (excused) later(limit()) { if (trip == me) lock() }
    }

    fun back() {
        trip++
        val gone = now() - leftAt
        if (leftAt >= 0 && gone >= limit()) lock()
        leftAt = -1; excused = false; heldAt = -1
    }

    private fun limit() = if (excused) maxOf(HOLD_LASTS, autoLockMs()) else autoLockMs()

    companion object {
        const val HOLD_STARTS = 15_000L
        const val HOLD_LASTS = 10 * 60_000L
    }
}
