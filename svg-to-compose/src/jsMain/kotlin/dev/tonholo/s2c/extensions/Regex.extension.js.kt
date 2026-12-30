package dev.tonholo.s2c.extensions

/**
 * The end anchor forces the backtracking that [Regex.matches] skips here. The
 * group is non-capturing, so capture numbering and backreferences are unchanged.
 */
internal actual fun Regex.matchesWhole(input: String): Boolean =
    Regex("(?:$pattern)$", options).matches(input)
