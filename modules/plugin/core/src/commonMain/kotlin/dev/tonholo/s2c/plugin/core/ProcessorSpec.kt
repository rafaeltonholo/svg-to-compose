package dev.tonholo.s2c.plugin.core

import dev.tonholo.s2c.AppDefaults
import okio.FileNotFoundException
import okio.FileSystem
import okio.Path

/**
 * Build-tool-agnostic configuration for a single SVG/AVG icon processor.
 *
 * Nullable properties represent unset values that can be inherited from a common
 * [ProcessorSpec] or resolved to [AppDefaults] via [merge]. Required inputs
 * ([origin] and [destinationPackage]) remain `null` when absent so [validate]
 * can report them.
 *
 * @property origin Directory containing source SVG/AVG icon files.
 * @property destinationPackage Target Kotlin package for generated `ImageVector` files.
 * @property recursive Whether to scan [origin] recursively for vector files.
 * @property maxDepth Maximum directory traversal depth when [recursive] is enabled.
 * @property optimize Whether to run SVG/AVG optimization before code generation.
 * @property icons Nested icon parsing and emission settings.
 */
data class ProcessorSpec(
    val origin: Path? = null,
    val destinationPackage: String? = null,
    val recursive: Boolean? = null,
    val maxDepth: Int? = null,
    val optimize: Boolean? = null,
    val icons: IconSpec = IconSpec(),
) {
    /**
     * Returns a copy of this [ProcessorSpec] where each unset (`null`) field inherits
     * from [common] and falls back to [AppDefaults], including nested [icons] settings.
     *
     * Required fields ([origin] and [destinationPackage]) are inherited from [common]
     * when unset, and otherwise left `null` for validation.
     */
    fun merge(common: ProcessorSpec? = null): ProcessorSpec = copy(
        origin = origin ?: common?.origin,
        destinationPackage = destinationPackage ?: common?.destinationPackage,
        recursive = recursive ?: common?.recursive ?: AppDefaults.RECURSIVE,
        maxDepth = maxDepth ?: common?.maxDepth ?: AppDefaults.MAX_RECURSIVE_DEPTH,
        optimize = optimize ?: common?.optimize ?: AppDefaults.OPTIMIZE,
        icons = icons.merge(common?.icons),
    )

    /**
     * Validates this processor configuration for processor [name] using [fileSystem].
     *
     * Checks icon theme requirements first, then [origin] presence/existence/directory status,
     * and finally [destinationPackage] non-blankness.
     *
     * @return Ordered list of validation error messages, or an empty list if valid.
     */
    fun validate(name: String, fileSystem: FileSystem): List<String> {
        val errors = mutableListOf<String>()
        errors.addAll(icons.validate(processorName = name))

        val configName = "Configuration 'svgToCompose.processor.$name'"
        val originPath = origin
        if (originPath == null) {
            errors.add(
                "$configName: The icons origin cannot be null. Have you missed calling from(\"origin\")?",
            )
        } else {
            val metadata = try {
                fileSystem.metadataOrNull(fileSystem.canonicalize(originPath))
            } catch (_: FileNotFoundException) {
                null
            }
            if (metadata == null) {
                errors.add("$configName: The specified icons origin should exist.")
            }
            if (metadata?.isDirectory != true) {
                errors.add("$configName: The specified icons origin path should be a directory.")
            }
        }

        if (destinationPackage.isNullOrBlank()) {
            errors.add("$configName: Destination package cannot be empty.")
        }

        return errors
    }
}
