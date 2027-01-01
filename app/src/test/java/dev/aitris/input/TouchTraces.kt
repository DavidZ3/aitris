package dev.aitris.input

import kotlin.math.PI
import kotlin.random.Random

/** One report of a touch screen: where a finger is, in pixels with y growing downward, and when. */
internal data class TouchPoint(val x: Float, val y: Float, val timeMs: Long)

/**
 * The finger movements of the tests: minimum-jerk swipes (how a thumb accelerates and brakes), a point
 * every [SAMPLE_MS] with up to 2 px of jitter, at density [DENSITY]. The first point of a trace is the
 * down, the last one the lift. Nothing here reads a clock, and all chance comes from the caller, so a
 * trace is the same on every run.
 *
 * A heading is in degrees as the screen has it: 0 is right, 90 down, -90 up, 180 left.
 */
internal object TouchTraces {
    const val DENSITY = 3f
    const val SAMPLE_MS = 8
    private val JITTER_PX = floatArrayOf(0f, 1f, -1f, 2f, -2f, 1f, 0f, -1f)

    /** How far along a minimum-jerk movement is at the share [s] of its time. */
    fun minJerk(s: Float): Float = s * s * s * (10f - 15f * s + 6f * s * s)

    /** A finger that goes down at ([x], [y]) and then does what [build] says. */
    fun path(x: Float, y: Float, jitter: Boolean = true, build: Path.() -> Unit): List<TouchPoint> =
        Path(x, y, jitter).apply(build).points

    /**
     * A swipe of path length [dp] whose heading turns evenly from [fromDeg] to [toDeg] above or, with [up]
     * false, below the horizontal, to the right ([side] 1) or the left (-1). 90 degrees is straight up or down.
     */
    fun arc(
        dp: Float,
        ms: Int,
        fromDeg: Float,
        toDeg: Float,
        side: Float,
        up: Boolean,
        x: Float,
        y: Float,
        jitter: Boolean = true,
    ): List<TouchPoint> {
        fun heading(deg: Float): Float {
            val vertical = if (up) -deg else deg
            return if (side > 0f) vertical else 180f - vertical
        }
        return path(x, y, jitter) { swipe(dp, ms, heading(fromDeg), heading(toDeg)) }
    }

    /**
     * A slide to [side] (1 right, -1 left) by [dx] pixels that turns down into a swipe of [dy]: two
     * minimum-jerk movements, the second starting [overlapMs] before the first ends (a rounded corner), or,
     * when negative, after a rest there, which reports nothing if [silent]. The swipe down slants by [drift]
     * pixels, and the slide drifts up by [rise].
     */
    data class SlideThenFlick(
        val side: Float,
        val dx: Float,
        val drift: Float,
        val dy: Float,
        val rise: Float,
        val slideMs: Int,
        val flickMs: Int,
        val overlapMs: Int,
        val silent: Boolean,
    ) {
        /** A point every [sampleMs], the first one after the down at [phase] + 1. */
        fun points(x: Float, y: Float, sampleMs: Int, phase: Int): List<TouchPoint> {
            val end = slideMs - overlapMs + flickMs
            val points = mutableListOf(TouchPoint(x, y, 0))
            var t = phase + 1
            while (t <= end) {
                val resting = t > slideMs && t <= slideMs - overlapMs
                if (!(resting && silent)) {
                    val jitter = JITTER_PX[points.size % JITTER_PX.size]
                    val along = clampedMinJerk(t.toFloat() / slideMs)
                    val down = clampedMinJerk((t - slideMs + overlapMs).toFloat() / flickMs)
                    val atX = x + side * (dx * along + drift * down) + jitter
                    val atY = y - rise * along + dy * down - jitter
                    points += TouchPoint(atX, atY, t.toLong())
                }
                t += sampleMs
            }
            points += TouchPoint(x + side * (dx + drift), y - rise + dy, (end + 1).toLong())
            return points
        }
    }

