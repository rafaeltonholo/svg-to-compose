package dev.tonholo.s2c.plugin.core

import app.cash.burst.Burst
import dev.tonholo.s2c.AppDefaults
import dev.tonholo.s2c.parser.config.TemplateConfig
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParserConfigMapperTest {
    @Test
    @Burst
    fun `given merged spec with explicit settings - when mapped to ParserConfig - then maps every field matching IconParsingWorkAction`(
        kmpPreview: Boolean,
        visibility: IconVisibility,
    ) {
        // Arrange
        val templatePath = "/project/config/s2c.template.toml".toPath()
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            recursive = false,
            maxDepth = 2,
            optimize = false,
            icons = IconSpec(
                visibility = visibility,
                receiverType = "com.example.AppIcons.Filled",
                addToMaterialIcons = true,
                minified = true,
                noPreview = true,
                theme = "com.example.AppTheme",
                exclude = listOf(".*_draft"),
                excludeDir = listOf("legacy"),
                templateFile = templatePath,
            ),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = kmpPreview)

        // Assert
        assertEquals("com.example.icons", config.pkg)
        assertEquals("com.example.AppTheme", config.theme)
        assertEquals(false, config.optimize)
        assertEquals("com.example.AppIcons.Filled", config.receiverType)
        assertEquals(true, config.addToMaterial)
        assertEquals(kmpPreview, config.kmpPreview)
        assertEquals(true, config.noPreview)
        assertEquals(visibility == IconVisibility.Internal, config.makeInternal)
        assertEquals(true, config.minified)
        assertEquals(".*_draft", config.exclude?.pattern)
        assertEquals("legacy", config.excludeDir?.pattern)
        assertTrue(config.keepTempFolder)
        assertNull(config.formatConfig)
        assertNull(config.formatOverrides)
        assertEquals(
            TemplateConfig(configPath = templatePath, noDiscovery = false),
            config.template,
        )
    }

    @Test
    @Burst
    fun `given merged spec with default settings - when mapped to ParserConfig - then uses AppDefaults and disables template discovery`(
        kmpPreview: Boolean,
    ) {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = kmpPreview)

        // Assert
        assertEquals("com.example.icons", config.pkg)
        assertEquals("", config.theme)
        assertEquals(AppDefaults.OPTIMIZE, config.optimize)
        assertNull(config.receiverType)
        assertEquals(AppDefaults.ADD_TO_MATERIAL_ICONS, config.addToMaterial)
        assertEquals(kmpPreview, config.kmpPreview)
        assertEquals(AppDefaults.NO_PREVIEW, config.noPreview)
        assertEquals(AppDefaults.MAKE_INTERNAL, config.makeInternal)
        assertEquals(AppDefaults.MINIFIED, config.minified)
        assertNull(config.exclude)
        assertNull(config.excludeDir)
        assertTrue(config.keepTempFolder)
        assertEquals(
            TemplateConfig(configPath = null, noDiscovery = true),
            config.template,
        )
    }

    @Test
    fun `given absent templateFile - when mapped to ParserConfig - then TemplateConfig has null configPath and noDiscovery true`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.Theme", templateFile = null),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertEquals(TemplateConfig(configPath = null, noDiscovery = true), config.template)
    }

    @Test
    fun `given present templateFile - when mapped to ParserConfig - then TemplateConfig has configPath and noDiscovery false`() {
        // Arrange
        val templatePath = "/project/s2c.template.toml".toPath()
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.Theme", templateFile = templatePath),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertEquals(TemplateConfig(configPath = templatePath, noDiscovery = false), config.template)
    }

    @Test
    @Burst
    fun `given absent or empty exclude patterns - when mapped to ParserConfig - then exclude regex is null`(
        case: AbsentPatternCase,
    ) {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.Theme", exclude = case.patterns),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertNull(config.exclude)
        assertNull(config.excludeDir)
    }

    @Test
    fun `given single exclude pattern - when mapped to ParserConfig - then preserves pattern text and matching behavior`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.Theme", exclude = listOf(".*_filled")),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        val exclude = assertNotNull(config.exclude)
        assertEquals(".*_filled", exclude.pattern)
        assertTrue(exclude.matches("ic_home_filled"))
        assertFalse(exclude.matches("ic_home_outlined"))
        assertNull(config.excludeDir)
    }

    @Test
    fun `given multiple exclude patterns - when mapped to ParserConfig - then joins with atomic group alternation and matches both`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                exclude = listOf(".*_filled", ".*_sharp"),
            ),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        val exclude = assertNotNull(config.exclude)
        assertEquals("(?>.*_filled)|(?>.*_sharp)", exclude.pattern)
        assertTrue(exclude.matches("ic_home_filled"))
        assertTrue(exclude.matches("ic_home_sharp"))
        assertFalse(exclude.matches("ic_home_outlined"))
        assertNull(config.excludeDir)
    }

    @Test
    @Burst
    fun `given absent or empty excludeDir patterns - when mapped to ParserConfig - then excludeDir regex is null`(
        case: AbsentPatternCase,
    ) {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.Theme", excludeDir = case.patterns),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertNull(config.excludeDir)
        assertNull(config.exclude)
    }

    @Test
    fun `given single excludeDir pattern - when mapped to ParserConfig - then preserves pattern text and matching behavior`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(theme = "com.example.Theme", excludeDir = listOf("drafts")),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        val excludeDir = assertNotNull(config.excludeDir)
        assertEquals("drafts", excludeDir.pattern)
        assertTrue(excludeDir.matches("drafts"))
        assertFalse(excludeDir.matches("icons"))
        assertNull(config.exclude)
    }

    @Test
    fun `given multiple excludeDir patterns - when mapped to ParserConfig - then joins with atomic group alternation and matches both`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                excludeDir = listOf("outline", "rounded"),
            ),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        val excludeDir = assertNotNull(config.excludeDir)
        assertEquals("(?>outline)|(?>rounded)", excludeDir.pattern)
        assertTrue(excludeDir.matches("outline"))
        assertTrue(excludeDir.matches("rounded"))
        assertFalse(excludeDir.matches("filled"))
        assertNull(config.exclude)
    }

    @Test
    fun `given explicit exclude filter overriding common - when merged and mapped - then replaces common exclude and keeps common excludeDir`() {
        // Arrange
        val common = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                exclude = listOf(".*_legacy"),
                excludeDir = listOf("archive"),
            ),
        )
        val spec = ProcessorSpec(
            icons = IconSpec(exclude = listOf(".*_draft", ".*_wip")),
        )

        // Act
        val config = spec.merge(common).toParserConfig(kmpPreview = false)

        // Assert
        val exclude = assertNotNull(config.exclude)
        assertEquals("(?>.*_draft)|(?>.*_wip)", exclude.pattern)
        assertTrue(exclude.matches("icon_draft"))
        assertTrue(exclude.matches("icon_wip"))
        assertFalse(exclude.matches("icon_legacy"))

        val excludeDir = assertNotNull(config.excludeDir)
        assertEquals("archive", excludeDir.pattern)
        assertTrue(excludeDir.matches("archive"))
    }

    @Test
    fun `given explicit excludeDir filter overriding common - when merged and mapped - then replaces common excludeDir and keeps common exclude`() {
        // Arrange
        val common = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                exclude = listOf(".*_legacy"),
                excludeDir = listOf("archive"),
            ),
        )
        val spec = ProcessorSpec(
            icons = IconSpec(excludeDir = listOf("temp", "cache")),
        )

        // Act
        val config = spec.merge(common).toParserConfig(kmpPreview = false)

        // Assert
        val exclude = assertNotNull(config.exclude)
        assertEquals(".*_legacy", exclude.pattern)
        assertTrue(exclude.matches("icon_legacy"))

        val excludeDir = assertNotNull(config.excludeDir)
        assertEquals("(?>temp)|(?>cache)", excludeDir.pattern)
        assertTrue(excludeDir.matches("temp"))
        assertTrue(excludeDir.matches("cache"))
        assertFalse(excludeDir.matches("archive"))
    }

    @Test
    fun `given explicit empty filter overriding common - when merged and mapped - then clears inherited filter`() {
        // Arrange
        val common = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                exclude = listOf(".*_legacy"),
                excludeDir = listOf("archive"),
            ),
        )
        val spec = ProcessorSpec(
            icons = IconSpec(exclude = emptyList(), excludeDir = emptyList()),
        )

        // Act
        val config = spec.merge(common).toParserConfig(kmpPreview = false)

        // Assert
        assertNull(config.exclude)
        assertNull(config.excludeDir)
    }

    @Test
    @Burst
    fun `given null or blank destinationPackage - when mapped to ParserConfig - then throws IllegalArgumentException`(
        packageCase: BlankOrNullCase,
    ) {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = packageCase.value,
            icons = IconSpec(theme = "com.example.Theme"),
        )

        // Act & Assert
        assertFailsWith<IllegalArgumentException> {
            spec.toParserConfig(kmpPreview = false)
        }
    }

    enum class AbsentPatternCase(val patterns: List<String>?) {
        Null(null),
        Empty(emptyList()),
    }

    enum class BlankOrNullCase(val value: String?) {
        Null(null),
        Empty(""),
        Whitespace("   "),
    }
}
