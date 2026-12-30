package dev.tonholo.s2c.parser

import dev.tonholo.s2c.emitter.FormatConfig
import dev.tonholo.s2c.extensions.matchesWhole
import dev.tonholo.s2c.parser.config.TemplateConfig

/**
 * Configuration parameters for the Parser class.
 *
 * @property pkg The package name that the generated code is going to be in
 * @property theme The Compose theme. If the full qualifier is not provided,
 * you'll need to add the import to your code after generated.
 * E.g: `dev.tonholo.myapp.theme.MyAppTheme`
 * @property optimize if `true`, executes an SVG/AVG optimization before generating
 * the Compose Icon code
 * @property receiverType The type of the class or object that will be used as a receiver
 * for the extension Icon property in the generated code.
 *
 * E.g.: When passed a value as `MyIcons.Filled`, the icon result will be:
 * ```kotlin
 * val MyIcons.Filled.IconName: ImageVector get() = <implementation>
 * ```
 * For best results, add the full qualifier on this option, otherwise you'll need to add
 * the import to the generated code since we can't identify which is the package of the
 * receiver type.
 * @property addToMaterial if `true`, icons will be added to the Material-UI icon set
 * E.g:
 * ```kotlin
 * import androidx.compose.material.icons.Icons
 * val Icons.Filled.MyIcon: ImageVector get() = <implementation>
 * ```
 * @property kmpPreview if `true`, a KMP compatible `@Preview Composable` function will be
 * generated for the parsed icon.
 * @property noPreview if `true`, no `@Preview Composable` function will be generated for
 * the parsed icon.
 * @property makeInternal if `true`, the generated icon will be set as `internal`, hiding it
 * from outside modules
 * @property minified if `true`, minifies the output removing all generated comments and
 * inlining the path functions parameters
 * @property exclude regex to exclude some icons from the parsing
 * @property excludeDir regex matched against directory segments in a file's path.
 * Files whose path contains a matching directory are excluded.
 * @property keepTempFolder if `true`, the [dev.tonholo.s2c.Processor] won't request to
 * delete the temp folder. Useful when running parallel execution.
 * @property formatConfig optional formatting configuration for code emission.
 * When `null`, the processor will attempt to resolve formatting from `.editorconfig`.
 * @property formatOverrides optional partial overrides applied on top of the resolved
 * [FormatConfig]. Use this to let CLI flags override individual fields while still
 * inheriting unspecified values from `.editorconfig`.
 * @property template optional template configuration for output customization.
 * When `null`, the processor will attempt auto-discovery of `s2c.template.toml`.
 * @property excludePatterns independent regex patterns excluding icons by file name.
 * Evaluated individually so full-match backtracking and per-pattern capture references
 * remain isolated. Takes effect alongside [exclude].
 * @property excludeDirPatterns independent regex patterns matched against directory segments
 * in a file's path. Evaluated individually so full-match backtracking and per-pattern capture
 * references remain isolated. Takes effect alongside [excludeDir].
 */
data class ParserConfig(
    val pkg: String,
    val theme: String,
    val optimize: Boolean,
    val receiverType: String?,
    val addToMaterial: Boolean,
    val kmpPreview: Boolean,
    val noPreview: Boolean,
    val makeInternal: Boolean,
    val minified: Boolean,
    val exclude: Regex? = null,
    val excludeDir: Regex? = null,
    val keepTempFolder: Boolean = false,
    val formatConfig: FormatConfig? = null,
    val formatOverrides: FormatConfig.Overrides? = null,
    val template: TemplateConfig? = null,
    val excludePatterns: List<Regex> = emptyList(),
    val excludeDirPatterns: List<Regex> = emptyList(),
) {
    /**
     * All effective file exclusion patterns, resolving [excludePatterns] and the
     * single-pattern [exclude] regex without duplicating a shared instance.
     */
    val effectiveExcludePatterns: List<Regex>
        get() = resolveExclusionPatterns(single = exclude, patterns = excludePatterns)

    /**
     * All effective directory exclusion patterns, resolving [excludeDirPatterns] and
     * the single-pattern [excludeDir] regex without duplicating a shared instance.
     */
    val effectiveExcludeDirPatterns: List<Regex>
        get() = resolveExclusionPatterns(single = excludeDir, patterns = excludeDirPatterns)

    /**
     * Returns `true` when [fileName] matches any configured file exclusion pattern.
     */
    fun isFileExcluded(fileName: String): Boolean =
        effectiveExcludePatterns.any { it.matchesWhole(fileName) }

    /**
     * Returns `true` when [directoryName] matches any configured directory exclusion pattern.
     */
    fun isDirectoryExcluded(directoryName: String): Boolean =
        effectiveExcludeDirPatterns.any { it.matchesWhole(directoryName) }
}

private fun resolveExclusionPatterns(single: Regex?, patterns: List<Regex>): List<Regex> = when {
    patterns.isEmpty() -> listOfNotNull(single)

    single == null || single in patterns -> patterns

    else -> buildList(patterns.size + 1) {
        add(single)
        addAll(patterns)
    }
}
