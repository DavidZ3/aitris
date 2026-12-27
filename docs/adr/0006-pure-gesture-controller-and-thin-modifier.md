# 0006. Gesture recognition as a pure `GestureController` plus a thin modifier

Status: Accepted

References: PLAN.md "Risks", APP.md section 8, issues #28, #55, #81, #139, #156.

## Context

Telling a tap from a drag from a flick decides how the game feels, and the thresholds will be tuned.
Compose's pointer APIs are coroutine based and need a device to exercise.

## Decision

- `input/GestureController.kt` is plain Kotlin with no Android imports: `onDown`, `onMove`, `onUp`,
  `onCancel` take pixel coordinates and millisecond times and return `List<Input>`. Thresholds are
  dp constants converted with the density passed in (step distances are multiples of the cell width).
  It holds per-gesture state (start point, axis lock, anchor for column steps, soft-drop start time,
  whether Hold already fired, velocity samples in a 120 ms window).
- `input/GestureModifier.kt` provides `Modifier.gameGestures(cellWidthPx, onInput)`: `pointerInput`
  plus `awaitEachGesture`, one fresh controller per gesture, first pointer only, uptime as the clock,
  and `onCancel()` in a `finally` so a held soft drop is always released. Batched `historical` points are
  fed to `onMove` (oldest first) before each current point.

## Recognition rules (#156)

The first playtest on a high-density phone found swipes unresponsive: the flick speed was too high,
the speed was a mean that a rest or a slow-down diluted, and hold needed a speed for no reason.

- **Distance for hold.** Hold fires during the move at a fixed upward distance. Nothing else uses an
  upward swipe, so no speed test is needed.
- **Speed and time for hard drop.** Hard drop needs a short distance and a lower speed, measured as
  the largest mean speed to the lift point from samples at least 40 ms old. A soft drop held for
  300 ms is committed as a slow drop and its lift never hard-drops. A misfired hard drop costs a
  piece and a missed one only a retry, so both guards stay.
- **Short first step, hysteresis.** The first column step is shorter than the later ones, and the
  anchor moves by exactly one step, so reversing takes a full step.

## Alternatives considered

- **Compose's built-in detectors (`detectDragGestures`, `detectTapGestures`, `VelocityTracker`).**
  Less code, but they compete for the same pointer stream, their thresholds are not ours, and the
  combination (axis lock, column stepping, flick on release) still needs custom logic.
- **Recognition inside the engine.** Keeps "feel" in one place, but the engine would learn about
  pixels and density, which are UI concerns.
- **Android `GestureDetector`.** View-based, and not unit-testable without Robolectric.
- **A pure distance rule for hard drop (no speed).** Simplest and most sensitive, but a slow drop
  that travels far would hard-drop on the lift.
- **Speed as the mean over the last 100 ms.** The previous rule. A rest before the swipe, or a
  slow-down before the lift, lowered it, so the same swipe worked one time and not the next.
- **A user setting for sensitivity.** Moves the tuning work to the player and needs settings wiring
  that does not exist yet; fix the defaults first.

## Consequences

- `GestureControllerTest` covers the thresholds with synthetic touch sequences on the JVM (the
  largest app test file); the modifier is covered on the emulator (`GameGesturesModifierTest`,
  `GameGesturesTest`).
- The controller needs measured sizes, so the modifier ignores gestures until `cellWidthPx >= 1`
  and the area is at least 10 px wide (#81 fixed a hang on zero width).
- The modifier restarts when `cellWidthPx` changes (`pointerInput(cellWidthPx)`), cancelling a
  gesture in progress.
- Thresholds are compile-time constants; making them settings would need a constructor change.
