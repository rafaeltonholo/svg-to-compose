package dev.tonholo.s2c.gradle

import dev.tonholo.s2c.gradle.common.GradleFunctionalTest
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SourceDslFunctionalTest : GradleFunctionalTest() {
    override val tempDirPrefix = "s2c-source-test"
    private val task = "parseSvgToComposeIcon"
    private val pkg = "test.icons"
    private val svg = """
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
          <circle cx="12" cy="12" r="10" fill="black"/>
        </svg>
    """.trimIndent()

    private fun configure(
        inputs: String,
        processor: String = "vectors",
        destination: String = pkg,
        persistent: Boolean = false,
        nameMapper: String = "",
        exclude: String = "skip.*",
    ) {
        projectDir.resolve("build.gradle.kts").writeText(
            """
            ${if (persistent) "@file:OptIn(dev.tonholo.s2c.annotations.DelicateSvg2ComposeApi::class)" else ""}
            plugins {
                kotlin("multiplatform")
                id("dev.tonholo.s2c")
            }
            repositories { mavenCentral() }
            kotlin { jvm() }
            svgToCompose {
                processor {
                    val $processor by creating {
                        $inputs
                        destinationPackage("$destination")
                        recursive()
                        optimize(false)
                        icons {
                            noPreview()
                            ${if (persistent) "persist()" else ""}
                            $nameMapper
                            exclude("$exclude".toRegex())
                            excludeDir("drafts".toRegex())
                        }
                    }
                }
            }
            """.trimIndent(),
        )
    }

    @Test
    fun `directory generates the same code as from`() {
        writeSvg("icons", "home.svg", svg)
        configure("""from(layout.projectDirectory.dir("icons"))""")
        runGradle(task)
        val output = generatedBuildDir(pkg).resolve("Home.kt")
        val legacy = output.readText()
        assertTrue("ImageVector" in legacy)
        configure("""source { directory(layout.projectDirectory.dir("icons")) }""")
        runGradle(task, "--rerun-tasks")
        assertEquals(legacy, output.readText())
    }

    @Test
    fun `multiple roots apply filters and incremental changes relative to each root`() {
        configure(
            """
            source {
                directory(layout.projectDirectory.dir("first"))
                directory(layout.projectDirectory.dir("second"))
            }
            """.trimIndent(),
        )
        val roots = listOf("first", "second")
        roots.forEach {
            writeSvg("$it/$it", "home.svg", svg)
            writeSvg("$it/$it", "old.svg", svg)
            writeSvg("$it/$it", "skip.svg", svg)
            writeSvg("$it/drafts", "$it.svg", svg)
        }
        runGradle(task)
        val output = generatedBuildDir(pkg)
        val originals = roots.associateWith {
            assertFalse(output.resolve("$it/Skip.kt").exists())
            assertFalse(output.resolve("drafts").exists())
            assertTrue(output.resolve("$it/Old.kt").exists())
            output.resolve("$it/Home.kt").readText().also { code -> assertTrue("package $pkg.$it" in code) }
        }
        roots.forEach {
            writeSvg("$it/$it", "home.svg", svg.replace("black", "red"))
            writeSvg("$it/$it", "new.svg", svg)
            writeSvg("$it/$it", "skip-more.svg", svg)
            writeSvg("$it/drafts", "other.svg", svg)
            assertTrue(projectDir.resolve("$it/$it/old.svg").delete())
        }
        val result = runGradle(task, info = true)
        assertFalse("Non-incremental build for configuration" in result.output)
        roots.forEach {
            assertNotEquals(originals[it], output.resolve("$it/Home.kt").readText())
            assertTrue(output.resolve("$it/New.kt").exists())
            assertFalse(output.resolve("$it/Old.kt").exists())
            assertFalse(output.resolve("$it/SkipMore.kt").exists())
            assertFalse(output.resolve("drafts").exists())
        }
    }

    @Test
    fun `icons from different roots cannot generate the same file`() {
        configure(
            """
            source {
                directory(layout.projectDirectory.dir("first"))
                directory(layout.projectDirectory.dir("second"))
            }
            """.trimIndent(),
        )
        writeSvg("first", "home.svg", svg)
        writeSvg("second", "home.svg", svg.replace("black", "red"))
        val output = generatedBuildDir(pkg).resolve("Home.kt")
        val message = "Multiple sources in processor 'vectors' generate the same file"

        assertTrue(message in runGradleAndFail(task).output)
        assertFalse(output.exists())

        val duplicate = projectDir.resolve("second/home.svg")
        assertTrue(duplicate.delete())
        runGradle(task)
        val original = output.readText()

        // Only the new icon changes here; it collides with the unchanged one.
        writeSvg("second", "home.svg", svg.replace("black", "red"))
        assertTrue(message in runGradleAndFail(task).output)
        assertEquals(original, output.readText())
    }

    @Test
    fun `removing a root deletes its generated icons`() {
        assertRemovedRootIsCleaned(persistent = false)
    }

    @Test
    fun `removing a root deletes its persistent icons`() {
        assertRemovedRootIsCleaned(persistent = true)

        // Persistent icons belong to the project once their processor is gone.
        configure(
            inputs = """source { directory(layout.projectDirectory.dir("second")) }""",
            processor = "others",
            destination = "$pkg.others",
            persistent = true,
        )
        runGradle(task)
        assertTrue(generatedSrcDir("$pkg.others").resolve("Logo.kt").exists())
        assertTrue(generatedSrcDir(pkg).resolve("Home.kt").exists())
    }

    @Test
    fun `adding a nested root moves its persistent icons`() {
        writeSvg("icons/nav", "home.svg", svg)
        writeSvg("icons/nav", "logo.svg", svg)
        writeSvg("icons", "menu.svg", svg)
        val icons = """directory(layout.projectDirectory.dir("icons"))"""
        val nested = """directory(layout.projectDirectory.dir("icons/nav"))"""
        configure("source { $icons }", persistent = true)
        runGradle(task)
        val output = generatedSrcDir(pkg)
        assertTrue(output.resolve("nav/Home.kt").exists())
        assertTrue(output.resolve("nav/Logo.kt").exists())

        configure("source { $icons; $nested }", persistent = true)
        runGradle(task)
        assertTrue(output.resolve("Home.kt").exists())
        assertTrue(output.resolve("Logo.kt").exists())
        assertTrue(output.resolve("Menu.kt").exists())
        assertFalse(output.resolve("nav/Home.kt").exists())
        assertFalse(output.resolve("nav/Logo.kt").exists())
    }

    @Test
    fun `deleting an icon and its mapped name deletes its persistent output on a full rebuild`() {
        writeSvg("icons", "home.svg", svg)
        writeSvg("icons", "logo.svg", svg)
        val source = """source { directory(layout.projectDirectory.dir("icons")) }"""
        configure(
            inputs = source,
            persistent = true,
            nameMapper = """mapIconNameTo { mapOf("home" to "House", "logo" to "Brand").getValue(it) }""",
        )
        runGradle(task)
        val output = generatedSrcDir(pkg)
        assertTrue(output.resolve("House.kt").exists())
        assertTrue(output.resolve("Brand.kt").exists())

        projectDir.resolve("icons/logo.svg").delete()
        configure(
            inputs = source,
            persistent = true,
            nameMapper = """mapIconNameTo { mapOf("home" to "House").getValue(it) }""",
        )
        runGradle(task, "--rerun-tasks")
        assertTrue(output.resolve("House.kt").exists())
        assertFalse(output.resolve("Brand.kt").exists())
    }

    @Test
    fun `excluding an icon and its mapped name keeps its persistent output on a full rebuild`() {
        writeSvg("icons", "home.svg", svg)
        writeSvg("icons", "logo.svg", svg)
        val source = """source { directory(layout.projectDirectory.dir("icons")) }"""
        configure(
            inputs = source,
            persistent = true,
            nameMapper = """mapIconNameTo { mapOf("home" to "House", "logo" to "Brand").getValue(it) }""",
        )
        runGradle(task)

        configure(
            inputs = source,
            persistent = true,
            nameMapper = """mapIconNameTo { mapOf("home" to "House").getValue(it) }""",
            exclude = "logo.*",
        )
        runGradle(task, "--rerun-tasks")
        val output = generatedSrcDir(pkg)
        assertTrue(output.resolve("House.kt").exists())
        assertTrue(output.resolve("Brand.kt").exists())
    }

    @Test
    fun `deleted persistent output of an excluded icon does not fail an incremental build`() {
        writeSvg("icons", "home.svg", svg)
        writeSvg("icons", "logo.svg", svg)
        val source = """source { directory(layout.projectDirectory.dir("icons")) }"""
        configure(
            inputs = source,
            persistent = true,
            nameMapper = """mapIconNameTo { mapOf("home" to "House", "logo" to "Brand").getValue(it) }""",
        )
        runGradle(task)
        configure(
            inputs = source,
            persistent = true,
            nameMapper = """mapIconNameTo { mapOf("home" to "House").getValue(it) }""",
            exclude = "logo.*",
        )
        runGradle(task)
        val output = generatedSrcDir(pkg)
        val original = output.resolve("House.kt").readText()
        assertTrue(output.resolve("Brand.kt").delete())

        writeSvg("icons", "home.svg", svg.replace("black", "red"))
        val result = runGradle(task, info = true)
        assertFalse("Non-incremental build for configuration" in result.output)
        assertNotEquals(original, output.resolve("House.kt").readText())
        assertFalse(output.resolve("Brand.kt").exists())
    }

    @Test
    fun `removing an ignored icon keeps the output of the same icon in another root`() {
        assertIgnoredRemovalKeepsOutput(persistent = false)
    }

    @Test
    fun `removing an ignored icon keeps the persistent output of the same icon in another root`() {
        assertIgnoredRemovalKeepsOutput(persistent = true)
    }

    private fun assertIgnoredRemovalKeepsOutput(persistent: Boolean) {
        writeSvg("first", "home.svg", svg)
        writeSvg("second", "logo.svg", svg)
        val first = """directory(layout.projectDirectory.dir("first"))"""
        val second = """directory(layout.projectDirectory.dir("second"))"""
        val mapper = """mapIconNameTo { "Home" }"""
        configure("source { $first; $second }", persistent = persistent, nameMapper = mapper, exclude = "logo.*")
        runGradle(task)
        configure("source { $first; $second }", persistent = persistent, nameMapper = mapper, exclude = "home.*")
        runGradle(task)
        val output = (if (persistent) generatedSrcDir(pkg) else generatedBuildDir(pkg)).resolve("Home.kt")
        assertTrue(output.exists())

        assertTrue(projectDir.resolve("first/home.svg").delete())
        val result = runGradle(task, info = true)
        assertFalse("Non-incremental build for configuration" in result.output)
        assertTrue(output.exists())
    }

    private fun assertRemovedRootIsCleaned(persistent: Boolean) {
        writeSvg("first", "home.svg", svg)
        writeSvg("second", "logo.svg", svg)
        val first = """directory(layout.projectDirectory.dir("first"))"""
        val second = """directory(layout.projectDirectory.dir("second"))"""
        configure("source { $first; $second }", persistent = persistent)
        runGradle(task)
        val output = if (persistent) generatedSrcDir(pkg) else generatedBuildDir(pkg)
        assertTrue(output.resolve("Home.kt").exists())
        assertTrue(output.resolve("Logo.kt").exists())

        configure("source { $first }", persistent = persistent)
        runGradle(task)
        assertTrue(output.resolve("Home.kt").exists())
        assertFalse(output.resolve("Logo.kt").exists())
    }

    @Test
    fun `remote and mixed inputs reuse configuration cache`() {
        writeSvg("icons", "home.svg", svg)
        listOf("", """directory(layout.projectDirectory.dir("icons"))""").forEach { local ->
            configure(
                """
                source {
                    $local
                    url("https://example.org/icon.svg")
                    zip("https://example.org/icons.zip")
                    font { css("https://example.org/icons.css") }
                    font {
                        file("https://example.org/font.ttf")
                        mapping("https://example.org/map.json")
                    }
                }
                """.trimIndent(),
            )
            val first = runGradle(task, "--configuration-cache")
            assertTaskOutcome(first, ":$task", TaskOutcome.SUCCESS)
            assertTrue("Configuration cache entry stored" in first.output)
            val second = runGradle(task, "--configuration-cache")
            assertTrue("Reusing configuration cache" in second.output)
            assertEquals(local.isNotEmpty(), generatedBuildDir(pkg).resolve("Home.kt").exists())
        }
    }

    @Test
    fun `invalid declarations fail configuration`() {
        mapOf(
            "" to "at least one source",
            """source { font { file("https://example.org/icons.ttf") } }""" to "file() and mapping() together",
            """source { url(" ") }""" to "URL cannot be blank",
        ).forEach { (inputs, message) ->
            configure(inputs)
            val output = runGradleAndFail(task).output
            assertTrue("svgToCompose.processor.vectors.source" in output)
            assertTrue(message in output)
        }
    }
}
