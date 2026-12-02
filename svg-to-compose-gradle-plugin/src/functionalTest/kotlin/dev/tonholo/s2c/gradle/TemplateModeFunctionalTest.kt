package dev.tonholo.s2c.gradle

import dev.tonholo.s2c.gradle.common.GradleFunctionalTest
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Functional tests covering how the plugin resolves the template that shapes the
 * generated code: auto-discovery when nothing is configured, and no template at
 * all when the DSL turns it off.
 */
class TemplateModeFunctionalTest : GradleFunctionalTest() {

    override val tempDirPrefix: String = "s2c-template-mode-test"

    companion object {
        private const val TASK_NAME = "parseSvgToComposeIcon"
        private const val TASK_PATH = ":$TASK_NAME"
        private const val PACKAGE = "dev.tonholo.s2c.test.template"
        private const val TEMPLATE_MARKER = "TemplateDiscoveryMarker"
        private const val EDITED_TEMPLATE_MARKER = "EditedTemplateDiscoveryMarker"
        private const val SECOND_TEMPLATE_MARKER = "SecondTemplateDiscoveryMarker"
        private const val CHILD_FOLDER = "child"
        private const val TEMPLATE_FILE_NAME = "s2c.template.toml"
        private const val SECOND_PACKAGE = "dev.tonholo.s2c.test.template.second"

        // language=svg
        private val SIMPLE_SVG = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
              <circle cx="12" cy="12" r="10" fill="black"/>
            </svg>
        """.trimIndent()

        private val TEMPLATE_TOML = templateToml(marker = TEMPLATE_MARKER)

        private fun templateToml(marker: String): String = """
            [templates]
            icon_template = "val ${'$'}{icon:property_name}: ImageVector = $marker()"
        """.trimIndent()
    }

    private fun setupBuildGradle(iconOptions: String = "") {
        projectDir.resolve("build.gradle.kts").writeText(
            // language=kotlin
            """
            plugins {
                kotlin("multiplatform")
                id("dev.tonholo.s2c")
            }
            repositories {
                mavenCentral()
            }
            kotlin {
                jvm()
            }
            svgToCompose {
                processor {
                    val icons by creating {
                        from(layout.projectDirectory.dir("icons"))
                        destinationPackage("$PACKAGE")
                        icons {
                            noPreview()
                            $iconOptions
                        }
                    }
                }
            }
            """.trimIndent(),
        )
    }

    private fun setupPersistentBuildGradle(vararg configurations: String) {
        projectDir.resolve("build.gradle.kts").writeText(
            // language=kotlin
            """
            |@file:OptIn(dev.tonholo.s2c.annotations.DelicateSvg2ComposeApi::class)
            |plugins {
            |    kotlin("multiplatform")
            |    id("dev.tonholo.s2c")
            |}
            |repositories {
            |    mavenCentral()
            |}
            |kotlin {
            |    jvm()
            |}
            |svgToCompose {
            |    processor {
            |${configurations.joinToString(separator = "\n")}
            |    }
            |}
            """.trimMargin(),
        )
    }

    private fun persistentConfiguration(
        name: String,
        iconsDir: String,
        destinationPackage: String,
        recursive: Boolean = false,
        iconOptions: String = "",
    ): String {
        val recursiveCall = if (recursive) "recursive()" else ""
        return """
        |        val $name by creating {
        |            from(layout.projectDirectory.dir("$iconsDir"))
        |            destinationPackage("$destinationPackage")
        |            $recursiveCall
        |            icons {
        |                noPreview()
        |                persist()
        |                $iconOptions
        |            }
        |        }
        """.trimMargin()
    }

    private fun persistentTemplateFile(destinationPackage: String, subFolder: String = ""): File =
        generatedSrcDir(destinationPackage).resolve(subFolder).resolve(TEMPLATE_FILE_NAME)

    private fun writeTemplate(templateFile: File, marker: String) {
        templateFile.parentFile.mkdirs()
        templateFile.writeText(templateToml(marker = marker))
    }

    private fun readPersistentIcon(destinationPackage: String, subFolder: String = ""): String {
        val generated = generatedSrcDir(destinationPackage).resolve(subFolder).resolve("IconA.kt")
        assertTrue(generated.isFile, "Generated icon does not exist: $generated")
        return generated.readText()
    }

    private fun writeDiscoverableTemplate() {
        projectDir.resolve("s2c.template.toml").writeText(TEMPLATE_TOML)
    }

    private fun readGeneratedIcon(): String {
        val generatedDir = generatedBuildDir(PACKAGE)
        assertTrue(generatedDir.exists(), "Generated directory does not exist: $generatedDir")
        val generated = generatedDir.walkTopDown().firstOrNull { it.isFile && it.extension == "kt" }
        assertNotNull(generated, "No generated .kt file found in $generatedDir")
        return generated.readText()
    }

    @Test
    fun `given a discoverable template - when no template is configured - then the template shapes the output`() {
        // Arrange
        setupBuildGradle()
        writeSvg("icons", "icon-a.svg", SIMPLE_SVG)
        writeDiscoverableTemplate()

        // Act
        val result = runGradle(TASK_NAME)

        // Assert
        assertTaskOutcome(result, TASK_PATH, TaskOutcome.SUCCESS)
        assertTrue(
            readGeneratedIcon().contains(TEMPLATE_MARKER),
            "Expected the discovered template to shape the generated icon",
        )
    }

    @Test
    fun `given a discovered template - when the template is edited - then the icon is regenerated with the edited template`() {
        // Arrange
        setupBuildGradle()
        writeSvg("icons", "icon-a.svg", SIMPLE_SVG)
        writeDiscoverableTemplate()
        runGradle(TASK_NAME)

        // Act
        val editedTemplate = TEMPLATE_TOML.replace(TEMPLATE_MARKER, EDITED_TEMPLATE_MARKER)
        projectDir.resolve("s2c.template.toml").writeText(editedTemplate)
        val result = runGradle(TASK_NAME)

        // Assert
        assertTaskOutcome(result, TASK_PATH, TaskOutcome.SUCCESS)
        assertTrue(
            readGeneratedIcon().contains(EDITED_TEMPLATE_MARKER),
            "Expected the edited template to shape the regenerated icon",
        )
    }

    @Test
    fun `given a discoverable template - when noTemplate is configured - then the template is ignored`() {
        // Arrange
        setupBuildGradle(iconOptions = "noTemplate()")
        writeSvg("icons", "icon-a.svg", SIMPLE_SVG)
        writeDiscoverableTemplate()

        // Act
        val result = runGradle(TASK_NAME)

        // Assert
        assertTaskOutcome(result, TASK_PATH, TaskOutcome.SUCCESS)
        assertFalse(
            readGeneratedIcon().contains(TEMPLATE_MARKER),
            "Expected the template to be ignored when noTemplate() is configured",
        )
    }

    @Test
    fun `given a recursive persistent configuration with a child template - when the template is edited - then the child icon uses the edited template`() {
        // Arrange
        setupPersistentBuildGradle(
            persistentConfiguration(name = "icons", iconsDir = "icons", destinationPackage = PACKAGE, recursive = true),
        )
        writeSvg("icons/$CHILD_FOLDER", "icon-a.svg", SIMPLE_SVG)
        val childTemplate = persistentTemplateFile(destinationPackage = PACKAGE, subFolder = CHILD_FOLDER)
        writeTemplate(templateFile = childTemplate, marker = TEMPLATE_MARKER)
        runGradle(TASK_NAME)

        // Act
        writeTemplate(templateFile = childTemplate, marker = EDITED_TEMPLATE_MARKER)
        val result = runGradle(TASK_NAME)

        // Assert
        assertTaskOutcome(result, TASK_PATH, TaskOutcome.SUCCESS)
        assertTrue(
            readPersistentIcon(destinationPackage = PACKAGE, subFolder = CHILD_FOLDER).contains(EDITED_TEMPLATE_MARKER),
            "Expected the edited child template to shape the regenerated icon",
        )
    }

    @Test
    fun `given a child folder whose first files are not icons - when its template is edited - then the child icon uses the edited template`() {
        // Arrange
        setupPersistentBuildGradle(
            persistentConfiguration(
                name = "icons",
                iconsDir = "icons",
                destinationPackage = PACKAGE,
                recursive = true,
                iconOptions = "exclude(Regex(\"a-excluded.*\"))",
            ),
        )
        writeSvg("icons/$CHILD_FOLDER", "a-excluded.svg", SIMPLE_SVG)
        writeSvg("icons/$CHILD_FOLDER", "a-notes.txt", SIMPLE_SVG)
        writeSvg("icons/$CHILD_FOLDER", "icon-a.svg", SIMPLE_SVG)
        val childTemplate = persistentTemplateFile(destinationPackage = PACKAGE, subFolder = CHILD_FOLDER)
        writeTemplate(templateFile = childTemplate, marker = TEMPLATE_MARKER)
        runGradle(TASK_NAME)

        // Act
        writeTemplate(templateFile = childTemplate, marker = EDITED_TEMPLATE_MARKER)
        val result = runGradle(TASK_NAME)

        // Assert
        assertTaskOutcome(result, TASK_PATH, TaskOutcome.SUCCESS)
        assertTrue(
            readPersistentIcon(destinationPackage = PACKAGE, subFolder = CHILD_FOLDER).contains(EDITED_TEMPLATE_MARKER),
            "Expected the edited child template to shape the regenerated icon",
        )
    }

    @Test
    fun `given a recursive persistent configuration with a child template - when nothing changes - then the task is up to date`() {
        // Arrange
        setupPersistentBuildGradle(
            persistentConfiguration(name = "icons", iconsDir = "icons", destinationPackage = PACKAGE, recursive = true),
        )
        writeSvg("icons", "icon-a.svg", SIMPLE_SVG)
        writeSvg("icons/$CHILD_FOLDER", "icon-a.svg", SIMPLE_SVG)
        writeTemplate(templateFile = persistentTemplateFile(destinationPackage = PACKAGE), marker = TEMPLATE_MARKER)
        val childTemplate = persistentTemplateFile(destinationPackage = PACKAGE, subFolder = CHILD_FOLDER)
        writeTemplate(templateFile = childTemplate, marker = SECOND_TEMPLATE_MARKER)
        runGradle(TASK_NAME)

        // Act
        val result = runGradle(TASK_NAME)

        // Assert
        assertTaskOutcome(result, TASK_PATH, TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun `given two persistent configurations with their own templates - when the template contents are swapped - then each icon uses its new template`() {
        // Arrange
        setupPersistentBuildGradle(
            persistentConfiguration(name = "first", iconsDir = "icons-first", destinationPackage = PACKAGE),
            persistentConfiguration(name = "second", iconsDir = "icons-second", destinationPackage = SECOND_PACKAGE),
        )
        writeSvg("icons-first", "icon-a.svg", SIMPLE_SVG)
        writeSvg("icons-second", "icon-a.svg", SIMPLE_SVG)
        val firstTemplate = persistentTemplateFile(destinationPackage = PACKAGE)
        val secondTemplate = persistentTemplateFile(destinationPackage = SECOND_PACKAGE)
        writeTemplate(templateFile = firstTemplate, marker = TEMPLATE_MARKER)
        writeTemplate(templateFile = secondTemplate, marker = SECOND_TEMPLATE_MARKER)
        runGradle(TASK_NAME)

        // Act
        writeTemplate(templateFile = firstTemplate, marker = SECOND_TEMPLATE_MARKER)
        writeTemplate(templateFile = secondTemplate, marker = TEMPLATE_MARKER)
        val result = runGradle(TASK_NAME)

        // Assert
        assertTaskOutcome(result, TASK_PATH, TaskOutcome.SUCCESS)
        assertTrue(
            readPersistentIcon(destinationPackage = PACKAGE).contains(SECOND_TEMPLATE_MARKER),
            "Expected the first configuration to use its swapped template",
        )
        assertTrue(
            readPersistentIcon(destinationPackage = SECOND_PACKAGE).contains(TEMPLATE_MARKER),
            "Expected the second configuration to use its swapped template",
        )
    }
}
