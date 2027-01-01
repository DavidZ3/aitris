package dev.aitris.game

import kotlin.test.Test
import kotlin.test.assertEquals

/** How the design of the side layout lies on a screen (APP.md section 6). */
class SideFitTest {

    private fun assertFit(scale: Float, rows: Int, headerBottom: Float, fit: SideFit) {
        assertEquals(rows, fit.rows, "$fit")
        assertEquals(scale, fit.scale, 0.001f, "$fit")
        assertEquals(headerBottom, fit.headerBottom, 0.05f, "$fit")
    }

    @Test
    fun theOwnersPhoneShowsTwentyTwoRowsAtFullSize() {
        // 384 x 832 dp with a cutout of 47 dp: the header ends 104 dp from the top of the screen.
        assertFit(1f, 22, 57f, sideFit(width = 384f, height = 785f, topInset = 47f))
    }

    @Test
    fun theTwoRowsAboveAreLeftOutWhenTheyDoNotFitAtFullWidth() {
        assertFit(1f, 22, 104f, sideFit(width = 384f, height = 776f, topInset = 0f))
        assertFit(1f, 20, 104f, sideFit(width = 384f, height = 775f, topInset = 0f))
    }

    @Test
    fun aNarrowScreenScalesByItsWidth() {
        assertFit(320f / 384f, 20, 86.67f, sideFit(width = 320f, height = 640f, topInset = 0f))
    }

    @Test
    fun aDeepCutoutPushesTheEndOfTheHeaderDown() {
        // The header needs 56 dp of the design under the cutout, which ends it below 104.
        assertFit(1f, 22, 56f, sideFit(width = 384f, height = 780f, topInset = 60f))
    }

    @Test
    fun aShortScreenScalesByItsHeightSoThatTheVisibleRowsFit() {
        val fit = sideFit(width = 384f, height = 500f, topInset = 0f)

        assertFit(500f / 716f, 20, 104f * 500f / 716f, fit)
    }

    @Test
    fun aShortScreenUnderACutoutKeepsTheRowsBetweenTheInsets() {
        val fit = sideFit(width = 384f, height = 500f, topInset = 60f)

        assertFit(500f / 668f, 20, 56f * 500f / 668f, fit)
    }
}
