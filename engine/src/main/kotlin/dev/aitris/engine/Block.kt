package dev.aitris.engine

/**
 * What fills one cell of the [Board]: a [PieceType] for a cell of a locked piece, or [Junk]. A free cell
 * is null. The values are the enum entries and one object, so a board holds no wrappers (ADR 0024).
 */
sealed interface Block {
    /** A cell of a junk row, which no piece has put there (ENGINE.md section 17, CHEESE). */
    data object Junk : Block
}
