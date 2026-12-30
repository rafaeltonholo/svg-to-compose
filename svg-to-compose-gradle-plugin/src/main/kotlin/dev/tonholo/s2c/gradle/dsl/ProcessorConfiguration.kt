package dev.tonholo.s2c.gradle.dsl

import dev.tonholo.s2c.AppDefaults
import dev.tonholo.s2c.gradle.dsl.parser.IconParserConfiguration
import dev.tonholo.s2c.gradle.dsl.source.SourceConfiguration
import dev.tonholo.s2c.gradle.internal.Configuration
import dev.tonholo.s2c.gradle.internal.parser.IconParserConfigurationImpl
import dev.tonholo.s2c.gradle.internal.provider.setIfNotPresent
import dev.tonholo.s2c.gradle.internal.source.SourceConfigurationImpl
import org.gradle.api.Action
import org.gradle.api.file.Directory
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.kotlin.dsl.property
import javax.inject.Inject

abstract class ProcessorConfiguration @Inject constructor(objectFactory: ObjectFactory) :
    Configuration {
    // Gradle does not inherit annotations from interfaces. These overrides exist solely
    // to attach @Internal so Gradle doesn't treat Named/Configuration properties as task inputs.
    @get:Internal
    abstract override val name: String

    @get:Internal
    override val parentName: String = "svgToCompose.processor"

    @get:Internal
    override val fullName: String
        get() = super.fullName

    @get:Internal
    override val visibleName: String
        get() = super.visibleName

    @get:Nested
    internal val sourceConfiguration: Property<SourceConfigurationImpl> = objectFactory
        .property<SourceConfigurationImpl>()
        .convention(SourceConfigurationImpl(objectFactory = objectFactory, parentName = parentName))

    @get:Input
    internal val destinationPackage: Property<String> = objectFactory.property()

    @get:Input
    internal val recursive: Property<Boolean> = objectFactory.property<Boolean>()

    @get:Input
    internal val maxDepth: Property<Int> = objectFactory.property<Int>()

    @get:Input
    internal val optimize: Property<Boolean> = objectFactory.property<Boolean>()

    // Gradle's @Nested traverses into the Property value to visit its @Input annotations.
    // The convention is set at declaration time, so the value is always present when Gradle inspects it.
    @get:Nested
    internal val iconConfiguration: Property<IconParserConfigurationImpl> = objectFactory
        .property<IconParserConfigurationImpl>()
        .convention(
            IconParserConfigurationImpl(
                objectFactory = objectFactory,
                parentName = fullName,
            ),
        )

    // Gradle assigns the processor name after construction, before DSL actions and merging.
    private fun sources(): SourceConfigurationImpl =
        sourceConfiguration.get().also { it.parentName = fullName }

    /** Adds local or remote inputs to this processor. */
    fun source(configure: Action<SourceConfiguration>) {
        configure.execute(sources())
    }

    /**
     * Sets the icons origin directory for the vectors, replacing the one set by an earlier call.
     * @param origin The icons origin directory.
     */
    @Deprecated(
        message = "Use source { directory() } instead.",
        replaceWith = ReplaceWith("source { directory(origin) }"),
    )
    fun from(origin: Directory) {
        sources().replaceOrigin(origin)
    }

    /**
     * Sets the destination package for the generated `ImageVector`s.
     * @param fullPackage The full package name.
     */
    fun destinationPackage(fullPackage: String) {
        destinationPackage.set(fullPackage)
    }

    /**
     * Enables recursive scanning of the source directory.
     */
    fun recursive() {
        recursive.set(true)
    }

    /**
     * Sets the maximum depth for recursive scanning.
     * @param depth The maximum depth.
     */
    fun maxDepth(depth: Int) {
        maxDepth.set(depth)
    }

    /**
     * Enables or disables optimization of the generated `ImageVector`s.
     *
     * @param enabled True to enable optimization, false to disable.
     * default: `true`
     */
    fun optimize(enabled: Boolean = true) {
        optimize.set(enabled)
    }

    /**
     * Configures the icon parser.
     * @param configure The configuration action.
     */
    fun icons(configure: Action<IconParserConfiguration>) {
        configure.execute(iconConfiguration.get())
    }

    override fun validate(): List<String> {
        val errors = mutableListOf<String>()
        errors.addAll(iconConfiguration.get().validate())
        errors.addAll(sources().validate())

        if (destinationPackage.orNull.isNullOrBlank()) {
            errors.add("${configurationName()}: Destination package cannot be empty.")
        }

        return errors
    }

    fun merge(common: ProcessorConfiguration?) {
        sources().merge(common?.sourceConfiguration?.orNull)
        destinationPackage.setIfNotPresent(common?.destinationPackage)
        recursive.setIfNotPresent(common?.recursive, defaultValue = AppDefaults.RECURSIVE)
        maxDepth.setIfNotPresent(common?.maxDepth, defaultValue = AppDefaults.MAX_RECURSIVE_DEPTH)
        optimize.setIfNotPresent(common?.optimize, defaultValue = AppDefaults.OPTIMIZE)
        iconConfiguration
            .get()
            .merge(common?.iconConfiguration?.orNull)
    }

    override fun toString(): String = buildString {
        appendLine("ProcessorConfiguration(")
        appendLine("  name='$name', ")
        appendLine("  iconConfiguration=${iconConfiguration.orNull}, ")
        appendLine("  optimize=${optimize.orNull}, ")
        appendLine("  maxDepth=${maxDepth.orNull}, ")
        appendLine("  recursive=${recursive.orNull}, ")
        appendLine("  destinationPackage=${destinationPackage.orNull}, ")
        appendLine("  sourceConfiguration=${sourceConfiguration.orNull}, ")
        append(")")
    }
}
