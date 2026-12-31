# 0017. Modes are data: one engine, one ViewModel, one screen

Status: Accepted

References: ENGINE.md section 17, APP.md sections 3, 6 and 11, #186, #192, #49, #50, #160. See also ADRs 0015 and 0019.

## Context

There are four modes: Marathon, Sprint, Zen and Daily. They share almost everything: the board, the pieces, the
input, the scoring and the whole screen. They differ in whether the level rises, when the game ends,
where the seed comes from, one value in the HUD, the words of the result, and what is stored. A paused game has to
come back in its own mode, also after the process has died.

## Decision

- **The mode is a value in `GameConfig`** (`GameMode`), so it is saved and restored with the game. The snapshot
  repeats it, with `gameOverReason`, so that the screen needs nothing but the snapshot.
- **The rules are plain conditions in `Game.kt`**, four of them: the level lock, the Sprint goal, and what a
  lock-out and a blocked spawn do. Daily has no condition: its rules are Marathon's.
- **`GameViewModel` does not know modes.** `configFactory` gets the config of the game it replaces, and `newGameConfig`
  (`game/NewGameConfig.kt`) keeps its mode. So "Restart" and "Play again" are right after Continue too.
- **`GameScreen` does not know modes.** `TopBar` shows the time in a Sprint, and `gameOverText` chooses the words.
- **What a mode records** is decided in `StoredGameRecords` (ADR 0015).
- **The mode picker is part of the menu screen**, and the chosen mode is a saveable value of `StackfallNavHost`,
  not part of the route.

## Alternatives considered

- **A rules object per mode** (`MarathonRules`, `SprintRules`). The common pattern, and the compiler would ask for each
  rule. It would spread four conditions over four classes and make the order of things in `lockActive` harder to
  follow. It becomes the better choice when a mode changes gravity, the randomizer or the scoring.
- **Flags in `GameConfig`** (`levelLocked`, `endless`, `goalLines`) and no mode. Any mix is possible, and the
  engine would not need to know names. But the app needs the name for the texts and the records, and it would
  have to work it out from the flags or store it beside the game.
- **Daily as an app matter only**: a Marathon with a flag. Keeps an app idea out of the engine. The flag would then
  need its own place in the saved game and its own way to the texts and the records. The enum entry costs one
  line in the engine and no rule.
- **A screen or ViewModel per mode.** Each could be simple, but pausing, touches, sound, the countdown and
  Continue would be repeated or need a base class.
- **The mode in the route** (`game/{mode}`). The destination would describe itself. But the route strings are part of
  the saved back stack, which outlives an update of the app, and the mode is needed only once, when the
  ViewModel is built.
- **A dialog for the picker.** Ready made. But it has its own window, and the system bars and the first swipe depend
  on when the game's window gets the focus (#202).

## Consequences

- A fifth mode with Marathon's rules costs a name, a button, a branch in the records and a branch in the texts.
- The compiler asks only for the last two (`when` without `else` in `StoredGameRecords` and `GameOverText`). `Game.kt`,
  `ModePicker`, `TopBar`, `newGameConfig` and `LifetimeStats` compare with single modes, so a new mode silently
  gets Marathon's behaviour there. ARCHITECTURE.md section 11 lists the places.
- The names of the enum entries are stored in the saved game. Renaming one loses the saved games of that mode.
- `sprintGoal` is in every config and means something only in a Sprint. Accepted.
