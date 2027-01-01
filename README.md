<h1 align="center">AiTris</h1>

<p align="center">
  A falling-block puzzle game for Android, played with swipes and taps.
</p>

<p align="center">
  <a href="https://github.com/DavidZ3/aitris/releases/latest/download/aitris.apk"><img src="docs/images/download.svg" width="280" alt="Download for Android"></a>
</p>

<p align="center">
  <img src="docs/images/marathon.png" width="30%" alt="Marathon: a tidy stack with one open column, and a long cyan piece falling into it to clear four rows">
  &nbsp;
  <img src="docs/images/sprint.png" width="30%" alt="Sprint: the running time at the top, and 17 lines left in the ring beside the board">
  &nbsp;
  <img src="docs/images/cheese.png" width="30%" alt="Cheese: gray rows of junk with one hole each, colored pieces on top, and 58 rows left">
</p>

## Modes

- **Marathon:** the level goes up every 10 lines. Start at any level from 1 to 20.
- **Sprint:** clear 40 lines against the clock.
- **Cheese:** dig through 100 rows of junk against the clock.
- **Zen:** stays at the level you choose, with no game over.

## Features

- Swipe and tap controls with adjustable sensitivity
- Hold, and an outline where the piece will land
- The next five pieces on the left or right, or three at the top
- T-spins, combos, back-to-back and full clear bonuses
- High scores, best times and statistics
- Saves your game when you leave
- Music, sound effects and vibration, each with its own switch
- No ads, no account, works offline

## Controls

| Gesture | Piece |
|---|---|
| Swipe left or right | Moves |
| Tap | Turns (on the left third of the screen, the other way) |
| Swipe down and hold | Falls faster |
| Flick down | Drops at once |
| Swipe up | Goes on hold, or swaps with the held one |

## Install on your phone

For Android 8.0 and newer.

1. [Download `aitris.apk`](https://github.com/DavidZ3/aitris/releases/latest/download/aitris.apk) on your phone and open it.
2. If Android asks, allow your browser to install apps.
3. Tap **Install**.

Update the same way. Your scores and your saved game stay.

## For developers

[![CI](https://github.com/DavidZ3/aitris/actions/workflows/ci.yml/badge.svg)](https://github.com/DavidZ3/aitris/actions/workflows/ci.yml)

Kotlin and Jetpack Compose, with the game rules in a separate module free of Android code.

[Build and test](docs/DEVELOPMENT.md) · [Architecture](docs/ARCHITECTURE.md) · [Game rules](docs/ENGINE.md) · [App](docs/APP.md) · [Plan](PLAN.md) · [Issues](https://github.com/DavidZ3/aitris/issues)

Music: "Level 1" by Juhani Junkala, from [5 Chiptunes (Action)](https://opengameart.org/content/5-chiptunes-action), CC0. [All sources](docs/ASSETS.md).
