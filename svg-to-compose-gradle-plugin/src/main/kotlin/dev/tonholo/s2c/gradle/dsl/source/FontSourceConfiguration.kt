package dev.tonholo.s2c.gradle.dsl.source

/** Configure one icon font with [css] (preferred) or both [file] and [mapping]. */
interface FontSourceConfiguration {
    /** Declares the stylesheet containing the font face and glyph rules. */
    fun css(url: String)

    /** Declares the font file to use with [mapping]. */
    fun file(url: String)

    /** Declares the glyph-to-name mapping for [file]. */
    fun mapping(url: String)
}
