package dev.aitris.input

import dev.aitris.MainDispatcherRule
import dev.aitris.engine.Board
import dev.aitris.engine.Game
import dev.aitris.engine.GameConfig
import dev.aitris.engine.GameSnapshot
import dev.aitris.engine.Input
import dev.aitris.engine.SavedGame
import dev.aitris.engine.dropDistance
import dev.aitris.game.GameViewModel
import java.io.File
import java.util.Locale
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * What every rule for touches does to the gestures, all in one table (APP.md section 8, ADRs 0006, 0022
 * and 0023). Simulated finger movements ([TouchTraces]) go through [FingerGestures], [GestureController]
 * and, where a game is needed, [GameViewModel]. The table is written to [REPORT]. It is the same on every
 * run, so a change of a threshold shows as a difference between two of these files.
 *
 * The test fails only when a mistake that costs the player something leaves its limit. A limit is a
 * fence against accidents, not a target: whoever changes a rule on purpose may have to move one.
 */
class TouchSimulationTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    @Test
    fun writesTheTableAndKeepsTheCostlyMistakesRare() {
        val report = StringBuilder(INTRODUCTION)
        val broken = mutableListOf<String>()
        val sections = sections()
        // Every row has its own movements from its own seed, so the order in which they are played is free.
        val rows = sections.flatMap { section ->
            section.movements.flatMap { movement -> SwipeSensitivity.entries.map { Row(section, movement, it) } }
        }
        val shares = rows.parallelStream().map { it to it.shares() }.toList().toMap()
        for (section in sections) section.addTo(report, broken, shares)
        File(REPORT).apply { parentFile.mkdirs() }.writeText(report.toString())
        assertTrue(broken.isEmpty(), "Over a limit, see $REPORT:\n" + broken.joinToString("\n"))
    }

    private data class Row(val section: Section, val movement: Movement, val level: SwipeSensitivity)

    /** The share of the samples that each column is true for, in per cent. */
    private fun Row.shares(): DoubleArray {
        val random = Random(movement.name.hashCode().toLong())
        val counts = IntArray(section.columns.size)
        repeat(SAMPLES) {
            val results = movement.play(random, level)
            for (i in counts.indices) if (results[i]) counts[i]++
        }
        return DoubleArray(counts.size) { counts[it] * 100.0 / SAMPLES }
    }

    private fun Section.addTo(report: StringBuilder, broken: MutableList<String>, all: Map<Row, DoubleArray>) {
        report.append("\n## $title\n\n$note\n\n")
        report.append("| Movement | What it should do | Level | ${columns.joinToString(" | ")} | Limit |\n")
        report.append("|---|---|---|${"---|".repeat(columns.size)}---|\n")
        for (movement in movements) {
            for (level in SwipeSensitivity.entries) {
                val shares = all.getValue(Row(this, movement, level))
                val limits = movement.limits.filter { level in it.levels }
                val cells = shares.joinToString(" | ") { percent(it) }
                val name = level.name.lowercase().replaceFirstChar { it.uppercase() }
                report.append("| ${movement.name} | ${movement.should} | $name | $cells | ")
                report.append("${limits.joinToString(", ")} |\n")
                for (limit in limits) {
                    val share = shares[columns.indexOf(limit.column).also { check(it >= 0) { limit.column } }]
                    if (!limit.holds(share)) broken += "${movement.name}, $name: ${percent(share)}, limit: $limit"
                }
            }
        }
    }

    private fun percent(share: Double) = String.format(Locale.ROOT, "%.1f", share)

    private fun sections() = listOf(oneFinger(), aimed(), slideThenFlick(), acrossALock(), thumbs(), atOnce())

    // One finger

    private fun oneFinger() = Section(
        "One finger",
        "One swipe or tap on a piece that is in play. \"Slow drop\" is a slow drop that did not end in a hard drop.",
        listOf(MOVED, TURNED, HELD, SLOW, HARD, NOTHING),
        sideways() + upward() + downward() + taps(),
    )

    private fun sideways() = listOf(
        single(
            "Sideways swipe, 40 to 130 dp, within 20 degrees of level", "move", atMost(HELD, 1.0), atMost(HARD, 1.0),
        ) {
            straight(dp(40f, 130f), ms(90, 260), side() + between(-20f, 20f))
        },
        single(
            "Sideways swipe in a thumb arc, starts up to 45 degrees up", "move", atMost(HELD, 1.0), atMost(HARD, 1.0),
        ) {
            curve(dp(50f, 110f), ms(100, 300), between(0f, 45f), between(-10f, 10f), up = true)
        },
        single(
            "Sideways swipe that starts steeply, 45 to 70 degrees up", "move", atMost(HELD, 3.0), atMost(HARD, 1.0),
        ) {
            curve(dp(50f, 110f), ms(100, 300), between(45f, 70f), between(-10f, 10f), up = true)
        },
        single(
            "Sideways swipe in a thumb arc, starts up to 75 degrees down", "move", atMost(HARD, 1.0), atMost(HELD, 1.0),
        ) {
            curve(dp(50f, 110f), ms(100, 300), between(0f, 75f), between(-10f, 10f), up = false)
        },
        single("Sideways swipe whose end curves down to 30 to 60 degrees", "move", atMost(HARD, 2.0)) {
            curve(dp(50f, 110f), ms(100, 300), 0f, between(30f, 60f), up = false)
        },
        single("Sideways swipe whose end curves down to 60 to 90 degrees", "move", atMost(HARD, 20.0)) {
            curve(dp(50f, 110f), ms(100, 300), 0f, between(60f, 90f), up = false)
        },
        single(
            "Long drag over 2 to 8 cells, the thumb drifting and wobbling", "move", atMost(HELD, 1.0), atMost(HARD, 1.0),
        ) {
            longDrag()
        },
    )

    private fun upward() = listOf(
        single("Upright swipe up, 45 to 90 dp", "hold", atLeast(HELD, 97.0)) {
            straight(dp(45f, 90f), ms(100, 400), UP + between(-10f, 10f))
        },
        single("Short upright swipe up, 30 to 45 dp", "hold", atLeast(HELD, 50.0, NORMAL_AND_HIGH)) {
            straight(dp(30f, 45f), ms(100, 300), UP + between(-10f, 10f))
        },
        single("Swipe up, slanted 22 degrees (standard deviation 7)", "hold", atLeast(HELD, 75.0, NORMAL_AND_LOW)) {
            straight(dp(45f, 90f), ms(100, 400), UP + sign() * (22f + 7f * gaussian()))
        },
        single("Swipe up that starts 40 to 60 degrees above level and ends upright", "hold") {
            curve(dp(50f, 100f), ms(100, 300), between(40f, 60f), 90f, up = true)
        },
        single("Upward twitch of 12 to 28 dp, not meant", "nothing", atMost(HELD, 2.0)) {
            straight(dp(12f, 28f), ms(60, 250), UP + between(-30f, 30f))
        },
    )

    private fun downward() = listOf(
        single("Flick down, 50 to 110 dp", "hard drop", atLeast(HARD, 98.0)) {
            straight(dp(50f, 110f), ms(80, 180), DOWN + between(-10f, 10f))
        },
        single("Short flick down, 30 to 45 dp", "hard drop", atLeast(HARD, 70.0, NORMAL_AND_HIGH)) {
            straight(dp(30f, 45f), ms(80, 150), DOWN + between(-10f, 10f))
        },
        single("Relaxed flick down, 45 to 70 dp in 200 to 300 ms", "hard drop", atLeast(HARD, 75.0, NORMAL_AND_HIGH)) {
            straight(dp(45f, 70f), ms(200, 300), DOWN + between(-10f, 10f))
        },
        single("Flick down, slanted 20 to 30 degrees", "hard drop", atLeast(HARD, 90.0)) {
            straight(dp(50f, 110f), ms(80, 180), DOWN + sign() * between(20f, 30f))
        },
        single("Flick down that lifts while still moving", "hard drop", atLeast(HARD, 95.0)) {
            path { swipe(dp(50f, 90f), ms(120, 220), DOWN + between(-10f, 10f), cutAt = between(0.6f, 0.8f)) }
        },
        single("Flick down after resting 200 to 600 ms", "hard drop", atLeast(HARD, 98.0)) {
            path {
                silentRest(ms(200, 600))
                swipe(dp(45f, 90f), ms(80, 180), DOWN + between(-10f, 10f))
            }
        },
        single("Flick that starts 40 to 50 degrees off upright and straightens", "hard drop, not move") {
            val heading = between(40f, 50f)
            curve(dp(50f, 110f), ms(100, 300), heading, 90f, up = false)
        },
        single("Slow drag down, 50 to 110 dp over 600 to 1200 ms", "slow drop", atMost(HARD, 2.0)) {
            straight(dp(50f, 110f), ms(600, 1200), DOWN + between(-10f, 10f))
        },
        heldAtTheEnd(50),
        heldAtTheEnd(100),
        heldAtTheEnd(150),
        heldAtTheEnd(200, atMost(HARD, 40.0)),
        single("Swipe down, then held 400 to 1000 ms", "slow drop", atMost(HARD, 5.0)) {
            swipeAndHold(ms(400, 1000))
        },
        single("Nudge of 22 to 40 dp in 150 to 350 ms", "slow drop", atMost(HARD, 55.0)) {
            straight(dp(22f, 40f), ms(150, 350), DOWN + between(-10f, 10f))
        },
        single("Nudge of 25 to 60 dp in 300 to 600 ms", "slow drop", atMost(HARD, 25.0)) {
            straight(dp(25f, 60f), ms(300, 600), DOWN + between(-10f, 10f))
        },
    )

    private fun heldAtTheEnd(ms: Int, vararg limits: Limit) =
        single("Swipe down, held $ms ms at the end, meant as a short slow drop", "slow drop", *limits) {
            swipeAndHold(ms)
        }

    private fun taps() = listOf(
        single("Tap, drifting up to 8 dp", "turn", atLeast(TURNED, 90.0), atMost(MOVED, 1.0)) {
            straight(dp(0f, 8f), ms(50, 150), between(0f, 360f))
        },
        single(
            "Sloppy tap, drifting 10 to 14 dp within 20 degrees of level", "turn, not move",
            atMost(MOVED, 40.0, NORMAL_AND_LOW), atMost(HARD, 0.5), atMost(HELD, 0.5),
        ) {
            straight(dp(10f, 14f), ms(50, 150), side() + between(-20f, 20f))
        },
    )

    // Aimed slides

    private fun aimed() = Section(
        "Slides aimed at a column",
        "The finger means a number of columns and aims at the middle of the stretch that gives it at this level.",
        listOf(RIGHT_COLUMN, WRONG_COLUMN, SLOW, HARD, HELD),
        listOf(
            aimedSlide("Slide 1 to 5 columns, aim off by 5 dp (standard deviation)", atMost(WRONG_COLUMN, 12.0)),
            turnBack("Slide, dip 10 to 20 dp where it turns, come back", 10f, 20f, atLeast(RIGHT_COLUMN, 75.0)),
            turnBack("Slide, dip 20 to 30 dp where it turns, come back", 20f, 30f),
        ),
    )

    private fun aimedSlide(name: String, vararg limits: Limit) = Movement(name, "that column", limits.toList()) { random, level ->
        val hand = Hand(random, level)
        val columns = random.between(1, 6)
        val side = hand.sign()
        val length = hand.cells(columns - 0.5f) / TouchTraces.DENSITY + hand.gaussian() * 5f
        val heading = (if (side > 0f) 0f else 180f) + hand.between(-10f, 10f)
        val inputs = alone(hand.straight(length, hand.ms(100, 400), heading), level)
        aimedResults(inputs, side.toInt() * columns)
    }

    private fun turnBack(name: String, from: Float, until: Float, vararg limits: Limit) =
        Movement(name, "the column it comes back to", limits.toList()) { random, level ->
            val hand = Hand(random, level)
            val ahead = random.between(2, 6)
            val back = random.between(1, 3)
            val side = hand.sign()
            val out = hand.cells(ahead - 0.5f)
            val drift = out * StrictMath.tan(hand.between(0f, 20f) * PI / 180).toFloat()
            val dip = hand.dp(from, until) * TouchTraces.DENSITY
            val sideDuringDip = hand.between(-4f, 4f) * TouchTraces.DENSITY
            val climb = hand.between(0f, 1f) * dip
            val outMs = hand.ms(150, 450)
            val dipMs = hand.ms(80, 200)
            val dipStart = outMs - (hand.between(0f, 0.4f) * dipMs).toInt()
            val backStart = dipStart + dipMs - (hand.between(0f, 0.4f) * dipMs).toInt()
            val turn = TouchTraces.DipAtTurn(
                side, out, drift, dip, (back + 1) * hand.step, sideDuringDip, climb,
                outMs, dipMs, hand.ms(150, 400), dipStart, backStart,
            )
            val trace = turn.points(hand.between(250f, 830f), START_Y, TouchTraces.SAMPLE_MS, phase = 0)
            aimedResults(alone(trace, level), side.toInt() * (ahead - back))
        }

    private fun aimedResults(inputs: List<Input>, meant: Int) = booleanArrayOf(
        column(inputs) == meant,
        column(inputs) != meant,
        Input.SoftDropPressed in inputs && Input.HardDrop !in inputs,
        Input.HardDrop in inputs,
        Input.Hold in inputs,
    )

    // Slide, then drop, in one touch

    private fun slideThenFlick() = Section(
        "Slide, then drop, without lifting",
        "A slide of 1 to 5 columns that turns into a flick down. \"Wrong column\" is a piece lost.",
        listOf(DROPPED_RIGHT, DROPPED_WRONG, NOT_DROPPED, HELD),
        listOf(
            turning("Round corner, flick 50 to 90 dp", Corner(), atLeast(DROPPED_RIGHT, 97.0), atMost(DROPPED_WRONG, 1.0)),
            turning("Short flick, 35 to 50 dp", Corner(dpFrom = 35f, dpUntil = 50f), atLeast(DROPPED_RIGHT, 70.0, NORMAL_AND_HIGH)),
            turning("A rest at the corner", Corner(rest = true), atLeast(DROPPED_RIGHT, 97.0), atMost(DROPPED_WRONG, 1.0)),
            turning("Slide drifting upward up to 40 degrees, then down", Corner(rest = true, rise = 0.8f), atMost(HELD, 1.0)),
            turning("Flick slanted 0 to 15 degrees", Corner(slantUntil = 15f), atMost(DROPPED_WRONG, 5.0)),
            turning("Flick slanted 15 to 30 degrees", Corner(slantFrom = 15f, slantUntil = 30f), atMost(DROPPED_WRONG, 8.0)),
            turning("Very round corner", Corner(roundFrom = 0.5f, roundUntil = 1f), atMost(DROPPED_WRONG, 8.0)),
            turning(
                "Very round corner, slanted 15 to 30 degrees",
                Corner(slantFrom = 15f, slantUntil = 30f, roundFrom = 0.5f, roundUntil = 1f),
                atMost(DROPPED_WRONG, 35.0),
            ),
        ),
    )

    /**
     * How the finger gets from the slide into the flick. [roundFrom] and [roundUntil] are the share of the
     * shorter of the two movements that they overlap by, [rise] how far up the slide drifts, as the tangent
     * of its angle.
     */
    private data class Corner(
        val dpFrom: Float = 50f,
        val dpUntil: Float = 90f,
        val slantFrom: Float = 0f,
        val slantUntil: Float = 0f,
        val roundFrom: Float = 0f,
        val roundUntil: Float = 0.5f,
        val rest: Boolean = false,
        val rise: Float = 0f,
    )

    private fun turning(name: String, corner: Corner, vararg limits: Limit) =
        Movement(name, "drop in the column slid to", limits.toList()) { random, level ->
            val hand = Hand(random, level)
            val columns = random.between(1, 6)
            val side = hand.sign()
            val dx = hand.cells(columns - 1f) + hand.between(0.27f, 0.73f) * hand.step
            val dy = hand.between(corner.dpFrom, corner.dpUntil) * TouchTraces.DENSITY
            val slant = hand.between(corner.slantFrom, corner.slantUntil) * PI / 180
            val drift = dy * StrictMath.tan(slant).toFloat() * hand.sign()
            val rise = dx * hand.between(0f, corner.rise)
            val slide = hand.ms(100, 300)
            val flick = hand.ms(80, 180)
            val overlap = if (corner.rest) {
                -hand.ms(60, 180)
            } else {
                (minOf(slide, flick) * hand.between(corner.roundFrom, corner.roundUntil)).toInt()
            }
            val movement = TouchTraces.SlideThenFlick(side, dx, drift, dy, rise, slide, flick, overlap, silent = true)
            val trace = movement.points(hand.between(250f, 830f), START_Y, TouchTraces.SAMPLE_MS, phase = 0)
            val inputs = alone(trace, level)
            val dropped = Input.HardDrop in inputs
            val right = column(inputs) == side.toInt() * columns
            booleanArrayOf(dropped && right, dropped && !right, !dropped, Input.Hold in inputs)
        }

    // Across a lock

    private fun acrossALock() = Section(
        "Around the moment a piece locks",
        "The piece locks by itself (except in the last row), and the next one is in play. A swipe that was " +
            "meant for the old piece must not drop the new one. A drop that is meant for the new one must work.",
        listOf(NEXT_SLOW, NEXT_HARD, NEXT_ALONE),
        acrossSwipes() + afterTheLock(),
    )

    private fun acrossSwipes() = listOf(100 to 300, 300 to 600).flatMap { (from, until) ->
        val duration = "$from to $until ms"
        listOf(
            underWay(
                "Lock during a sideways arc that levels out, $duration", atMost(NEXT_HARD, 3.0), atMost(NEXT_SLOW, 12.0),
            ) {
                curve(dp(50f, 110f), ms(from, until), between(0f, 75f), between(-10f, 10f), up = false)
            },
            underWay("Lock during a sideways swipe curving down at the end, $duration", atMost(NEXT_HARD, 12.0)) {
                curve(dp(50f, 110f), ms(from, until), 0f, between(60f, 90f), up = false)
            },
            underWay("Lock during a drop that starts 30 to 50 degrees off upright, $duration", atMost(NEXT_HARD, 8.0)) {
                curve(dp(50f, 110f), ms(from, until), between(40f, 60f), 90f, up = false)
            },
            underWay("Lock during a drop straight down, $duration", atMost(NEXT_HARD, 3.0), atMost(NEXT_SLOW, 20.0)) {
                straight(dp(50f, 110f), ms(from, until), DOWN)
            },
            underWay("Lock under a resting finger (up to 300 ms) that then drops, $duration", atMost(NEXT_HARD, 3.0)) {
                path {
                    silentRest(ms(0, 300))
                    swipe(dp(50f, 110f), ms(from, until))
                }
            },
        )
    }

    private fun afterTheLock() = listOf(
        Movement(
            "Flick that lands 0 to 100 ms after the lock, too soon to be meant for the new piece",
            "not hard drop: it was meant for the old piece",
            listOf(atMost(NEXT_HARD, 60.0)),
        ) { random, level ->
            val hand = Hand(random, level)
            lockResults(inGame(floorGame(LOCK_AT_MS), listOf(hand.flick().later(LOCK_AT_MS + hand.ms(0, 100))), level))
        },
        Movement(
            "Flick that lands 300 to 900 ms after the lock, the new piece seen",
            "hard drop",
            listOf(atLeast(NEXT_HARD, 90.0)),
        ) { random, level ->
            val hand = Hand(random, level)
            lockResults(inGame(floorGame(LOCK_AT_MS), listOf(hand.flick().later(LOCK_AT_MS + hand.ms(300, 900))), level))
        },
        Movement(
            "Finger down across the lock moves the new piece, pauses, flicks it",
            "hard drop",
            listOf(atLeast(NEXT_HARD, 90.0)),
        ) { random, level ->
            val hand = Hand(random, level)
            val trace = hand.path {
                silentRest(LOCK_AT_MS + hand.ms(16, 60))
                swipe(hand.cells(0.5f) / TouchTraces.DENSITY, hand.ms(80, 150), if (hand.sign() > 0f) 0f else 180f)
                silentRest(hand.ms(150, 500))
                swipe(hand.dp(50f, 90f), hand.ms(80, 180))
            }
            lockResults(inGame(floorGame(LOCK_AT_MS), listOf(trace), level))
        },
        Movement(
            "Two flicks, the second one 30 to 150 ms after the first (no lock by itself)",
            "both hard drop",
            listOf(atLeast(NEXT_HARD, 90.0)),
        ) { random, level ->
            val hand = Hand(random, level)
            fun flick() = hand.straight(hand.dp(50f, 110f), hand.ms(80, 150), DOWN + hand.between(-10f, 10f))
            val first = flick()
            val second = flick().later(first.last().timeMs.toInt() + hand.ms(30, 150))
            // Nothing locks by itself here, so only the second flick can lock a second piece.
            val dropped = inGame(freshGame, listOf(first, second), level).stats.pieces > 1
            booleanArrayOf(false, dropped, !dropped)
        },
    )

    /** A swipe on the old piece, which locks at a random moment before the lift. */
    private fun underWay(name: String, vararg limits: Limit, trace: Hand.() -> List<TouchPoint>) =
        Movement(name, "leave the next piece alone", limits.toList()) { random, level ->
            val hand = Hand(random, level)
            val points = hand.trace()
            val lockMs = random.between(1, maxOf(2, points.last().timeMs.toInt() - 2 * FRAME_MS))
            lockResults(inGame(floorGame(lockMs), listOf(points), level))
        }

    /**
     * The first piece is gone in every row, so two locked pieces mean the next one was hard dropped, and
     * only a soft drop can have scored without that.
     */
    private fun lockResults(end: GameSnapshot): BooleanArray {
        check(end.stats.pieces >= 1) { "the first piece did not lock" }
        val hard = end.stats.pieces > 1
        val slow = !hard && end.score > 0
        return booleanArrayOf(slow, hard, !slow && !hard)
    }

    // Two thumbs

    private fun thumbs() = Section(
        "Two thumbs",
        "A second finger goes down while the first one is still there. \"As alone\" is all that the movement " +
            "does without the other finger. An overlap is how long the first finger stays after the second " +
            "lands. Between two thumbs in turns the start gap is what the first movement leaves, and is the " +
            "rarer the shorter it is, evenly from none up to $TURN_GAP_MS ms. The last two columns count the hard drops that reach the game: of two " +
            "flicks that overlap it takes one, by design (ADR 0023).",
        listOf(BOTH_WHOLE, FIRST_CUT, SECOND_CUT, FEWER_DROPS, MORE_DROPS),
        listOf(
            inTurns(
                "Lifts 20 to 60 ms after the other lands, any two", 20, 60, atLeast(BOTH_WHOLE, 65.0),
            ) { any() to any() },
            inTurns(
                "Overlap 20 to 60 ms, a flick and then any", 20, 60, atLeast(BOTH_WHOLE, 55.0),
            ) { flick() to any() },
            inTurns("Overlap 20 to 60 ms, two flicks", 20, 60, atMost(MORE_DROPS, 0.5)) { flick() to flick() },
            inTurns("Overlap 20 to 60 ms, a tap and then any", 20, 60, atLeast(BOTH_WHOLE, 55.0)) { tap() to any() },
            inTurns("Overlap 60 to 100 ms, any two", 60, 100, atLeast(BOTH_WHOLE, 55.0)) { any() to any() },
            inTurns("Overlap 100 to 150 ms, any two", 100, 150, atLeast(BOTH_WHOLE, 35.0)) { any() to any() },
            together("A finger rests for 300 ms, then the other one swipes", atLeast(BOTH_WHOLE, 98.0)) {
                listOf(resting(1200), any().later(ms(100, 600)))
            },
            together("A palm lands and rests during a swipe", atLeast(BOTH_WHOLE, 98.0)) {
                val swipe = any()
                listOf(swipe, resting(600).later(between(0, swipe.end())))
            },
            together("A tap of one thumb during a long drag of the other", atLeast(BOTH_WHOLE, 98.0)) {
                listOf(straight(150f, 700, 0f), tap().later(between(100, 500)))
            },
        ),
    )

    private fun inTurns(
        name: String,
        overlapFrom: Int,
        overlapUntil: Int,
        vararg limits: Limit,
        pair: Hand.() -> Pair<List<TouchPoint>, List<TouchPoint>>,
    ) = together(name, *limits) {
        var fingers: List<List<TouchPoint>>
        do {
            val (first, second) = pair()
            val gap = first.end() - ms(overlapFrom, overlapUntil)
            fingers = listOf(first, second.later(gap))
        } while (gap < ms(0, TURN_GAP_MS))
        fingers
    }

    private fun together(name: String, vararg limits: Limit, fingers: Hand.() -> List<List<TouchPoint>>) =
        Movement(name, "both count", limits.toList()) { random, level ->
            val traces = Hand(random, level).fingers()
            val alone = traces.map { alone(it, level) }
            val both = together(traces, level)
            val meant = alone.sumOf { inputs -> inputs.count { it == Input.HardDrop } }
            val dropped = inGame(freshGame, traces, level).stats.pieces
            booleanArrayOf(both == alone, both[0] != alone[0], both[1] != alone[1], meant > dropped, dropped > meant)
        }

    private fun atOnce() = Section(
        "Two fingers, one movement",
        "Two fingers meant as one touch make the same movement. The time between their landings is normally " +
            "distributed with a standard deviation of $TOGETHER_SPREAD_MS ms: 2 in 3 within it, 19 in 20 within twice it.",
        listOf(ONCE, TWICE, LOST),
        listOf(
            doubled("Two fingers swipe sideways") { side() to ms(90, 260) },
            doubled("Two fingers flick down") { DOWN to ms(80, 180) },
            doubled("Two fingers swipe up") { UP to ms(90, 200) },
            Movement("Two fingers tap", "once", listOf(atMost(TWICE, 35.0), atMost(LOST, 1.0))) { random, level ->
                val hand = Hand(random, level)
                onceResults(hand, hand.tap(), level)
            },
        ),
    )

    private fun doubled(name: String, direction: Hand.() -> Pair<Float, Int>) =
        Movement(name, "once", listOf(atMost(TWICE, 35.0), atMost(LOST, 1.0))) { random, level ->
            val hand = Hand(random, level)
            val (heading, duration) = hand.direction()
            onceResults(hand, hand.straight(hand.dp(50f, 110f), duration, heading + hand.between(-10f, 10f)), level)
        }

    /** Counts the inputs but those of a slow drop, which the two fingers may hand to each other. */
    private fun onceResults(hand: Hand, trace: List<TouchPoint>, level: SwipeSensitivity): BooleanArray {
        val second = trace.map { it.copy(x = it.x + 200f, y = it.y + 20f) }.later((abs(hand.gaussian()) * TOGETHER_SPREAD_MS).roundToInt())
        fun List<Input>.counted() = count { it != Input.SoftDropPressed && it != Input.SoftDropReleased }
        val meant = alone(trace, level).counted()
        val got = together(listOf(trace, second), level).sumOf { it.counted() }
        return booleanArrayOf(got > 0 && got <= meant, got > meant, got == 0 && meant > 0)
    }

    // Playing

    /** As `GestureModifier.startGesture` builds it, which is private to the modifier: keep the two alike. */
    private fun controller(level: SwipeSensitivity) = GestureController(
        widthPx = WIDTH,
        cellWidthPx = CELL,
        density = TouchTraces.DENSITY,
        thresholds = GestureThresholds().scaledBy(level),
    )

    /** Feeds the points of all [fingers] to [gestures] in the order of their times. */
    private fun feed(
        fingers: List<List<TouchPoint>>,
        level: SwipeSensitivity,
        gestures: FingerGestures,
        before: (Long) -> Unit = {},
        onTouchStart: (Long) -> Unit = {},
    ) {
        val points = fingers.flatMapIndexed { finger, trace -> trace.indices.map { finger to it } }
            .sortedBy { (finger, i) -> fingers[finger][i].timeMs }
        for ((finger, i) in points) {
            val p = fingers[finger][i]
            val id = finger.toLong()
            before(p.timeMs)
            when (i) {
                0 -> {
                    onTouchStart(id)
                    gestures.onDown(id, controller(level), p.x, p.y, p.timeMs)
                }
                fingers[finger].lastIndex -> gestures.onUp(id, p.x, p.y, p.timeMs)
                else -> gestures.onMove(id, p.x, p.y, p.timeMs)
            }
        }
    }

    /** What each of the [fingers] gives when all are on the area. */
    private fun together(fingers: List<List<TouchPoint>>, level: SwipeSensitivity): List<List<Input>> {
        val inputs = fingers.map { mutableListOf<Input>() }
        feed(fingers, level, FingerGestures { finger, input -> inputs[finger.toInt()] += input })
        return inputs
    }

    private fun alone(trace: List<TouchPoint>, level: SwipeSensitivity) = together(listOf(trace), level).single()

    /** Plays [fingers] on [saved] with a frame every [FRAME_MS], wired as the game screen wires them. */
    private fun inGame(saved: SavedGame, fingers: List<List<TouchPoint>>, level: SwipeSensitivity): GameSnapshot {
        val game = GameViewModel(initialGame = saved)
        game.resume()
        game.advanceFrame(0)
        var nowMs = 0L
        fun runTo(timeMs: Long) {
            while (nowMs + FRAME_MS <= timeMs) {
                nowMs += FRAME_MS
                game.advanceFrame(nowMs * 1_000_000)
            }
        }
        feed(fingers, level, FingerGestures(game::onTouchInput), ::runTo, game::onTouchStart)
        runTo(nowMs + 2 * FRAME_MS)
        return game.state.value
    }

    /**
     * A started game whose pieces do not lock for [LOCK_DELAY_MS] and do not put that off when moved. A
     * soft drop goes a row per millisecond, so that even a short one shows in the score.
     */
    private val freshGame: SavedGame by lazy {
        val config = GameConfig(seed = 42, lockDelayMs = LOCK_DELAY_MS, maxLockResets = 0, softDropFactor = 1000)
        Game(config).apply { start() }.save()
    }

    /** [freshGame] with its first piece on the floor, to lock by itself after [msToLock]. */
    private fun floorGame(msToLock: Int): SavedGame {
        val piece = checkNotNull(freshGame.active)
        val floor = piece.moved(0, -Board.empty().dropDistance(piece))
        return freshGame.copy(active = floor, lowestY = floor.y, lockTimerMs = LOCK_DELAY_MS - msToLock)
    }

    private fun column(inputs: List<Input>) =
        inputs.count { it == Input.MoveRightPressed } - inputs.count { it == Input.MoveLeftPressed }

    private fun List<TouchPoint>.later(ms: Int) = map { it.copy(timeMs = it.timeMs + ms) }

    private fun List<TouchPoint>.end() = last().timeMs.toInt()

    /** A single finger alone on a piece that is in play. */
    private fun single(name: String, should: String, vararg limits: Limit, trace: Hand.() -> List<TouchPoint>) =
        Movement(name, should, limits.toList()) { random, level ->
            val inputs = alone(Hand(random, level).trace(), level)
            val hard = Input.HardDrop in inputs
            booleanArrayOf(
                Input.MoveLeftPressed in inputs || Input.MoveRightPressed in inputs,
                Input.RotateCw in inputs || Input.RotateCcw in inputs,
                Input.Hold in inputs,
                Input.SoftDropPressed in inputs && !hard,
                hard,
                inputs.isEmpty(),
            )
        }

    /** The chance in one movement, and the movements themselves. */
    private class Hand(private val random: Random, level: SwipeSensitivity) {
        private val thresholds = GestureThresholds().scaledBy(level)

        /** The later steps of a slide, in pixels. */
        val step = thresholds.stepCells * CELL

        /** The pixels from the down to [steps] steps further than the first one. */
        fun cells(steps: Float) = thresholds.firstStepCells * CELL + steps * step

        fun between(from: Float, until: Float) = from + random.nextFloat() * (until - from)

        fun between(from: Int, until: Int) = random.between(from, until)

        fun dp(from: Float, until: Float) = between(from, until)

        fun ms(from: Int, until: Int) = random.between(from, until + 1)

        fun sign() = if (random.nextBoolean()) 1f else -1f

        /** The heading of a swipe to one side or the other. */
        fun side() = if (random.nextBoolean()) 0f else 180f

        /** Normally distributed around 0 with a standard deviation of 1. */
        fun gaussian() = random.nextGaussian().toFloat()

        fun path(build: TouchTraces.Path.() -> Unit) =
            TouchTraces.path(between(250f, 830f), START_Y, build = build)

        fun straight(dp: Float, ms: Int, heading: Float) = path { swipe(dp, ms, heading) }

        fun curve(dp: Float, ms: Int, fromDeg: Float, toDeg: Float, up: Boolean) =
            TouchTraces.arc(dp, ms, fromDeg, toDeg, sign(), up, between(250f, 830f), START_Y)

        fun longDrag(): List<TouchPoint> {
            val side = sign()
            val dx = between(2f, 8f) * CELL
            val ms = ms(250, 1500)
            val slope = between(-0.58f, 0.58f)
            val wobble = between(0f, 30f) * TouchTraces.DENSITY
            val waves = between(0.5f, 3f)
            return path {
                follow(ms) { t ->
                    val s = TouchTraces.minJerk(t.toFloat() / ms)
                    side * dx * s to (slope * dx + wobble * StrictMath.sin(s * waves * 2 * PI).toFloat()) * s
                }
            }
        }

        fun swipeAndHold(heldMs: Int) = path {
            swipe(dp(40f, 90f), ms(120, 250), DOWN + between(-10f, 10f))
            hold(heldMs)
        }

        fun tap() = straight(dp(0f, 4f), ms(50, 120), between(0f, 360f))

        fun flick() = straight(dp(50f, 110f), ms(80, 180), DOWN + between(-10f, 10f))

        /** Half of them sideways, the others flicks, taps and holds. */
        fun any() = when (random.nextInt(10)) {
            in 0..4 -> straight(dp(40f, 130f), ms(90, 260), side() + between(-20f, 20f))
            in 5..6 -> flick()
            in 7..8 -> tap()
            else -> straight(dp(50f, 100f), ms(90, 200), UP + between(-10f, 10f))
        }

        fun resting(ms: Int) = straight(dp(0f, 7f), ms, between(0f, 360f))
    }

    private class Section(val title: String, val note: String, val columns: List<String>, val movements: List<Movement>)

    /** One row of the table: [play] makes one sample and says for each column of its section whether it is so. */
    private class Movement(
        val name: String,
        val should: String,
        val limits: List<Limit>,
        val play: (Random, SwipeSensitivity) -> BooleanArray,
    )

    private class Limit(val column: String, val atLeast: Boolean, val percent: Double, val levels: List<SwipeSensitivity>) {
        fun holds(share: Double) = if (atLeast) share >= percent else share <= percent

        override fun toString() = "$column ${if (atLeast) "at least" else "at most"} $percent"
    }

    private fun atLeast(column: String, percent: Double, levels: List<SwipeSensitivity> = SwipeSensitivity.entries) =
        Limit(column, atLeast = true, percent, levels)

    private fun atMost(column: String, percent: Double, levels: List<SwipeSensitivity> = SwipeSensitivity.entries) =
        Limit(column, atLeast = false, percent, levels)

    private companion object {
        const val REPORT = "build/reports/touch-simulation.md"
        const val SAMPLES = 2000
        const val WIDTH = 1080f
        const val CELL = 34 * TouchTraces.DENSITY
        const val START_Y = 1200f
        const val FRAME_MS = 8
        const val LOCK_DELAY_MS = 5000
        const val LOCK_AT_MS = 100
        const val UP = -90f

        // How people land two fingers. Judgment, not measured, and on purpose not derived from any rule.
        const val TURN_GAP_MS = 150
        const val TOGETHER_SPREAD_MS = 25

        const val DOWN = 90f

        val NORMAL_AND_HIGH = listOf(SwipeSensitivity.NORMAL, SwipeSensitivity.HIGH)
        val NORMAL_AND_LOW = listOf(SwipeSensitivity.NORMAL, SwipeSensitivity.LOW)

        const val MOVED = "moved"
        const val TURNED = "turned"
        const val HELD = "held"
        const val SLOW = "slow drop"
        const val HARD = "hard drop"
        const val NOTHING = "nothing"
        const val RIGHT_COLUMN = "right column"
        const val WRONG_COLUMN = "wrong column"
        const val DROPPED_RIGHT = "dropped, right column"
        const val DROPPED_WRONG = "dropped, wrong column"
        const val NOT_DROPPED = "not dropped"
        const val NEXT_SLOW = "next piece slow dropped"
        const val NEXT_HARD = "next piece hard dropped"
        const val NEXT_ALONE = "next piece left alone"
        const val BOTH_WHOLE = "both as alone"
        const val FIRST_CUT = "first changed"
        const val SECOND_CUT = "second changed"
        const val FEWER_DROPS = "too few hard drops"
        const val MORE_DROPS = "too many hard drops"
        const val ONCE = "counts once"
        const val TWICE = "counts twice"
        const val LOST = "lost"

        val INTRODUCTION = """
            |# Touch simulation
            |
            |Written by `TouchSimulationTest`. Do not edit: run
            |`./gradlew :app:testDebugUnitTest --tests "*TouchSimulationTest*"`.
            |
            |Each row is $SAMPLES simulated finger movements on Low, Normal and High swipe sensitivity: a phone
            |with cells of 34 dp, a point every 8 ms. A figure is the per cent of the movements in which the
            |thing in its column happened. One movement can do two things, so a row can add up to more than 100.
            |"Limit" is what makes the test fail. The movements are the same on every run, so two tables differ
            |only where the rules differ. Another set of movements of the same kind would give figures up to
            |about 2 points away (95 per cent of the time, up to 1 point for figures below 5), so do not read
            |much into less than that. The distances, angles and times of a movement describe what a finger does.
            |They are not taken from the thresholds, except that an aimed slide grows with the step of its level.
            |The movements are made up, not recorded: compare rules with them, the
            |phone decides how they feel.
            |
        """.trimMargin()
    }
}

/** From [from] to just under [until]. */
private fun Random.between(from: Int, until: Int) = from + nextInt(until - from)
