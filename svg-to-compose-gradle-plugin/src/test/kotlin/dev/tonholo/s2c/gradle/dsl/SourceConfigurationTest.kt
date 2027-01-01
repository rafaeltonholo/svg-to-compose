package dev.tonholo.s2c.gradle.dsl

import dev.tonholo.s2c.gradle.dsl.source.SourceConfiguration
import dev.tonholo.s2c.remote.source.RemoteSource
import org.gradle.api.Action
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class SourceConfigurationTest {
    private val project = ProjectBuilder.builder().build()
    private val root = project.layout.projectDirectory
    private val base = "https://example.org"

    private fun processor() =
        project.objects.domainObjectContainer(ProcessorConfiguration::class.java).create("icons").apply {
            destinationPackage("test.icons")
            icons { noPreview() }
        }

    @Test
    fun `source blocks accumulate distinct directories and typed remote inputs`() {
        val config = processor()
        config.source {
            directory(root)
            url("$base/icon.svg")
            font { css("$base/icons.css") }
        }
        config.source {
            directory(root)
            zip("http://example.org/icons.zip")
            font {
                file("$base/icons.ttf")
                mapping("$base/map.json")
            }
        }
        assertEquals(emptyList(), config.validate())
        val sources = config.sourceConfiguration.get()
        assertEquals(listOf(root), sources.directories.get())
        assertEquals(setOf(root.asFile), sources.directoryFiles.files)
        assertEquals(
            listOf(
                RemoteSource.Url("$base/icon.svg"),
                RemoteSource.Archive("http://example.org/icons.zip"),
                RemoteSource.Font.Css("$base/icons.css"),
                RemoteSource.Font.FileWithMapping("$base/icons.ttf", "$base/map.json"),
            ),
            sources.remoteSources,
        )
    }

    @Test
    @Suppress("DEPRECATION")
    fun `from is equivalent to a directory source`() {
        val legacy = processor().apply { from(root) }
        val current = processor().apply { source { directory(root) } }
        assertEquals(emptyList(), current.validate())
        val expected = current.sourceConfiguration.get()
        val actual = legacy.sourceConfiguration.get()
        assertEquals(expected.directories.get(), actual.directories.get())
        assertEquals(expected.directoryFiles.files, actual.directoryFiles.files)
        assertEquals(expected.remoteSources, actual.remoteSources)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `last from call wins without dropping source directories`() {
        val declared = root.dir("declared")
        val actual = root.dir("actual")
        val config = processor().apply {
            from(root.dir("default"))
            source { directory(declared) }
            from(actual)
        }.sourceConfiguration.get()
        assertEquals(listOf(declared, actual), config.directories.get())
        assertEquals(setOf(declared.asFile, actual.asFile), config.directoryFiles.files)

        // A directory that source {} also declares outlives the from() call that added it.
        val both = processor().apply {
            from(declared)
            source { directory(declared) }
            from(actual)
        }.sourceConfiguration.get()
        assertEquals(listOf(declared, actual), both.directories.get())
    }

    @Test
    fun `common sources are copied only when the processor declares none`() {
        val common = processor()
        common.source {
            directory(root)
            url("$base/icon.svg")
            zip("$base/icons.zip")
            font { css("$base/icons.css") }
        }
        val inherited = processor().apply { merge(common) }.sourceConfiguration.get()
        val original = common.sourceConfiguration.get()
        assertEquals(original.remoteSources, inherited.remoteSources)
        assertEquals(original.directoryFiles.files, inherited.directoryFiles.files)
        assertEquals(original.directories.get(), inherited.directories.get())
        assertNotSame(original.fonts.single(), inherited.fonts.single())

        val own = processor()
        own.source { url("$base/own.svg") }
        own.merge(common)
        assertEquals(emptyList(), own.validate())
        assertTrue(own.sourceConfiguration.get().directoryFiles.isEmpty)
        val expected = listOf<RemoteSource>(RemoteSource.Url("$base/own.svg"))
        assertEquals(expected, own.sourceConfiguration.get().remoteSources)
    }

    @Test
    fun `invalid sources report the offending option`() {
        root.file("regular").asFile.writeText("test")
        assertInvalid("at least one source") {}
        assertInvalid("does not exist") { directory(root.dir("missing")) }
        assertInvalid("not a directory") { directory(root.dir("regular")) }
        assertInvalid("blank") { url(" ") }
        assertInvalid("blank") { zip("") }
        assertInvalid("Unsupported") { url("ftp://example.org") }
        assertInvalid("Unsupported") { zip("file:///icons.zip") }
        assertInvalid("source.url") { url("https://") }
        assertInvalid("Specify css") { font {} }
        assertInvalid("together") { font { file(base) } }
        assertInvalid("together") { font { mapping(base) } }
        assertInvalid("Cannot combine") {
            font {
                css(base)
                file(base)
            }
        }
        assertInvalid("Cannot combine") {
            font {
                css(base)
                mapping(base)
            }
        }
        assertInvalid("blank") { font { css("") } }
        assertInvalid("Unsupported") { font { css("ftp://example.org") } }
        assertInvalid("font.file") {
            font {
                file("bad")
                mapping(base)
            }
        }
        assertInvalid("font.mapping") {
            font {
                file(base)
                mapping(" ")
            }
        }
    }

    private fun assertInvalid(message: String, action: Action<SourceConfiguration>) {
        val config = processor()
        config.source(action)
        val errors = config.validate()
        assertTrue(errors.any { message in it }, errors.toString())
    }
}
