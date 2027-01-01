package dev.aitris.ui

/** A count of cleared lines in words: `1 line`, else `0 lines`, `2 lines` and so on. */
internal fun linesText(lines: Int): String = if (lines == 1) "1 line" else "$lines lines"

/** A count of placed pieces in words, in the same way: `1 piece`, `474 pieces`. */
internal fun piecesText(pieces: Int): String = if (pieces == 1) "1 piece" else "$pieces pieces"
