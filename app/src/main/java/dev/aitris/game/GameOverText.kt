package dev.aitris.game

import dev.aitris.data.GameOverSummary
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameSnapshot
import dev.aitris.ui.linesText
import dev.aitris.ui.piecesText
import dev.aitris.ui.timeText

/** The texts of the game over overlay, top to bottom. [note] is null when there is nothing to add. */
internal data class GameOverText(val title: String, val result: String, val detail: String, val note: String?)

/**
 * The texts for the finished game [snapshot] (APP.md section 6). All but the note come from the
 * snapshot, so they are right before [summary] is known.
 */
internal fun gameOverText(snapshot: GameSnapshot, summary: GameOverSummary): GameOverText =
    when (snapshot.mode) {
        // A Zen game never ends.
        GameMode.MARATHON, GameMode.ZEN -> marathonText(snapshot, summary)
        GameMode.SPRINT -> goalText(
            snapshot,
            summary,
            title = "Sprint complete",
            detail = linesText(snapshot.lines),
            missed = linesText(snapshot.lines),
        )
        GameMode.CHEESE -> goalText(
            snapshot,
            summary,
            title = "Cheese complete",
            detail = piecesText(snapshot.stats.pieces),
            // Not the lines: rows of pieces do not count toward the goal.
            missed = "${snapshot.linesLeft} left",
        )
    }

private fun marathonText(snapshot: GameSnapshot, summary: GameOverSummary) = GameOverText(
    title = "Game over",
    result = "${snapshot.score}",
    detail = "Level ${snapshot.level}  ·  ${linesText(snapshot.lines)}",
    note = (summary as? GameOverSummary.Score)?.rank?.let { placeText(it, "New high score!", "highest score") },
)

/** Only the first place is a best ([first]); any other is named: "2nd [ofWhat]". */
private fun placeText(place: Int, first: String, ofWhat: String): String = when (place) {
    1 -> first
    2 -> "2nd $ofWhat"
    3 -> "3rd $ofWhat"
    // The tables have ten places, so no other ending occurs.
    else -> "${place}th $ofWhat"
}

/** A game against the clock: [title], the time and [detail] at the goal, [missed] after a top-out. */
private fun goalText(
    snapshot: GameSnapshot,
    summary: GameOverSummary,
    title: String,
    detail: String,
    missed: String,
): GameOverText =
    if (snapshot.gameOverReason == GameOverReason.GOAL_REACHED) {
        GameOverText(
            title = title,
            result = timeText(snapshot.elapsedMs),
            detail = detail,
            note = (summary as? GameOverSummary.TimePlace)?.place?.let { placeText(it, "New best time!", "best time") },
        )
    } else {
        GameOverText(title = "Game over", result = missed, detail = "Goal not reached", note = null)
    }
