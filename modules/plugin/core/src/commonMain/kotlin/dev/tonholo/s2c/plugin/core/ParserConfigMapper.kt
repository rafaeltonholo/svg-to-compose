package dev.tonholo.s2c.plugin.core

import dev.tonholo.s2c.AppDefaults
import dev.tonholo.s2c.parser.ParserConfig
import dev.tonholo.s2c.parser.config.TemplateConfig

/**
 * Maps this merged and validated [ProcessorSpec] to a [ParserConfig].
 *
 * @param kmpPreview Whether to generate Kotlin Multiplatform compatible `@Preview` functions.
 * @return A [ParserConfig] configured from this processor and its nested [IconSpec].
 * @throws IllegalArgumentException if [ProcessorSpec.destinationPackage] is null or blank.
 */
fun ProcessorSpec.toParserConfig(kmpPreview: Boolean): ParserConfig {
    val pkg = destinationPackage
    require(!pkg.isNullOrBlank()) {
        "Destination package must not be null or blank when mapping to ParserConfig."
    }

    val visibility = icons.visibility ?: IconVisibility.fromMakeInternal(AppDefaults.MAKE_INTERNAL)
    val excludePatterns = compilePatterns(icons.exclude)
    val excludeDirPatterns = compilePatterns(icons.excludeDir)

    return ParserConfig(
        pkg = pkg,
        optimize = optimize ?: AppDefaults.OPTIMIZE,
        minified = icons.minified ?: AppDefaults.MINIFIED,
        theme = icons.theme.orEmpty(),
        receiverType = icons.receiverType,
        addToMaterial = icons.addToMaterialIcons ?: AppDefaults.ADD_TO_MATERIAL_ICONS,
        noPreview = icons.noPreview ?: AppDefaults.NO_PREVIEW,
        makeInternal = visibility == IconVisibility.Internal,
        exclude = excludePatterns.singleOrNull(),
        excludeDir = excludeDirPatterns.singleOrNull(),
        kmpPreview = kmpPreview,
        keepTempFolder = true,
        template = TemplateConfig(
            configPath = icons.templateFile,
            noDiscovery = icons.templateFile == null,
        ),
        excludePatterns = excludePatterns,
        excludeDirPatterns = excludeDirPatterns,
    )
}

/**
 * Compiles each regex in [patterns] into an independent [Regex], or returns an empty list
 * when absent or empty.
 *
 * Keeping patterns independent preserves full-match backtracking and per-pattern capture
 * group numbering across all configured patterns.
 */
fun compilePatterns(patterns: List<String>?): List<Regex> = patterns.orEmpty().map(::Regex)
