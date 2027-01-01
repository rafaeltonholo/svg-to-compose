package dev.tonholo.s2c.gradle.internal.source

import dev.tonholo.s2c.gradle.dsl.source.FontSourceConfiguration
import dev.tonholo.s2c.gradle.dsl.source.SourceConfiguration
import dev.tonholo.s2c.gradle.internal.Configuration
import dev.tonholo.s2c.remote.http.validateRemoteUrl
import dev.tonholo.s2c.remote.source.RemoteSource
import okio.Path
import okio.Path.Companion.toOkioPath
import org.gradle.api.Action
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.kotlin.dsl.listProperty
import org.gradle.work.Incremental
import java.net.URI

internal class SourceConfigurationImpl(
    objectFactory: ObjectFactory,
    @get:Internal override var parentName: String,
) : SourceConfiguration,
    Configuration {
    @get:Internal
    override val name: String = "source"

    @get:Internal
    override val fullName: String get() = super.fullName

    @get:Internal
    override val visibleName: String get() = super.visibleName

    @get:Incremental
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    internal val directoryFiles: ConfigurableFileCollection = objectFactory.fileCollection()

    @get:Internal
    internal val directories: ListProperty<Directory> = objectFactory.listProperty()

    @get:Internal
    internal val localDirectoryPaths: List<Path> get() = directories.get().map { it.asFile.toOkioPath() }

    @get:Input
    internal val urls: ListProperty<String> = objectFactory.listProperty()

    @get:Input
    internal val zips: ListProperty<String> = objectFactory.listProperty()

    private val fontConfigs = mutableListOf<FontSourceConfigurationImpl>()

    @get:Nested
    internal val fonts: List<FontSourceConfigurationImpl> get() = fontConfigs.toList()

    @get:Internal
    internal val remoteSources: List<RemoteSource>
        get() = urls.get().map { RemoteSource.Url(it) } +
            zips.get().map { RemoteSource.Archive(it) } +
            fontConfigs.map { it.toRemoteSource() }

    // The directory added by the deprecated from(), unless source {} declares it too.
    private var origin: Directory? = null

    override fun directory(directory: Directory) {
        if (origin?.asFile == directory.asFile) origin = null
        if (directories.get().none { it.asFile == directory.asFile }) {
            directories.add(directory)
            directoryFiles.from(directory)
        }
    }

    /** Adds [directory] in place of the one from the previous call. Directories from `source {}` are kept. */
    internal fun replaceOrigin(directory: Directory) {
        val declared = directories.get() - setOfNotNull(origin)
        origin = directory.takeIf { new -> declared.none { it.asFile == new.asFile } }
        directories.set(declared + listOfNotNull(origin))
        directoryFiles.setFrom(directories.get())
    }

    override fun url(url: String) {
        urls.add(url)
    }

    override fun zip(url: String) {
        zips.add(url)
    }

    override fun font(configure: Action<FontSourceConfiguration>) {
        fontConfigs.add(FontSourceConfigurationImpl(fullName).also { configure.execute(it) })
    }

    private fun isEmpty(): Boolean = directories.get().isEmpty() && urls.get().isEmpty() &&
        zips.get().isEmpty() && fontConfigs.isEmpty()

    override fun validate(): List<String> = buildList {
        if (this@SourceConfigurationImpl.isEmpty()) {
            add("${configurationName()}: Configure at least one source with source { ... }.")
        }
        directories.get().forEach {
            val file = it.asFile
            when {
                !file.exists() -> add("${configurationName()}: $file does not exist.")
                !file.isDirectory -> add("${configurationName()}: $file is not a directory.")
            }
        }
        urls.get().forEach { validateUrl("$fullName.url", it) }
        zips.get().forEach { validateUrl("$fullName.zip", it) }
        fontConfigs.forEach { addAll(it.validate()) }
    }

    internal fun merge(common: SourceConfigurationImpl?) {
        if (common != null && isEmpty()) {
            common.directories.get().forEach(::directory)
            urls.addAll(common.urls.get())
            zips.addAll(common.zips.get())
            common.fontConfigs.mapTo(fontConfigs) { it.copy(fullName) }
        }
    }
}

internal fun MutableList<String>.validateUrl(name: String, url: String) {
    try {
        require(url.isNotBlank()) { "URL cannot be blank." }
        validateRemoteUrl(url, allowInsecure = true)
        requireNotNull(URI.create(url).host) { "Expected a URL with a host." }
    } catch (error: IllegalArgumentException) {
        add("Configuration '$name': ${error.message}")
    }
}
