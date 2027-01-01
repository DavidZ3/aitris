<h1 align="center">AiTris</h1>

<p align="center">
  A falling-block puzzle game for Android that you play with swipes and taps.<br>
  Turn the pieces, fill the rows, and keep the stack low.
</p>

<p align="center">
  <img src="docs/images/marathon.png" width="300" alt="A Marathon game in progress: a tall, colorful stack with one open column on the right, and a long cyan piece on its way down to fill it">
</p>

<p align="center">
  <a href="#install-on-your-phone"><b>Install</b></a> &nbsp;·&nbsp;
  <a href="#how-to-play"><b>How to play</b></a> &nbsp;·&nbsp;
  <a href="#for-developers"><b>For developers</b></a>
</p>

## Four ways to play

- **Marathon:** the classic. The pieces fall faster as you clear lines, and you play until the stack reaches the top.
- **Zen:** no speeding up and no game over. If the stack gets too high, the board empties and you carry on.
- **Sprint 40:** clear 40 lines as fast as you can, against the clock. The game counts down the lines you have left.
- **Cheese 100:** dig through 100 rows of junk that push up from below, each with a single hole, against the clock.

In Marathon and Zen you choose the level you start at, from 1 to 20.

<p align="center">
  <img src="docs/images/menu.png" width="144" alt="The menu with Continue, Play, High scores, Statistics and Settings">
  <img src="docs/images/modes.png" width="144" alt="The mode picker: the starting level, set to 5, with Marathon and Zen, then Sprint 40 and Cheese 100">
  <img src="docs/images/sprint.png" width="144" alt="A Sprint in progress, with the running time and 19 lines left at the top">
  <img src="docs/images/cheese.png" width="144" alt="A Cheese game in progress: rows of gray junk with one hole each, colored pieces on top, and 58 rows left">
  <img src="docs/images/statistics.png" width="144" alt="The statistics screen with games played, lines, pieces and play time">
</p>

And besides that:

- **Made for your thumb.** There are no buttons on the board. Swipe and tap anywhere below the top bar, and set the swipe sensitivity: low, normal or high.
- **See what is coming.** The next five pieces beside the board (left or right, or three in a top bar), a piece to keep for later, and an outline where the falling piece will land.
- **Stop any time.** A paused game waits for you in the menu, also after you close the app.
- **Your numbers.** High scores, best Sprint and Cheese times, and statistics over the games you finish.
- **Sound, music and vibration,** each with its own switch. If you are listening to something else, the game's music stays quiet.
- **Easy on the battery.** Nothing is redrawn while nothing on the screen changes.
- **No ads, no account, no internet.** The app cannot go online at all. Everything stays on your phone.

## How to play

Fill a row from side to side and it disappears. The more rows you clear at once, the more points you get. A full clear, which leaves the board empty, is worth a bonus of 800 to 3,200 points times the level ([the rules](docs/ENGINE.md#12-scoring-and-levels)).

| Do this | And the piece |
|---|---|
| Swipe left or right | moves, column by column with your finger |
| Tap | turns clockwise |
| Tap on the left third of the screen | turns the other way |
| Swipe down and hold | falls faster until you let go |
| Flick down | drops to the bottom at once |
| Swipe up | is kept for later, or swapped with the one you kept (once per piece) |

You can slide a piece sideways and pull it down in one go, without lifting your finger.

## Install on your phone

You need a phone with Android 8.0 or newer. The game is not in an app store, so you install it from here:

1. On the phone, open the [latest build](https://github.com/DavidZ3/aitris/releases/latest) and tap `aitris.apk`, or [download it directly](https://github.com/DavidZ3/aitris/releases/latest/download/aitris.apk).
2. The first time, Android asks whether your browser or file manager may install apps. Allow it.
3. Tap **Install**.

To update, do the same again. Your scores and your saved game stay.
Installing from a computer and other routes are in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md#other-ways-to-install).

## For developers

[![CI](https://github.com/DavidZ3/aitris/actions/workflows/ci.yml/badge.svg)](https://github.com/DavidZ3/aitris/actions/workflows/ci.yml)

AiTris is written in Kotlin with Jetpack Compose. The rules of the game live in a plain Kotlin module
without any Android code, and the app draws the board on a Compose `Canvas`.

You need Android Studio. On Windows, in PowerShell:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug
```

[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) has the rest: Git Bash, the tests, the emulator and installing over USB.

| Read | About |
|---|---|
| [PLAN.md](PLAN.md) | The idea and the plan |
| [docs/ENGINE.md](docs/ENGINE.md) | The rules of the game, in detail |
| [docs/APP.md](docs/APP.md) | The app: screens, gestures, sound, storage |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | How the parts fit together, with the [decisions](docs/adr/README.md) behind them |
| [docs/ASSETS.md](docs/ASSETS.md) | Where the music and the sounds come from |

Work is tracked in [issues](https://github.com/DavidZ3/aitris/issues) and [milestones](https://github.com/DavidZ3/aitris/milestones).

The music is "Level 1" by Juhani Junkala, from the [5 Chiptunes (Action)](https://opengameart.org/content/5-chiptunes-action) pack (CC0).
