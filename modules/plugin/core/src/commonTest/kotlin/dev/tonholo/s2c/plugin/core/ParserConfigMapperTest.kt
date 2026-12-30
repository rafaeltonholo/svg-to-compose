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
        assertEquals(listOf(".*_draft"), config.excludePatterns.map { it.pattern })
        assertEquals(listOf("legacy"), config.excludeDirPatterns.map { it.pattern })
        assertEquals(1, config.effectiveExcludePatterns.size)
        assertEquals(1, config.effectiveExcludeDirPatterns.size)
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
        assertTrue(config.excludePatterns.isEmpty())
        assertTrue(config.excludeDirPatterns.isEmpty())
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
        assertTrue(config.excludePatterns.isEmpty())
        assertTrue(config.excludeDirPatterns.isEmpty())
        assertFalse(config.isFileExcluded("ic_home_filled"))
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
        assertEquals(listOf(".*_filled"), config.excludePatterns.map { it.pattern })
        assertEquals(1, config.effectiveExcludePatterns.size)
        assertTrue(exclude.matches("ic_home_filled"))
        assertFalse(exclude.matches("ic_home_outlined"))
        assertTrue(config.isFileExcluded("ic_home_filled"))
        assertFalse(config.isFileExcluded("ic_home_outlined"))
        assertNull(config.excludeDir)
        assertTrue(config.excludeDirPatterns.isEmpty())
    }

    @Test
    fun `given multiple exclude patterns - when mapped to ParserConfig - then keeps patterns independent and matches both`() {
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
        assertNull(config.exclude)
        assertEquals(listOf(".*_filled", ".*_sharp"), config.excludePatterns.map { it.pattern })
        assertEquals(listOf(".*_filled", ".*_sharp"), config.effectiveExcludePatterns.map { it.pattern })
        assertTrue(config.isFileExcluded("ic_home_filled"))
        assertTrue(config.isFileExcluded("ic_home_sharp"))
        assertFalse(config.isFileExcluded("ic_home_outlined"))
        assertNull(config.excludeDir)
        assertTrue(config.excludeDirPatterns.isEmpty())
    }

    @Test
    fun `given multiple exclude patterns needing full-match backtracking - when mapped to ParserConfig - then preserves backtracking`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                exclude = listOf("a|ab", ".*?_draft.*?"),
            ),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertNull(config.exclude)
        assertTrue(config.isFileExcluded("a"))
        assertTrue(config.isFileExcluded("ab"))
        assertTrue(config.isFileExcluded("ic_draft_v2.svg"))
        assertFalse(config.isFileExcluded("abc"))
        assertFalse(config.isFileExcluded("ic_home.svg"))
    }

    @Test
    fun `given multiple exclude patterns with capture backreferences - when mapped to ParserConfig - then isolates group numbering per pattern`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                exclude = listOf("(a)\\1", "(b)\\1"),
            ),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertNull(config.exclude)
        assertTrue(config.isFileExcluded("aa"))
        assertTrue(config.isFileExcluded("bb"))
        assertFalse(config.isFileExcluded("ab"))
        assertFalse(config.isFileExcluded("ba"))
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
        assertTrue(config.excludeDirPatterns.isEmpty())
        assertTrue(config.excludePatterns.isEmpty())
        assertFalse(config.isDirectoryExcluded("drafts"))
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
        assertEquals(listOf("drafts"), config.excludeDirPatterns.map { it.pattern })
        assertEquals(1, config.effectiveExcludeDirPatterns.size)
        assertTrue(excludeDir.matches("drafts"))
        assertFalse(excludeDir.matches("icons"))
        assertTrue(config.isDirectoryExcluded("drafts"))
        assertFalse(config.isDirectoryExcluded("icons"))
        assertNull(config.exclude)
        assertTrue(config.excludePatterns.isEmpty())
    }

    @Test
    fun `given multiple excludeDir patterns - when mapped to ParserConfig - then keeps patterns independent and matches both`() {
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
        assertNull(config.excludeDir)
        assertEquals(listOf("outline", "rounded"), config.excludeDirPatterns.map { it.pattern })
        assertEquals(listOf("outline", "rounded"), config.effectiveExcludeDirPatterns.map { it.pattern })
        assertTrue(config.isDirectoryExcluded("outline"))
        assertTrue(config.isDirectoryExcluded("rounded"))
        assertFalse(config.isDirectoryExcluded("filled"))
        assertNull(config.exclude)
        assertTrue(config.excludePatterns.isEmpty())
    }

    @Test
    fun `given multiple excludeDir patterns needing full-match backtracking - when mapped to ParserConfig - then preserves backtracking`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                excludeDir = listOf("a|ab", "v1|v10"),
            ),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertNull(config.excludeDir)
        assertTrue(config.isDirectoryExcluded("a"))
        assertTrue(config.isDirectoryExcluded("ab"))
        assertTrue(config.isDirectoryExcluded("v1"))
        assertTrue(config.isDirectoryExcluded("v10"))
        assertFalse(config.isDirectoryExcluded("abc"))
        assertFalse(config.isDirectoryExcluded("v2"))
    }

    @Test
    fun `given multiple excludeDir patterns with capture backreferences - when mapped to ParserConfig - then isolates group numbering per pattern`() {
        // Arrange
        val spec = ProcessorSpec(
            origin = "/assets/icons".toPath(),
            destinationPackage = "com.example.icons",
            icons = IconSpec(
                theme = "com.example.Theme",
                excludeDir = listOf("(a)\\1", "(b)\\1"),
            ),
        ).merge(common = null)

        // Act
        val config = spec.toParserConfig(kmpPreview = false)

        // Assert
        assertNull(config.excludeDir)
        assertTrue(config.isDirectoryExcluded("aa"))
        assertTrue(config.isDirectoryExcluded("bb"))
        assertFalse(config.isDirectoryExcluded("ab"))
        assertFalse(config.isDirectoryExcluded("ba"))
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
        assertNull(config.exclude)
        assertEquals(listOf(".*_draft", ".*_wip"), config.excludePatterns.map { it.pattern })
        assertTrue(config.isFileExcluded("icon_draft"))
        assertTrue(config.isFileExcluded("icon_wip"))
        assertFalse(config.isFileExcluded("icon_legacy"))

        val excludeDir = assertNotNull(config.excludeDir)
        assertEquals("archive", excludeDir.pattern)
        assertEquals(listOf("archive"), config.excludeDirPatterns.map { it.pattern })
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
        assertEquals(listOf(".*_legacy"), config.excludePatterns.map { it.pattern })
        assertTrue(exclude.matches("icon_legacy"))

        assertNull(config.excludeDir)
        assertEquals(listOf("temp", "cache"), config.excludeDirPatterns.map { it.pattern })
        assertTrue(config.isDirectoryExcluded("temp"))
        assertTrue(config.isDirectoryExcluded("cache"))
        assertFalse(config.isDirectoryExcluded("archive"))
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
        assertTrue(config.excludePatterns.isEmpty())
        assertTrue(config.excludeDirPatterns.isEmpty())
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

    @Test
    fun `given null empty single and multiple patterns - when compilePatterns - then returns independent regex list`() {
        // Act & Assert
        assertTrue(compilePatterns(null).isEmpty())
        assertTrue(compilePatterns(emptyList()).isEmpty())
        assertEquals(listOf(".*_filled"), compilePatterns(listOf(".*_filled")).map { it.pattern })
        assertEquals(
            listOf("(a)\\1", "(b)\\1"),
            compilePatterns(listOf("(a)\\1", "(b)\\1")).map { it.pattern },
        )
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
