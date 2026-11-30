package dev.tonholo.s2c.domain.svg

import app.cash.burst.Burst
import app.cash.burst.burstValues
import dev.tonholo.s2c.domain.ImageVectorNode
import dev.tonholo.s2c.domain.PathNodes
import dev.tonholo.s2c.domain.emit
import dev.tonholo.s2c.extensions.removeTrailingZero
import dev.tonholo.s2c.extensions.toInt
import dev.tonholo.s2c.extensions.toStringConsistent
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SvgPathArcToTests : BaseSvgTest() {
    data class ArcParams(
        val a: Float,
        val b: Float,
        val theta: Float,
        val isMoreThanHalf: Boolean,
        val isPositiveArc: Boolean,
        val x: Float,
        val y: Float,
    ) {
        override fun toString(): String =
            "${this.a} ${this.b} $theta ${isMoreThanHalf.toInt()} ${isPositiveArc.toInt()} $x $y"
                .removeTrailingZero()
    }

    @Test
    fun `ensure a 'a' command is parsed to ArcTo relative`() {
        // Arrange
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "a 5 3 20 0 1 8 8",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = false) } as ImageVectorNode.Path
        val nodes = node.wrapper.nodes
        // Assert
        assertEquals(expected = 1, actual = nodes.size)
        with(nodes.first()) {
            assertIs<PathNodes.ArcTo>(this)
            assertTrue(isRelative)
        }
    }

    @Test
    fun `ensure no space after flags doesn't break the logic`() {
        // Arrange
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "a20 60 45 0130 20 " +
                    "a20 60 45 01-30 20 " +
                    "a20 60 45 01-.30 20 " +
                    "a20 60 45 10-.30 20 " +
                    "a20 60 45 11-.30 20 " +
                    "a20 60 45 01.3 20 " +
                    "a20 60 45 01.0 20 " +
                    "a20 60 45 11.0 20 " +
                    "a20 60 45 0 1 30 20",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = true) } as ImageVectorNode.Path
        val nodes = node.wrapper.nodes
        // Assert
        assertEquals(expected = 9, actual = nodes.size)
        assertEquals(expected = 9, actual = nodes.filterIsInstance<PathNodes.ArcTo>().size)

        val commands = nodes.map {
            it.buildParameters().apply { println(this) }.size
        }.toSet()
        assertEquals(expected = 1, actual = commands.size)
    }

    @Test
    fun `ensure a 'A' command is parsed to ArcTo`() {
        // Arrange
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "A 5 3 20 0 1 8 8",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = false) } as ImageVectorNode.Path
        val nodes = node.wrapper.nodes
        // Assert
        assertEquals(expected = 1, actual = nodes.size)
        with(nodes.first()) {
            assertIs<PathNodes.ArcTo>(this)
            assertFalse(isRelative)
        }
    }

    @Test
    @Burst
    fun `given absolute arc with concatenated flags - when parsed - then flags are separated`(
        flags: String = burstValues("00", "01", "10", "11"),
    ) {
        // Arrange
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "M10 80 A25 25 0 $flags 50 50",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = false) } as ImageVectorNode.Path
        val nodes = node.wrapper.nodes
        // Assert
        assertEquals(expected = 2, actual = nodes.size)
        val arcTo = nodes[1]
        assertIs<PathNodes.ArcTo>(arcTo)
        assertFalse(arcTo.isRelative)
        assertEquals(expected = 25.0, actual = arcTo.a)
        assertEquals(expected = 25.0, actual = arcTo.b)
        assertEquals(expected = 0.0, actual = arcTo.theta)
        assertEquals(expected = flags[0] == '1', actual = arcTo.isMoreThanHalf)
        assertEquals(expected = flags[1] == '1', actual = arcTo.isPositiveArc)
        assertEquals(expected = 50.0, actual = arcTo.x)
        assertEquals(expected = 50.0, actual = arcTo.y)
    }

    @Test
    @Burst
    fun `given arc with leading dot radii - when parsed - then the endpoint keeps its digits`(
        command: Char = burstValues('A', 'a'),
    ) {
        // Arrange
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "M0 0 ${command}5 .5 .5 0 1 20 20",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = false) } as ImageVectorNode.Path
        val arcTo = node.wrapper.nodes[1]
        // Assert
        assertIs<PathNodes.ArcTo>(arcTo)
        assertEquals(expected = 20.0, actual = arcTo.x)
        assertEquals(expected = 20.0, actual = arcTo.y)
    }

    @Test
    fun `given absolute arcs with no space after flags - when parsed - then every arc keeps its flags and endpoint`() {
        // Arrange
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "A20 60 45 0130 20 " +
                    "A20 60 45 01-30 20 " +
                    "A20 60 45 01-.30 20 " +
                    "A20 60 45 10-.30 20 " +
                    "A20 60 45 11-.30 20 " +
                    "A20 60 45 01.3 20 " +
                    "A20 60 45 01.0 20 " +
                    "A20 60 45 11.0 20 " +
                    "A20 60 45 0 1 30 20",
            ),
        )
        val expected = listOf(
            flagsAndEndpoint(isMoreThanHalf = false, isPositiveArc = true, x = 30.0),
            flagsAndEndpoint(isMoreThanHalf = false, isPositiveArc = true, x = -30.0),
            flagsAndEndpoint(isMoreThanHalf = false, isPositiveArc = true, x = -0.3),
            flagsAndEndpoint(isMoreThanHalf = true, isPositiveArc = false, x = -0.3),
            flagsAndEndpoint(isMoreThanHalf = true, isPositiveArc = true, x = -0.3),
            flagsAndEndpoint(isMoreThanHalf = false, isPositiveArc = true, x = 0.3),
            flagsAndEndpoint(isMoreThanHalf = false, isPositiveArc = true, x = 0.0),
            flagsAndEndpoint(isMoreThanHalf = true, isPositiveArc = true, x = 0.0),
            flagsAndEndpoint(isMoreThanHalf = false, isPositiveArc = true, x = 30.0),
        )
        // Act
        val node = with(logger) { path.asNode(minified = true) } as ImageVectorNode.Path
        // Assert
        val actual = node.wrapper.nodes.map { arcTo ->
            assertIs<PathNodes.ArcTo>(arcTo)
            assertFalse(arcTo.isRelative)
            arcTo.toParsedArc()
        }
        assertEquals(expected, actual)
    }

    @Test
    @Burst
    fun `given arc with numbers not separated by whitespace - when parsed - then every argument is read`(
        command: Char = burstValues('A', 'a'),
        arc: ArcWithoutWhitespace,
    ) {
        // Arrange
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "M0 0 ${command}${arc.arguments}",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = false) } as ImageVectorNode.Path
        val nodes = node.wrapper.nodes
        // Assert
        assertEquals(expected = 2, actual = nodes.size)
        val arcTo = nodes[1]
        assertIs<PathNodes.ArcTo>(arcTo)
        assertEquals(expected = command.isLowerCase(), actual = arcTo.isRelative)
        assertEquals(expected = arc.expected, actual = arcTo.toParsedArc())
    }

    @Test
    fun `ensure materialize generates arcTo instruction properly`() {
        // Arrange
        val nonRelative = ArcParams(
            a = 5f,
            b = 3f,
            theta = 20f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x = 8f,
            y = 8f,
        )
        val relative = ArcParams(
            a = 15f,
            b = 13f,
            theta = 50f,
            isMoreThanHalf = true,
            isPositiveArc = false,
            x = 18f,
            y = 80f,
        )
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "A$nonRelative a$relative",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = false) } as ImageVectorNode.Path
        val materialized = node.wrapper.nodes.map { it.emit() }.toTypedArray()

        // Assert
        with(nonRelative) {
            assertContains(
                array = materialized,
                element = """
                |// A $this
                |arcTo(
                |    horizontalEllipseRadius = ${a.toStringConsistent()}f,
                |    verticalEllipseRadius = ${b.toStringConsistent()}f,
                |    theta = ${theta.toStringConsistent()}f,
                |    isMoreThanHalf = $isMoreThanHalf,
                |    isPositiveArc = $isPositiveArc,
                |    x1 = ${x.toStringConsistent()}f,
                |    y1 = ${y.toStringConsistent()}f,
                |)
                |
                """.trimMargin(),
            )
        }
        with(relative) {
            assertContains(
                array = materialized,
                element = """
                |// a $this
                |arcToRelative(
                |    a = ${a.toStringConsistent()}f,
                |    b = ${b.toStringConsistent()}f,
                |    theta = ${theta.toStringConsistent()}f,
                |    isMoreThanHalf = $isMoreThanHalf,
                |    isPositiveArc = $isPositiveArc,
                |    dx1 = ${x.toStringConsistent()}f,
                |    dy1 = ${y.toStringConsistent()}f,
                |)
                |
                """.trimMargin(),
            )
        }
    }

    @Test
    fun `ensure materialize generates arcTo with a close instruction properly`() {
        // Arrange
        val nonRelative = ArcParams(
            a = 5f,
            b = 3f,
            theta = 20f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x = 8f,
            y = 8f,
        )
        val relative = ArcParams(
            a = 15f,
            b = 13f,
            theta = 50f,
            isMoreThanHalf = true,
            isPositiveArc = false,
            x = 18f,
            y = 80f,
        )
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "A${nonRelative}z a${relative}z",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = false) } as ImageVectorNode.Path
        val materialized = node.wrapper.nodes.map { it.emit() }.toTypedArray()

        // Assert
        with(nonRelative) {
            assertContains(
                array = materialized,
                element = """
                |// A ${this}z
                |arcTo(
                |    horizontalEllipseRadius = ${a.toStringConsistent()}f,
                |    verticalEllipseRadius = ${b.toStringConsistent()}f,
                |    theta = ${theta.toStringConsistent()}f,
                |    isMoreThanHalf = $isMoreThanHalf,
                |    isPositiveArc = $isPositiveArc,
                |    x1 = ${x.toStringConsistent()}f,
                |    y1 = ${y.toStringConsistent()}f,
                |)
                |close()
                |
                """.trimMargin(),
            )
        }
        with(relative) {
            assertContains(
                array = materialized,
                element = """
                |// a ${this}z
                |arcToRelative(
                |    a = ${a.toStringConsistent()}f,
                |    b = ${b.toStringConsistent()}f,
                |    theta = ${theta.toStringConsistent()}f,
                |    isMoreThanHalf = $isMoreThanHalf,
                |    isPositiveArc = $isPositiveArc,
                |    dx1 = ${x.toStringConsistent()}f,
                |    dy1 = ${y.toStringConsistent()}f,
                |)
                |close()
                |
                """.trimMargin(),
            )
        }
    }

    @Test
    fun `ensure materialize generates arcTo with inlined parameters and no comment when minified`() {
        // Arrange
        val nonRelative = ArcParams(
            a = 5f,
            b = 3f,
            theta = 20f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x = 8f,
            y = 8f,
        )
        val relative = ArcParams(
            a = 15f,
            b = 13f,
            theta = 50f,
            isMoreThanHalf = true,
            isPositiveArc = false,
            x = 18f,
            y = 80f,
        )
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "A$nonRelative a$relative",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = true) } as ImageVectorNode.Path
        val materialized = node.wrapper.nodes.map { it.emit() }.toTypedArray()

        // Assert
        with(nonRelative) {
            assertContains(
                array = materialized,
                element = buildString {
                    append("arcTo(")
                    append("horizontalEllipseRadius = ${a.toStringConsistent()}f,")
                    append(" verticalEllipseRadius = ${b.toStringConsistent()}f,")
                    append(" theta = ${theta.toStringConsistent()}f,")
                    append(" isMoreThanHalf = $isMoreThanHalf,")
                    append(" isPositiveArc = $isPositiveArc,")
                    append(" x1 = ${x.toStringConsistent()}f,")
                    append(" y1 = ${y.toStringConsistent()}f")
                    append(")")
                },
            )
        }
        with(relative) {
            assertContains(
                array = materialized,
                element = buildString {
                    append("arcToRelative(")
                    append("a = ${a.toStringConsistent()}f,")
                    append(" b = ${b.toStringConsistent()}f,")
                    append(" theta = ${theta.toStringConsistent()}f,")
                    append(" isMoreThanHalf = $isMoreThanHalf,")
                    append(" isPositiveArc = $isPositiveArc,")
                    append(" dx1 = ${x.toStringConsistent()}f,")
                    append(" dy1 = ${y.toStringConsistent()}f")
                    append(")")
                },
            )
        }
    }

    @Test
    fun `ensure materialize generates arcTo with inlined parameters and no comment with close instruction when minified`() {
        // Arrange
        val nonRelative = ArcParams(
            a = 5f,
            b = 3f,
            theta = 20f,
            isMoreThanHalf = false,
            isPositiveArc = true,
            x = 8f,
            y = 8f,
        )
        val relative = ArcParams(
            a = 15f,
            b = 13f,
            theta = 50f,
            isMoreThanHalf = true,
            isPositiveArc = false,
            x = 18f,
            y = 80f,
        )
        val path = SvgPathNode(
            parent = root,
            attributes = mutableMapOf(
                "d" to "A${nonRelative}z a${relative}z",
            ),
        )
        // Act
        val node = with(logger) { path.asNode(minified = true) } as ImageVectorNode.Path
        val materialized = node.wrapper.nodes.map { it.emit() }.toTypedArray()

        // Assert
        with(nonRelative) {
            assertContains(
                array = materialized,
                element = buildString {
                    append("arcTo(")
                    append("horizontalEllipseRadius = ${a.toStringConsistent()}f,")
                    append(" verticalEllipseRadius = ${b.toStringConsistent()}f,")
                    append(" theta = ${theta.toStringConsistent()}f,")
                    append(" isMoreThanHalf = $isMoreThanHalf,")
                    append(" isPositiveArc = $isPositiveArc,")
                    append(" x1 = ${x.toStringConsistent()}f,")
                    append(" y1 = ${y.toStringConsistent()}f")
                    append(")")
                    appendLine()
                    append("close()")
                },
            )
        }
        with(relative) {
            assertContains(
                array = materialized,
                element = buildString {
                    append("arcToRelative(")
                    append("a = ${a.toStringConsistent()}f,")
                    append(" b = ${b.toStringConsistent()}f,")
                    append(" theta = ${theta.toStringConsistent()}f,")
                    append(" isMoreThanHalf = $isMoreThanHalf,")
                    append(" isPositiveArc = $isPositiveArc,")
                    append(" dx1 = ${x.toStringConsistent()}f,")
                    append(" dy1 = ${y.toStringConsistent()}f")
                    append(")")
                    appendLine()
                    append("close()")
                },
            )
        }
    }

    data class ParsedArc(
        val a: Double,
        val b: Double,
        val theta: Double,
        val isMoreThanHalf: Boolean,
        val isPositiveArc: Boolean,
        val x: Double,
        val y: Double,
    )

    enum class ArcWithoutWhitespace(val arguments: String, val expected: ParsedArc) {
        AdjacentDotAfterDecimal(
            arguments = "5 1.5.5 01 20 20",
            expected = ParsedArc(
                a = 5.0,
                b = 1.5,
                theta = 0.5,
                isMoreThanHalf = false,
                isPositiveArc = true,
                x = 20.0,
                y = 20.0,
            ),
        ),
        DotAndMinusAfterDecimal(
            arguments = "5.5.5-30 0 1 20 20",
            expected = ParsedArc(
                a = 5.5,
                b = 0.5,
                theta = -30.0,
                isMoreThanHalf = false,
                isPositiveArc = true,
                x = 20.0,
                y = 20.0,
            ),
        ),
        LeadingDotNumbers(
            arguments = ".5.5.5 0 1 20 20",
            expected = ParsedArc(
                a = 0.5,
                b = 0.5,
                theta = 0.5,
                isMoreThanHalf = false,
                isPositiveArc = true,
                x = 20.0,
                y = 20.0,
            ),
        ),
        ExponentSigns(
            arguments = "1e-5 1E-5 0 0 1 20 20",
            expected = ParsedArc(
                a = 1e-5,
                b = 1e-5,
                theta = 0.0,
                isMoreThanHalf = false,
                isPositiveArc = true,
                x = 20.0,
                y = 20.0,
            ),
        ),
        MinusAfterExponent(
            arguments = "1e-5 1E-5-30 01 20 20",
            expected = ParsedArc(
                a = 1e-5,
                b = 1e-5,
                theta = -30.0,
                isMoreThanHalf = false,
                isPositiveArc = true,
                x = 20.0,
                y = 20.0,
            ),
        ),
    }

    private fun flagsAndEndpoint(
        isMoreThanHalf: Boolean,
        isPositiveArc: Boolean,
        x: Double,
    ) = ParsedArc(
        a = 20.0,
        b = 60.0,
        theta = 45.0,
        isMoreThanHalf = isMoreThanHalf,
        isPositiveArc = isPositiveArc,
        x = x,
        y = 20.0,
    )

    private fun PathNodes.ArcTo.toParsedArc() = ParsedArc(
        a = a,
        b = b,
        theta = theta,
        isMoreThanHalf = isMoreThanHalf,
        isPositiveArc = isPositiveArc,
        x = x,
        y = y,
    )
}
