package dev.stackfall.ui

/** A count of cleared lines in words: `1 line`, else `0 lines`, `2 lines` and so on. */
internal fun linesText(lines: Int): String = if (lines == 1) "1 line" else "$lines lines"
