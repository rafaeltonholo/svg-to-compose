package dev.tonholo.s2c.gradle.dsl.source

import org.gradle.api.Action
import org.gradle.api.file.Directory

/** Inputs for one icon processor. Remote inputs are validated but not downloaded yet. */
interface SourceConfiguration {
    /** Adds a local [directory] of SVG or Android vector XML files. */
    fun directory(directory: Directory)

    /** Declares a single remote SVG or XML file at [url]. */
    fun url(url: String)

    /** Declares a remote ZIP archive of icons at [url]. */
    fun zip(url: String)

    /** Declares an icon font using CSS or a font file and mapping. */
    fun font(configure: Action<FontSourceConfiguration>)
}
