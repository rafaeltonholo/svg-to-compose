package dev.tonholo.s2c.io

import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * JVM-only because the `LITERAL` and `COMMENTS` options do not exist in the
 * common [RegexOption].
 */
class VectorFileEligibilityJvmTest {
    private val root = "/icons".toPath()

    @Test
    fun `given a literal exclude pattern - when checked - then only the exact name is excluded`() {
        val exclude = listOf(Regex("draft.svg", RegexOption.LITERAL))

        assertFalse(isEligible("draft.svg", exclude))
        assertTrue(isEligible("draft-svg.svg", exclude))
    }

    @Test
    fun `given an exclude pattern ending in a comment - when checked - then the comment is ignored`() {
        val exclude = listOf(Regex("draft\\.svg # work in progress", RegexOption.COMMENTS))

        assertFalse(isEligible("draft.svg", exclude))
        assertTrue(isEligible("final.svg", exclude))
    }

    private fun isEligible(name: String, exclude: List<Regex>): Boolean =
        (root / name).isEligibleForProcessing(root = root, recursive = false, maxDepth = null, exclude = exclude)
}
