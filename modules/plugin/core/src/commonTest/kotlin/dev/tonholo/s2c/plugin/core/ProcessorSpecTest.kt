package dev.tonholo.s2c.plugin.core

import app.cash.burst.Burst
import dev.tonholo.s2c.AppDefaults
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProcessorSpecTest {
    @Test
    fun `given empty ProcessorSpec and null common - when merged - then leaves required inputs null and applies AppDefaults`() {
        // Arrange
        val spec = ProcessorSpec()

        // Act
        val merged = spec.merge(common = null)

        // Assert
        assertNull(merged.origin)
        assertNull(merged.destinationPackage)
        assertEquals(AppDefaults.RECURSIVE, merged.recursive)
        assertEquals(AppDefaults.MAX_RECURSIVE_DEPTH, merged.maxDepth)
        assertEquals(AppDefaults.OPTIMIZE, merged.optimize)
        assertEquals(IconVisibility.fromMakeInternal(AppDefaults.MAKE_INTERNAL), merged.icons.visibility)
        assertNull(merged.icons.receiverType)
        assertEquals(AppDefaults.ADD_TO_MATERIAL_ICONS, merged.icons.addToMaterialIcons)
        assertEquals(AppDefaults.MINIFIED, merged.icons.minified)
        assertEquals(AppDefaults.NO_PREVIEW, merged.icons.noPreview)
        assertEquals("", merged.icons.theme)
        assertNull(merged.icons.exclude)
        assertNull(merged.icons.excludeDir)
        assertNull(merged.icons.templateFile)
    }

    @Test
    fun `given empty ProcessorSpec and populated common - when merged - then inherits all fields including nested icons`() {
        // Arrange
        val common = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            recursive = false,
            maxDepth = 3,
            optimize = false,
            icons = IconSpec(
                visibility = IconVisibility.Internal,
                receiverType = "com.example.MyIcons",
                addToMaterialIcons = true,
                minified = true,
                noPreview = true,
                theme = "com.example.AppTheme",
                exclude = listOf(".*_draft"),
                excludeDir = listOf("legacy"),
                templateFile = "/config/s2c.template.toml".toPath(),
            ),
        )

        // Act
        val merged = ProcessorSpec().merge(common)

        // Assert
        assertEquals(common, merged)
    }

    @Test
    fun `given explicit false and zero values - when merged over common and defaults - then explicit values survive`() {
        // Arrange
        val common = ProcessorSpec(
            origin = "/assets/common".toPath(),
            destinationPackage = "com.example.common",
            recursive = true,
            maxDepth = 5,
            optimize = true,
            icons = IconSpec(
                visibility = IconVisibility.Internal,
                addToMaterialIcons = true,
                minified = true,
                noPreview = true,
                theme = "com.example.CommonTheme",
            ),
        )
        val spec = ProcessorSpec(
            recursive = false,
            maxDepth = 0,
            optimize = false,
            icons = IconSpec(
                visibility = IconVisibility.Public,
                addToMaterialIcons = false,
                minified = false,
                noPreview = false,
            ),
        )

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals("/assets/common".toPath(), merged.origin)
        assertEquals("com.example.common", merged.destinationPackage)
        assertEquals(false, merged.recursive)
        assertEquals(0, merged.maxDepth)
        assertEquals(false, merged.optimize)
        assertEquals(IconVisibility.Public, merged.icons.visibility)
        assertEquals(false, merged.icons.addToMaterialIcons)
        assertEquals(false, merged.icons.minified)
        assertEquals(false, merged.icons.noPreview)
        assertEquals("com.example.CommonTheme", merged.icons.theme)
    }

    @Test
    fun `given explicit false and zero with null common - when merged - then explicit values override AppDefaults`() {
        // Arrange
        val spec = ProcessorSpec(
            recursive = false,
            maxDepth = 0,
            optimize = false,
        )

        // Act
        val merged = spec.merge(common = null)

        // Assert
        assertEquals(false, merged.recursive)
        assertEquals(0, merged.maxDepth)
        assertEquals(false, merged.optimize)
    }

    @Test
    @Burst
    fun `given explicit blank strings - when merged over common - then blank strings survive`(
        case: BlankStringCase,
    ) {
        // Arrange
        val common = ProcessorSpec(
            destinationPackage = "com.example.common",
            icons = IconSpec(
                receiverType = "com.example.Icons",
                theme = "com.example.Theme",
            ),
        )
        val spec = ProcessorSpec(
            destinationPackage = case.value,
            icons = IconSpec(
                receiverType = case.value,
                theme = case.value,
            ),
        )

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals(case.value, merged.destinationPackage)
        assertEquals(case.value, merged.icons.receiverType)
        assertEquals(case.value, merged.icons.theme)
    }

    @Test
    fun `given single nested icon override - when merged - then preserves inherited template and unrelated filters`() {
        // Arrange
        val templatePath = "/project/s2c.template.toml".toPath()
        val common = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.AppTheme",
                exclude = listOf(".*_filled"),
                excludeDir = listOf("drafts"),
                templateFile = templatePath,
            ),
        )
        val spec = ProcessorSpec(
            icons = IconSpec(minified = true),
        )

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals("/assets/icons".toPath(), merged.origin)
        assertEquals("com.example.icons", merged.destinationPackage)
        assertEquals(true, merged.icons.minified)
        assertEquals("com.example.AppTheme", merged.icons.theme)
        assertEquals(listOf(".*_filled"), merged.icons.exclude)
        assertEquals(listOf("drafts"), merged.icons.excludeDir)
        assertEquals(templatePath, merged.icons.templateFile)
    }

    @Test
    fun `given valid directory, package, and theme - when validated - then passes`() {
        // Arrange
        val fileSystem = FakeFileSystem()
        val origin = "/assets/icons".toPath()
        fileSystem.createDirectories(origin)
        val spec = ProcessorSpec(
            origin = origin,
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.AppTheme"),
        )

        // Act
        val errors = spec.validate(name = "filled", fileSystem = fileSystem)

        // Assert
        assertContentEquals(emptyList(), errors)
    }

    @Test
    @Burst
    fun `given valid directory and package without theme when previews disabled - when validated - then passes`(
        themeCase: BlankOrNullCase,
    ) {
        // Arrange
        val fileSystem = FakeFileSystem()
        val origin = "/assets/icons".toPath()
        fileSystem.createDirectories(origin)
        val spec = ProcessorSpec(
            origin = origin,
            destinationPackage = "com.example.icons",
            icons = IconSpec(noPreview = true, theme = themeCase.value),
        )

        // Act
        val errors = spec.validate(name = "filled", fileSystem = fileSystem)

        // Assert
        assertContentEquals(emptyList(), errors)
    }

    @Test
    fun `given missing theme, unset origin, and blank package - when validated - then returns exact ordered errors`() {
        // Arrange
        val fileSystem = FakeFileSystem()
        val spec = ProcessorSpec()

        // Act
        val errors = spec.validate(name = "outlined", fileSystem = fileSystem)

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.outlined.icons': " +
                    "Theme name cannot be empty when Preview is enabled.",
                "Configuration 'svgToCompose.processor.outlined': " +
                    "The icons origin cannot be null. Have you missed calling from(\"origin\")?",
                "Configuration 'svgToCompose.processor.outlined': " +
                    "Destination package cannot be empty.",
            ),
            errors,
        )
    }

    @Test
    fun `given unset origin with valid package and theme - when validated - then returns from hint error`() {
        // Arrange
        val fileSystem = FakeFileSystem()
        val spec = ProcessorSpec(
            origin = null,
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.AppTheme"),
        )

        // Act
        val errors = spec.validate(name = "icons", fileSystem = fileSystem)

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.icons': " +
                    "The icons origin cannot be null. Have you missed calling from(\"origin\")?",
            ),
            errors,
        )
    }

    @Test
    fun `given nonexistent origin path - when validated - then returns both existence and directory errors in order`() {
        // Arrange
        val fileSystem = FakeFileSystem()
        val spec = ProcessorSpec(
            origin = "/does/not/exist".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.AppTheme"),
        )

        // Act
        val errors = spec.validate(name = "icons", fileSystem = fileSystem)

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.icons': The specified icons origin should exist.",
                "Configuration 'svgToCompose.processor.icons': The specified icons origin path should be a directory.",
            ),
            errors,
        )
    }

    @Test
    fun `given origin symlink to a directory - when validated - then passes`() {
        // Arrange
        val fileSystem = FakeFileSystem().apply { emulateUnix() }
        val origin = "/icons".toPath()
        fileSystem.createDirectories("/assets/icons".toPath())
        fileSystem.createSymlink(origin, "assets/icons".toPath())
        val spec = ProcessorSpec(
            origin = origin,
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.AppTheme"),
        )

        // Act
        val errors = spec.validate(name = "icons", fileSystem = fileSystem)

        // Assert
        assertContentEquals(emptyList(), errors)
    }

    @Test
    fun `given dangling origin symlink - when validated - then returns both existence and directory errors in order`() {
        // Arrange
        val fileSystem = FakeFileSystem().apply { emulateUnix() }
        val origin = "/icons".toPath()
        fileSystem.createSymlink(origin, "/missing".toPath())
        val spec = ProcessorSpec(
            origin = origin,
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.AppTheme"),
        )

        // Act
        val errors = spec.validate(name = "icons", fileSystem = fileSystem)

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.icons': The specified icons origin should exist.",
                "Configuration 'svgToCompose.processor.icons': The specified icons origin path should be a directory.",
            ),
            errors,
        )
    }

    @Test
    fun `given regular file as origin - when validated - then returns only directory error`() {
        // Arrange
        val fileSystem = FakeFileSystem()
        val file = "/assets/icon.svg".toPath()
        fileSystem.createDirectories(checkNotNull(file.parent))
        fileSystem.write(file) { writeUtf8("<svg/>") }
        val spec = ProcessorSpec(
            origin = file,
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.AppTheme"),
        )

        // Act
        val errors = spec.validate(name = "icons", fileSystem = fileSystem)

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.icons': The specified icons origin path should be a directory.",
            ),
            errors,
        )
    }

    @Test
    @Burst
    fun `given missing or blank destinationPackage - when validated - then returns package error`(
        packageCase: BlankOrNullCase,
    ) {
        // Arrange
        val fileSystem = FakeFileSystem()
        val origin = "/assets/icons".toPath()
        fileSystem.createDirectories(origin)
        val spec = ProcessorSpec(
            origin = origin,
            destinationPackage = packageCase.value,
            icons = IconSpec(theme = "com.example.AppTheme"),
        )

        // Act
        val errors = spec.validate(name = "filled", fileSystem = fileSystem)

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.filled': Destination package cannot be empty.",
            ),
            errors,
        )
    }

    @Test
    fun `given missing theme, nonexistent origin, and blank package - when validated - then orders theme, origin, then package`() {
        // Arrange
        val fileSystem = FakeFileSystem()
        val spec = ProcessorSpec(
            origin = "/missing".toPath(),
            destinationPackage = "   ",
            icons = IconSpec(noPreview = false, theme = ""),
        )

        // Act
        val errors = spec.validate(name = "rounded", fileSystem = fileSystem)

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.rounded.icons': " +
                    "Theme name cannot be empty when Preview is enabled.",
                "Configuration 'svgToCompose.processor.rounded': The specified icons origin should exist.",
                "Configuration 'svgToCompose.processor.rounded': The specified icons origin path should be a directory.",
                "Configuration 'svgToCompose.processor.rounded': Destination package cannot be empty.",
            ),
            errors,
        )
    }

    enum class BlankStringCase(val value: String) {
        Empty(""),
        Whitespace("   "),
    }

    enum class BlankOrNullCase(val value: String?) {
        Null(null),
        Empty(""),
        Whitespace("   "),
    }
}
