package dev.tonholo.s2c.extensions

internal actual fun Regex.matchesWhole(input: String): Boolean = matches(input)
