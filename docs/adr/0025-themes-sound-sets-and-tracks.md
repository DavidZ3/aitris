# 0025. Themes reach the screens now; sound sets and tracks wait for their second one

Status: Accepted

References: APP.md sections 5, 9 and 10, #259, #119, #40 (dropped light theme), #257 (junk). Builds on ADRs 0004,
0009, 0010, 0011 and 0016.

Implementation: nothing is built yet. The steps are in the pull request of this record (#259).

## Context

The owner wants "different themes, sound effect, and music" later, and support for it now "if needed". So each part was
asked one question: what gets more expensive or risky with every week we wait?

- **Colours.** Six files outside `ui/theme` name `DuskPalette`, in 32 places, and every new screen adds some. Only the game
  screen takes a palette. The buttons use neither: they are lilac because that is Material's default. While there is one
  theme a wrong colour source looks right, so nobody notices it.
- **Sound.** What a screen knows is `GameFeedback`, and that already takes the whole `GameSettings`. The eight
  files are named in two files of `feedback` (`SoundEffects.kt`, `EffectPicker.kt`), the track in one line of `Music.kt`.
  New screens do not add to that.
- We did build for a theme setting once: `ThemeChoice { DUSK, PAPER }` and its key (#105). It was removed unused (#187).

## Decision

### Themes: now

A theme is a `Palette` and nothing else. The current one reaches every screen through a `CompositionLocal`:

```kotlin
// Palette.kt: new are `button` and `buttonText`. `junk` comes with #257. No field has a default.
data class Palette(/* as today */ val button: Color, val buttonText: Color, val junk: Color)

// Theme.kt
val LocalPalette = staticCompositionLocalOf { DuskPalette }

@Composable
fun AiTrisTheme(palette: Palette = DuskPalette, content: @Composable () -> Unit) {
    val scheme = remember(palette) { darkColorScheme(primary = palette.button, onPrimary = palette.buttonText) }
    CompositionLocalProvider(LocalPalette provides palette) { MaterialTheme(colorScheme = scheme, content = content) }
}
```

- **Screens** read `LocalPalette.current`. Parts that take a `palette` parameter (everything in `game`) keep it, because drawing
  code cannot read a local. Only the default of `GameScreen` changes. Nothing outside `ui/theme` names
  `DuskPalette` or a literal colour, except the white of the highlight and the flash. A JVM test reads the sources and checks that.
- **Material colours.** We use two: the fill of a button and its label; the label of a text button is the
  fill. Everything else passes its own colours. Dusk gets Material's present values, `#D0BCFF` and `#381E72`, so nothing looks different.
- **Recomposition.** A static local is not tracked where it is read. Changing it recomposes everything below it, once, when
  the player picks a theme. Tried with a real `Recomposer`: a state change elsewhere ran no reader
  again, a new palette ran each one once. Nothing is read per frame (ADR 0016).
- **What every theme must fulfil.** One test runs over every palette, with these limits (Dusk's values in brackets):
  - Each piece and junk at least 3 to 1 against the well (3.01, T), and each ghost too, as drawn (3.01).
  - Pieces and junk in pairs at least 0.15 apart in Oklab (0.18, O and S; the grey `#8E8E98` of #257 has 0.21).
  - Junk at least 0.10 from each ghost as drawn (0.125). Less is enough here, because a ghost is only an outline.
  - `text`, `textMuted` and `accent` on the background, and `buttonText` on `button`, at least 4.5 to 1 (6.55).
  - White on the background and on the well at least 10 to 1 (16.8): the theme is **dark**.

### Themes: later

- **The shape of the blocks is not part of a theme.** It lives in `drawBlock` and `drawGhost`, called from two
  places, so a theme that wants another shape adds one parameter then. Until someone designs one, we would guess which.
- **A light theme** is more than colours, and was dropped once (#40). These places assume dark: the white highlight and flash, the
  search for the ghost colour, `SystemBarStyle.dark` in `MainActivity`, `darkColorScheme`, and the window background of
  `Theme.AiTris`. The last limit above fails for a light palette and its message names them.
- **Start screen.** Android draws it from the manifest before our code runs, so it stays `#12131F` with the classic icon. That fits every dark
  theme. If it ever has to follow: `SplashScreen.setSplashScreenTheme` (from API 31) stores another one for the next start, by its
  resource name, which then may never change. With a second theme, the start screen stays until the setting is read
  (`setKeepOnScreenCondition`), or the menu would show Dusk for a moment.

### Sound sets: later, with the second set

A set is the eight effects as files with their lengths. All have to be there, so they are constructor parameters:

```kotlin
class Effect(@RawRes val file: Int, val lengthMs: Long)
class SoundSet(val move: Effect, val rotate: Effect, val lock: Effect, val hold: Effect,
               val clear: Effect, val clear4: Effect, val levelUp: Effect, val gameOver: Effect)
internal fun soundFor(event: GameEvent, set: SoundSet): Effect?   // replaces RAW_IDS and soundLengthMs
```

- Which event is heard, and when, stays the same for every set (`EffectPicker`, APP.md section 9).
- `SoundEffects` loads the set when `DeviceFeedback.apply` names it, and nothing while Sound is off. Settings cannot be reached from a game,
  so a change is heard in the next game that is opened, also in a continued one. `apply` with another set during a game
  would still work: the old samples are unloaded, and an effect is silent until its new one has loaded, as today.
- The lengths matter: `Music` waits for our own effects to end. The test that compares them with the files runs over every set.
- Files as in ADR 0011: from `tools/make_sfx.py` or CC0, 16-bit mono WAV at 44.1 kHz, peak at most 0.3.

### Tracks: later, with the second track (#119)

A track is one looping file. `Music` gets `var track: MusicTrack`, and a function in `feedback` gives its file.

- `DeviceFeedback.apply` sets the track before `enabled`. The player is built when it is first needed, so that with Music off none is.
- Another track replaces the player and starts from the beginning. The audio focus, the headphones and the waiting for our own
  sound belong to `Music`, not to the player, and stay as they are.
- All tracks are converted to the same loudness, so the volume stays one constant.
- **Music in the menu** is a wish of its own, not part of this. It needs a second user of `Music` in the menu, told "wanted" instead of a
  `GameStatus`. `OwnStop` already lets one `Music` follow another, with up to a second of silence. It costs battery while the menu is open.

### Settings: later, each with its chooser

- Three independent settings; a theme does not bring its sounds. Keys `theme`, `sound_set`, `music_track`, each holding the name of an enum entry.
  Names never change. A missing, removed or unknown name gives the default, which is what the app shows and plays today. No build ever wrote
  `theme`: the old `setTheme` had no caller.
- The enums live in `data`, next to `GameSettings`. The package that has the content maps them with a `when` without `else` (`paletteOf` in
  `ui.theme`, `soundSetOf` and `trackFile` in `feedback`), so a new entry without content does not compile.
  Tests over "every theme" go over the entries.
- The switches Sound and Music stay. Off is not an entry of the lists, so the choice survives it.

### Size

Everything is in the APK (12 MB today): about 170 KB for a set, 1.4 MB for a track, nothing for a theme. No downloads.

## Alternatives considered

- **Nothing now, also for themes.** No risk of a mistake today. But each screen that #256 to #258 and later ones touch adds places to
  convert and to check by eye, and the buttons would be forgotten.
- **Build all three now, each with a list of one.** It answers the request literally. But a sound set or a track is as cheap to add
  later as now, one entry tests nothing, and the one example we have of this (`ThemeChoice`) was deleted.
- **Pass the palette as a parameter to every screen.** Explicit, and how `game` does it. But it runs through the nav host and each private
  composable, and Material's colours need a second way anyway.
- **Only Material's `ColorScheme`.** One system. But pieces, junk, ghosts, grid and well have no role in it, and the names would mislead.
- **A global `var currentPalette`.** Shortest. Reads would be tracked only if it is a state, and tests could not show two palettes side by side.
- **`compositionLocalOf` instead of the static one.** Recomposes only readers on a change, and pays for tracking on
  every read. A theme changes perhaps a few times in the life of an installation.
- **Buttons in `accent`.** No new fields, and a theme would look more of a piece. But it changes how the app looks today, which
  is for the owner to decide. It is then a change of two values.
- **A `Theme` type around `Palette`, a Material scheme and a block style.** Room to grow. Today it would hold one thing we need.

## Consequences

- Adding a dark theme is one `Palette` value, plus the setting the first time. The compiler asks for every colour, and the test says whether it can be played.
- Two ways to get the colours stay side by side: the local for screens, the parameter for what draws. The rule above says which.
- A screen shown in a test without `AiTrisTheme` gets Dusk from the default of the local, so the existing tests stay. It would also hide a missing
  `AiTrisTheme`, but there is one root.
- The limits protect from unplayable themes, not from ugly ones, and say nothing about colour blindness.
- Until #119 or a second sound set, a player with Sound or Music off still has the samples and the track loaded during a game, as today.
