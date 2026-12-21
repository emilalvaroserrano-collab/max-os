package com.maxos.app.overlay

import com.maxos.app.core.AgentPhase
import com.maxos.app.core.AgentState

/** What the orb shows. Each mood is backed by runtime state, never simulated. */
enum class OrbMood { IDLE, LISTENING, THINKING, SPEAKING, EXECUTING, PAUSED, ERROR, DISCONNECTED }

fun orbMood(s: AgentState): OrbMood = when (s.phase) {
    AgentPhase.Error -> OrbMood.ERROR

    AgentPhase.Idle, AgentPhase.Ending -> OrbMood.IDLE

    AgentPhase.Connecting, AgentPhase.Reconnecting -> OrbMood.DISCONNECTED

    else -> when {
        s.takenOver || s.muted -> OrbMood.PAUSED
        s.acting || s.workingIn != null -> OrbMood.EXECUTING
        s.phase == AgentPhase.Thinking -> OrbMood.THINKING
        s.phase == AgentPhase.Speaking -> OrbMood.SPEAKING
        else -> OrbMood.LISTENING
    }
}
