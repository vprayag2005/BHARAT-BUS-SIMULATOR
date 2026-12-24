package com.bharatbussim.game.scenery

import com.bharatbussim.game.model.HeadlightBeamMode
import com.bharatbussim.game.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachLightsTest {
    @Test fun mistStaysOnTheClimbAndThickensWithElevation() {
        for (second in 0..300 step 5) {
            fun density(x: Float, y: Float, z: Float) =
                CoachLights.density(Vec3(x, y, z), second.toFloat())
            assertEquals(0f, density(0f, 0f, 0f), 0f)
            assertEquals(0f, density(11800f, 20f, -8500f), 0f)
            assertEquals(0f, density(16000f, 400f, 0f), 0f)
            val falls = density(14920f, 130f, -10406f)
            val town = density(25800f, 385f, -10622f)
            assertTrue(falls in 0.49f..0.71f)
            assertTrue(town in .799f..1f && town > falls)
        }
    }

    @Test fun switchingOffClearsTheBeamAfterBothModes() {
        val lamps = CoachLights()
        val pos = Vec3(0f, 0f, 0f)
        for ((mode, setting) in listOf(
            HeadlightBeamMode.Low to 1f, HeadlightBeamMode.High to 2f, HeadlightBeamMode.Off to 0f
        )) {
            lamps.update(pos, 0f, mode)
            assertEquals(setting, lamps.setting, 0f)
        }
    }
}
