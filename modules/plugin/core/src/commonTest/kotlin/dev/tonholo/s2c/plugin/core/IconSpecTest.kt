package dev.tonholo.s2c.plugin.core

import app.cash.burst.Burst
import dev.tonholo.s2c.AppDefaults
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IconSpecTest {
    @Test
    @Burst
    fun `given makeInternal flag - when deriving IconVisibility - then returns matching visibility`(
        case: VisibilityDerivationCase,
    ) {
        // Act
        val actual = IconVisibility.fromMakeInternal(case.makeInternal)

        // Assert
        assertEquals(case.expected, actual)
    }

    @Test
    fun `given empty IconSpec and null common - when merged - then resolves AppDefaults and empty theme`() {
        // Arrange
        val spec = IconSpec()

        // Act
        val merged = spec.merge(common = null)

        // Assert
        assertEquals(IconVisibility.fromMakeInternal(AppDefaults.MAKE_INTERNAL), merged.visibility)
        assertNull(merged.receiverType)
        assertEquals(AppDefaults.ADD_TO_MATERIAL_ICONS, merged.addToMaterialIcons)
        assertEquals(AppDefaults.MINIFIED, merged.minified)
        assertEquals(AppDefaults.NO_PREVIEW, merged.noPreview)
        assertEquals("", merged.theme)
        assertNull(merged.exclude)
        assertNull(merged.excludeDir)
        assertNull(merged.templateFile)
    }

    @Test
    fun `given empty IconSpec and empty common - when merged - then resolves AppDefaults and empty theme`() {
        // Arrange
        val spec = IconSpec()
        val common = IconSpec()

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals(IconVisibility.fromMakeInternal(AppDefaults.MAKE_INTERNAL), merged.visibility)
        assertNull(merged.receiverType)
        assertEquals(AppDefaults.ADD_TO_MATERIAL_ICONS, merged.addToMaterialIcons)
        assertEquals(AppDefaults.MINIFIED, merged.minified)
        assertEquals(AppDefaults.NO_PREVIEW, merged.noPreview)
        assertEquals("", merged.theme)
        assertNull(merged.exclude)
        assertNull(merged.excludeDir)
        assertNull(merged.templateFile)
    }

    @Test
    fun `given empty IconSpec and populated common - when merged - then inherits all fields from common`() {
        // Arrange
        val templatePath = "/project/s2c.template.toml".toPath()
        val common = IconSpec(
            visibility = IconVisibility.Internal,
            receiverType = "com.example.AppIcons",
            addToMaterialIcons = true,
            minified = true,
            noPreview = true,
            theme = "com.example.AppTheme",
            exclude = listOf(".*_filled", ".*_sharp"),
            excludeDir = listOf("drafts", "legacy"),
            templateFile = templatePath,
        )

        // Act
        val merged = IconSpec().merge(common)

        // Assert
        assertEquals(common, merged)
    }

    @Test
    fun `given explicit false booleans and Public visibility - when merged over common true values - then explicit values survive`() {
        // Arrange
        val common = IconSpec(
            visibility = IconVisibility.Internal,
            addToMaterialIcons = true,
            minified = true,
            noPreview = true,
            theme = "com.example.CommonTheme",
        )
        val spec = IconSpec(
            visibility = IconVisibility.Public,
            addToMaterialIcons = false,
            minified = false,
            noPreview = false,
        )

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals(IconVisibility.Public, merged.visibility)
        assertEquals(false, merged.addToMaterialIcons)
        assertEquals(false, merged.minified)
        assertEquals(false, merged.noPreview)
        assertEquals("com.example.CommonTheme", merged.theme)
    }

    @Test
    @Burst
    fun `given explicit blank strings - when merged over non-blank common - then blank strings survive`(
        case: BlankStringCase,
    ) {
        // Arrange
        val common = IconSpec(
            receiverType = "com.example.AppIcons",
            theme = "com.example.AppTheme",
        )
        val spec = IconSpec(
            receiverType = case.value,
            theme = case.value,
        )

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals(case.value, merged.receiverType)
        assertEquals(case.value, merged.theme)
    }

    @Test
    fun `given single icon setting override - when merged - then inherited template and unrelated filters are preserved`() {
        // Arrange
        val templatePath = "/project/config/s2c.template.toml".toPath()
        val common = IconSpec(
            visibility = IconVisibility.Internal,
            receiverType = "com.example.AppIcons",
            theme = "com.example.AppTheme",
            exclude = listOf(".*_filled"),
            excludeDir = listOf("legacy"),
            templateFile = templatePath,
        )
        val spec = IconSpec(minified = true)

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals(true, merged.minified)
        assertEquals(IconVisibility.Internal, merged.visibility)
        assertEquals("com.example.AppIcons", merged.receiverType)
        assertEquals("com.example.AppTheme", merged.theme)
        assertEquals(listOf(".*_filled"), merged.exclude)
        assertEquals(listOf("legacy"), merged.excludeDir)
        assertEquals(templatePath, merged.templateFile)
    }

    @Test
    fun `given explicit exclude filter - when merged - then replaces common exclude and preserves excludeDir and template`() {
        // Arrange
        val templatePath = "/project/s2c.template.toml".toPath()
        val common = IconSpec(
            exclude = listOf(".*_filled"),
            excludeDir = listOf("legacy"),
            templateFile = templatePath,
        )
        val spec = IconSpec(exclude = listOf(".*_draft", ".*_wip"))

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals(listOf(".*_draft", ".*_wip"), merged.exclude)
        assertEquals(listOf("legacy"), merged.excludeDir)
        assertEquals(templatePath, merged.templateFile)
    }

    @Test
    fun `given explicit excludeDir filter - when merged - then replaces common excludeDir and preserves exclude and template`() {
        // Arrange
        val templatePath = "/project/s2c.template.toml".toPath()
        val common = IconSpec(
            exclude = listOf(".*_filled"),
            excludeDir = listOf("legacy"),
            templateFile = templatePath,
        )
        val spec = IconSpec(excludeDir = listOf("temp"))

        // Act
        val merged = spec.merge(common)

        // Assert
        assertEquals(listOf(".*_filled"), merged.exclude)
        assertEquals(listOf("temp"), merged.excludeDir)
        assertEquals(templatePath, merged.templateFile)
    }

    @Test
    @Burst
    fun `given preview enabled and missing or blank theme - when validated - then returns exact theme error`(
        previewCase: PreviewEnabledCase,
        themeCase: BlankOrNullCase,
    ) {
        // Arrange
        val spec = IconSpec(noPreview = previewCase.noPreview, theme = themeCase.value)

        // Act
        val errors = spec.validate(processorName = "outlined")

        // Assert
        assertContentEquals(
            listOf(
                "Configuration 'svgToCompose.processor.outlined.icons': " +
                    "Theme name cannot be empty when Preview is enabled.",
            ),
            errors,
        )
    }

    @Test
    @Burst
    fun `given preview disabled and missing or blank theme - when validated - then passes`(
        themeCase: BlankOrNullCase,
    ) {
        // Arrange
        val spec = IconSpec(noPreview = true, theme = themeCase.value)

        // Act
        val errors = spec.validate(processorName = "outlined")

        // Assert
        assertContentEquals(emptyList(), errors)
    }

    @Test
    fun `given preview enabled and non-blank theme - when validated - then passes`() {
        // Arrange
        val spec = IconSpec(noPreview = false, theme = "com.example.AppTheme")

        // Act
        val errors = spec.validate(processorName = "outlined")

        // Assert
        assertContentEquals(emptyList(), errors)
    }

    enum class VisibilityDerivationCase(val makeInternal: Boolean, val expected: IconVisibility) {
        PublicWhenFalse(makeInternal = false, expected = IconVisibility.Public),
        InternalWhenTrue(makeInternal = true, expected = IconVisibility.Internal),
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

    enum class PreviewEnabledCase(val noPreview: Boolean?) {
        Default(null),
        ExplicitFalse(false),
    }
}
