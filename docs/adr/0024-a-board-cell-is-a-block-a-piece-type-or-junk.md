# 0024. A board cell is a `Block`: a piece type or junk

Status: Accepted

References: ENGINE.md sections 5, 15 and 17, issue #257. See also ADRs 0001, 0003, 0008 and 0016.

## Context

The board held `PieceType?`. The Cheese mode needs cells that no piece has put there, with a colour of their own, and
it counts only the cleared rows that came in as junk. Boards are also text: in the fixtures of the tests and in the
saved game, where old saves must still load. The well is drawn cell by cell, and collision runs many times in a tick,
so a cell must cost no more than before (ADR 0016).

## Decision

- **`sealed interface Block`, implemented by the enum `PieceType` and by one object, `Block.Junk`.** The board is an
  `Array<Block?>`. A free cell is still null.
- **No wrapper.** The array holds the enum entries themselves and the one junk object, so reading, comparing and
  copying a board is what it was, with no allocation for a cell. `isFree`, `canPlace` and `fullRows` only ask for
  null and did not change.
- **The colour** comes from `Palette.colorOf(block)`, one type check before the map lookup.
- **Text:** junk is `X`. All old characters keep their meaning, also `#`, which is read as an I.
- **A junk row is a row with a junk cell.** That is worked out from the board when a piece locks, and kept nowhere else.
  A piece only fills free cells, so a junk row stays one until it is cleared, and the saved board text is enough to
  know it again.

## Alternatives considered

- **`PieceType.JUNK`.** No new type, and the board would not change. But the bag, the shapes, the previews, the
  palette map and every test over `PieceType.entries` would have to leave it out, and a `when` that forgets it
  compiles.
- **An enum of its own with eight entries** (`I` to `L` and `JUNK`). Flat and as fast. But it repeats the seven types, and
  each lock, each drawn cell and many assertions in the tests would have to map one to the other.
- **A data class `BoardCell(type, isJunk)`.** Room for more, like a cell that remembers its piece. It makes an object for each
  cell or a cache of them, and allows combinations that mean nothing.
- **Keep `PieceType?` and a set of junk rows beside the board.** The cells would need no new value. But the set has to move
  with every clear and rise, has to be saved, and can disagree with the board. The renderer would need it too.

## Consequences

- Code that reads a cell gets a `Block` and has to say what it does with junk; a `when` over it is checked by the compiler.
  In the app that is one place, `Palette.colorOf`.
- A third kind of cell (a bomb, a locked cell) is one more object, one character and one colour.
- An app older than this cannot read a board with an `X`. It treats the save as no saved game (ADR 0008), which happens
  only when an older version is installed over a newer one.
- A theme with its own look for junk needs more than a colour; `visibleCells` in `Playfield.kt` is where it would go.
