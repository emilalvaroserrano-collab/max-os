package com.maxos.app.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class OrbPlacementTest {
    private val portrait = OrbArea(width = 1000, height = 2000, size = 100, margin = 10, bottomInset = 100)

    @Test fun releasingSnapsToTheNearerSide() {
        assertEquals(false, portrait.snap(x = 300, y = 500).right)
        assertEquals(true, portrait.snap(x = 600, y = 500).right)
        assertEquals(10 to 500, portrait.resolve(portrait.snap(x = 300, y = 500)))
        assertEquals(890 to 500, portrait.resolve(portrait.snap(x = 600, y = 500)))
    }

    @Test fun rotationKeepsTheSideAndRelativeHeight() {
        val spot = portrait.snap(x = 880, y = 900)
        val landscape = OrbArea(width = 2000, height = 1000, size = 100, margin = 10, bottomInset = 100)
        assertEquals(1890 to 450, landscape.resolve(spot))
    }

    @Test fun neverLandsOffScreenOrOverTheBottomInset() {
        assertEquals(890 to 0, portrait.resolve(OrbSpot(right = true, height = -3f)))
        assertEquals(890 to 1800, portrait.resolve(OrbSpot(right = true, height = 9f)))
        val tiny = OrbArea(width = 50, height = 50, size = 100, margin = 10, bottomInset = 100)
        assertEquals(0 to 0, tiny.resolve(OrbSpot(right = true, height = 0.5f)))
    }
}
