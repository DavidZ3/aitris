# 0026. A voice says at most one thing about a lock, through a seam of its own

Status: Accepted

References: ENGINE.md sections 12, 14.4 and 16, APP.md section 9, #266. Builds on ADRs 0007, 0009, 0010 and 0016, and adds a fourth choice to
[0025](0025-themes-sound-sets-and-tracks.md).

Implementation: the rule and the seam are in `feedback`. There are no files, no player and no setting, so nobody speaks yet.

## Context

The owner wants voice lines later ("tspin double, tetris, full clear") and the architecture for them now. Three things stood in the way:

- The engine did not report a full clear. It does since part 1 of #266 (`FullClear`).
- `EffectPicker` chooses one sound for each action and drops T-spins. A voice is heard as well as the effect, not in its place.
- The music waits for our own sounds. Before it asks for the audio focus it checks `isMusicActive`, which also counts our effects, and only
  a sound it knows of is waited for. A voice lasts about a second, longer than any effect (0.7 s).

## Decision

### What is said

`CalloutPicker` (pure, tested on the JVM) gets every event and turns those of one lock into at most one `Callout`: a `Feat`, and whether it
was back to back.

1. **Full clear**, whatever cleared the rows.
2. **T-spin**, mini or full, with the number of rows: none, one, two, three.
3. **Four rows.** The line for it is "Tetris": that is the owner's word, and this is a personal build. The code keeps its own word, `QUAD`.

A T clears at most three rows, so 2 and 3 never meet. **Back to back** never comes alone and never hides the name of the clear. It is a flag on
it, and a voice that has no words for it ignores the flag. A full clear does not carry it, because "back to back full clear" would mean two
full clears in a row. One to three plain rows say nothing.

- **No combo:** it counts up with every clear in a row, so the voice would talk over most of a good run and need a file for each number.
- **No level up:** it is no feat of this lock, it has an effect of its own, and only Marathon knows it.

**When.** With the event that ends the lock, as in `EffectPicker`: `Spawned`, or `GameOver(GOAL_REACHED)`, because the lock that wins is the
best one to talk about. A game that is lost says nothing, also when its last lock cleared four rows. New junk and an emptied Zen board change
nothing. All events of a lock come in the same tick, so there is no timer.

### The seam

```kotlin
interface Speaker {
    fun say(callout: Callout): Long   // its length in ms; cuts off what is still being said. 0: no words, nothing changed
    fun silence()                     // at once
    fun release()
}
```

`DeviceFeedback` has a `Speaker?`. Today it is null, and then the picker is not even asked: the cost is one null check for each event, and
nothing per frame (ADR 0016).

- **Voice and effect start together.** The voice does not wait for the effect, which would need a timer and something to cancel on a pause.
- **A new callout cuts off the one before.** A fast player clears twice within a second, and the voice should speak of what just happened.
  There is no queue. A lock without a callout cuts off nothing.
- **Silence** follows the rules of the effects: nothing is said while paused or not resumed, and what is being said is cut off by a pause, a new
  game, leaving the game, and turning the Sound setting off. That last one only cuts: the voice has its own switch and is heard with Sound
  off too. A callout from before a pause is not made up for afterwards.
- **While the music waits for our own sound, nothing is said**, as for effects, and not later either.

### Voice and music

`say` returns the length, and `DeviceFeedback` passes it to `Music.onOwnEffect`. So the music knows of a voice what it knows of an effect.
Whether a second is too long for that was the open question:

- The music asks for the focus only when a game begins or goes on. Each of these comes after a cut: a pause cuts, a new game cuts (the screen
  reports "not resumed" first), and leaving the game releases. After a cut only what is left in the mixer counts, at most `EFFECT_TAIL_MS`
  (0.5 s). **The length of a voice therefore delays nothing.**
- **The condition is that `silence()` silences at once.** `SoundPool.stop` does. A player that goes on for longer, like speech from the system
  (`TextToSpeech`) or a `MediaPlayer` (1 s, `OWN_TAIL_MS`), would still read as another app when the wait is over, and the music would
  stay off for the whole game. Whoever wants one has to measure its tail and give `Music` a time for it.
- Where no cut comes first, the length keeps the music waiting until the voice is over, and effects are held back for as long. No path in the app
  does that today; the test `aVoiceThatIsNotCutOffDoesNotKeepTheMusicOff` holds the calculation.

### Later, with the files

Expected, to be confirmed when there is something to hear:

- **Player:** a `SoundPool` of its own with one stream. One stream gives "the new one cuts off the old one" for free, and the moves and rotations
  of a fast player cannot push the voice out, as they could in the pool of the effects (four streams, the oldest goes first).
- **Files:** mono, 16 bit, 44.1 kHz, in the APK, at most about 1.5 s. A longer one still talks when the game
  has moved on. `SoundPool` keeps at most about 1 MB of decoded sound of one file, which is 11 s. Ten files of a second are 0.9 MB in memory. A test compares the length `say` returns with the
  file, as for the effects. Where the recordings come from needs a decision like ADR 0011.
- **The voice is its own choice,** not part of a sound set (this is decided): a setting `voice` beside Sound and Music. A sound set has beeps in another style, a voice has a
  speaker and a language, and someone may want the one without the other. Whether there is a choice of voices, and the default, is open.
- **Where the switch goes in.** `Speaker` gets a `var enabled: Boolean`, as `SoundPlayer` has, and `DeviceFeedback.apply` one line that sets it
  from the setting. That line belongs to the switch and not here, because there is no setting yet that it could read. Turned on for the first time, the speaker
  loads its files, so nothing is loaded while the voice is off. Turned off, it is cut off, as Sound is.
- **Volume:** the music is not turned down for the voice unless it cannot be understood. That can only be heard.
- **The rule itself** is a first version made without hearing it. If minis without rows turn out to be too much, a voice can leave them out
  (`say` returns 0).

## Alternatives considered

- **Wait for the files.** Nothing would be unused. But the full clear needed the engine anyway, and the trap with the music is easier to look at
  now than with a bug report. What was left is one small class and one interface.
- **The voice as one more effect** in `EffectPicker` and `SoundPlayer`. No new type. But then it takes the place of the effect, or the picker returns lists, and every
  sound set would have to say something.
- **The engine says what the callout is.** One event for the voice. But which words win is presentation, and the engine has none (ADR 0001).
- **An entry for each back to back clear** (`BACK_TO_BACK_QUAD` and so on). No flag, and the compiler asks for a file for each. But that is six more entries
  that most voices would map to the plain ones.
- **Say it as soon as the rows clear.** No holding back. But the full clear and the end of the game come later in the same tick, so it would be taken
  back again.
- **A queue of callouts.** Nothing gets lost. But the voice falls behind, and a pause would have to clear it.
- **A `Speaker` that does nothing** in place of null. No null check, but the picker would run for nobody.

## Consequences

- A voice is one class that implements `Speaker`, its files, and a setting with `enabled` and its line in `apply`. `GameEvent`, `CalloutPicker`, the
  rest of `DeviceFeedback` and every screen but Settings do not change. A `when` over `Feat`
  without `else` makes the compiler ask for every line.
- `CalloutPicker` and the branch in `DeviceFeedback` run only in tests until then.
- A full clear with four rows has the effect of four rows; there is no effect of its own for it, and no haptic.
- Callouts can get lost: within half a second after a game goes on, and when the next one comes at once. That is meant.