    /**
     * A drag by [out] pixels to [side] that drifts down by [drift], dips by [dip] where it turns and comes
     * back by [back], climbing [climb] of the dip again. The three minimum-jerk movements start at 0,
     * [dipStart] and [backStart]. During the dip the finger goes [sideDuringDip] further.
     */
    data class DipAtTurn(
        val side: Float,
        val out: Float,
        val drift: Float,
        val dip: Float,
        val back: Float,
        val sideDuringDip: Float,
        val climb: Float,
        val outMs: Int,
        val dipMs: Int,
        val backMs: Int,
        val dipStart: Int,
        val backStart: Int,
    ) {
        /** A point every [sampleMs], the first one after the down at [phase] + 1. */
        fun points(x: Float, y: Float, sampleMs: Int, phase: Int): List<TouchPoint> {
            val end = backStart + backMs
            val points = mutableListOf(TouchPoint(x, y, 0))
            var t = phase + 1
            while (t <= end) {
                val a = clampedMinJerk(t.toFloat() / outMs)
                val b = clampedMinJerk((t - dipStart).toFloat() / dipMs)
                val c = clampedMinJerk((t - backStart).toFloat() / backMs)
                val jitter = JITTER_PX[points.size % JITTER_PX.size]
                val atX = x + side * (out * a + sideDuringDip * b - back * c) + jitter
                val atY = y + drift * a + dip * b - climb * c - jitter
                points += TouchPoint(atX, atY, t.toLong())
                t += sampleMs
            }
            val lastX = x + side * (out + sideDuringDip - back)
            points += TouchPoint(lastX, y + drift + dip - climb, (end + 1).toLong())
            return points
        }
    }

    /** [minJerk] of a movement that has not started before 0 and is over after 1. */
    private fun clampedMinJerk(s: Float): Float = minJerk(s.coerceIn(0f, 1f))

    /**
     * Points that drift in a straight line at uneven times: any touch at all, not a movement anyone means.
     * It starts somewhere on an area of [width] pixels at height [y].
     */
    fun drift(random: Random, startMs: Long, width: Float, y: Float): List<TouchPoint> {
        var point = TouchPoint(random.nextFloat() * width, y, startMs)
        val dx = random.nextFloat() * 24f - 12f
        val dy = random.nextFloat() * 30f - 10f
        return List(random.nextInt(2, 25)) {
            point.also { point = TouchPoint(it.x + dx, it.y + dy, it.timeMs + random.nextLong(4, 20)) }
        }
    }

    /** A finger under way. Each call goes on from where the one before it ended. */
    class Path(x: Float, y: Float, private val jitter: Boolean) {
        val points = mutableListOf(TouchPoint(x, y, 0))
        private var x = x
        private var y = y
        private var timeMs = 0L

        /**
         * A minimum-jerk swipe of [dp] whose heading turns evenly from [deg] to [toDeg]. With [cutAt] below 1
         * the finger is at the end of the swipe after that share of the planned movement, still moving.
         */
        fun swipe(dp: Float, ms: Int, deg: Float = 90f, toDeg: Float = deg, cutAt: Float = 1f) {
            var done = 0f
            var atX = x
            var atY = y
            var elapsed = 0
            while (elapsed < ms) {
                elapsed = minOf(elapsed + SAMPLE_MS, ms)
                val progress = minJerk(elapsed.toFloat() / ms * cutAt) / minJerk(cutAt)
                val heading = (deg + (toDeg - deg) * (done + progress) / 2f) * PI / 180
                val step = (progress - done) * dp * DENSITY
                atX += step * StrictMath.cos(heading).toFloat()
                atY += step * StrictMath.sin(heading).toFloat()
                done = progress
                report(atX, atY, timeMs + elapsed)
            }
            end(atX, atY, ms)
        }

        /** The finger stays down where it is, still reporting jittery points. */
        fun hold(ms: Int) = follow(ms) { 0f to 0f }

        /** The finger rests and the screen reports nothing. */
        fun silentRest(ms: Int) {
            timeMs += ms
        }

        /**
         * Goes to where [offset] says: it gives the pixels from the start of this part at a time in it. No
         * point is reported at the times [silent] names.
         */
        fun follow(ms: Int, silent: (Int) -> Boolean = { false }, offset: (Int) -> Pair<Float, Float>) {
            var elapsed = 0
            while (elapsed < ms) {
                elapsed = minOf(elapsed + SAMPLE_MS, ms)
                if (elapsed < ms && silent(elapsed)) continue
                val (dx, dy) = offset(elapsed)
                report(x + dx, y + dy, timeMs + elapsed)
            }
            val (dx, dy) = offset(ms)
            end(x + dx, y + dy, ms)
        }

        private fun report(atX: Float, atY: Float, atMs: Long) {
            val off = if (jitter) JITTER_PX[points.size % JITTER_PX.size] else 0f
            points += TouchPoint(atX + off, atY - off, atMs)
        }

        private fun end(atX: Float, atY: Float, ms: Int) {
            x = atX
            y = atY
            timeMs += ms
        }
    }
}
