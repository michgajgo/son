package com.sisland.app

import com.sisland.app.activity.*
import com.sisland.app.geometry.*
import com.sisland.app.state.*
import com.sisland.app.state.IslandEvent.*
import org.junit.Assert.*
import org.junit.Test

class IslandReducerTest {
    private val access = Access(Permissions(true,true),true,true)
    private val portrait = Measurement(Screen(1080,2340,420,0,0), Box(510,0,570,60))
    private var state = IslandState(options=Options(transparent=false))
    private fun send(e: IslandEvent) { state = IslandReducer.apply(state,e) }
    private fun runSession() {
        send(access); send(Enable); send(Ready(state.session)); send(Measured(state.session,0,portrait,false))
        assertTrue(state.visible)
    }
    @Test fun offCannotBeReversedByDelayedCallbacks() {
        send(access); send(Enable)
        val old = state.session
        send(Stop()); send(Ready(old)); send(Measured(old,0,portrait,false))
        assertEquals(Phase.OFF,state.phase)
        send(Enable); send(Ready(old))
        assertEquals(Phase.STARTING,state.phase)
    }
    @Test fun bothPermissionsRequiredAndNoAutoResume() {
        for (p in listOf(Permissions(false,true), Permissions(true,false))) {
            runSession(); send(Access(p,true,true))
            assertEquals(Reason.PERMISSION,state.reason)
            send(Enable); assertFalse(state.active)
            send(access); assertFalse(state.active)
        }
    }
    @Test fun unsupportedAndDisconnected() {
        state = IslandState(phase=Phase.UNSUPPORTED)
        send(access); send(Enable); assertEquals(Phase.UNSUPPORTED,state.phase)
        state = IslandState(options=Options(transparent=false)); runSession(); send(access.copy(listener=false))
        assertEquals(Reason.DISCONNECTED,state.reason); assertFalse(state.active)
    }
    @Test fun staleMeasurementsCannotOverrideRotation() {
        runSession()
        val id = state.session
        send(Measuring(id)); send(Measuring(id))
        send(Measured(id,2,Measurement(Screen(2340,1080,420,1,0),null),false))
        send(Measured(id,1,portrait,false))
        assertEquals(Reason.LANDSCAPE,state.reason)
        send(Measuring(id)); send(Measured(id,3,portrait,true)); assertEquals(Reason.LOCKED,state.reason)
        send(Measuring(id)); send(Measured(id,4,portrait,false)); assertTrue(state.visible)
    }
    @Test fun countTransitionsAndExpandedDeletion() {
        runSession()
        fun applyQueue(queue: ActivityQueue, mode: Mode) {
            send(Activities(state.session,queue)); assertEquals(mode,state.queue.mode)
        }
        assertEquals(Mode.Idle,state.queue.mode)
        applyQueue(state.queue.put(LiveItem("A", Kind.MEDIA,1)),Mode.Single)
        applyQueue(state.queue.put(LiveItem("B", Kind.TIMER,2)),Mode.DualRich)
        applyQueue(state.queue.put(LiveItem("C", Kind.CALL,3)),Mode.Triple)
        applyQueue(state.queue.expand("B"),Mode.Expanded)
        applyQueue(state.queue.remove("B"),Mode.DualRich)
        send(Stop()); assertEquals(Mode.Idle,state.queue.mode); assertFalse(state.visible)
    }
}
