package com.sisland.app

import com.sisland.app.state.OverlaySession
import org.junit.Assert.*
import org.junit.Test

class OverlaySessionTest {
    @Test fun repeatedShutdownIsIdempotentAndWindowRemovedFirst() {
        var windows = 0
        var callbacks = 0
        repeat(100) {
            val session = OverlaySession(it.toLong()) { windows-- }
            windows++
            repeat(4) {
                callbacks++
                session.onClose { if (windows == 0) callbacks-- }
            }
            session.close(); session.close()
            assertEquals(0,windows); assertEquals(0,callbacks)
        }
    }
    @Test fun failedAttachOrRemovalStillReleasesEveryObserver() {
        val life = OverlaySession(1) { error("no attached window") }
        var callbacks = 2
        life.onClose { callbacks-- }
        life.onClose { error("already unregistered") }
        life.close()
        life.onClose { callbacks-- }
        assertTrue(life.closed); assertEquals(0,callbacks)
    }
}
