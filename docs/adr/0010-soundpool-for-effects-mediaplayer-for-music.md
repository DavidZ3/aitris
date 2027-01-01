# 0010. `SoundPool` for sound effects, `MediaPlayer` for music

Status: Accepted

References: APP.md section 9, #107, #39, #118, #165, #167, #182.

Implementation: `SoundEffects` (#107) and `Music` (#118) are wired through `DeviceFeedback` (#39). One action
makes one sound (`EffectPicker`, APP.md section 9): a lock that clears rows plays the clear only. Effects count as our own
audio for the `isMusicActive` check.

See also: [0025](0025-themes-sound-sets-and-tracks.md) says how more sound sets and tracks fit in later, and
[0026](0026-voice-lines.md) how a voice is heard as well as the one sound of an action.

## Context

Effects are eight short WAVs that must start within a frame of the event, sometimes several at once
(a lock and a clear in the same frame). Music is one long looping OGG track that pauses with the game.

## Decision

- `feedback/SoundEffects.kt`: one `SoundPool` (4 streams, `USAGE_GAME`, `CONTENT_TYPE_SONIFICATION`),
  all eight `R.raw.sfx_*` loaded in `init` with the load listener registered first, played only once
  loaded and only when `enabled`. The event-to-sound mapping is a pure function `soundFor(event)`
  (tested on the JVM, `SoundEffectsTest`). `release()` when the screen leaves.
- `feedback/Music.kt` (#118): one looping `MediaPlayer` for `R.raw.music_level1` at volume 0.5,
  playing only while enabled, the game is PLAYING and the screen is RESUMED (pure decision
  `musicShouldPlay`), resuming from the same position. It holds the audio focus while it plays and
  asks for it only when no other app is playing, so the owner's podcast is never stopped (#165). It
  stops when headphones are unplugged (#167), and stays silent when that happens while a phone call has it
  paused (#182).

## Alternatives considered

- **`MediaPlayer` for everything.** One API, but high start latency and one decoder per player.
- **`AudioTrack` or Oboe/AAudio with our own mixer.** Lowest latency and full control, but native code
  or a mixer to write and test for eight blips.
- **ExoPlayer/Media3 for music.** Better streaming and gapless playlists; a large dependency for one
  local looping file.
- **`SoundPool` for music too.** One audio object and one lifecycle to manage. But `SoundPool`
  decodes each sample fully into memory and is limited to short clips (about 1 MB of decoded audio
  per sample on many devices), and it has no pause-and-resume-at-position for a long track.
- **Always request the audio focus.** Simple, but stops the owner's podcast when a game starts.
- **Duck the other app or play over it.** The player hears the game track, mixed into whatever they
  chose to listen to.
- **Poll until the other app stops.** The music would return by itself; needs a timer while playing.

## Consequences

- Two lifecycles to manage on the screen (`release()` on dispose for both), plus the music's
  dependence on the lifecycle state. `DeviceFeedback` (`feedback/GameFeedback.kt`, #169) owns `Music` and
  `SoundEffects`, so the screen releases one object.
- An effect requested before its sample loads is skipped silently (by design).
- Accepted cost of the focus rule: after another app stops, the game stays silent until the next
  moment that would start the track (APP.md section 9).
- `SoundPool` and `MediaPlayer` cannot run in JVM tests, so tests cover the pure decisions and an
  instrumented test covers the player (#118).
