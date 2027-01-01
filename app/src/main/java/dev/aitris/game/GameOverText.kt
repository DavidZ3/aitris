package dev.aitris.game

import dev.aitris.data.GameOverSummary
import dev.aitris.engine.GameMode
import dev.aitris.engine.GameOverReason
import dev.aitris.engine.GameSnapshot
import dev.aitris.ui.linesText
import dev.aitris.ui.timeText

/** The texts of the game over overlay, top to bottom. [note] is null when there is nothing to add. */
internal data class GameOverText(val title: String, val result: String, val detail: String, val note: String?)

/**
 * The texts for the finished game [snapshot] (APP.md section 6). All but the note come from the
 * snapshot, so they are right before [summary] is known.
 */
internal fun gameOverText(snapshot: GameSnapshot, summary: GameOverSummary): GameOverText =
    when (snapshot.mode) {
        // A Zen game never ends, and CHEESE gets its own texts with the app part of #257.
        GameMode.MARATHON, GameMode.ZEN, GameMode.CHEESE -> marathonText(snapshot, summary)
        GameMode.SPRINT -> sprintText(snapshot, summary)
        GameMode.DAILY -> marathonText(snapshot, summary).copy(note = dailyNote(summary))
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

/** Whether the score was the best of its day, or else what that best is. */
private fun dailyNote(summary: GameOverSummary): String? {
    val daily = summary as? GameOverSummary.Daily ?: return null
    return when {
        daily.isNewBest && daily.isToday -> "New best today!"
        daily.isNewBest -> "New best for that day!"
        daily.isToday -> "Best today: ${daily.best}"
        else -> "Best that day: ${daily.best}"
    }
}

private fun sprintText(snapshot: GameSnapshot, summary: GameOverSummary): GameOverText =
    if (snapshot.gameOverReason == GameOverReason.GOAL_REACHED) {
        GameOverText(
            title = "Sprint complete",
            result = timeText(snapshot.elapsedMs),
            detail = linesText(snapshot.lines),
            note = (summary as? GameOverSummary.SprintPlace)?.place?.let { placeText(it, "New best time!", "best time") },
        )
    } else {
        GameOverText(title = "Game over", result = linesText(snapshot.lines), detail = "Goal not reached", note = null)
    }
