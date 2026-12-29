package com.sisland.app

import com.sisland.app.geometry.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class CutoutGeometryTest {
    private val screen = Screen(1080,2340,420,0,0)
    private val hole = Box(870,9,931,70)
    @Test fun asymmetricHoleAndHalfPixel() {
        val h = CutoutGeometry.detect(screen,listOf(hole,Box(0,1500,35,1620)),75)!!
        assertEquals(900.5f,h.centerX,0f)
        assertEquals(9,h.top)
        val b = PillBoundsCalculator.calculate(Measurement(screen,h), Calibration())!!.box
        assertTrue(abs(h.centerX - b.centerX) <= .5f)
        assertTrue(b.left <= h.left && b.right >= h.right && b.top <= h.top && b.bottom >= h.bottom)
    }
    @Test fun ambiguousAndInvalidFailClosed() {
        for (boxes in listOf(emptyList(),listOf(hole,Box(100,0,160,60)),listOf(Box(50,0,50,30)),listOf(Box(-5,0,5,7))))
            assertNull(CutoutGeometry.detect(screen,boxes,75))
        assertNull(CutoutGeometry.detect(screen.copy(width = 2340,height = 1080),listOf(hole),75))
        assertNull(PillBoundsCalculator.calculate(Measurement(screen,null), Calibration()))
    }
    @Test fun correctionBoundsAndProfiles() {
        val c = Calibration(80,-90,400,0,150).safe()
        assertEquals(Calibration(20,-20,180,50,100),c)
        val m = Measurement(screen, hole)
        val box = PillBoundsCalculator.calculate(m, Calibration(-20,20))!!.box
        assertEquals(hole.centerX-20, box.centerX, .5f)
        assertEquals(hole.centerY+20, box.centerY, .5f)
        assertNotEquals(screen.profile,screen.copy(density=480).profile)
        assertNotEquals(screen.profile,screen.copy(width=1440).profile)
    }
    @Test fun edgeHolesStayInsideWindow() {
        for (x in listOf(0,1,530,1000,1020)) for (dx in -20..20) for (dy in listOf(-20,0,20)) {
            val h = Box(x,0,x+60,60)
            val pill = PillBoundsCalculator.calculate(Measurement(screen,h),Calibration(dx,dy,180,50,100))!!
            val r = pill.box
            assertTrue(r.left >= 0 && r.right <= screen.width && r.top >= 0 && r.bottom <= screen.height)
            assertTrue(h.centerX in r.left.toFloat()..r.right.toFloat() && h.centerY in r.top.toFloat()..r.bottom.toFloat())
            assertTrue(pill.radius <= minOf(r.width,r.height)/2f)
        }
    }
}
