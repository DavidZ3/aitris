# 0025. Themes reach the screens now; sound sets and tracks wait for their second one

Status: Accepted

References: APP.md sections 5, 9 and 10, #259, #119, #40 (dropped light theme), #257 (junk). Builds on ADRs 0004,
0009, 0010, 0011 and 0016.

Implementation: the themes part is done (#263, #268 and the PR that closes #259). Sound sets and tracks wait, see below and #119.

## Context

The owner wants "different themes, sound effect, and music" later, and support for it now "if needed". So each part was
asked one question: what gets more expensive or risky with every week we wait?

- **Colours.** Seven files outside `ui/theme` name `DuskPalette`, in 33 places, and every new screen adds some. The
  buttons do not even use it: they are lilac because that is Material's default. While there is one theme a wrong
  colour source looks right, so nobody notices it.
- **Sound.** What a screen knows is `GameFeedback`, and that already takes the whole `GameSettings`. The eight
  files are named in two files of `feedback`, the track in one line of `Music.kt`. New screens do not add to that.
- We did build for a theme setting once: `ThemeChoice { DUSK, PAPER }` and its key (#105). It was removed unused (#187).

## Decision

### Themes: now

A theme is a `Palette` and nothing else. The current one reaches every screen through a `CompositionLocal`:

```kotlin
// Palette.kt: `button` and `buttonText` are new, `junk` comes with #257. No field has a default.
data class Palette(/* as today */ val button: Color, val buttonText: Color, val junk: Color)

// Theme.kt
val LocalPalette = staticCompositionLocalOf { DuskPalette }

@Composable
fun AiTrisTheme(palette: Palette = DuskPalette, content: @Composable () -> Unit)   // provides both, remembers the scheme
```

- **Screens** read `LocalPalette.current`. What takes a `palette` parameter (everything in `game`) keeps it, because drawing
  code cannot read a local. Only the default of `GameScreen` changes.
- **Material's colours.** An enabled button uses `primary` and `onPrimary`, and a text button `primary` for its label. A
  disabled one uses `onSurface` and `onSurfaceVariant`. These four get `button`, `buttonText`, `text` and `textMuted`. Every other
  component we use is given its colours. Dusk has Material's own values, `#D0BCFF` and `#381E72`, so nothing looks different.
- **Guard.** A JVM test, `ColorSourcesTest`, reads the sources. Outside `ui/theme` nothing may name `DuskPalette`, read
  `MaterialTheme.colorScheme`, call `Color(...)` or use a constant such as `Color.White`, except a short list with reasons (the highlight of a block, the flash, the transparent
  system bars). It also lists the Material components in use, so that whoever adds one looks at the colours it takes.
- **Recomposition.** A static local is not tracked where it is read. Changing it recomposes everything below it, once, when the
  player picks a theme. Tried with a real `Recomposer`: a state change elsewhere ran no reader again, a new palette ran each
  one once. Nothing is read per frame (ADR 0016).

**What every theme must fulfil.** One test runs over every palette:

| Limit | Dusk | Why this value |
|---|---|---|
| Each piece and junk on the well: 3 to 1 | 3.01 (T) | WCAG's limit for shapes, and already our rule for ghosts. A ghost then has it too: it falls back to the full colour of its piece (`GhostContrastTest`) |
| `text`, `textMuted`, `accent` and `button` on the background, `text` on the well, `buttonText` on `button`: 4.5 to 1 | 6.55 (`textMuted`) | WCAG's limit for text. `button` is text as well, the label of "Back", and the countdown lies over the well |
| White on the background and on the well: 4.5 to 1 | 16.8 (well) | The same limit for what is always white: the clock and battery symbols, and the flash. So a theme is dark |
| Any two of the pieces and junk: 0.15 apart in Oklab | 0.18 (O and S) | Just under two sets made to be told apart, Okabe-Ito and Dracula (both 0.16). Pastel sets fail: two colours of Catppuccin are 0.09 apart |

### Themes: later

- **The shape of the blocks is not part of a theme.** It lives in `drawBlock` and `drawGhost`, called from two
  places, so a theme that wants another shape adds one parameter then. Until someone designs one, we would guess which.
- **A light theme** is more than colours, and was dropped once (#40). These assume dark: the white highlight and flash, the search for the
  ghost colour, `SystemBarStyle.dark`, `darkColorScheme`, and the window background of `Theme.AiTris`. The third limit says so when it fails.
- **Start screen.** Android draws it before our code runs. It stays as it is, which fits every dark theme. With a second theme it
  also has to stay until the setting is read (`setKeepOnScreenCondition`), or the menu would show Dusk for a moment.

### Sound sets: later, with the second set

A `SoundSet` has one constructor parameter for each of the eight effects, each a file with its length. It replaces the three
lists of today (`soundFor`, `RAW_IDS`, `soundLengthMs`).

- Which event is heard, and when, is the same for every set (`EffectPicker`). Moves can follow each other every 80 ms and four
  sounds play at once, so a move has to be short (30 ms today).
- `DeviceFeedback.apply` names the set, and nothing is loaded while Sound is off. Settings cannot be reached from a game, so a
  change is heard in the next game that is opened, also in a continued one.
- The test of the lengths, which the waiting of the music relies on, runs over every set. The files follow ADR 0011.
- Voice lines are no part of a set ([0026](0026-voice-lines.md)).

### Tracks: later, with the second track

A `MusicTrack` is one looping file; all are converted to the same loudness. `DeviceFeedback.apply` sets it, and another track starts from
the beginning. Music in the menu is a wish of its own, and not prepared. The details are in #119, with one trap: today "no
player" means "failed or released, stay silent", which a player built on demand would break.

### Settings: later, each with its chooser

- Three independent settings; a theme does not bring its sounds. The voice is a fourth, with its own switch ([0026](0026-voice-lines.md)). Keys `theme`, `sound_set`, `music_track`, each holding the name of an
  enum entry that never changes. A missing, removed or unknown name gives the default, which is what the app shows and
  plays today. No build ever wrote `theme`.
- The enums live in `data`. The package that has the content maps them with a `when` without `else`, so an entry without
  content does not compile. Tests over "every theme" go over the entries.
- The switches Sound and Music stay, so a choice survives being switched off.

Everything is in the APK (12 MB today): about 170 KB for a set, 1.4 MB for a track, nothing for a theme. No downloads.

## Alternatives considered

- **Nothing now, also for themes.** No risk of a mistake today. But each new screen adds places to convert and to check by eye.
- **Build all three now, each with a list of one.** It answers the request literally. But a sound set or a track is as cheap to
  add later as now, one entry tests nothing, and the one example we have of this (`ThemeChoice`) was deleted.
- **Pass the palette as a parameter to every screen.** Explicit, and how `game` does it. But it runs through the nav host and each
  private composable, and Material's colours need a second way anyway.
- **Only Material's `ColorScheme`.** One system. But pieces, junk, ghosts, grid and well have no role in it.
- **`compositionLocalOf` instead of the static one.** A change recomposes only the readers, and every read pays for the
  tracking. A theme changes perhaps a few times in the life of an installation.
- **Buttons in `accent`.** No new fields. But it changes how the app looks today, which is for the owner to decide. It is then a change of
  two values.
- **A `Theme` type around `Palette`, a Material scheme and a block style.** Room to grow. Today it would hold one thing we need.

## Consequences

- Adding a dark theme is one `Palette` value, plus the setting the first time. The compiler asks for every colour, and the test
  says whether it can be played. It does not say whether it is beautiful, and nothing about colour blindness.
- Two ways to get the colours stay side by side: the local for screens, the parameter for what draws.
- A screen shown in a test without `AiTrisTheme` gets Dusk from the default of the local, so the existing tests stay.
- Until there is a second set or track, a player with Sound or Music off still has both loaded during a game, as today.
