package com.offlinetranslator.app

import com.offlinetranslator.app.core.SpeechHold
import org.junit.Assert.assertEquals
import org.junit.Test

class TurnSplitTest {
    @Test
    fun shortPausesStayOneTurn() {
        assertEquals(listOf(listOf(0, 1, 2)), SpeechHold.splitTurns(listOf(0f, 1.1f, 1.4f), 2.0f))
    }

    @Test
    fun longPauseStartsNewTurn() {
        assertEquals(
            listOf(listOf(0, 1), listOf(2), listOf(3, 4)),
            SpeechHold.splitTurns(listOf(0f, 1.0f, 2.5f, 3.0f, 0.2f), 2.0f),
        )
    }

    @Test
    fun emptyInput() {
        assertEquals(emptyList<List<Int>>(), SpeechHold.splitTurns(emptyList(), 2.0f))
    }
}
