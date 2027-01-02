# App specification

Single source of truth for the Android app module `:app`. Issues refer to sections by
number ("APP.md section 5"). If an issue and this document disagree, stop and ask.
Game rules live in `:engine` and are specified in [ENGINE.md](ENGINE.md).

The game is named **AiTris**, and so are the repository, the Gradle project, the package `dev.aitris`
and the code identifiers. The applicationId `dev.stackfall` and the DataStore name `"stackfall"`
keep the project's old name, because the installed app and the player's data hang on them.

## 1. Module and packages

- Gradle module `:app`. `namespace` is `dev.aitris`; the `applicationId` is `dev.stackfall` and never changes, even
  if the name does. The launcher entry is the `activity-alias` `dev.stackfall.MainActivity`.
- Kotlin sources: `app/src/main/java/dev/aitris/...` (Kotlin files in the `java` folder
  is the Android convention). Unit tests: `app/src/test/java/dev/aitris/...`.
  Instrumented tests: `app/src/androidTest/java/dev/aitris/...`.
- Packages:

| Package | Contents |
|---|---|
| `dev.aitris` | `MainActivity` |
| `dev.aitris.ui` | `TimeText.kt` (`timeText`, section 6), `CountText.kt` (`linesText`, `piecesText`) |
| `dev.aitris.ui.theme` | `Theme.kt` (`AiTrisTheme`, `LocalPalette`), `Palette.kt` (all colors, section 5) |
| `dev.aitris.game` | `GameViewModel`, `GameScreen`, `Playfield`, `PiecePreview`, `Hud`, `BlockPainter`, `PauseOverlay`, `GameOverOverlay`, `GameOverText`, `newGameConfig` |
| `dev.aitris.input` | `GestureController` and `FingerGestures` (pure Kotlin), `GestureModifier.kt`, `SwipeSensitivity`, `GestureThresholds` |
| `dev.aitris.feedback` | `Haptics`, `SoundEffects`, `Music` |
| `dev.aitris.data` | `DataStore.kt`, `GameSettings`, `SettingsRepository`, `HighScore`, `HighScoreStore`, `HighScoreRepository`, `SavedGameStore`, `SavedGameRepository`, `GameRecords`, `StoredGameRecords`, `AppGraph`, `JsonPreference`, `BestTimeStore`, `BestTimesRepository`, `LifetimeStats` (with `StatsStore`), `StatsRepository` |
| `dev.aitris.nav` | `AiTrisNavHost`, `Routes` |
| `dev.aitris.ui.menu`, `.ui.scores`, `.ui.stats`, `.ui.settings` | One screen each (`MenuScreen`, `ScoresScreen`, `StatsScreen`, `SettingsScreen`); `ui.menu` also holds `ModePicker` |

- Dependencies come only from `gradle/libs.versions.toml`. Do not add libraries that are
  not already in the catalog unless the issue says to.
- No dependency injection framework and no `Application` subclass. Repositories are cheap
  wrappers around the single DataStore (section 10) and come from `AppGraph`
  (`data/AppGraph.kt`), which `Context.appGraph()` builds once per process (main thread only).
  The only other places that build one are the screens' default stores, `ScoresScreen(store = null)`
  and `SettingsScreen(repository = null)`.
  ViewModels that need constructor arguments are built with
  `viewModel { GameViewModel(...) }` (the `initializer` overload from
  `androidx.lifecycle.viewmodel.compose`).

## 2. Threading

Everything runs on the main thread: input handling, `Game.tick`, and drawing. The engine is
cheap enough (a few microseconds per ms of simulated time). Do not introduce background
threads or `Dispatchers.Default` for game logic. DataStore calls are `suspend` and run in
`viewModelScope`.

## 3. GameViewModel contract

File `app/src/main/java/dev/aitris/game/GameViewModel.kt`.

```kotlin
class GameViewModel(
    private val configFactory: (previous: GameConfig?) -> GameConfig = { GameConfig(seed = System.nanoTime()) },
    private val records: GameRecords = NoGameRecords,
    initialGame: SavedGame? = null,          // Game.restore(initialGame), PAUSED; without it a new game
) : ViewModel() {
    val state: StateFlow<GameSnapshot>          // latest snapshot, replaced every frame
    val events: SharedFlow<GameEvent>           // MutableSharedFlow(extraBufferCapacity = 64), tryEmit each event
    val gameOverSummary: StateFlow<GameOverSummary>  // None until the records answer, and after restart()
    fun onInput(input: Input)                   // appends to a pending list; applied on the next frame
    fun onTouchStart(finger: Long)              // a finger went down on the board
    fun onTouchInput(finger: Long, input: Input)   // like onInput, but DropGuard leaves out a drop meant for a piece that has locked
    fun start()                                 // calls game.start() if READY
    fun pause()
    fun resume()                                // from PAUSED, drops pending inputs first
    fun restart()                               // clear pending inputs, onAbandoned, new Game(configFactory(previous config)), then start()
    suspend fun runFrameLoop()                  // never returns normally; cancelled when the screen leaves
    internal fun advanceFrame(frameTimeNanos: Long)   // one frame of work; unit tests call this directly
}
```

Exact behavior (`lastNanos = -1L` and `remainderNanos = 0L` are private fields; `restart()`
does not reset them):

```kotlin
suspend fun runFrameLoop() {             // frames are requested only while PLAYING
    state.map { it.status == PLAYING }.distinctUntilChanged().collectLatest { playing ->
        if (!playing) return@collectLatest
        lastNanos = -1L                   // the time spent stopped must not reach the engine
        while (true) withFrameNanos { advanceFrame(it) }   // cancelled when `playing` changes
    }
}

internal fun advanceFrame(frameTimeNanos: Long) {
    if (lastNanos < 0) {                  // first frame: set the clock; queued inputs do not wait
        lastNanos = frameTimeNanos
        if (pending.isNotEmpty()) tick(0)
        return
    }
    val total = frameTimeNanos - lastNanos + remainderNanos
    lastNanos = frameTimeNanos
    var dtMs = total / 1_000_000
    remainderNanos = total % 1_000_000
    if (dtMs > MAX_FRAME_MS) { dtMs = MAX_FRAME_MS; remainderNanos = 0 }   // MAX_FRAME_MS = 100L
    tick(dtMs)
}

private fun tick(dtMs: Long) {
    val inputEvents = applyPending()      // one by one with game.tick(0, listOf(input)); drops as described below
    val result = game.tick(dtMs)
    dropGuard.onEvents(result.events, result.snapshot.elapsedMs)
    (inputEvents + result.events).forEach { _events.tryEmit(it) }
    _state.value = result.snapshot
}
```

