package com.maxos.app.overlay

import com.maxos.app.core.AgentPhase
import com.maxos.app.core.AgentState
import org.junit.Assert.assertEquals
import org.junit.Test

class OrbMoodTest {
    private fun mood(phase: AgentPhase, change: AgentState.() -> AgentState = { this }) = orbMood(AgentState(phase).change())

    @Test fun eachPhaseHasOneHonestMood() {
        assertEquals(OrbMood.IDLE, mood(AgentPhase.Idle))
        assertEquals(OrbMood.IDLE, mood(AgentPhase.Ending))
        assertEquals(OrbMood.DISCONNECTED, mood(AgentPhase.Connecting))
        assertEquals(OrbMood.DISCONNECTED, mood(AgentPhase.Reconnecting))
        assertEquals(OrbMood.LISTENING, mood(AgentPhase.Listening))
        assertEquals(OrbMood.THINKING, mood(AgentPhase.Thinking))
        assertEquals(OrbMood.SPEAKING, mood(AgentPhase.Speaking))
        assertEquals(OrbMood.ERROR, mood(AgentPhase.Error))
    }

    @Test fun actingAndPausingOverrideTheTalkPhase() {
        assertEquals(OrbMood.EXECUTING, mood(AgentPhase.Listening) { copy(acting = true) })
        assertEquals(OrbMood.EXECUTING, mood(AgentPhase.Speaking) { copy(workingIn = "Chrome") })
        assertEquals(OrbMood.PAUSED, mood(AgentPhase.Listening) { copy(takenOver = true, acting = true) })
        assertEquals(OrbMood.PAUSED, mood(AgentPhase.Listening) { copy(muted = true) })
        assertEquals("a finished session never looks busy", OrbMood.IDLE, mood(AgentPhase.Idle) { copy(acting = true, muted = true) })
    }
}
