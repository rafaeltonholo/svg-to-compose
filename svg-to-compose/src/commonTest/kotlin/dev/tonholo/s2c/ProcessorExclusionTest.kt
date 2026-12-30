package dev.tonholo.s2c

import dev.tonholo.s2c.dispatching.SequentialFileDispatcher
import dev.tonholo.s2c.domain.IconFileContents
import dev.tonholo.s2c.emitter.CodeEmitter
import dev.tonholo.s2c.emitter.editorconfig.fakeEditorConfigReader
import dev.tonholo.s2c.emitter.fakeCodeEmitterFactory
import dev.tonholo.s2c.emitter.template.config.fakeTemplateConfigReader
import dev.tonholo.s2c.io.FileManager
import dev.tonholo.s2c.io.fakeIconWriter
import dev.tonholo.s2c.logger.fakeLogger
import dev.tonholo.s2c.optimizer.fakeOptimizerFactory
import dev.tonholo.s2c.parser.ParserConfig
import dev.tonholo.s2c.parser.fakeImageParser
import dev.tonholo.s2c.runtime.fakeS2cConfig
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProcessorExclusionTest {
    private val stubCodeEmitter = object : CodeEmitter {
        override fun emit(contents: IconFileContents): String = "// generated"
    }

    private fun testConfig(
        exclude: Regex? = null,
        excludeDir: Regex? = null,
        excludePatterns: List<Regex> = emptyList(),
        excludeDirPatterns: List<Regex> = emptyList(),
    ) = ParserConfig(
        pkg = "dev.test",
        theme = "TestTheme",
        optimize = false,
        receiverType = null,
        addToMaterial = false,
        kmpPreview = false,
        noPreview = true,
        makeInternal = false,
        minified = false,
        exclude = exclude,
        excludeDir = excludeDir,
        keepTempFolder = true,
        excludePatterns = excludePatterns,
        excludeDirPatterns = excludeDirPatterns,
    )

    private fun createProcessor(
        fileSystem: FakeFileSystem,
        parsedIcons: MutableList<String>,
    ): Processor {
        val logger = fakeLogger {
            debugSection<Any?> { _, block -> block() }
            verboseSection<Any?> { _, block -> block() }
        }
        val fileManager = FileManager(fileSystem = fileSystem, logger = logger)
        val iconWriter = fakeIconWriter {
            write { iconName, _, output -> output / "$iconName.kt" }
        }
        val parser = fakeImageParser {
            parseToModel { _, iconName, _ ->
                parsedIcons.add(iconName)
                IconFileContents(
                    pkg = "dev.test",
                    iconName = iconName,
                    theme = "TestTheme",
                    width = 24f,
                    height = 24f,
                    viewportWidth = 24f,
                    viewportHeight = 24f,
                    nodes = emptyList(),
                )
            }
        }
        return Processor(
            config = fakeS2cConfig(),
            logger = logger,
            fileManager = fileManager,
            iconWriter = iconWriter,
            tempDirectory = "/temp".toPath(),
            optimizers = fakeOptimizerFactory { optimize { file -> file } },
            parser = parser,
            codeEmitterFactory = fakeCodeEmitterFactory { create { _, _, _ -> stubCodeEmitter } },
            editorConfigReader = fakeEditorConfigReader { resolve { _, defaults -> defaults } },
            templateConfigReader = fakeTemplateConfigReader { discover { null } },
            fileDispatcher = SequentialFileDispatcher,
        )
    }

    private fun FakeFileSystem.createSvgFiles(vararg paths: String) {
        paths.forEach { raw ->
            val path = raw.toPath()
            path.parent?.let(::createDirectories)
            write(path) { writeUtf8("<svg/>") }
        }
    }

    @Test
    fun `given directory with multiple excludePatterns requiring full-match backtracking - when run - then skips matching files`() {
        // Arrange
        val fs = FakeFileSystem()
        fs.createSvgFiles(
            "/input/ab.svg",
            "/input/ic_draft_v2.svg",
            "/input/keep.svg",
        )
        val parsed = mutableListOf<String>()
        val processor = createProcessor(fs, parsed)
        val config = testConfig(
            excludePatterns = listOf("a|ab\\.svg".toRegex(), ".*?_draft.*?".toRegex()),
        )

        // Act
        processor.run(
            path = "/input",
            output = "/output",
            config = config,
            recursive = false,
        )

        // Assert
        assertEquals(listOf("keep"), parsed)
    }

    @Test
    fun `given directory with multiple excludePatterns using capture backreferences - when run - then isolates captures per pattern`() {
        // Arrange
        val fs = FakeFileSystem()
        fs.createSvgFiles(
            "/input/aa.svg",
            "/input/bb.svg",
            "/input/ab.svg",
        )
        val parsed = mutableListOf<String>()
        val processor = createProcessor(fs, parsed)
        val config = testConfig(
            excludePatterns = listOf("(a)\\1\\.svg".toRegex(), "(b)\\1\\.svg".toRegex()),
        )

        // Act
        processor.run(
            path = "/input",
            output = "/output",
            config = config,
            recursive = false,
        )

        // Assert
        assertEquals(listOf("ab"), parsed)
    }

    @Test
    fun `given directory with multiple excludeDirPatterns requiring full-match backtracking - when run - then skips matching directories`() {
        // Arrange
        val fs = FakeFileSystem()
        fs.createSvgFiles(
            "/input/ab/from_ab.svg",
            "/input/v10/from_v10.svg",
            "/input/v2/from_v2.svg",
        )
        val parsed = mutableListOf<String>()
        val processor = createProcessor(fs, parsed)
        val config = testConfig(
            excludeDirPatterns = listOf("a|ab".toRegex(), "v1|v10".toRegex()),
        )

        // Act
        processor.run(
            path = "/input",
            output = "/output",
            config = config,
            recursive = true,
        )

        // Assert
        assertEquals(listOf("from_v2"), parsed)
    }

    @Test
    fun `given directory with multiple excludeDirPatterns using capture backreferences - when run - then isolates captures per pattern`() {
        // Arrange
        val fs = FakeFileSystem()
        fs.createSvgFiles(
            "/input/aa/from_aa.svg",
            "/input/bb/from_bb.svg",
            "/input/ab/from_ab.svg",
        )
        val parsed = mutableListOf<String>()
        val processor = createProcessor(fs, parsed)
        val config = testConfig(
            excludeDirPatterns = listOf("(a)\\1".toRegex(), "(b)\\1".toRegex()),
        )

        // Act
        processor.run(
            path = "/input",
            output = "/output",
            config = config,
            recursive = true,
        )

        // Assert
        assertEquals(listOf("from_ab"), parsed)
    }

    @Test
    fun `given single file input with multiple excludePatterns - when run - then evaluates backtracking and capture references independently`() {
        // Arrange
        val fs = FakeFileSystem()
        fs.createSvgFiles(
            "/input/ab.svg",
            "/input/aa.svg",
            "/input/bb.svg",
            "/input/keep.svg",
        )
        val parsed = mutableListOf<String>()
        val processor = createProcessor(fs, parsed)
        val backtrackingConfig = testConfig(
            excludePatterns = listOf("a|ab\\.svg".toRegex(), "c\\.svg".toRegex()),
        )
        val captureConfig = testConfig(
            excludePatterns = listOf("(a)\\1\\.svg".toRegex(), "(b)\\1\\.svg".toRegex()),
        )

        // Act
        val skippedBacktracking = processor.run(
            path = "/input/ab.svg",
            output = "/output/Ab.kt",
            config = backtrackingConfig,
            recursive = false,
        )
        val skippedFirstCapture = processor.run(
            path = "/input/aa.svg",
            output = "/output/Aa.kt",
            config = captureConfig,
            recursive = false,
        )
        val skippedSecondCapture = processor.run(
            path = "/input/bb.svg",
            output = "/output/Bb.kt",
            config = captureConfig,
            recursive = false,
        )
        val processed = processor.run(
            path = "/input/keep.svg",
            output = "/output/Keep.kt",
            config = captureConfig,
            recursive = false,
        )

        // Assert
        assertTrue(skippedBacktracking.isEmpty())
        assertTrue(skippedFirstCapture.isEmpty())
        assertTrue(skippedSecondCapture.isEmpty())
        assertEquals(1, processed.size)
        assertEquals(listOf("Keep"), parsed)
    }

    @Test
    fun `given legacy single exclude and excludeDir Regex - when run - then preserves single-regex behavior`() {
        // Arrange
        val fs = FakeFileSystem()
        fs.createSvgFiles(
            "/input/draft_icon.svg",
            "/input/legacy/old.svg",
            "/input/active/keep.svg",
        )
        val parsed = mutableListOf<String>()
        val processor = createProcessor(fs, parsed)
        val config = testConfig(
            exclude = "draft_.*\\.svg".toRegex(),
            excludeDir = "legacy".toRegex(),
        )

        // Act
        val skippedSingleFile = processor.run(
            path = "/input/draft_icon.svg",
            output = "/output/DraftIcon.kt",
            config = config,
            recursive = false,
        )
        processor.run(
            path = "/input",
            output = "/output",
            config = config,
            recursive = true,
        )

        // Assert
        assertTrue(skippedSingleFile.isEmpty())
        assertEquals(listOf("keep"), parsed)
    }

    @Test
    fun `given empty exclusion settings - when run - then processes all files`() {
        // Arrange
        val fs = FakeFileSystem()
        fs.createSvgFiles(
            "/input/one.svg",
            "/input/sub/two.svg",
        )
        val parsed = mutableListOf<String>()
        val processor = createProcessor(fs, parsed)
        val config = testConfig()

        // Act
        processor.run(
            path = "/input",
            output = "/output",
            config = config,
            recursive = true,
        )

        // Assert
        assertEquals(setOf("one", "two"), parsed.toSet())
    }

    @Test
    fun `given ParserConfig exclusion resolution - when checked - then handles empty single deduplicated and combined patterns`() {
        // Arrange
        val single = ".*_draft".toRegex()
        val emptyConfig = testConfig()
        val legacyOnly = testConfig(exclude = single, excludeDir = "legacy".toRegex())
        val sharedSingle = testConfig(exclude = single, excludePatterns = listOf(single))
        val combined = testConfig(
            exclude = single,
            excludePatterns = listOf("(a)\\1".toRegex(), "(b)\\1".toRegex()),
        )

        // Act & Assert
        assertTrue(emptyConfig.effectiveExcludePatterns.isEmpty())
        assertFalse(emptyConfig.isFileExcluded("anything"))
        assertFalse(emptyConfig.isDirectoryExcluded("anything"))

        assertEquals(listOf(single), legacyOnly.effectiveExcludePatterns)
        assertTrue(legacyOnly.isFileExcluded("icon_draft"))
        assertTrue(legacyOnly.isDirectoryExcluded("legacy"))

        assertEquals(listOf(single), sharedSingle.effectiveExcludePatterns)

        assertEquals(3, combined.effectiveExcludePatterns.size)
        assertTrue(combined.isFileExcluded("icon_draft"))
        assertTrue(combined.isFileExcluded("aa"))
        assertTrue(combined.isFileExcluded("bb"))
        assertFalse(combined.isFileExcluded("ab"))
    }

    @Test
    fun `given ParserConfig with alternation exclusion patterns - when checked - then matches full names`() {
        // Arrange
        val config = testConfig(
            excludePatterns = listOf("a|ab\\.svg".toRegex(), "c\\.svg".toRegex()),
            excludeDirPatterns = listOf("a|ab".toRegex(), "v1|v10".toRegex()),
        )

        // Act & Assert
        assertTrue(config.isFileExcluded("a"))
        assertTrue(config.isFileExcluded("ab.svg"))
        assertFalse(config.isFileExcluded("abc.svg"))
        assertTrue(config.isDirectoryExcluded("a"))
        assertTrue(config.isDirectoryExcluded("ab"))
        assertTrue(config.isDirectoryExcluded("v10"))
        assertFalse(config.isDirectoryExcluded("v2"))
    }
}
