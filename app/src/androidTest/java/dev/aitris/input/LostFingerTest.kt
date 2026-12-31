package dev.aitris.input

import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import dev.aitris.engine.Input
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fingers that [gameGestures] loses without a lift: the system takes one back because it was a palm, one
 * is missing from an event, or the pointer input starts anew. None of them may turn or drop the piece, and
 * a slow drop has to end (APP.md section 8).
 *
 * The test sends its own [MotionEvent]s to the view, because the injection of Compose can make neither of
 * the first two. The area is at the top left of the view, with cells of 50 px at density 1.
 */
@RunWith(AndroidJUnit4::class)
class LostFingerTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View
    private val recorded = mutableListOf<Input>()
    private var changedConfiguration by mutableStateOf(false)

    /** Where the fingers are that the view knows of, by their number, in the order of the event. */
    private val fingers = sortedMapOf<Int, Offset>()
    private var downMs = 0L
    private var nowMs = 0L

    @Before
    fun setArea() {
        composeRule.setContent {
            view = LocalView.current
            val usual = LocalViewConfiguration.current
            val changed = object : ViewConfiguration by usual {
                override val touchSlop = usual.touchSlop + 1f
            }
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalViewConfiguration provides if (changedConfiguration) changed else usual,
            ) {
                Box(Modifier.size(600.dp, 600.dp).gameGestures({ CELL }, { _, input -> recorded += input }))
            }
        }
        composeRule.waitForIdle()
        nowMs = SystemClock.uptimeMillis()
    }

    /** Without the flag the same events turn the piece, so the events do reach the gestures. */
    @Test
    fun aShortTouchNextToAnotherFingerIsATap() {
        restAndTouch()
        up(1)
        assertEquals(listOf(Input.RotateCw), recorded)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun aShortTouchThatTheSystemTakesBackIsNoTap() {
        restAndTouch()
        up(1, flags = MotionEvent.FLAG_CANCELED)
        assertEquals(emptyList<Input>(), recorded)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun aFlickThatTheSystemTakesBackOnlyEndsItsSlowDrop() {
        restAndTouch()
        pullDown(1)
        assertEquals(listOf(Input.SoftDropPressed), recorded)
        up(1, flags = MotionEvent.FLAG_CANCELED)
        assertEquals(SLOW_DROP, recorded)
    }

    @Test
    fun theSameFlickWithALiftHardDrops() {
        restAndTouch()
        pullDown(1)
        up(1)
        assertEquals(SLOW_DROP + Input.HardDrop, recorded)
    }

    /** The palm came first and the thumb is still down: its swipe goes on, and the palm has not cost it anything. */
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
    @Test
    fun theOtherFingerGoesOnWhenTheSystemTakesOneBack() {
        restAndTouch()
        move(1, Offset(-30f, 0f))
        up(0, flags = MotionEvent.FLAG_CANCELED)
        assertEquals(LEFT, recorded)
        move(1, Offset(-40f, 0f))
        up(1)
        assertEquals(LEFT + LEFT, recorded)
    }

    /** The last finger is taken back with a cancel instead of a lift. */
    @Test
    fun aCancelOfTheLastFingerEndsItsSlowDropWithoutAHardDrop() {
        down(0, LEFT_THUMB)
        pullDown(0)
        send(MotionEvent.ACTION_CANCEL)
        assertEquals(SLOW_DROP, recorded)
    }

    @Test
    fun aFingerThatIsMissingFromAnEventEndsItsSlowDropAndDoesNothingElse() {
        down(0, LEFT_THUMB)
        pullDown(0)
        down(1, RIGHT_THUMB)
        fingers.remove(0)
        send(MotionEvent.ACTION_MOVE)
        assertEquals(SLOW_DROP, recorded)

        move(1, Offset(-30f, 0f))
        up(1)
        assertEquals(SLOW_DROP + LEFT, recorded)
    }

    @Test
    fun aShortTouchThatIsMissingFromAnEventIsNoTap() {
        restAndTouch()
        fingers.remove(1)
        send(MotionEvent.ACTION_MOVE)
        up(0)
        assertEquals(emptyList<Input>(), recorded)
    }

    /** Compose then stops the pointer input without a cancel of the finger. */
    @Test
    fun aChangeOfTheViewConfigurationReleasesTheSlowDropOnce() {
        down(0, LEFT_THUMB)
        pullDown(0)
        assertEquals(listOf(Input.SoftDropPressed), recorded)
        composeRule.runOnIdle { changedConfiguration = true }
        composeRule.waitForIdle()
        assertEquals(SLOW_DROP, recorded)

        move(0, Offset(0f, 60f))
        up(0)
        assertEquals("the finger is over until its lift", SLOW_DROP, recorded)

        down(0, LEFT_THUMB)
        move(0, Offset(30f, 0f))
        up(0)
        assertEquals(SLOW_DROP + RIGHT, recorded)
    }

    /** Finger 0 rests for a while, then finger 1 goes down. */
    private fun restAndTouch() {
        down(0, LEFT_THUMB)
        nowMs += 400
        down(1, RIGHT_THUMB)
    }

    private fun down(finger: Int, at: Offset) {
        if (fingers.isEmpty()) downMs = nowMs + STEP_MS
        fingers[finger] = at
        send(if (fingers.size == 1) MotionEvent.ACTION_DOWN else pointerAction(MotionEvent.ACTION_POINTER_DOWN, finger))
    }

    private fun move(finger: Int, by: Offset) {
        fingers[finger] = fingers.getValue(finger) + by
        send(MotionEvent.ACTION_MOVE)
    }

    private fun pullDown(finger: Int) = repeat(3) { move(finger, Offset(0f, 30f)) }

    private fun up(finger: Int, flags: Int = 0) {
        send(if (fingers.size == 1) MotionEvent.ACTION_UP else pointerAction(MotionEvent.ACTION_POINTER_UP, finger), flags)
        fingers.remove(finger)
    }

    private fun pointerAction(action: Int, finger: Int): Int =
        action or (fingers.keys.indexOf(finger) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun send(action: Int, flags: Int = 0) {
        nowMs += STEP_MS
        val properties = fingers.keys.map { finger ->
            MotionEvent.PointerProperties().apply {
                id = finger
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val places = fingers.values.map { place ->
            MotionEvent.PointerCoords().apply {
                x = place.x
                y = place.y
                pressure = 1f
                size = 1f
            }
        }
        composeRule.runOnUiThread {
            val event = MotionEvent.obtain(
                downMs, nowMs, action, fingers.size, properties.toTypedArray(), places.toTypedArray(),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, flags,
            )
            assertEquals("the event carries the flags", flags, event.flags and flags)
            val isTaken = view.dispatchTouchEvent(event)
            // Compose passes a cancel on too, but answers false to it.
            assertTrue("the view takes the event", isTaken || action == MotionEvent.ACTION_CANCEL)
            event.recycle()
        }
        composeRule.waitForIdle()
    }

    private companion object {
        const val CELL = 50f
        const val STEP_MS = 16L
        val LEFT_THUMB = Offset(150f, 300f)
        val RIGHT_THUMB = Offset(450f, 300f)
        val LEFT = listOf(Input.MoveLeftPressed, Input.MoveLeftReleased)
        val RIGHT = listOf(Input.MoveRightPressed, Input.MoveRightReleased)
        val SLOW_DROP = listOf(Input.SoftDropPressed, Input.SoftDropReleased)
    }
}
