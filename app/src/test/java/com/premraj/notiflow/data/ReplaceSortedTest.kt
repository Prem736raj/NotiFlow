package com.premraj.notiflow.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplaceSortedTest {
    private data class Entry(val id: Int, val pinned: Boolean, val time: Long)
    private val order = compareByDescending<Entry> { it.pinned }.thenByDescending { it.time }

    @Test
    fun replacementMaintainsOrderingAndMovesAfterEqualEntries() {
        val entries = listOf(Entry(1, true, 1), Entry(2, false, 9), Entry(3, false, 9), Entry(4, false, 2))
        val updated = Entry(4, false, 9)
        assertEquals(listOf(entries[0], entries[1], entries[2], updated),
            replaceSorted(entries, updated, { it.id == updated.id }, order))
        val pinned = Entry(2, true, 10)
        assertEquals(listOf(pinned, entries[0], entries[2], entries[3]),
            replaceSorted(entries, pinned, { it.id == pinned.id }, order))
        val oldest = Entry(5, false, 0)
        assertEquals(entries + oldest, replaceSorted(entries, oldest, { it.id == oldest.id }, order))
    }
}
