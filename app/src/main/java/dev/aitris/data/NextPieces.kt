package dev.aitris.data

/**
 * Where the game screen shows the next pieces, chosen on the Settings screen (APP.md sections 6 and
 * 10). The stored form is the name of the entry.
 */
enum class NextPieces {
    /** Five in a column left of the board. */
    LEFT,

    /** Five in a column right of the board. */
    RIGHT,

    /** Three in the top bar. */
    TOP,
}
