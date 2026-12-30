package dev.tonholo.s2c.io

import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VectorFileEligibilityTest {
    private val iconsRoot = "/icons".toPath()

    private fun Path.isEligibleUnlimited(
        exclude: Regex? = null,
        excludeDir: Regex? = null,
    ): Boolean = isEligibleForProcessing(
        root = iconsRoot,
        recursive = true,
        maxDepth = null,
        exclude = exclude,
        excludeDir = excludeDir,
    )

    @Test
    fun `given svg file without filters - when isEligibleForProcessing - then returns true`() {
        // Arrange
        val path = "/icons/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleUnlimited()

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given xml file without filters - when isEligibleForProcessing - then returns true`() {
        // Arrange
        val path = "/icons/icon.xml".toPath()

        // Act
        val eligible = path.isEligibleUnlimited()

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given uppercase extension - when isEligibleForProcessing - then returns false`() {
        // Arrange
        val path = "/icons/ICON.SVG".toPath()

        // Act
        val eligible = path.isEligibleUnlimited()

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given unsupported extension - when isEligibleForProcessing - then returns false`() {
        // Arrange
        val path = "/icons/icon.png".toPath()

        // Act
        val eligible = path.isEligibleUnlimited()

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given file name matching exclude - when isEligibleForProcessing - then returns false`() {
        // Arrange
        val path = "/icons/icon_fill.svg".toPath()
        val exclude = ".*_fill\\.svg".toRegex()

        // Act
        val eligible = path.isEligibleUnlimited(exclude = exclude)

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given file name not matching exclude - when isEligibleForProcessing - then returns true`() {
        // Arrange
        val path = "/icons/icon.svg".toPath()
        val exclude = ".*_fill\\.svg".toRegex()

        // Act
        val eligible = path.isEligibleUnlimited(exclude = exclude)

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given file inside excluded dir - when isEligibleForProcessing - then returns false`() {
        // Arrange
        val path = "/icons/drafts/icon.svg".toPath()
        val excludeDir = "drafts".toRegex()

        // Act
        val eligible = path.isEligibleUnlimited(excludeDir = excludeDir)

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given file inside nested excluded dir - when isEligibleForProcessing - then returns false`() {
        // Arrange
        val path = "/icons/outlined/drafts/deep/icon.svg".toPath()
        val excludeDir = "drafts".toRegex()

        // Act
        val eligible = path.isEligibleUnlimited(excludeDir = excludeDir)

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given file in non-excluded nested dir - when isEligibleForProcessing - then returns true`() {
        // Arrange
        val path = "/icons/outlined/icon.svg".toPath()
        val excludeDir = "drafts".toRegex()

        // Act
        val eligible = path.isEligibleUnlimited(excludeDir = excludeDir)

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given root name matching excludeDir - when isEligibleForProcessing - then returns true`() {
        // Arrange
        val path = "/icons/icon.svg".toPath()
        val excludeDir = "icons".toRegex()

        // Act
        val eligible = path.isEligibleUnlimited(excludeDir = excludeDir)

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given recursive disabled - when file is directly in root - then returns true`() {
        // Arrange
        val path = "/icons/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleForProcessing(
            root = iconsRoot,
            recursive = false,
            maxDepth = null,
            exclude = null,
            excludeDir = null,
        )

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given recursive disabled - when file is in nested dir - then returns false`() {
        // Arrange
        val path = "/icons/nested/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleForProcessing(
            root = iconsRoot,
            recursive = false,
            maxDepth = null,
            exclude = null,
            excludeDir = null,
        )

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given recursive disabled with maxDepth set - when file is in nested dir - then returns false`() {
        // Arrange
        val path = "/icons/nested/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleForProcessing(
            root = iconsRoot,
            recursive = false,
            maxDepth = 5,
            exclude = null,
            excludeDir = null,
        )

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given maxDepth 1 - when file is at depth equal to limit - then returns true`() {
        // Arrange
        val path = "/icons/nested/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleForProcessing(
            root = iconsRoot,
            recursive = true,
            maxDepth = 1,
            exclude = null,
            excludeDir = null,
        )

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given maxDepth 1 - when file is beyond limit - then returns false`() {
        // Arrange
        val path = "/icons/nested/deep/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleForProcessing(
            root = iconsRoot,
            recursive = true,
            maxDepth = 1,
            exclude = null,
            excludeDir = null,
        )

        // Assert
        assertFalse(eligible)
    }

    @Test
    fun `given recursive with null maxDepth - when file is deeply nested - then returns true`() {
        // Arrange
        val path = "/icons/a/b/c/d/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleUnlimited()

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given svg and xml names - when hasVectorFileExtension - then only case-sensitive matches return true`() {
        // Arrange
        val svg = "/icons/icon.svg".toPath()
        val xml = "/icons/icon.xml".toPath()
        val upperSvg = "/icons/ICON.SVG".toPath()
        val png = "/icons/icon.png".toPath()

        // Act & Assert
        assertTrue(svg.hasVectorFileExtension())
        assertTrue(xml.hasVectorFileExtension())
        assertFalse(upperSvg.hasVectorFileExtension())
        assertFalse(png.hasVectorFileExtension())
    }

    @Test
    fun `given uppercase names - when hasVectorFileExtension ignoring case - then only supported extensions return true`() {
        // Arrange
        val upperSvg = "/icons/ICON.SVG".toPath()
        val upperXml = "/icons/ICON.XML".toPath()
        val upperPng = "/icons/ICON.PNG".toPath()

        // Act & Assert
        assertTrue(upperSvg.hasVectorFileExtension(ignoreCase = true))
        assertTrue(upperXml.hasVectorFileExtension(ignoreCase = true))
        assertFalse(upperPng.hasVectorFileExtension(ignoreCase = true))
    }

    @Test
    fun `given empty exclude lists - when isEligibleForProcessing - then returns true`() {
        // Arrange
        val path = "/icons/nested/icon.svg".toPath()

        // Act
        val eligible = path.isEligibleForProcessing(
            root = iconsRoot,
            recursive = true,
            maxDepth = null,
            exclude = emptyList(),
            excludeDir = emptyList(),
        )

        // Assert
        assertTrue(eligible)
    }

    @Test
    fun `given single-item exclude lists - when isEligibleForProcessing - then matches single-regex behavior`() {
        // Arrange
        val excludedByFile = "/icons/icon_fill.svg".toPath()
        val excludedByDir = "/icons/drafts/icon.svg".toPath()
        val kept = "/icons/outlined/icon.svg".toPath()
        val exclude = listOf(".*_fill\\.svg".toRegex())
        val excludeDir = listOf("drafts".toRegex())

        // Act & Assert
        assertFalse(
            excludedByFile.isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
                excludeDir = excludeDir,
            ),
        )
        assertFalse(
            excludedByDir.isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
                excludeDir = excludeDir,
            ),
        )
        assertTrue(
            kept.isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
                excludeDir = excludeDir,
            ),
        )
    }

    @Test
    fun `given multiple exclude patterns requiring full-match backtracking - when isEligibleForProcessing - then excludes matching files`() {
        // Arrange
        val exclude = listOf("a|ab\\.svg".toRegex(), ".*?_draft.*?".toRegex())

        // Act & Assert
        assertFalse(
            "/icons/ab.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
            ),
        )
        assertFalse(
            "/icons/ic_draft_v2.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
            ),
        )
        assertTrue(
            "/icons/ac.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
            ),
        )
    }

    @Test
    fun `given multiple exclude patterns with capture backreferences - when isEligibleForProcessing - then isolates capture groups per pattern`() {
        // Arrange
        val exclude = listOf("(a)\\1\\.svg".toRegex(), "(b)\\1\\.svg".toRegex())

        // Act & Assert
        assertFalse(
            "/icons/aa.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
            ),
        )
        assertFalse(
            "/icons/bb.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
            ),
        )
        assertTrue(
            "/icons/ab.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                exclude = exclude,
            ),
        )
    }

    @Test
    fun `given multiple excludeDir patterns requiring full-match backtracking - when isEligibleForProcessing - then excludes matching dirs`() {
        // Arrange
        val excludeDir = listOf("a|ab".toRegex(), "v1|v10".toRegex())

        // Act & Assert
        assertFalse(
            "/icons/ab/icon.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                excludeDir = excludeDir,
            ),
        )
        assertFalse(
            "/icons/v10/deep/icon.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                excludeDir = excludeDir,
            ),
        )
        assertTrue(
            "/icons/v2/icon.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                excludeDir = excludeDir,
            ),
        )
    }

    @Test
    fun `given multiple excludeDir patterns with capture backreferences - when isEligibleForProcessing - then isolates capture groups per pattern`() {
        // Arrange
        val excludeDir = listOf("(a)\\1".toRegex(), "(b)\\1".toRegex())

        // Act & Assert
        assertFalse(
            "/icons/aa/icon.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                excludeDir = excludeDir,
            ),
        )
        assertFalse(
            "/icons/bb/icon.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                excludeDir = excludeDir,
            ),
        )
        assertTrue(
            "/icons/ab/icon.svg".toPath().isEligibleForProcessing(
                root = iconsRoot,
                recursive = true,
                maxDepth = null,
                excludeDir = excludeDir,
            ),
        )
    }

    @Test
    fun `given root name matching one of multiple excludeDir patterns - when isEligibleForProcessing - then returns true`() {
        // Arrange
        val path = "/icons/icon.svg".toPath()
        val excludeDir = listOf("icons".toRegex(), "drafts".toRegex())

        // Act
        val eligible = path.isEligibleForProcessing(
            root = iconsRoot,
            recursive = true,
            maxDepth = null,
            excludeDir = excludeDir,
        )

        // Assert
        assertTrue(eligible)
    }
}
