package dev.tonholo.s2c

import dev.tonholo.s2c.config.BuildConfig
import dev.tonholo.s2c.dispatching.FileDispatcher
import dev.tonholo.s2c.dispatching.FileProcessingResult
import dev.tonholo.s2c.domain.FileType
import dev.tonholo.s2c.emitter.CodeEmitterFactory
import dev.tonholo.s2c.emitter.FormatConfig
import dev.tonholo.s2c.emitter.OutputFormat
import dev.tonholo.s2c.emitter.editorconfig.EditorConfigReader
import dev.tonholo.s2c.emitter.template.config.TemplateConfigReader
import dev.tonholo.s2c.error.ErrorCode
import dev.tonholo.s2c.error.ExitProgramException
import dev.tonholo.s2c.error.OptimizationException
import dev.tonholo.s2c.extensions.extension
import dev.tonholo.s2c.extensions.isDirectory
import dev.tonholo.s2c.extensions.isFile
import dev.tonholo.s2c.extensions.pascalCase
import dev.tonholo.s2c.inject.TempDirectory
import dev.tonholo.s2c.io.DefaultTempFileWriter
import dev.tonholo.s2c.io.FileManager
import dev.tonholo.s2c.io.IconWriter
import dev.tonholo.s2c.io.TempFileWriter
import dev.tonholo.s2c.io.findFilesToProcess
import dev.tonholo.s2c.logger.Logger
import dev.tonholo.s2c.optimizer.OptimizerFactory
import dev.tonholo.s2c.output.ConversionEvent
import dev.tonholo.s2c.output.ConversionPhase
import dev.tonholo.s2c.output.FileResult
import dev.tonholo.s2c.output.RunConfig
import dev.tonholo.s2c.output.RunStats
import dev.tonholo.s2c.parser.IconMapperFn
import dev.tonholo.s2c.parser.ImageParser
import dev.tonholo.s2c.parser.ParserConfig
import dev.tonholo.s2c.parser.orDefault
import dev.tonholo.s2c.runtime.S2cConfig
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import kotlin.time.TimeSource

