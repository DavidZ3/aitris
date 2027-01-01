package dev.aitris.engine

/**
 * What a [SavedGame] keeps of the junk of a [GameMode.CHEESE] game. The junk rows themselves, and the last
 * hole, are on the saved board.
 *
 * @property cleared the junk rows cleared so far.
 * @property rngState the internal state of the generator of the holes.
 */
data class JunkState(val cleared: Int, val rngState: Long)
