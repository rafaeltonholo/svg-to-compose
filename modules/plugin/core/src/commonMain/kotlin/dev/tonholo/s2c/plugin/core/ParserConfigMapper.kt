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

    return ParserConfig(
        pkg = pkg,
        optimize = optimize ?: AppDefaults.OPTIMIZE,
        minified = icons.minified ?: AppDefaults.MINIFIED,
        theme = icons.theme ?: "",
        receiverType = icons.receiverType,
        addToMaterial = icons.addToMaterialIcons ?: AppDefaults.ADD_TO_MATERIAL_ICONS,
        noPreview = icons.noPreview ?: AppDefaults.NO_PREVIEW,
        makeInternal = visibility == IconVisibility.Internal,
        exclude = combinePatterns(icons.exclude),
        excludeDir = combinePatterns(icons.excludeDir),
        kmpPreview = kmpPreview,
        keepTempFolder = true,
        template = TemplateConfig(
            configPath = icons.templateFile,
            noDiscovery = icons.templateFile == null,
        ),
    )
}

/**
 * Combines regex [patterns] into a single [Regex], or returns `null` when absent or empty.
 *
 * A single pattern is preserved verbatim; multiple patterns are joined as `(?>a)|(?>b)`.
 */
fun combinePatterns(patterns: List<String>?): Regex? = when {
    patterns.isNullOrEmpty() -> null
    patterns.size == 1 -> Regex(patterns.single())
    else -> Regex(patterns.joinToString(separator = "|") { "(?>$it)" })
}
