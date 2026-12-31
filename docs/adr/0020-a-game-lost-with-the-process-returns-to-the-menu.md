# 0020. A paused game is saved; a game lost with the process returns to the menu

Status: Accepted

References: APP.md sections 3 and 11, ENGINE.md section 15, #57. See also ADRs 0008 and 0018.

## Context

Android may kill the app at any time in the background, and later restores its back stack. The game itself lives
in a ViewModel and is gone then. Before #57 the restored `game` destination simply built a new ViewModel: a new game
started to fall that nobody had asked for, and pausing it would have overwritten the saved one.

## Decision

- **A game is saved when it is paused**, by any cause (button, Back, Home, screen off), once per pause
  (`GameViewModel.pause`). There is one saved game, whatever its mode.
- **`GameRouteViewModel`** (`nav/`) puts a mark into the destination's `SavedStateHandle` as soon as it exists.
  A recreated activity finds the same ViewModel, and the game goes on. A new ViewModel that finds the mark knows
  that its game is gone: the app goes back to the menu, which offers "Continue" when a game is saved.
- **Nothing starts or goes on without a tap.** "Continue" opens the game paused, and "Resume" counts down from 3 (#159).

## Alternatives considered

- **Open the saved game at once after a process death.** One tap less. But the same restored destination can
  also stand for a game that was over, and then there is nothing to open. The menu is right in every case.
- **Keep the game in the `SavedStateHandle`.** Android would bring it back with the destination. It would be a
  second copy beside the DataStore, with its own age, and it is lost when the app is swept from the recent apps.
- **Save every few seconds, or after every lock.** A crash would lose less. It writes to the disk during play,
  against the battery rule (ADR 0016), and a pause always comes before the background.
- **A saved game per mode.** A Sprint would not cost the Zen game that waits. The menu would need a list, and "given up"
  would mean something different per mode. #57 asked for one slot.

## Consequences

- After a process death the player needs two taps, "Continue" and "Resume", and loses nothing.
- A crash or a dead battery during play loses the game since its last pause, or all of it if there was none.
- Choosing a mode in the picker gives up the saved game, without a question.
- The mark works only if it is written first thing in `init`. `GameRouteViewModelTest` checks this, and
  `ContinueRecreationTest` the recreated activity. A real process death was tried by hand only.
