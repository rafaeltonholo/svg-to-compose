package dev.tonholo.s2c.plugin.core

import dev.tonholo.s2c.AppDefaults
import okio.Path

/**
 * Build-tool-agnostic icon generation configuration.
 *
 * Nullable properties represent unset values that can be inherited from a common
 * [IconSpec] or resolved to [AppDefaults] via [merge].
 *
 * @property visibility Visibility modifier for generated icons.
 * @property receiverType Optional fully qualified receiver type for the generated property.
 * @property addToMaterialIcons Whether to add generated icons to the Material `Icons` receiver.
 * @property minified Whether to minify generated code by removing comments and inlining parameters.
 * @property noPreview Whether to suppress `@Preview` generation.
 * @property theme Fully qualified Compose theme name used for previews.
 * @property exclude Regex patterns matched against icon file names to exclude them.
 * @property excludeDir Regex patterns matched against directory segments to exclude files within them.
 * @property templateFile Optional path to an `s2c.template.toml` configuration file.
 */
data class IconSpec(
    val visibility: IconVisibility? = null,
    val receiverType: String? = null,
    val addToMaterialIcons: Boolean? = null,
    val minified: Boolean? = null,
    val noPreview: Boolean? = null,
    val theme: String? = null,
    val exclude: List<String>? = null,
    val excludeDir: List<String>? = null,
    val templateFile: Path? = null,
) {
    /**
     * Returns a copy of this [IconSpec] where each unset (`null`) field inherits from
     * [common] and falls back to [AppDefaults] (or `""` for [theme]).
     */
    fun merge(common: IconSpec? = null): IconSpec = copy(
        visibility = visibility
            ?: common?.visibility
            ?: IconVisibility.fromMakeInternal(AppDefaults.MAKE_INTERNAL),
        receiverType = receiverType ?: common?.receiverType,
        addToMaterialIcons = addToMaterialIcons
            ?: common?.addToMaterialIcons
            ?: AppDefaults.ADD_TO_MATERIAL_ICONS,
        minified = minified ?: common?.minified ?: AppDefaults.MINIFIED,
        noPreview = noPreview ?: common?.noPreview ?: AppDefaults.NO_PREVIEW,
        theme = (theme ?: common?.theme).orEmpty(),
        exclude = exclude ?: common?.exclude,
        excludeDir = excludeDir ?: common?.excludeDir,
        templateFile = templateFile ?: common?.templateFile,
    )

    /**
     * Validates this icon configuration for the given [processorName].
     *
     * @return Ordered list of validation error messages, or an empty list if valid.
     */
    fun validate(processorName: String): List<String> {
        val resolvedNoPreview = noPreview ?: AppDefaults.NO_PREVIEW
        if (!resolvedNoPreview && theme.isNullOrBlank()) {
            val configName = "Configuration 'svgToCompose.processor.$processorName.icons'"
            return listOf("$configName: Theme name cannot be empty when Preview is enabled.")
        }
        return emptyList()
    }
}

/**
 * Visibility modifier for generated Compose `ImageVector` properties.
 */
enum class IconVisibility {
    Public,
    Internal,
    ;

    companion object {
        /**
         * Derives [IconVisibility] from a `makeInternal` boolean flag.
         */
        fun fromMakeInternal(makeInternal: Boolean): IconVisibility = if (makeInternal) {
            Internal
        } else {
            Public
        }
    }
}
