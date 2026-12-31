package dev.stackfall.ui

private const val MS_PER_HUNDREDTH = 10L
private const val HUNDREDTHS_PER_SECOND = 100L
private const val SECONDS_PER_MINUTE = 60L

/** From this time on the HUD has no room for a fraction. */
private const val HUD_TENTHS_END_MS = 10 * 60 * 1_000L

/**
 * [ms] as `m:ss.cc`: minutes without a leading zero and without an upper limit, hundredths cut off,
 * not rounded. Not `String.format`, which follows the phone's language.
 */
internal fun timeText(ms: Long): String {
    val hundredths = ms / MS_PER_HUNDREDTH
    val seconds = hundredths / HUNDREDTHS_PER_SECOND
    val minutes = seconds / SECONDS_PER_MINUTE
    return "$minutes:${twoDigits(seconds % SECONDS_PER_MINUTE)}.${twoDigits(hundredths % HUNDREDTHS_PER_SECOND)}"
}

/**
 * [ms] as the HUD shows it: `m:ss.t` below ten minutes, then `m:ss`, both cut off as in [timeText].
 * Tenths, so that the running time is drawn again at most ten times a second.
 */
internal fun hudTimeText(ms: Long): String {
    val text = timeText(ms)
    return if (ms < HUD_TENTHS_END_MS) text.dropLast(1) else text.substringBefore('.')
}

private fun twoDigits(value: Long): String = value.toString().padStart(2, '0')
