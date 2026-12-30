package dev.tonholo.s2c.extensions

/**
 * Returns `true` when this pattern matches all of [input], on every target.
 *
 * On Kotlin/JS, [Regex.matches] takes the first alternative that matches and
 * does not backtrack to reach the end of the input, so `a|ab` rejects `ab`.
 */
internal expect fun Regex.matchesWhole(input: String): Boolean