@Suppress("LongParameterList")
@AssistedInject
class Processor(
    private val config: S2cConfig,
    private val logger: Logger,
    private val fileManager: FileManager,
    private val iconWriter: IconWriter,
    @Assisted @param:TempDirectory tempDirectory: Path?,
    private val optimizers: OptimizerFactory,
    private val parser: ImageParser,
    private val codeEmitterFactory: CodeEmitterFactory,
    private val editorConfigReader: EditorConfigReader,
    private val templateConfigReader: TemplateConfigReader,
    private val fileDispatcher: FileDispatcher,
) {
    private val tempFileWriter: TempFileWriter = DefaultTempFileWriter(logger, fileManager, tempDirectory)

    @AssistedFactory
    fun interface Factory {
        fun create(@TempDirectory tempDirectory: Path?): Processor
    }

    /**
     * Starts the processor execution.
     *
     * This function is the main entry point for the SVG and Android Vector
     * Drawable parser.
     *
     * It identifies whether the input path provided is a file or a directory.
     *
     * If it's a directory, it finds all SVG and XML files (not recursive)
     * within and processes each of them.
     *
     * If it's a file, the system ensures it has a Kotlin file extension and
     * proceeds with the processing.
     *
     * Any processing errors are captured and logged. Successful completion
     * is also logged.
     *
     * @param path The input path for the SVG or Android Vector Drawable file(s).
     * @param output The path where the output file(s) should be stored.
     * @param config The configuration parameters for the parser.
     * @throws ExitProgramException In case of an error while parsing the files,
     * @return list of parsed files.
     * or if no files are found at the specified path.
     */
    fun run(
        path: String,
        output: String,
        config: ParserConfig,
        recursive: Boolean,
        maxDepth: Int = AppDefaults.MAX_RECURSIVE_DEPTH,
        mapIconName: IconMapperFn? = null,
        onEvent: ((ConversionEvent) -> Unit)? = null,
    ): List<Path> {
        val emitEvent: (ConversionEvent) -> Unit = onEvent ?: {}
        logger.verbose("Start processor execution")
        val filePath = path.toPath()
        var outputPath = output.toPath()
        val isDirectory = try {
            fileManager.isDirectory(filePath)
        } catch (e: IOException) {
            throw ExitProgramException(
                errorCode = ErrorCode.FileNotFoundError,
                message = """
                    |❌ Failure to parse SVG/Android Vector Drawable to Jetpack Compose.
                    |No SVG or XML file detected on the specified path.
                    |
                """.trimMargin(),
                throwable = e,
            )
        }

        logger.printEmpty()
        var runRecursively = recursive
        val files = if (isDirectory) {
            logger.info("🔍 Directory detected")
            findSvgAndXmlFilesInDirectory(
                outputPath = outputPath,
                filePath = filePath,
                recursive = recursive,
                maxDepth = maxDepth,
                excludePatterns = config.effectiveExcludePatterns,
                excludeDirPatterns = config.effectiveExcludeDirPatterns,
            )
        } else {
            val isExcluded = config.isFileExcluded(filePath.name)
            if (isExcluded) {
                logger.output("File in excluded list. Skipping parse.")
                return emptyList()
            }

            logger.info("🔍 File detected")
            outputPath = ensureKotlinFileExtension(outputPath, filePath, mapIconName.orDefault())
            if (runRecursively) {
                logger.warn("Recursive flag added to a file. Ignoring recursive search.")
                runRecursively = false
            }
            listOf(filePath)
        }

        val optimizers = createOptimizers(files, config.optimize)

        val runMark = TimeSource.Monotonic.markNow()
        emitEvent(
            ConversionEvent.RunStarted(
                config = RunConfig.from(
                    config = config,
                    inputPath = path,
                    outputPath = output,
                    recursive = runRecursively,
                    recursiveDepth = maxDepth,
                    parallel = this.config.parallel,
                ),
                totalFiles = files.size,
                version = BuildConfig.VERSION,
            ),
        )

        val (processedFiles, errors) = processFiles(
            files = files,
            optimizers = optimizers,
            outputPath = outputPath,
            parserConfig = config,
            runRecursively = runRecursively,
            filePath = filePath,
            mapIconName = mapIconName.orDefault(),
            onEvent = emitEvent,
        )

        val runDuration = runMark.elapsedNow()
        val errorCounts = errors
            .map { (_, exception) ->
                when (exception) {
                    is ExitProgramException -> exception.errorCode
                    is OptimizationException -> exception.errorCode
                    else -> ErrorCode.FailedToParseIconError
                }
            }
            .groupingBy { it }
            .eachCount()

        emitEvent(
            ConversionEvent.RunCompleted(
                stats = RunStats(
                    totalFiles = files.size,
                    succeeded = processedFiles.size,
                    failed = errors.size,
                    totalDuration = runDuration,
                    errorCounts = errorCounts,
                ),
            ),
        )

        if (errors.isNotEmpty()) {
            logger.debugSection("Full error messages") {
                errors.filter { (_, exception) ->
                    exception.message?.isNotEmpty() == true
                }.forEach { logger.debug(it) }
            }

            if (onEvent == null) throw buildParseFailure(errors)
        }

        return processedFiles
    }

    fun dispose() {
        tempFileWriter.clear()
    }

    private fun buildParseFailure(errors: List<Pair<Path, Throwable>>): ExitProgramException {
        val fileList = errors.joinToString("\n") { (failedPath, exception) ->
            buildString {
                appendLine("    - $failedPath")
                appendLine("      Cause: ${exception.message}")
            }
        }
        return ExitProgramException(
            errorCode = ErrorCode.FailedToParseIconError,
            message = """
                |Failure to parse (${errors.size}) SVG(s)/Android Vector Drawable(s) to Jetpack Compose.
                |Please see the logs for more information.
                |
                |Files failed to parse:
                |$fileList
            """.trimMargin(),
            causes = errors.map { it.second }.toTypedArray(),
        )
    }

    /**
     * Ensures the output path has a Kotlin file extension (.kt).
     *
     * This function checks if the provided output path has a file extension.
     * If the extension is missing, it appends ".kt". Otherwise, the original
     * output path is returned.
     *
     * @param outputPath The intended output path.
     * @return The validated output path with a guaranteed Kotlin file extension (.kt).
     */
    private fun ensureKotlinFileExtension(
        outputPath: Path,
        inputPath: Path,
        mapIconName: IconMapperFn,
    ): Path = when {
        outputPath.isDirectory -> {
            val filename = inputPath
                .name
                .removeSuffix(FileType.Svg.extension)
                .removeSuffix(FileType.Avg.extension)
                .let(mapIconName)
                .pascalCase()
            logger.info("Output path is a directory. Creating a Kotlin file based on the input file name.")
            outputPath / "$filename.kt"
        }

        outputPath.extension.isEmpty() || outputPath.extension.lowercase() != ".kt" -> {
            logger.info("Output path is missing kotlin file extension. Appending it to the output.")
            "$outputPath.kt".toPath()
        }

        else -> {
            outputPath
        }
    }

    /**
     * Finds SVG and XML files within a directory.
     *
     * This function searches for files with the extensions ".svg" and ".xml" in the
     * specified directory.
     *
     * - It throws an [ExitProgramException] with [ErrorCode.OutputNotDirectoryError]
     * if the output path is not a directory.
     * - It throws an [ExitProgramException] with [ErrorCode.FileNotFoundError] if no
     * SVG or XML files are found in the directory.
     *
     * @param outputPath The path to the directory to search for files.
     * @param filePath The path of the current directory being processed.
     * @param recursive Enable recursive directory search.
     * @param maxDepth Define how deep the recursive directory should go.
     * @throws ExitProgramException If an error occurs during processing.
     * @return A List containing all the discovered SVG/XML files.
     */
    private fun findSvgAndXmlFilesInDirectory(
        outputPath: Path,
        filePath: Path,
        recursive: Boolean,
        maxDepth: Int,
        excludePatterns: List<Regex> = emptyList(),
        excludeDirPatterns: List<Regex> = emptyList(),
    ): List<Path> = buildList {
        if (outputPath.isDirectory.not()) {
            logger.printEmpty()
            throw ExitProgramException(
                errorCode = ErrorCode.OutputNotDirectoryError,
                message = """
                    |❌ ERROR: The specified output path is not a directory. 
                    |When the input is a directory, the output MUST also be a directory.
                    |
                    |If you pointed to a directory path, make sure the output directory already exists.
                    |
                """.trimMargin(),
            )
        }

        val imageFiles = fileManager.findFilesToProcess(
            from = filePath,
            recursive = recursive,
            maxDepth = maxDepth,
            exclude = excludePatterns,
            excludeDir = excludeDirPatterns,
        )

        logger.verbose("svg/xml files = $imageFiles")

        addAll(imageFiles)

        if (isEmpty()) {
            throw ExitProgramException(
                errorCode = ErrorCode.FileNotFoundError,
                message = """
                        |❌ Failure to parse SVG/Android Vector Drawable to Jetpack Compose.
                        |No SVG or XML files detected in the directory.
                        |
                """.trimMargin(),
            )
        }
    }

    private fun createOptimizers(files: List<Path>, optimize: Boolean) = if (optimize) {
        logger.verbose("Verifying optimization dependencies")
        optimizers.verifyDependency(
            hasSvg = files.any { it.extension == FileType.Svg.extension },
            hasAvg = files.any { it.extension == FileType.Avg.extension },
        )
        logger.verbose("Finished verification")
        optimizers
    } else {
        null
    }

    /**
     * This function processes multiple files to convert SVG or Android Vector Drawable to
     * Jetpack Compose icons.
     *
     * @param files The list of files to process.
     * @param optimizers The optimizer factory.
     * @param outputPath The output path.
     * @param parserConfig The parser configuration.
     * @param runRecursively Whether to run recursively.
     * @param filePath The file path.
     * @param mapIconName The icon name mapper function.
     * @param onEvent The event callback.
     * @return A pair of successfully processed file paths and failed file-error pairs.
     */
    private fun processFiles(
        files: List<Path>,
        optimizers: OptimizerFactory?,
        outputPath: Path,
        parserConfig: ParserConfig,
        runRecursively: Boolean,
        filePath: Path,
        mapIconName: IconMapperFn,
        onEvent: (ConversionEvent) -> Unit,
    ): Pair<List<Path>, List<Pair<Path, Exception>>> {
        val results = fileDispatcher.dispatch(files) { index, file ->
            val fileMark = TimeSource.Monotonic.markNow()
            onEvent(ConversionEvent.FileStarted(fileName = file.name, index = index))
            try {
                val processedFile = processFile(
                    file = file,
                    optimizers = optimizers,
                    output = outputPath,
                    config = parserConfig,
                    recursive = runRecursively,
                    basePath = filePath,
                    mapIconName = mapIconName,
                    onEvent = onEvent,
                )
                onEvent(
                    ConversionEvent.FileCompleted(
                        fileName = file.name,
                        duration = fileMark.elapsedNow(),
                        result = FileResult.Success,
                    ),
                )
                FileProcessingResult.Success(processedFile)
            } catch (e: ExitProgramException) {
                handleFailure(file = file, fileMark = fileMark, error = e, errorCode = e.errorCode, onEvent = onEvent)
            } catch (e: OptimizationException) {
                handleFailure(file = file, fileMark = fileMark, error = e, errorCode = e.errorCode, onEvent = onEvent)
            } catch (e: IOException) {
                handleFailure(
                    file = file,
                    fileMark = fileMark,
                    error = e,
                    errorCode = ErrorCode.FileNotFoundError,
                    onEvent = onEvent,
                )
            } catch (e: NumberFormatException) {
                // Parsers throw NumberFormatException for malformed SVG
                // width/height/viewBox attributes. Convert to a per-file
                // failure so a single bad file does not abort the batch.
                handleFailure(
                    file = file,
                    fileMark = fileMark,
                    error = e,
                    errorCode = ErrorCode.FailedToParseIconError,
                    onEvent = onEvent,
                )
            } catch (e: IllegalArgumentException) {
                handleFailure(
                    file = file,
                    fileMark = fileMark,
                    error = e,
                    errorCode = ErrorCode.FailedToParseIconError,
                    onEvent = onEvent,
                )
            } catch (e: IllegalStateException) {
                handleFailure(
                    file = file,
                    fileMark = fileMark,
                    error = e,
                    errorCode = ErrorCode.FailedToParseIconError,
                    onEvent = onEvent,
                )
            }
        }
        val processedFiles = results.filterIsInstance<FileProcessingResult.Success>().map { it.path }
        val errors = results.filterIsInstance<FileProcessingResult.Failed>().map { it.file to it.error }
        return processedFiles to errors
    }

    /**
     * Emits a [ConversionEvent.FileCompleted] failure event, logs the error, and
     * returns a [FileProcessingResult.Failed] for the dispatcher to aggregate.
     *
     * Extracted to a single helper so every caught exception type produces the
     * same user-facing failure shape without duplicating 14 lines of boilerplate.
     */
    private fun handleFailure(
        file: Path,
        fileMark: TimeSource.Monotonic.ValueTimeMark,
        error: Exception,
        errorCode: ErrorCode,
        onEvent: (ConversionEvent) -> Unit,
    ): FileProcessingResult.Failed {
        onEvent(
            ConversionEvent.FileCompleted(
                fileName = file.name,
                duration = fileMark.elapsedNow(),
                result = FileResult.Failed(
                    errorCode = errorCode,
                    message = error.message ?: "Unknown error",
                    stackTrace = error.stackTraceToString(),
                ),
            ),
        )
        logger.error("Failed to process $file. Error message: ${error.message}", error)
        return FileProcessingResult.Failed(file, error)
    }

    /**
     * This function processes one file to convert SVG or Android Vector Drawable to
     * Jetpack Compose icons.
     *
     * @param file The path of the file that this function is processing.
     * It expects a Path object which contains the complete directory path of the
     * file to be converted.
     * @param optimizers An optional Optimizer Factory object that can be used to
     * optimize the SVG.  If an Optimizer object is passed, the SVG will be optimized
     * before conversion. If set to null, the SVG will not be optimized.
     * @param output The path location where the result files are expected to be stored
     * after SVG conversion. It expects a Path object which contains the complete
     * directory path where files will be saved.
     * @param config The Parser Configuration. This contains settings for the conversion
     * process. This function raises an exception if something goes wrong during the process.
     */
    private fun processFile(
        file: Path,
        optimizers: OptimizerFactory?,
        output: Path,
        config: ParserConfig,
        recursive: Boolean,
        basePath: Path,
        mapIconName: IconMapperFn,
        onEvent: (ConversionEvent) -> Unit,
    ): Path {
        val iconName = if (output.isFile) {
            output.segments.last().removeSuffix(output.extension)
        } else {
            file.name.removeSuffix(FileType.Svg.extension).removeSuffix(FileType.Avg.extension)
        }.let(mapIconName)
        val targetFile = tempFileWriter.create(
            file = file,
        )

        if (optimizers != null) {
            onEvent(ConversionEvent.FileStepChanged(fileName = file.name, step = ConversionPhase.Optimizing))
        }
        val finalFile = optimizers?.optimize(targetFile) ?: targetFile

        val relativePackage = buildRelativePackage(
            recursive = recursive,
            file = file,
            basePath = basePath,
            parent = file.parent,
        )

        val pkg = "${config.pkg}$relativePackage"

        onEvent(ConversionEvent.FileStepChanged(fileName = file.name, step = ConversionPhase.Parsing))
        logger.info("👓 Parsing the ${finalFile.extension} file")
        val iconModel = parser.parseToModel(
            file = finalFile,
            iconName = iconName,
            config = config.copy(
                pkg = pkg,
            ),
        )

        val iconOutput = if (recursive.not() || file == basePath) {
            output
        } else {
            output / relativePackage.removePrefix(".").replace(".", "/")
        }

        val resolved = config.formatConfig ?: editorConfigReader.resolve(
            outputPath = iconOutput,
            defaults = FormatConfig(),
        )
        val formatConfig = config.formatOverrides?.applyTo(resolved) ?: resolved
        val templateEmitterConfig = config.template?.let { templateConfig ->
            val configPath = templateConfig.configPath
            if (configPath != null) {
                templateConfigReader.resolve(configPath)
            } else if (!templateConfig.noDiscovery) {
                templateConfigReader.discover(iconOutput)
            } else {
                null
            }
        }
        onEvent(ConversionEvent.FileStepChanged(fileName = file.name, step = ConversionPhase.Generating))
        val emitter = codeEmitterFactory.create(
            outputFormat = OutputFormat.IMAGE_VECTOR,
            formatConfig = formatConfig,
            templateEmitterConfig = templateEmitterConfig,
        )
        val fileContents = emitter.emit(iconModel)

        logger.verbose("File contents = $fileContents")
        onEvent(ConversionEvent.FileStepChanged(fileName = file.name, step = ConversionPhase.Writing))
        val outputFile = iconWriter.write(
            iconName = iconName,
            fileContents = fileContents,
            output = iconOutput,
        )

        if (config.keepTempFolder.not()) {
            tempFileWriter.clearFile(file)
        }

        return outputFile
    }

    private fun buildRelativePackage(
        recursive: Boolean,
        file: Path,
        basePath: Path,
        parent: Path?,
    ) = if (recursive.not() || file == basePath) {
        ""
    } else {
        buildString {
            val stack = mutableListOf<String>()
            var currentParent = parent
            while (currentParent != null && currentParent != basePath) {
                stack += currentParent.name
                currentParent = currentParent.parent
            }
            while (stack.isNotEmpty()) {
                append(".${stack.removeLast()}")
            }
        }
    }
}
