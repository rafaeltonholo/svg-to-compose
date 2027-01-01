package dev.tonholo.s2c.gradle.internal.source

import dev.tonholo.s2c.gradle.dsl.source.FontSourceConfiguration
import dev.tonholo.s2c.gradle.internal.Configuration
import dev.tonholo.s2c.remote.source.RemoteSource
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional

internal class FontSourceConfigurationImpl(@get:Internal override val parentName: String) :
    FontSourceConfiguration,
    Configuration {
    @get:Internal
    override val name: String = "font"

    @get:Internal
    override val fullName: String get() = super.fullName

    @get:Internal
    override val visibleName: String get() = super.visibleName

    @get:Input
    @get:Optional
    internal var cssUrl: String? = null
        private set

    @get:Input
    @get:Optional
    internal var fontUrl: String? = null
        private set

    @get:Input
    @get:Optional
    internal var mappingUrl: String? = null
        private set

    override fun css(url: String) {
        cssUrl = url
    }

    override fun file(url: String) {
        fontUrl = url
    }

    override fun mapping(url: String) {
        mappingUrl = url
    }

    override fun validate(): List<String> = buildList {
        val hasFileOrMapping = fontUrl != null || mappingUrl != null
        when {
            cssUrl != null && hasFileOrMapping ->
                add("${configurationName()}: Cannot combine css() with file() or mapping().")

            cssUrl == null && !hasFileOrMapping ->
                add("${configurationName()}: Specify css() or both file() and mapping().")

            cssUrl == null && (fontUrl == null || mappingUrl == null) ->
                add("${configurationName()}: Specify file() and mapping() together.")
        }
        cssUrl?.let { validateUrl("$fullName.css", it) }
        fontUrl?.let { validateUrl("$fullName.file", it) }
        mappingUrl?.let { validateUrl("$fullName.mapping", it) }
    }

    internal fun toRemoteSource(): RemoteSource.Font = cssUrl?.let { RemoteSource.Font.Css(it) }
        ?: RemoteSource.Font.FileWithMapping(checkNotNull(fontUrl), checkNotNull(mappingUrl))

    internal fun copy(parentName: String): FontSourceConfigurationImpl =
        FontSourceConfigurationImpl(parentName).also {
            it.cssUrl = cssUrl
            it.fontUrl = fontUrl
            it.mappingUrl = mappingUrl
        }
}