**Drops of a touch** (#232; the reasons are in ADR 0022, the code in `game/DropGuard.kt`). `onTouchStart`
and `onTouchInput` queue what they get. When its turn comes on the next frame, a drop that was meant for a
piece that has locked is left out:

- `HardDrop` of a finger that was already down when the latest piece locked.
- For `GUARD_MS` (200) after a lock that no hard drop caused (`PieceLocked` without a `HardDropped` right
  before it): `HardDrop` of any finger, and `SoftDropPressed` of one that was already down at the lock. This
  time ends early with the first `HardDrop` that is ignored, and with a `resume()` from PAUSED.

A finger that has moved the new piece sideways counts as a new one: it takes a `Moved` event, so a step
against a wall or a block does not count. Everything else counts, at once. A hard drop after a hard drop is
never ignored or delayed. That a running slow drop ends with its piece is a rule of the engine (ENGINE.md
14.3), and the finger starts no second one, because `GestureController` sends `SoftDropPressed` once for each
touch (section 8). With several fingers down, each is new or old for itself: a second finger that goes down
does not make the first one new. An ignored `HardDrop` of either ends the 200 ms for both.

The time is `elapsedMs`, from the frame that shows the lock: ignored below 200 ms, allowed from 200 ms on.
An ignored drop is gone, not kept for later. No timer or frame runs for this. `restart()` starts with a
new guard.

`start()`, `pause()`, `resume()` and `restart()` also set `_state.value = game.snapshot()`
(and `start()`/`restart()` emit the events returned by `game.start()`), so the UI updates
even before the next frame.

`configFactory` gets `null` for the first game and, in `restart()`, the config of the game being
replaced. With `initialGame` it is not called until `restart()`. The game routes pass
`newGameConfig(mode, previous, startLevel)`: the mode and start level of the game being replaced, or
`mode` and the chosen level for the first one (section 11), and a new seed. So "Restart" and "Play
again" keep the mode and the start level, also after "Continue".

`pause()` calls `records.onPaused(game.save())` only when the game was PLAYING, so ON_PAUSE followed
by ON_STOP saves once. `restart()` always calls `records.onAbandoned()`, before the new game starts.
Every call to `records` is made in the way described next for `onGameOver`.

When the events of `start()` or of a frame include `GameEvent.GameOver`, the ViewModel calls
`records.onGameOver(config, final snapshot, reason of that event)` once, in `viewModelScope`, started
`UNDISPATCHED` and run `NonCancellable`, so "Menu" cannot cancel a write. The result becomes
`gameOverSummary`, unless a new game has replaced the finished one in the meantime. What is
written, and what a failed write gives, is in section 10.

```kotlin
interface GameRecords {                          // data/GameRecords.kt; NoGameRecords records nothing
    suspend fun onGameOver(config: GameConfig, final: GameSnapshot, reason: GameOverReason): GameOverSummary
    suspend fun onPaused(saved: SavedGame)       // keep it, to be continued later
    suspend fun onAbandoned()                    // a restart, or a new game from the menu
}
sealed interface GameOverSummary {
    data object None : GameOverSummary           // nothing to add, or not known yet
    data class Score(val rank: Int?) : GameOverSummary   // Marathon; rank null: not in the table
    data class TimePlace(val place: Int?) : GameOverSummary   // Sprint or Cheese that reached its goal; null: not in the table
}
```

`GameOverOverlay` names a place ("New high score!", "2nd highest score") only for a `Score` with a rank, and ("New best time!", "2nd best time")
only for a `TimePlace` with a place (section 6).

`withFrameNanos` needs a frame clock, so the loop is launched from the composable:
`LaunchedEffect(viewModel) { viewModel.start(); viewModel.runFrameLoop() }` inside `GameScreen`
(`start()` is a no-op unless the game is READY, so a re-run of the effect does not restart it). When the
screen leaves composition the loop is cancelled and simulated time stops.

- `goal` is the lines or junk rows that end the game, null in Marathon and Zen. `best` is the best score
  or time kept for the mode, read through the `loadBest` parameter once for each game as it opens (the
  side layouts show both, section 6). `AppGraph.loadBest` answers after the records made before.

## 4. Rendering rules

- The well is drawn by one composable, `Playfield`, in two layers that lie on each other: `WellGround`
  (`game/WellGround.kt`) with what no piece changes, and over it one `Canvas` with the rest. It shows the bottom `rows`
  rows of the board: 20, or 22 in the side layouts (section 6); row `y` is drawn `rows - 1 - y` rows down.
- **Read game state only inside the draw lambda** so that a change redraws without
  recomposing: `Playfield(snapshot: () -> GameSnapshot, ...)`, and in the caller
  `val snapshot = viewModel.state.collectAsStateWithLifecycle()` (no `by`) then pass `{ snapshot.value }`.
- **Battery (standing rule):** while the game stands still or a screen is idle, nothing may run or
  draw per frame. The frame loop while PLAYING is allowed; drawing without a visible change is not.
  Whatever adds a per-frame loop or a timer says when it stops: the frame loop stops with the game
  (section 3), and the flash ends after 250 ms.
- The well draws only its `WellState` (board, active piece, ghost), which `Playfield` takes from the
  snapshot through `derivedStateOf`, so a frame that changes only `elapsedMs` draws nothing.
- **Rule for every screen:** a value that changes every frame is read while drawing or in the
  smallest composable that shows it. A screen reads what it needs from the snapshot through
  `derivedStateOf` (the status, and `TopBarState` for the top bar), so a falling piece does not
  recompose it. The running time of a Sprint or a Cheese game is such a value: it is not part of `TopBarState`. `TopBar`
  takes it as a lambda, `elapsedMs`, and only the number under "TIME" reads it (section 6).
- Geometry: `cell = size.width / 10f`. The Canvas has aspect ratio 1:2 (10 x 20 cells).
  Board row `y` (0..19) is drawn at screen row `19 - y`, so its top edge is
  `(19 - y) * cell`. Cells with `y >= 20` are never drawn.
- Draw order. `WellGround`: well background (with the darker ground of the rows above 20 and the line
  under it), grid lines (1 px, `gridLine` color, every cell boundary), the name of the mode (section 6).
  The `Canvas` over it:
  locked cells, ghost piece, active piece, well border (2 dp stroke, `wellBorder`), then the
  line-clear flash (#30) last: white rows, and on a 4-row clear the border again in `accent`.
- The flash fades over 250 ms of the Compose frame clock, whatever the game does: it also ends
  while the game is paused or over. `GameScreen` holds the flash and its age, ages them in an
  effect keyed on the flash, and passes `Playfield` two lambdas, `flash` and `flashAgeMs`, that
  are read only in the draw lambda. A new clear is a new flash and starts again at age 0.
  It lies at the heights that `LinesCleared` names, where the rows were before the clear, and stays
  there: when junk comes in with the same lock (Cheese), the board moves up and the flash does not.
- `BlockPainter` (file `BlockPainter.kt`) owns the cell look so every screen draws blocks
  the same way:
  - `fun DrawScope.drawBlock(left: Float, top: Float, size: Float, color: Color)`:
    rounded rect inset by `0.06 * size` on each side, corner radius `0.18 * size`, filled
    with `color`; then a highlight: a rounded rect covering the top 35% of the inset area,
    same corner radius, filled with white at alpha 0.18.
  - `fun DrawScope.drawGhost(left: Float, top: Float, size: Float, color: Color)`: same
    rounded rect, stroke only, stroke width `0.08 * size`, in `color` as given: `Palette.ghosts` is the piece color at the smallest alpha from 0.5 up (at most 1) with a contrast of at least 3 to 1 against the well, worked out once.
- `PiecePreview(type: PieceType?, palette: Palette, dimmed: Boolean)` draws one piece
  centered in a square, using `type.cells(Rotation.SPAWN)` and the block painter. `null`
  draws nothing. `dimmed` draws at alpha 0.35.

## 5. Palette

The pieces use the classic per-piece colors (owner decision: this is a personal build): I cyan,
O yellow, T purple, S green, Z red, J blue, L orange. The rest of the look is our own.

```kotlin
data class Palette(
    val background: Color, val wellBackground: Color, val gridLine: Color, val wellBorder: Color,
    val text: Color, val textMuted: Color, val accent: Color,
    val button: Color, val buttonText: Color,
    val pieces: Map<PieceType, Color>,
    val junk: Color,                  // a junk cell (ENGINE.md section 17, CHEESE)
)
```

`Palette.kt` defines `val DuskPalette` (dark, the only palette; there is no light theme).

`AiTrisTheme(palette = DuskPalette)` (`Theme.kt`) gives the palette to the whole app (ADR 0025). A screen reads it from
`LocalPalette.current`; everything in `game` takes it as a parameter, and `GameScreen` passes it on.
`ColorSourcesTest` fails when anything outside `ui/theme` takes a color from elsewhere. `button` is the
fill of a button and the label of a text button, `buttonText` the label of a filled one. A disabled button takes its colors from
`text` and `textMuted`. `PaletteLimitsTest` holds what every palette must fulfil.

| Key | Dusk |
|---|---|
| background | #12131F |
| wellBackground | #1A1C2C |
| gridLine | #26293D |
| wellBorder | #3A3F5C |
| text | #E8E6F0 |
| textMuted | #9A98AC |
| accent | #F2B880 |
| button | #D0BCFF |
| buttonText | #381E72 |
| I | #00F0F0 |
| O | #F0F000 |
| T | #A000F0 |
| S | #00F000 |
| Z | #F00000 |
| J | #2060FF |
| L | #F0A000 |
| junk | #8E8E98 |

`Palette.colorOf(block)` is the color of a locked cell: `pieces` for a piece, `junk` for junk.

## 6. Game screen layout (portrait)

The layout with the next pieces in the top bar (setting "Next pieces": Top) comes first; the default
layout with them beside the board is described under "Next pieces beside the board" below.

```
Column(fillMaxSize, background = palette.background, padding 8.dp, verticalArrangement = spacedBy(8.dp))
 ├─ Row(fillMaxWidth, height 60.dp, spacedBy 8.dp, verticalAlignment = Alignment.Bottom)   the top bar, testTag "topBar"
 │   ├─ Column(width 44.dp)     "HOLD" label (textMuted, 10.sp) + PiecePreview(hold, dimmed = !holdAvailable), fillMaxWidth, square
 │   ├─ Hud(Modifier.weight(1f))
 │   ├─ Column                  "NEXT" label + Row(spacedBy 4.dp, verticalAlignment = Alignment.Bottom) of the first
 │   │                          3 next pieces: PiecePreview 44.dp, 30.dp, 30.dp (square)
 │   └─ Pause button (#33)      last child, after the NEXT column: Box 40.dp square, glyph "II" (palette.text, 18.sp),
 │                              testTag "pauseButton", contentDescription "Pause", clickable { viewModel.pause() }
 └─ Box(Modifier.weight(1f).fillMaxWidth().testTag(GESTURE_AREA_TAG).systemGestureExclusion() (PLAYING only)
        .gameGestures(...), contentAlignment = Alignment.Center)              the gesture area (#117)
     └─ Playfield               aspectRatio(0.5f, matchHeightConstraintsFirst = true), testTag "playfield",
                                Modifier.onSizeChanged { cellPx = it.width / 10f }
```

The game screen is full screen: `HideSystemBars()` (`game/HideSystemBars.kt`, #117) hides the status
and navigation bars with `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`, shows them again when the game
screen leaves, and hides them again whenever the window regains focus (after Home, screen off or a
dialog). A swipe from a screen edge then only shows the bars; a second swipe while they show is Back,
which pauses the game (#33), except where the gesture exclusion below covers it. The other screens keep
the bars. The app has only a dark theme, so
`MainActivity` asks for light bar icons (`enableEdgeToEdge` with `SystemBarStyle.dark`).

The outer Column also applies `Modifier.safeDrawingPadding()` so nothing sits under the display cutout.
The board gets all the space below the top bar: the full height, or the full width when the
screen is too narrow for a 1:2 rectangle of that height (`aspectRatio` falls back to the width
constraint). On a Pixel 8 that is about 390 dp wide, and on a 384 x 832 dp screen about 350 dp. The top bar shows 3 of the 5 next pieces.

The gesture area is the Box that wraps the Playfield, so the whole area under the top bar takes
swipes and taps, not only the well itself (section 8 says how `widthPx` and `cellPx` are measured).
`GESTURE_AREA_TAG` is `"gestureArea"` (`internal const val` in `GameScreen.kt`).

The wide board brings sideways swipes close to the screen edges, inside Android's back gesture zone.
Hiding the bars keeps a single swipe in the game; while the game is `PLAYING` the gesture area also
has `Modifier.systemGestureExclusion()`, which covers a second swipe made while the bars are showing
(measured on the emulator: without it, two quick swipes from the board's edge went Back; with it they
moved the piece, at every height). The 8 dp of padding at the screen edge is not excluded, so two
quick swipes that start there still go Back. When the game is paused or over nothing is excluded, so
a back swipe over an overlay works.

Overlays: `PauseOverlay` (#33) and `GameOverOverlay` (#34) are full-screen and drawn over the
whole screen, consuming all touches. Paused: `PauseOverlay` with three buttons ("Resume",
"Restart", "Quit to menu"); it also appears when the activity is paused (auto-pause) and when
Back is pressed while playing. "Quit to menu" keeps the saved game (#57), so the menu offers
Continue; game over, "Restart" and choosing a mode for a new game clear it. A Zen game never reaches
game over (ENGINE.md section 17); it is left with "Quit to menu". `GameOverOverlay` has testTag
`"gameOverOverlay"` and the buttons "Play again" and "Menu". Both buttons ignore touches for the
first 600 ms after the overlay appears (`BUTTONS_CLOSED_MS`), and a finger that went down before the
end of that time never clicks them, so a tap meant for the board does not leave the result. They look
the same during that time. Back is not delayed, and the rank arriving does not start the time again.
While the game status is `PLAYING`
the screen is kept on (`Modifier.keepScreenOn()` or `FLAG_KEEP_SCREEN_ON`, tied to the status and
cleared when paused, game over or when the screen leaves). The board takes no touches while the game
status is not `PLAYING`, which also ends a gesture in progress at a pause, and for the double tap
timeout after "Restart" from the pause overlay and after "Play again", so the second tap of
a double tap does not rotate the piece. `ON_STOP` pauses too, because a screen that is
still opening has not resumed and so gets no `ON_PAUSE`. A screen that is being left is still drawn on
top while it fades out; "Resume", "Restart" and "Play again" do nothing then (the entry is below
STARTED), so that "Restart" cannot give up the game that "Quit to menu" has kept. While the screen
fades in they work.

`GameOverOverlay` shows four texts above the buttons: title (28.sp, `text`), result (40.sp, `accent`),
detail (`textMuted`) and, when there is one, a note (18.sp, `accent`). `gameOverText(snapshot, summary)`
(`game/GameOverText.kt`) builds them. All but the note come from the snapshot (`mode`, `gameOverReason`),
so they are right before the records have answered, and when the write fails.

| Game | title | result | detail | note |
|---|---|---|---|---|
| Marathon, and Zen (which never gets here) | `Game over` | `12345` | `Level 4  ·  31 lines` (`1 line` for one, as everywhere) | `New high score!` for `Score(1)`, `3rd highest score` for `Score(3)` |
| Sprint, `GOAL_REACHED` | `Sprint complete` | `1:01.23` | `40 lines` | `New best time!` for `TimePlace(1)`, `2nd best time` for `TimePlace(2)` |
| Sprint, any other reason | `Game over` | `27 lines` | `Goal not reached` | none |
| Cheese, `GOAL_REACHED` | `Cheese complete` | `5:01.50` | `474 pieces` (`1 piece` for one) | as for Sprint |
| Cheese, any other reason | `Game over` | `73 left`, the `linesLeft` of the snapshot, as in the HUD | `Goal not reached` | none |

A time is written by `timeText(ms)` (`ui/TimeText.kt`) as `m:ss.cc`: minutes without a leading zero
and without an upper limit, hundredths cut off, not rounded. It does not use `String.format`, which
follows the phone's language.

Resume countdown (#159, `game/ResumeCountdown.kt`): "Resume" hides the pause overlay and shows "3",
"2", "1" for `COUNTDOWN_STEP_MS` (600 ms) each, centered over the well (72.sp, `palette.text`,
testTag `"countdown"`; nothing else is drawn over the board, hold or next pieces). After "1" the
screen calls `viewModel.resume()`. Until then the game stays `PAUSED`: nothing falls, no time
counts, the music stays off, and the board takes no swipes or taps. A finger already down when the
game resumes is ignored until it lifts; a touch that starts after "1" counts at once. Back, the pause
button, `ON_PAUSE` and `ON_STOP` cancel the countdown and show the pause overlay again, and the next
"Resume" starts from 3. The countdown is UI state only and is not saved, so a recreated activity
shows the pause overlay. A saved game opened with Continue (#57) starts paused and so counts down
too. A new game, "Restart" and "Play again" have no countdown.

`Hud`: three labeled values ("SCORE", "LEVEL", "LINES") spread evenly, label in `textMuted` 10.sp, value in
`text` 18.sp, monospaced digits (`fontFeatureSettings = "tnum"`).
When `GameSnapshot.linesLeft` is not null (a Sprint or a Cheese game), the third value is "LEFT" with `linesLeft` (40 at
the start, 0 at the end) in place of "LINES" with `lines`: same place, size and colors. `TopBarState`
carries the value, and the `Hud` does not know the mode for it. The game over screen does not change.

The whole top bar (HOLD, the HUD in every mode, NEXT and the pause sign) is drawn at a font scale of at
most 1, capped once in `TopBar`: a larger system font does not enlarge it, because the bar has no room,
and a smaller one still shrinks it.

Where HOLD, the HUD and NEXT have less than 318 dp (a bar narrower than 366 dp, that is a screen
narrower than 382 dp), the three are laid out 318 dp wide and drawn scaled down together, text and
previews alike (about 0.81 on a 320 dp screen, 0.93 on a 360 dp one). The pause button is not scaled
and keeps its 48 dp touch target. The bar stays 60 dp high, so the board does not change, and what is
scaled sits on its bottom edge. 318 dp is HOLD (44), NEXT (112), two gaps (16) and 146 dp for the
HUD, whose longest values (Cheese with 999999 points, 999:59 and 100 left) need 144 dp.

In a game with a goal (`linesLeft` is not null) "TIME" stands in place of "LEVEL". The value is `hudTimeText(elapsedMs)` (`ui/TimeText.kt`):
`m:ss.t` below ten minutes, then `m:ss`, cut off and not rounded. Tenths, so that the time is drawn
again at most ten times a second (battery); the result and the score table keep hundredths. `Hud` shows the
time when it gets `timeMs: (() -> Long)?`, and `TopBar` passes that only when `TopBarState.linesLeft`
is not null, so the bar does not know the mode. The number (testTag `"hudTime"`) is a composable of its own with its own graphics layer: a new
time neither recomposes nor draws the top bar or the screen. It asks for no frames and changes
only with the engine's time, so it stands still while paused, during the countdown and after the game.

### Next pieces beside the board

The setting "Next pieces" (`NextPieces`: `LEFT`, `RIGHT` the default, `TOP`) chooses the layout. `TOP`
is the screen described above, with the top bar and 20 rows. `RIGHT` puts the column of hold and next
right of the board, `LEFT` mirrors board and column (`game/SideLayout.kt`). Everything below in this
section (full screen, overlays, countdown, keeping the screen on, when the board takes touches) holds
for all three; where it says "top bar", the side layouts have the header.

The design is drawn for a screen 384 dp wide (`game/SideMetrics.kt`). On another width every measure
is scaled by `width / 384`. `sideFit` then chooses:

- **Header band** from the top of the screen to 104 dp, or lower where the top inset plus 56 dp of
  content needs it. Its content is centered between the inset and the line that ends the band.
- **Board** 300 dp wide, 8 dp under the band, 9 dp from the side. It shows 22 rows (the 20 visible
  ones and rows 20 and 21 of the buffer) when they fit under the header at that width, else 20 rows,
  and only when 20 do not fit is the whole design made smaller.
- **Column** 60 dp wide, 7 dp from the other side, level with the top and the bottom of the board.
- **Low band** from 4 dp under the board to the bottom, with a faint skyline of blocks. Both bands are
  drawn once per screen.

The header holds the main number large (36 sp): the score, or in a mode with a goal the running time.
Beside it, small (20 sp), the best score or best time kept for the mode; nothing when there is none
(Zen keeps none). It is read once as a game opens, also after "Restart" and "Play again", and never
while playing (`GameViewModel.best`, `AppGraph.loadBest`). The pause button stands over the column,
at least 48 dp high.

Both numbers of the header share one baseline, and every label stands a fixed distance over the top of
its number's digits, measured from the digits and not from the line box (`game/LabelOverNumber.kt`):
9 dp in the header and the last panel, 6 dp in the ring.

The column, from the top:

| Part | Shows |
|---|---|
| HOLD | the held piece, dimmed after it was used; testTag `"holdPreview"` |
| NEXT | all five next pieces, soonest on top, the first larger and outlined; testTag `"nextColumn"` |
| Ring | Marathon: the level, filled by `lines % 10` tenths. Sprint and Cheese: lines or junk rows left, filled up to the goal. Zen: the level, not filled |
| Last panel | Marathon and Zen: the lines. Sprint and Cheese: the score |

Blocks are 17.5 dp for the held and the first next piece and 14.5 dp for the others; the I is made
smaller to fit. A screen reader hears hold and next once each. Each part reads only the state it
shows and has a graphics layer of its own, so a falling piece recomposes nothing and draws only the
well, and the running time recomposes only its own number.

The rows above row 20 lie on a darker ground over a line. The well draws in them what the engine has
there: locked blocks, the falling piece, the ghost and the line flash. The rules do not change. The
gesture area is everything under the header band, the column included. Swipe steps follow the cell
width as before (30 dp at full size, about 35 dp in the top layout on the same screen), so a column
takes a slightly shorter swipe.

### The name of the mode

MARATHON, SPRINT, CHEESE or ZEN stands in capitals on the top two rows the well shows, centered over
the width and over the two rows, in all three layouts (`game/WellGround.kt`). The text is 0.84 of a
cell high in every system font size, bold, with 0.23 of that between the letters. Its color
(`Palette.modeName`) is faint and lets the ground through. It lies over the ground and the grid and
under every block, the ghost, the line flash and the overlays, so it hides nothing. It is laid out
once for each size and mode and is not drawn again as pieces move or the time runs. A screen reader
hears the mode once, as the game screen appears; the drawn word is not a node of its own.

## 7. Button controls

Removed (owner decision): the game is played with gestures only (section 8). There are no
on-screen control buttons and no control-scheme setting.

## 8. Gesture controls

`GestureController` (file `input/GestureController.kt`) is pure Kotlin with no Android
imports, so it is unit-tested on the JVM.

```kotlin
class GestureController internal constructor(
    private val widthPx: Float, private val cellWidthPx: Float, private val density: Float,
    private val thresholds: GestureThresholds = GestureThresholds(),
) {
    fun onDown(x: Float, y: Float, timeMs: Long): List<Input>
    fun onMove(x: Float, y: Float, timeMs: Long): List<Input>
    fun onUp(x: Float, y: Float, timeMs: Long): List<Input>
    fun onCancel(): List<Input>
}
```

Constants (dp values are converted with `px = dp * density`):

| Name | Value |
|---|---|
| TOUCH_SLOP_DP | 10 |
| TAP_MAX_MS | 250 |
| SOFT_DROP_START_DP | 20 |
| FIRST_STEP_CELLS | 0.4 |
| STEP_CELLS | 0.75 |
| SIDEWAYS_PER_UP | 0.6 |
| SIDEWAYS_PER_DOWN | 0.75 |
| HOLD_DISTANCE_DP | 32 |
| FLICK_MIN_DISTANCE_DP | 28 |
| FLICK_MIN_VELOCITY_DP_PER_S | 300 |
| VELOCITY_MIN_SPAN_MS | 40 |
| SOFT_DROP_COMMIT_MS | 200 |
| AXIS_SWITCH_DP | 28 |
| AXIS_SWITCH_RATIO | 2.0 |
| HEADING_DISTANCE_DP | 10 |

To see what a change of one of these values does to every gesture, compare the table that
`./gradlew :app:testDebugUnitTest --tests "*TouchSimulationTest*"` writes to
`app/build/reports/touch-simulation.md` before and after: each row is one finger movement, each figure the per
cent of simulated swipes in which the thing in its column happened.

**Sensitivity (#158).** The setting "Swipe sensitivity" is
`enum class SwipeSensitivity(val stepFactor: Float, val swipeFactor: Float)` with
`LOW(1.3f, 1.3f)`, `NORMAL(1f, 1f)` and `HIGH(0.75f, 1f)`. The table above is NORMAL. Six values
say how far or how fast a swipe has to be. `stepFactor` multiplies the two distances of a sideways
step, `swipeFactor` the other four. They are the defaults of `GestureThresholds`, and
`scaledBy(sensitivity)` is the only place where they are multiplied:

| Name | LOW | NORMAL | HIGH |
|---|---|---|---|
| FIRST_STEP_CELLS | 0.52 | 0.4 | 0.3 |
| STEP_CELLS | 0.975 | 0.75 | 0.5625 |
| SOFT_DROP_START_DP | 26 | 20 | 20 |
| HOLD_DISTANCE_DP | 41.6 | 32 | 32 |
| FLICK_MIN_DISTANCE_DP | 36.4 | 28 | 28 |
| FLICK_MIN_VELOCITY_DP_PER_S | 390 | 300 | 300 |

HIGH shortens the steps only. Shorter holds and flicks fired on movements that were not meant as
one, and an accidental hold costs more than a repeated swipe (ADR 0006).

No level changes any other constant. TOUCH_SLOP_DP, TAP_MAX_MS, VELOCITY_MIN_SPAN_MS and
SOFT_DROP_COMMIT_MS tell taps from swipes and slow drops from hard drops. SIDEWAYS_PER_UP,
SIDEWAYS_PER_DOWN, AXIS_SWITCH_RATIO and HEADING_DISTANCE_DP describe a direction. AXIS_SWITCH_DP
stays at 28 because it has to be longer than the dip of a thumb that turns round (ADR 0006). At
HIGH the slop, not the first step, decides where a first step happens when a cell is narrower than
33.3 dp.

`GestureController` takes the `GestureThresholds`. `gameGestures` takes the level.

Screen coordinates: x grows right, **y grows down** (Android convention).

Construction: `require(widthPx >= 1f && cellWidthPx >= 1f && density > 0f)`. (At least 1 px per
cell, because a smaller step can be lost to float rounding when added to a screen coordinate, and
the horizontal step loop would never end.)

What the sizes are: `widthPx` is the width of the whole gesture area (the Box that wraps the
Playfield, section 6, which spans the screen width inside the padding), used only for the tap's
left-third rule. `cellWidthPx` is the width of one cell of the **well** (measured well width / 10,
from the Playfield's `onSizeChanged`); the horizontal step distances are multiples of it.

- `onDown`: remember start point and time, `anchorX = x`, `axis = UNDECIDED`, no step taken yet,
  soft drop not started, hold not emitted, slop not left, peak speed 0, clear the samples, add the start point as the
  first sample. The **drop origin** (where vertical movement is measured from after a slide) is the
  start point. Returns empty.
- `onMove`: do nothing if Hold was emitted in this gesture. Otherwise update the peak speed with
  the point (below), then decide the axis (below); the checks here also
  run on the move that decides it.
  - HORIZONTAL, first step: once `|x - startX| >= FIRST_STEP_CELLS * cellWidthPx`, emit one step in
    that direction and set `anchorX` to that threshold point (`startX` plus or minus
    `FIRST_STEP_CELLS * cellWidthPx`), not to the finger position.
  - HORIZONTAL, later steps: while `|x - anchorX| >= STEP_CELLS * cellWidthPx`, in either
    direction, emit one step toward `x` and move `anchorX` by `STEP_CELLS * cellWidthPx` toward `x`.
    A step is `MoveRightPressed, MoveRightReleased` or `MoveLeftPressed, MoveLeftReleased`. So
    reversing needs a full step, and jitter around a threshold cannot make the piece flicker.
  - HORIZONTAL, **pivot and switch** (slide, then drop): each point that fires a step becomes the
    pivot: it is the drop origin (position and time), and the peak speed and samples restart from it.
    On a point where no step fires, if `y - pivotY >= AXIS_SWITCH_DP` and
    `y - pivotY >= AXIS_SWITCH_RATIO * |x - pivotX|`, the axis becomes VERTICAL and soft drop starts
    on that point. The switch is downward only and one way. Before the first step there is no pivot.
  - HORIZONTAL, **steep step** (no hard drop after it): the heading at a point is taken from the
    newest earlier point of the gesture that is at least `HEADING_DISTANCE_DP` away in a straight
    line (or the earliest point kept; points older than the one used are forgotten). Every point
    counts, those seen while the axis was undecided too. If a point fires a step (the first one
    included) and its heading is more than 45 degrees downward (`y - y0 > |x - x0|`), the gesture
    can no longer hard drop. The step itself and the soft drop happen as usual. Such a step may be
    a slanted flick drifting into the next column, and a hard drop there would lose the piece.
  - VERTICAL, while soft drop has not started (after a switch, soft drop has already started, so
    Hold cannot follow it):
    - **Hold:** if `startY - y >= HOLD_DISTANCE`, emit `Hold`. After a switch, `startY` means the
      pivot here too, so a slide that drifted upward and then turns down does not hold: a gesture
      that slid sideways never emits `Hold`. No speed is needed and the lift is not awaited. The
      gesture is then finished: nothing more is emitted until the next touch.
    - **Soft drop (slow drop):** if `y - startY >= SOFT_DROP_START`, emit `SoftDropPressed` and
      remember the time. It lasts until the finger is lifted or the piece locks (ENGINE.md 14.3); the
      controller does not know about pieces and emits it once per touch.
- `onUp`: if Hold was emitted, emit nothing and reset. Otherwise update the peak speed with the
  lift point and decide the axis with it (so a swipe with few points still counts), then in this
  order:
  1. If soft drop started, emit `SoftDropReleased`.
  2. If the finger never left the slop circle (the lift point included) and
     `timeMs - startTime <= TAP_MAX_MS`: emit `RotateCcw` if
     `startX < widthPx / 3`, else `RotateCw`.
  3. If `axis == HORIZONTAL`: emit the steps the lift point reaches, or switch, as in `onMove`. This
     happens before point 1, so a lift that switches emits `SoftDropPressed, SoftDropReleased`.
  4. If `axis == VERTICAL` (after a switch, every `startX`, `startY` and "touch-down" below, and in
     the peak speed, means the pivot): emit `Hold` if soft drop never started and `startY - y >= HOLD_DISTANCE`
     (the lift can be the first point past the distance). Otherwise emit `HardDrop` if all hold:
     - `y - startY >= FLICK_MIN_DISTANCE`;
     - the gesture's speed (peak speed, below) `>= FLICK_MIN_VELOCITY`;
     - `|x - startX| < SIDEWAYS_PER_DOWN * (y - startY)`: a lift that ended mostly sideways only
       releases the soft drop;
     - no steep step happened in this gesture (above);
     - soft drop started less than `SOFT_DROP_COMMIT_MS` ago, or never. A drop held longer is a
       slow drop (swipe and hold), and its lift never hard-drops, however fast the gesture was.
  5. Reset state (the gesture is over; a later `onCancel` emits nothing).
- `onCancel`: emit `SoftDropReleased` if soft drop started; reset state.
- **Deciding the axis.** Once the straight-line distance from the start (`hypot(dx, dy)`) has
  reached `TOUCH_SLOP`, the gesture is no longer a tap, even if the finger comes back. From then on,
  while the axis is undecided, take `sideways = |x - startX|`, `vertical = |y - startY|`, and
  `ratio = SIDEWAYS_PER_UP` when the point is above the start (`y < startY`), else
  `SIDEWAYS_PER_DOWN`:
  - HORIZONTAL if `sideways >= FIRST_STEP_CELLS * cellWidthPx` and `sideways >= ratio * vertical`.
    The first step fires on the same point.
  - VERTICAL if `sideways < ratio * vertical` and `vertical` has reached the distance of its action:
    `HOLD_DISTANCE` above the start, `SOFT_DROP_START` below it. Hold or soft drop fires on the
    same point.
  - Otherwise still undecided, and nothing is emitted.

  Once decided, the axis stays for the rest of the gesture, except for the one switch from
  HORIZONTAL to VERTICAL above.
- **Peak speed** (downward, dp/s): the largest mean speed over any stretch of the gesture that lasts
  at least `VELOCITY_MIN_SPAN_MS`, from touch-down to lift. It is computed as points arrive: each new
  point (`t`, `y`) is compared with the newest earlier point (`t0`, `y0`) that is at least 40 ms
  older, as `(y - y0) / (t - t0) * 1000 / density`, and the maximum is kept (upward movement never
  raises it). Samples older than that point can be dropped, so a long hold does not collect them.
  If the whole gesture, touch-down to lift, is shorter than 40 ms, use the mean from the first
  point to the lift instead. Zero elapsed time gives 0.
  **After a silence:** a touch screen reports nothing while the finger is still. So when a point
  arrives more than 40 ms after the previous one, first add the previous position again with the
  time `t - 40`, then the new point. A rest therefore does not dilute the flick that follows it.

A misfired hard drop costs the player a piece, and a missed one costs a retry. Time held (the commit
rule) is what separates a slow drop from a hard drop; the speed test only filters out slow drags.
A swipe with a pause of about 0.1 s before the lift may still hard-drop: that is not a hold.

**Several fingers** (#242; the reasons are in ADR 0023, the code in `input/FingerGestures.kt`, pure Kotlin too).
Every finger has a `GestureController` of its own and counts as if it were alone, until its gesture is ended:

- When a finger gives a step, a drop or a hold, the gestures of all fingers that went down before it end.
- When a finger gives a rotation, they go on. So one thumb can tap while the other one drags.
- Fingers that went down less than `TOGETHER_MS` (40) apart are one touch: when one of them gives any input,
  the gestures of the others end.

Ending a gesture is an `onCancel`: a slow drop is released, before the input that ended it is passed on, and
nothing more comes from that finger until it is lifted. A finger that gives no input, a resting one or a palm,
ends nothing and blocks nothing.

`GestureModifier.kt` provides
`fun Modifier.gameGestures(cellWidthPx: () -> Float, onInput: (finger: Long, input: Input) -> Unit, sensitivity: SwipeSensitivity = SwipeSensitivity.NORMAL, onTouchStart: (finger: Long) -> Unit = {}): Modifier`, a modifier
node around a suspending pointer input. When a finger goes down, also a second one, it calls
`onTouchStart(finger)` (not for a gesture it ignores, below), reads
`cellWidthPx()` and creates a fresh `GestureController(widthPx = size.width, cellWidthPx, density)`,
but only if `size.width >= 10` and the cell width is `>= 1f`; otherwise it ignores that gesture
(consumes nothing). The gesture keeps that cell width, and the thresholds of the sensitivity set at
that moment, until it ends; the next one reads both again. A change of the setting neither ends nor
changes a running gesture.
It uses `PointerInputChange.uptimeMillis` as the time and the pointer id as the finger.
For every event and every finger (moves and the lift), it first feeds each `change.historical` point
(position and `uptimeMillis`, oldest first) through `onMove`, then handles the current point.

**A resize does not end a gesture,** and neither does a move of the area: the system bars hide
shortly after the game screen opens, and the first swipe is often down by then. Pointer positions
are relative to the area, so a finger at rest would appear to move with the layout. The controller
therefore gets `position + (area now - area at the down)`, both as the area's top left corner on
the screen. Without a move that is the position itself. The historical points of an event get the
same correction as its current point, also those recorded before the area moved, because Compose
converts all of them with the layout of the moment it delivers the event.

A change of `onInput` does not restart anything either; from then on the new one is called.
A change of screen density does not end a gesture either: it finishes with the old density.
A cancelled touch (`ACTION_CANCEL`) arrives as a consumed up: the pointer is no longer pressed but
`changedToUp()` is false. The modifier then ends the gesture of that finger at once with `onCancel()`, without
feeding the point. It does the same with a finger that is missing from an event, and from Android 13 on with a
finger that goes up in an event with `MotionEvent.FLAG_CANCELED`: the system took it back as a palm, which Compose
reports as a lift. (For the last finger the system sends `ACTION_CANCEL` instead.) Compose also cancels every finger
when the modifier is removed, as at a pause or game over, or when the screen is left. If the pointer input ends
without that, as after a change of the `ViewConfiguration`, a `finally` cancels the gestures that are left. So a held
soft drop is always released.
`GameScreen` measures the well with `Modifier.onSizeChanged { cellPx = it.width / 10f }` on the
Playfield call site (state `var cellPx by remember { mutableFloatStateOf(0f) }`) and applies
`Modifier.gameGestures({ cellPx }, viewModel::onTouchInput, settings.swipeSensitivity, viewModel::onTouchStart)` to the Box that wraps the Playfield
(`Box(Modifier.weight(1f).fillMaxWidth().testTag(GESTURE_AREA_TAG).gameGestures(...), contentAlignment = Alignment.Center)`).

## 9. Feedback (haptics and sound)

The game screen collects `viewModel.events` in a `LaunchedEffect` and forwards each event to one
`DeviceFeedback`, which drives `Haptics`, `SoundEffects` and `Music`, each with its own setting.

- `Haptics(view: View)`: `PieceLocked` -> `HapticFeedbackConstants.CLOCK_TICK`;
  `LinesCleared` -> `CONFIRM` on API 30+, else `VIRTUAL_KEY`; `GameOver` -> `LONG_PRESS`.
  Uses `view.performHapticFeedback(...)`.
- `SoundEffects(context)`: one `SoundPool` (max 4 streams, `USAGE_GAME`), WAV files in
  `app/src/main/res/raw/`: `sfx_move`, `sfx_rotate`, `sfx_lock`, `sfx_hold`, `sfx_clear`,
  `sfx_clear4`, `sfx_levelup`, `sfx_gameover`. `Moved` -> `sfx_move`; `Rotated` -> `sfx_rotate`;
  `PieceLocked` -> `sfx_lock`; `Held` -> `sfx_hold`; `LinesCleared` with 4 rows -> `sfx_clear4`,
  otherwise `sfx_clear`; `LevelUp` -> `sfx_levelup`; `GameOver` -> `sfx_gameover`, except that reaching
  the goal of a Sprint or a Cheese game is a win and plays `sfx_levelup`. Everything else is silent and
  without a vibration, soft drop and `JunkAdded` included.
  It never asks for the audio focus. `release()` is called when the game screen leaves.
- **Which effects are heard.** One action makes one sound. When several fall together (a lock or a
  hold and what it brings), the first of these that applies plays: game over, four rows, level up,
  one to three rows, lock or hold. Moves are heard at most every 80 ms.
- **When effects are heard.** Only while the screen is resumed and the game is not paused. A pause,
  leaving the foreground during a game, turning Sound off and a new game cut off what is still playing.
- **Voice lines** (ADR 0026) are prepared, but nobody speaks yet: `DeviceFeedback` takes a `Speaker`, and the app gives it
  none. A lock has at most one callout, said together with its effect and under the same rules for when effects are heard:
  a full clear, else the T-spin (mini or full, with its number of rows), else four rows. The last two also say whether
  they were back to back. Combos, level ups and plain clears of one to three rows have none, and neither has the lock that
  loses the game. A new callout cuts off the one before. The voice will have a
  switch of its own and is heard with Sound off too; turning Sound off only cuts off what is being said at that moment.
- `Music(context)`: one looping `MediaPlayer` playing `R.raw.music_level1` (OGG Vorbis,
  `USAGE_GAME`, `CONTENT_TYPE_MUSIC`, volume 0.5). It plays only while the music setting is on,
  the game phase is `PLAYING` and the screen is at least `RESUMED`; otherwise it is paused (and
  resumes from the same position). `release()` is called when the game screen leaves.
  It never interrupts another app: before it would request audio focus it checks
  `AudioManager.isMusicActive`, and while another app is playing it stays silent until the next
  moment that would start the track (no polling). Its own track can still read as active just
  after it stopped, so a check within 1 s of that is repeated once when the second is over.
  Our sound effects read as active too. Within 0.5 s of the end of one, or of its being cut off,
  the check is repeated every 50 ms until it reads quiet or that time is over. While the music
  waits for our own sound in either way, new effects are held back, so that the wait ends.
  While the app holds the audio focus (also during a temporary loss, such as a phone call),
  `ACTION_AUDIO_BECOMING_NOISY` (headphones unplugged) pauses the track; the game goes on, and the
  music stays off until the next moment that would start it anyway.
  The tracks and their licenses are listed in `docs/ASSETS.md`.

## 10. Persistence

One Preferences DataStore named `"stackfall"` (the old name of the project, never changed), declared once, top level, in
`app/src/main/java/dev/aitris/data/DataStore.kt`:
`val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "stackfall")`.
Always call it on the application context (`context.applicationContext.dataStore`).

| Key | Type | Default | Owner |
|---|---|---|---|
| `haptics` | Boolean | true | SettingsRepository |
| `sound` | Boolean | true | SettingsRepository |
| `music` | Boolean | true | SettingsRepository |
| `ghost` | Boolean | true | SettingsRepository |
| `swipe_sensitivity` | String (name of a `SwipeSensitivity`, section 8) | `NORMAL` | SettingsRepository |
| `start_level` | Int, 1 to 20 (`START_LEVELS`); anything else reads as 1 | 1 | SettingsRepository |
| `next_pieces` | String (name of a `NextPieces`: the setting "Next pieces", Left, Right or Top) | `RIGHT` | SettingsRepository |
| `high_scores` | String (JSON list of `HighScore`) | `[]` | HighScoreRepository |
| `saved_game` | String (JSON, or absent) | absent | SavedGameRepository |
| `sprint_times` | String (JSON list of `SprintResult`) | `[]` | BestTimesRepository |
| `cheese_times` | String (JSON list of `CheeseResult`) | `[]` | BestTimesRepository |
| `lifetime_stats` | String (JSON `LifetimeStats`) | every number 0 | StatsRepository |

JSON uses `kotlinx.serialization` (`Json { ignoreUnknownKeys = true }`).

Reading never crashes on bad stored data: a missing key, a value of the wrong type (for example a
String under `haptics`), an unknown enum name (matched case-sensitively) or unparseable JSON each
fall back to that key's default. A read failure of the whole file (`IOException`) is treated as
empty preferences. A damaged file is also replaced by an empty one (a `ReplaceFileCorruptionHandler`
in `DataStore.kt`), so that values can be stored again.

`BestTimesRepository` and `StatsRepository` read and write their keys through
`JsonPreference`
(`data/JsonPreference.kt`), a
helper for one JSON value: it follows the rules above, and `update` writes nothing when the new value
equals the old one. A key that the app does not know, such as one that an earlier version wrote, is never
read, written or removed.

`BestTimeStore<T : TimedResult>` holds the ten best times of games that reached their goal, one store for
Sprint (`SprintResult(elapsedMs, epochMillis)`) and one for Cheese (`CheeseResult(elapsedMs, pieces,
epochMillis)`), both a `BestTimesRepository` under their own key. They are
ordered by `elapsedMs`, then `epochMillis`, then the entry that was there first. Times are compared in
milliseconds, although the screen shows hundredths. `submit` returns the 1-based place, or null.

`saved_game` is read and written through `SavedGameStore` (`data/SavedGameStore.kt`), which
`SavedGameRepository` implements. There is one saved game, whatever its mode.

Finished, paused and abandoned games are written by `StoredGameRecords(highScores, savedGames, sprintTimes, cheeseTimes, stats, now)`
(`data/StoredGameRecords.kt`), the `GameRecords` of the app:

- By `config.mode`: `MARATHON` submits `HighScore(score, level, lines, now())` and returns
  `Score(rank)`. `SPRINT` with `GOAL_REACHED` submits `SprintResult(elapsedMs, now())` and returns
  `TimePlace(place)`; with any other reason it records nothing and returns `None`. `CHEESE` does the same
  with `CheeseResult(elapsedMs, stats.pieces, now())` in its own table. `ZEN` records
  nothing and returns `None`.
- `onPaused` saves the game. `onGameOver` records the result, then `stats.record(config.mode, final)` in
  every mode and for every reason, then removes the saved game, also when a record failed. These are
  separate writes: if the process dies between them, or the removal fails, a finished game that was
  paused at least once is still offered by "Continue", as of its last pause, and can be recorded a second
  time. A game that was never paused has no saved game, so a death before its statistics are written leaves
  it out of them. The result is written first and is not lost between the writes (ADR 0018).
- `onAbandoned` loads the stored game. If its mode is `ZEN` and a piece has been placed in it, it records
  `Game.restore(saved).snapshot()`: a Zen game never ends by itself, so it counts when it is abandoned. A
  Zen game without a placed piece does not count, and neither does an abandoned game of any other mode.
  Then it removes the saved game, also when the statistics cannot be written. If that removal fails, or the
  process dies between the two writes, the same Zen game can rarely be counted twice. This is accepted.
- Every call runs inside one mutex of the instance, so calls take effect in the order they were made.
- Each write catches `IOException` (a full disk, for example) by itself, so one failing store does not
  stop the others. A failed score or time gives `None`; other exceptions propagate.

`AppGraph(dataStore, now)` holds `settings`, `highScores`, `sprintTimes`, `cheeseTimes`, `stats` and
`records`, and reads the saved game with `hasSavedGame` and `loadSavedGame()`. Both wait for the records made before them, so that the
menu does not offer a game that has just ended and "Continue" does not load an older state.

`LifetimeStats` (`data/LifetimeStats.kt`) holds the totals `gamesPlayed`, `totalScore`, `bestScore`,
`totalLines`, `singles`, `doubles`, `triples`, `quads`, `totalPieces` and `totalPlayMs`. `StatsStore`
is read as `stats` and written with `record(mode, final)`. `plus` adds one game from its last snapshot
(`score`, `lines`, `elapsedMs` and the counts in `GameSnapshot.stats`, which cover the whole game, also
a continued one). Every game that ends counts once, in every mode; a Zen game raises every total but
never `bestScore`, because a game that cannot end would always win. `piecesPerSecond()` is pieces per
second of play, null while `totalPlayMs` is 0.

`StatsScreen(onBack, store)` shows the title "Statistics", one row per number (label left, value right)
and "Back". The rows are `Games played`, `Best score`, `Total score`, `Lines`, `Singles`, `Doubles`,
`Triples`, `Quads`, `Pieces`, `Play time` and `Pieces per second`, and they scroll. No row is shown until
the store has answered. Whole numbers are plain, without grouping. `playTimeText(ms)` gives whole
minutes, cut off: `34 min` below an hour, `12 h 34 min` from then on. `piecesPerSecondText` gives 2
decimals with a point, rounded half up, and `-` for null. Neither follows the phone's language.

`ScoresScreen(onBack, store, sprintTimes, cheeseTimes)` shows the high score table. With `sprintTimes` or
`cheeseTimes` (the app gives those of its graph), a `PrimaryTabRow` under the title has the tabs "Marathon",
"Sprint" and "Cheese", each only with its store.
It opens on Marathon, the choice survives recreation, and only the chosen tab is composed. A tab label
stays on one line: it shrinks when the font is too large for its tab. A Sprint row is place, time
(`timeText`) and local date, a Cheese row place, time, pieces (`474 pieces`) and local date; an empty table of
either says "No times yet". Until a store has emitted, neither its
rows nor its empty text are shown.
Every cell of every table stays on one line. When the widest texts of the columns do not fit side
by side (a large system font), every column is cut by the same share and its texts shrink to fit
(`TextAutoSize`), so the columns stay aligned. This is worked out before the rows are first shown.

## 11. Navigation

`AiTrisNavHost(navController: NavHostController = rememberNavController(), graph: AppGraph =
LocalContext.current.appGraph(), createFeedback: (View) -> GameFeedback = ::DeviceFeedback)` (tests may
pass their own controller, graph and feedback). Both game routes
give their ViewModel `graph.records`, and `SCORES` shows `graph.highScores`, `graph.sprintTimes` and `graph.cheeseTimes`, `STATS` shows `graph.stats`. The routes are strings
from `object Routes`: `MENU = "menu"`, `GAME = "game"`, `GAME_CONTINUE = "game/continue"`,
`SCORES = "scores"`, `STATS = "stats"`, `SETTINGS = "settings"`. Start destination is `MENU`. Navigation taps are ignored
until the screen has finished opening (only a `RESUMED` destination navigates), so the second tap of a
double tap does nothing. A game route shows only the background until the stored settings have been read,
so a game never starts with settings that change a moment later.

**Continue.** The menu shows "Continue" above "Play" while `graph.hasSavedGame` is true, and no
such button until the store has answered. The place of the button stays free above "Play" also while there is nothing to continue (empty, with nothing to tap or to read out), so that neither the other buttons nor the title move when it appears. "Continue" opens `GAME_CONTINUE`, which loads the saved
game once, draws only the background while loading, and then shows it paused; when there turns out
to be none, it starts a new game. "Quit to menu" keeps the saved game.

**Menu.** The title, then "Continue" (or its free place), "Play", "High scores", "Statistics" and
"Settings". "Statistics" opens `STATS`, and "Back" returns to the menu.
The version stands in the bottom right corner (`v` and the `versionName`), small and very faint
(`Palette.version`), clear of the system bars. Only the menu has it: not the picker and no other screen. A CI build is
`0.1.<run number>`, the number of its release `build-<run number>`; a local build is `0.1.0-local`.

**Mode picker.** "Play" opens `ModePicker` over the menu, part of the menu screen and not a dialog
window: "Choose a mode", a framed group (testTag `"levelGroup"`) of the start level, "Marathon" and "Zen", then "Sprint 40",
"Cheese 100" and "Back" (testTag `"modePicker"`), on the opaque background
color, so that nothing of the menu shows. Its buttons lie where
"Play" was, so a press that goes down before the double tap timeout has passed never clicks, also when
it ends later. Opening and closing it
("Back" or the system Back) changes nothing. Choosing a mode calls `onPlay(mode)`, which, only while
the menu is `RESUMED`, keeps it in the saveable `newGameMode` of the host, calls
`graph.records.onAbandoned()`, not cancellable, and navigates to `GAME`. "Picker open" is `remember`
state, not saveable, so the picker is closed after a game or the death of the process. Back during the
transition into a game returns to the menu, and a menu that comes back before that transition has
ended closes the picker. `GAME_CONTINUE` passes Marathon to
`newGameConfig`, which only matters when nothing could be continued.

**Start level.** The top of the group is "Level" with the number, between a minus and a plus button (56 dp,
described "Lower level" and "Raise level"; the number reads "Starting level N, for Marathon and Zen"). Each
tap changes it by one, when the finger lifts, and the buttons are disabled at 1 and 20. A finger that stays
on a button moves the level by one after 400 ms and then every 100 ms, and its lift adds no further step.
That stops at the limit, and when the finger leaves the button, the press becomes a scroll of the picker,
the picker is left or the app leaves the foreground, and it does not start again by itself. Neither
button starts a game. An early press neither clicks nor repeats, as for every button of the picker. The
host keeps the level in saveable state, filled from
`start_level`. Each step shows at once. It is stored once per tap, and once per hold when the hold has
ended, with the level it ended on. A game chosen before the write has ended still starts
with the level shown. `newGameConfig(mode, previous, startLevel)` gives it to a Marathon or Zen game;
Sprint and Cheese always start at level 1. A game that replaces another ("Restart", "Play again") keeps that game's
start level, and a continued game keeps its own.

**Death of the process.** Android restores the back stack of a killed app, so a game destination can
come back without its game. It must not start another one by itself: the player did not ask for it,
and pausing it would overwrite the saved game. Each game destination has a `GameRouteViewModel`,
which marks the destination's `SavedStateHandle` as soon as it is created. A recreated activity
finds the same ViewModel, and the game goes on as before. A new one that finds the mark knows that
the process (and with it the game) is gone: the app pops back to the menu, which offers "Continue"
if a game is saved. This holds for both game routes, whether the game was paused or over.

## 12. Testing

- JVM unit tests (`./gradlew :app:testDebugUnitTest`) use `kotlin.test` annotations and
  assertions (`import kotlin.test.Test`), backed by JUnit 4.
- Instrumented tests (`./gradlew :app:connectedDebugAndroidTest`) need a running emulator and its serial in `ANDROID_SERIAL` (a Gradle guard rejects real devices);
  see [DEVELOPMENT.md](DEVELOPMENT.md#running-on-the-emulator). Tests of the whole screen use `createAndroidComposeRule<MainActivity>()`;
  tests of one composable in isolation (the HUD, a preview) use `createComposeRule()`.
  Exception: a test that needs the `NavHostController` (navigation tests) or the game ViewModel
  (which is scoped to its navigation back-stack entry) hosts `AiTrisNavHost(navController)` in a
  `createAndroidComposeRule<ComponentActivity>()` with a controller it owns. A test that needs the
  ViewModel also starts the game with `startGameFromMenu()` and reads it with
  `ViewModelProvider(navController.getBackStackEntry(Routes.GAME))`.
- The game screen's frame loop requests frames for as long as the game is PLAYING, so Compose does not become idle while it
  runs. Every instrumented test that shows `GameScreen` must set
  `composeRule.mainClock.autoAdvance = false` first, then drive time explicitly with
  `composeRule.mainClock.advanceTimeByFrame()` / `advanceTimeBy(ms)` before asserting. Never
  work around it by removing the frame loop or using `waitForIdle` with auto-advance on.
- Once the app starts on the menu (#32), a screen test reaches the game with "Play", a wait past
  the double tap timeout and then the mode (`startGameFromMenu()` does this): set
  `autoAdvance = false` before the first click, then `advanceTimeByFrame()` (a few times if needed)
  until `onNodeWithTag("playfield")` exists. Never turn auto-advance back on while the game shows.
- A game started from the screen has a random seed, so its first piece is random. A screen test
  that depends on the piece (for example a rotation, which an O piece never does) must check the
  active piece first and restart until it has a suitable one (bounded loop), or assert something
  every piece satisfies. A test that passes for six pieces out of seven is flaky.
- Anything that needs eyes on a real screen (feel, layout on a phone) is a `human` issue.
