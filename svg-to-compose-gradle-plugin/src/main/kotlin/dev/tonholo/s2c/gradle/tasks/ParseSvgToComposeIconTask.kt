package dev.tonholo.s2c.gradle.tasks

import com.android.build.api.variant.AndroidComponentsExtension
import dev.tonholo.s2c.SvgToComposeContextProvider
import dev.tonholo.s2c.error.ErrorCode
import dev.tonholo.s2c.error.ExitProgramException
import dev.tonholo.s2c.extensions.pascalCase
import dev.tonholo.s2c.extensions.toKotlinPackageSegment
import dev.tonholo.s2c.gradle.dsl.IconVisibility
import dev.tonholo.s2c.gradle.dsl.ProcessorConfiguration
import dev.tonholo.s2c.gradle.dsl.SvgToComposeExtension
import dev.tonholo.s2c.gradle.internal.GradleS2cConfig
import dev.tonholo.s2c.gradle.internal.cache.PersistentOutputRegistry
import dev.tonholo.s2c.gradle.internal.inject.GradlePluginGraph
import dev.tonholo.s2c.gradle.internal.logger.setLogLevel
import dev.tonholo.s2c.gradle.internal.parser.IconParserConfigurationImpl
import dev.tonholo.s2c.gradle.internal.service.S2cWorkerBridge
import dev.tonholo.s2c.gradle.tasks.worker.IconParsingWorkAction
import dev.tonholo.s2c.io.FileManager
import dev.tonholo.s2c.io.hasVectorFileExtension
import dev.tonholo.s2c.io.isEligibleForProcessing
import dev.tonholo.s2c.logger.Logger
import dev.zacsweers.metro.HasMemberInjections
import dev.zacsweers.metro.createGraphFactory
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import org.gradle.api.DefaultTask
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileType
import org.gradle.api.file.ProjectLayout
import org.gradle.api.logging.LogLevel
import org.gradle.api.logging.Logging
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.options.Option
import org.gradle.kotlin.dsl.findByType
import org.gradle.kotlin.dsl.withType
import org.gradle.work.ChangeType
import org.gradle.work.InputChanges
import org.gradle.workers.WorkQueue
import org.gradle.workers.WorkerExecutor
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.tasks.AbstractKotlinCompileTool
import java.io.File
import java.util.UUID
import javax.inject.Inject
import dev.tonholo.s2c.gradle.internal.logger.Logger as createGradleLogger
import dev.zacsweers.metro.Inject as MetroInject

internal const val GENERATED_FOLDER = "generated/svgToCompose"
internal const val WORKER_RESULTS_FOLDER = "$GENERATED_FOLDER/worker-results"
internal const val PERSISTENT_REGISTRY_PATH = "$GENERATED_FOLDER/persistent-output-registry.properties"
internal const val COMMON_CONFIGURATION_NAME = "common"

@CacheableTask
@HasMemberInjections
internal abstract class ParseSvgToComposeIconTask @Inject constructor(
    private val projectLayout: ProjectLayout,
) : DefaultTask() {
    @get:Inject
    protected abstract val workerExecutor: WorkerExecutor

    @get:Internal
    internal abstract val logLevel: Property<LogLevel>

    init {
        group = "svg-to-compose"
        description = "Parse svg or avg to compose icons"
    }

    @get:Internal
    internal lateinit var configurations: NamedDomainObjectContainer<ProcessorConfiguration>

    /**
     * Exposes only user-defined (non-common) configurations for Gradle's
     * [Nested] input tracking. The "common" entry is a merge template whose
     * properties are intentionally left unset, so it must not be validated
     * by Gradle's task-input checks.
     */
    @get:Nested
    internal val activeConfigurations: List<ProcessorConfiguration>
        get() = configurations.filter { it.name != COMMON_CONFIGURATION_NAME }

    @get:Input
    internal val configurationNames: List<String>
        get() = configurations.map { it.name }.sorted()

    /**
     * Tracks which directories each processor reads, so that adding or removing one runs a full rebuild.
     * An incremental build cannot map a removed file to its output once its directory is gone.
     * Paths are relative to the project to keep the build cache relocatable.
     */
    @get:Input
    internal val sourceRoots: Map<String, List<String>>
        get() = activeConfigurations.associate { configuration ->
            configuration.name to configuration.sourceConfiguration.get().directories.get()
                .map { it.asFile.relativeToOrSelf(projectLayout.projectDirectory.asFile).invariantSeparatorsPath }
                .sorted()
        }

    @get:Input
    internal abstract val maxParallelExecutions: Property<Int>

    @get:Input
    internal abstract val kmp: Property<Boolean>

    @get:Internal
    @set:Option(option = "silent", description = "Run icon parsing without outputs.")
    internal var silent: Boolean = false

    private val outputDirectories: Map<String, File>
        get() = configurations
            .filter { it.name != COMMON_CONFIGURATION_NAME }
            .associate { configuration ->
                val destination = configuration.destinationPackage.get().replace(".", "/")
                val outputFolder =
                    if (configuration.iconConfiguration.orNull?.isCodeGenerationPersistent?.orNull == true) {
                        projectLayout.projectDirectory.dir(
                            buildString {
                                append(
                                    if (kmp.get()) {
                                        "src/commonMain/kotlin"
                                    } else {
                                        "src/main/kotlin"
                                    },
                                )
                            },
                        ).asFile.toOkioPath()
                    } else {
                        sourceDirectory.get().asFile.toOkioPath()
                    }
                val configurationDestination = outputFolder / destination

                configuration.name to configurationDestination.toFile()
            }

    @get:OutputDirectory
    abstract val sourceDirectory: DirectoryProperty

    @get:LocalState
    val persistentOutputRegistryFile: File
        get() = projectLayout.buildDirectory
            .file(PERSISTENT_REGISTRY_PATH)
            .get()
            .asFile

    @MetroInject
    private lateinit var logger: Logger

    @MetroInject
    private lateinit var fileManager: FileManager

    @MetroInject
    private lateinit var registry: PersistentOutputRegistry

    /**
     * Executes the task: parses configured SVG/AVG files into Compose icons using
     * Gradle's [InputChanges] API for incremental processing.
     *
     * For non-incremental builds, all matching source files are processed. For incremental
     * builds, only added, modified, or removed files are handled. Persistent-mode outputs
     * that were manually deleted are detected and re-generated.
     *
     * @param inputChanges Gradle-provided change information for incremental builds.
     * @throws ExitProgramException if one or more icons fail to parse; the exception
     * contains the underlying causes.
     */
    @TaskAction
    fun run(inputChanges: InputChanges) {
        val graph = createGraph(projectLayout)
        graph.inject(this)
        val bridgeToken = UUID.randomUUID().toString()
        // Processor is created to manage task-level temp directory lifecycle.
        // Workers create their own isolated processors via S2cWorkerBridge.
        val processor = graph.processorFactory.create(temporaryDir.toOkioPath())
        S2cWorkerBridge.register(bridgeToken, graph.processorFactory)
        SvgToComposeContextProvider.initializeWith(config = GradleS2cConfig(logger = Logging.getLogger(javaClass)))
        try {
            logger.setLogLevel(if (silent) LogLevel.QUIET else logLevel.get())
            activeConfigurations.forEach(::checkOutputCollisions)
            val errors = mutableMapOf<Path, Throwable>()
            processConfigurationsAndSaveRegistry(
                inputChanges = inputChanges,
                errors = errors,
                bridgeToken = bridgeToken,
            )

            if (errors.isNotEmpty()) {
                throw ExitProgramException(
                    errorCode = ErrorCode.GradlePluginError,
                    "Failed to parse ${errors.size} icons. See logs for more details",
                    causes = errors.values.toTypedArray(),
                )
            }
        } finally {
            SvgToComposeContextProvider.reset()
            S2cWorkerBridge.unregister(bridgeToken)
            processor.dispose()
        }
    }

    /**
     * Fails when icons from different source directories of [configuration] generate the same file.
     *
     * Scans every source directory, even in incremental builds, because a changed icon can collide with
     * an unchanged one.
     */
    private fun checkOutputCollisions(configuration: ProcessorConfiguration) {
        if (configuration.sourceConfiguration.get().localDirectoryPaths.size < 2) return
        val collisions = findAllFiles(configuration, fileManager)
            .groupBy { (path, root) -> buildOutputFile(configuration, path, root) }
            .filterValues { files -> files.distinctBy { it.root }.size > 1 }
        if (collisions.isNotEmpty()) {
            throw ExitProgramException(
                errorCode = ErrorCode.GradlePluginError,
                collisions.entries.joinToString(
                    separator = "\n",
                    prefix = "Multiple sources in processor '${configuration.name}' generate the same file:\n",
                ) { (output, files) -> "\t- $output: ${files.joinToString { it.path.toString() }}" },
            )
        }
    }

    /**
     * Processes every active configuration, saving the persistent output registry even when processing fails.
     */
    private fun processConfigurationsAndSaveRegistry(
        inputChanges: InputChanges,
        errors: MutableMap<Path, Throwable>,
        bridgeToken: String,
    ) {
        val outputFiles = mutableMapOf<String, MutableMap<Path, Path>>()
        try {
            if (!inputChanges.isIncremental) deleteStalePersistentOutputs()
            activeConfigurations.forEach { configuration ->
                processConfiguration(
                    configuration = configuration,
                    inputChanges = inputChanges,
                    errors = errors,
                    outputFiles = outputFiles.getOrPut(configuration.name) { mutableMapOf() },
                    bridgeToken = bridgeToken,
                )
            }
        } finally {
            projectLayout.buildDirectory.dir(WORKER_RESULTS_FOLDER).get().asFile.deleteRecursively()
            updatePersistentOutputRegistry(activeConfigurations, outputFiles, registry)
            registry.save()
        }
    }

    /**
     * Deletes persistent outputs whose icon was deleted, whose source directory was removed from the processor
     * that generated them, or that the same icon now generates at another path, such as after a nested source
     * directory is added.
     *
     * Gradle only cleans [sourceDirectory] before a full rebuild, not persistent outputs. This runs before any
     * processor generates files, because another processor may now read the same directory or write the same
     * path. Outputs of processors that no longer exist, and of icons that are now excluded, are kept.
     */
    private fun deleteStalePersistentOutputs() {
        val persistentConfigurations = activeConfigurations
            .filter { it.iconConfiguration.get().isCodeGenerationPersistent.orNull == true }
            .associateBy { it.name }
        registry.allEntries().forEach { (origin, output) ->
            val configuration = persistentConfigurations[registry.getProcessor(origin)] ?: return@forEach
            // A deleted icon may no longer be in the icon name mapper, so its output is found through the registry.
            val source = configuration.sourceConfiguration.get().localDirectoryPaths.sourceFile(origin.toPath())
                ?.takeIf { fileManager.exists(it.path) }
            if (source?.isEligible(configuration) == false) return@forEach
            val currentOutput = source?.let { buildOutputFile(configuration, it.path, it.root) }
            if (currentOutput?.toFile()?.absoluteFile != File(output).absoluteFile) {
                logger.output("$origin no longer generates $output. Deleting the generated file.")
                fileManager.delete(output.toPath())
                registry.remove(origin)
            }
        }
    }

    private fun processConfiguration(
        configuration: ProcessorConfiguration,
        inputChanges: InputChanges,
        errors: MutableMap<Path, Throwable>,
        outputFiles: MutableMap<Path, Path>,
        bridgeToken: String,
    ) {
        val iconConfiguration = configuration.iconConfiguration.get()
        val isPersistent = iconConfiguration.isCodeGenerationPersistent.orNull == true
        val recursive = configuration.recursive.get()

        val (filesToProcess, filesToRemove) = resolveFileChanges(
            configuration = configuration,
            inputChanges = inputChanges,
            isPersistent = isPersistent,
        )

        // Handle removed files. Delete corresponding outputs for both persistent and non-persistent modes.
        // Gradle's @OutputDirectory only handles full directory cleanup on non-incremental builds;
        // individual stale outputs must be removed explicitly during incremental builds.
        // An output that another source still generates is kept, such as when an excluded icon is removed.
        val currentOutputs by lazy {
            findAllFiles(configuration, fileManager)
                .mapTo(mutableSetOf()) { (path, root) -> buildOutputFile(configuration, path, root) }
        }
        filesToRemove.forEach { (removedPath, parent) ->
            if (isPersistent) {
                val outputPath = registry.getOutput(removedPath.toString())?.toPath() ?: return@forEach
                if (outputPath !in currentOutputs) {
                    logger.output("Deleted origin file detected. Deleting generated file $outputPath.")
                    fileManager.delete(outputPath)
                }
                registry.remove(removedPath.toString())
            } else {
                val outputFile = buildOutputFile(configuration, removedPath, parent)
                if (outputFile !in currentOutputs && fileManager.exists(outputFile)) {
                    logger.output("Deleted origin file detected. Deleting generated file $outputFile.")
                    fileManager.delete(outputFile)
                }
            }
        }

        if (filesToProcess.isEmpty()) {
            logger.info("No files to process for configuration '${configuration.name}'")
            return
        }

        logger.info("Files eligible for processing: ${filesToProcess.map { it.path.name }}")
        logger.debug("Processing ${filesToProcess.size} files")
        processFiles(
            filesToProcess,
            configuration,
            recursive,
            iconConfiguration,
            errors,
            outputFiles,
            bridgeToken,
        )
        logger.debug("End processing ${filesToProcess.size} files.")
    }

    private fun resolveFileChanges(
        configuration: ProcessorConfiguration,
        inputChanges: InputChanges,
        isPersistent: Boolean,
    ): Pair<List<SourceFile>, List<SourceFile>> {
        if (!inputChanges.isIncremental) {
            logger.info("Non-incremental build for configuration '${configuration.name}'")
            val allFiles = findAllFiles(configuration, fileManager)
            // For persistent mode, detect registry entries whose source files no longer exist
            val removedFromRegistry = if (isPersistent) {
                findDeletedPersistentOrigins(configuration, registry, fileManager)
            } else {
                emptyList()
            }
            return allFiles to removedFromRegistry
        }

        val (added, removed) = collectIncrementalChanges(configuration, inputChanges)
        // Check for persistent outputs that were manually deleted
        if (isPersistent) {
            added.addAll(findMissingPersistentOutputs(configuration, registry, fileManager))
        }
        return added.distinct() to removed.distinct()
    }

    private fun updatePersistentOutputRegistry(
        activeConfigurations: List<ProcessorConfiguration>,
        outputFiles: Map<String, Map<Path, Path>>,
        registry: PersistentOutputRegistry,
    ) {
        activeConfigurations
            .filter { it.iconConfiguration.orNull?.isCodeGenerationPersistent?.orNull == true }
            .forEach { configuration ->
                outputFiles[configuration.name].orEmpty().forEach { (origin, output) ->
                    registry.register(origin.toString(), output.toString(), configuration.name)
                }
            }
    }

    private fun processFiles(
        filesToProcess: List<SourceFile>,
        configuration: ProcessorConfiguration,
        recursive: Boolean,
        iconConfiguration: IconParserConfigurationImpl,
        errors: MutableMap<Path, Throwable>,
        outputFiles: MutableMap<Path, Path>,
        bridgeToken: String,
    ) {
        // Prepare worker queue
        var queue: WorkQueue

        // Directory to store per-work-item result files
        val resultsDir = projectLayout
            .buildDirectory
            .dir("$WORKER_RESULTS_FOLDER/${configuration.name}")
            .get()
            .asFile
        resultsDir.deleteRecursively()
        resultsDir.mkdirs()

        // Concurrency is controlled by chunking based on maxParallelExecutions and Gradle's max workers.
        val chunkSize = if (maxParallelExecutions.get() > 1) maxParallelExecutions.get() else 1
        filesToProcess
            .chunked(chunkSize)
            .forEachIndexed { chunkIndex, chunk ->
                queue = workerExecutor.noIsolation()
                chunk.forEachIndexed { index, (path, parent) ->
                    val globalIndex = chunkIndex * chunkSize + index
                    val outputFile = buildOutputFile(configuration, path, parent)
                    val destinationPackage = buildDestinationPackage(configuration, recursive, path, parent)
                    val resultFile = File(resultsDir, "result-$globalIndex.properties")
                    // Pre-compute file output to avoid passing non-serializable icon name mapper to workers
                    queue.submit(
                        path,
                        iconConfiguration,
                        outputFile,
                        destinationPackage,
                        configuration,
                        resultFile,
                        bridgeToken,
                    )
                }
                queue.await()
            }

        try {
            processWorkerResults(
                configurationName = configuration.name,
                expectedResultCount = filesToProcess.size,
                resultsDir = resultsDir,
                errors = errors,
                outputFiles = outputFiles,
            )
        } finally {
            resultsDir.deleteRecursively()
        }
    }

    private fun WorkQueue.submit(
        path: Path,
        iconConfiguration: IconParserConfigurationImpl,
        outputFile: Path,
        destinationPackage: String,
        configuration: ProcessorConfiguration,
        resultFile: File,
        bridgeToken: String,
    ) {
        submit(IconParsingWorkAction::class.java) {
            inputFilePath.set(path.toFile().absolutePath)
            outputDirPath.set(outputFile.toFile().absolutePath)
            this.destinationPackage.set(destinationPackage)
            this.recursive.set(false) // recursive handled at plugin level
            maxDepth.set(configuration.maxDepth.get())
            optimize.set(configuration.optimize.get())
            minified.set(iconConfiguration.minified.get())
            theme.set(iconConfiguration.theme.get())
            receiverType.set(iconConfiguration.receiverType.orNull)
            addToMaterial.set(iconConfiguration.addToMaterialIcons.get())
            noPreview.set(iconConfiguration.noPreview.get())
            makeInternal.set(iconConfiguration.iconVisibility.get() == IconVisibility.Internal)
            excludePattern.set(iconConfiguration.exclude.orNull?.pattern)
            excludeDirPattern.set(iconConfiguration.excludeDir.orNull?.pattern)
            kmpPreview.set(kmp.get())
            templateFilePath.set(iconConfiguration.templateFile.orNull?.asFile)
            resultFilePath.set(resultFile.absolutePath)
            this.bridgeToken.set(bridgeToken)
            tempDirPath.set(temporaryDir.resolve("worker-${path.name.hashCode()}").absolutePath)
        }
    }

    private fun buildOutputFile(
        configuration: ProcessorConfiguration,
        path: Path,
        parent: Path,
    ): Path {
        val output = requireNotNull(outputDirectories[configuration.name]).toOkioPath()
        val outputDir = if (configuration.recursive.get() && path.parent != parent) {
            (output / path.relativeTo(parent)).parent
        } else {
            null
        } ?: output
        val baseName = path.name.substringBeforeLast('.')
        val mappedName = configuration.iconConfiguration.get().mapIconNameTo.orNull?.invoke(baseName) ?: baseName
        return outputDir / "${mappedName.pascalCase()}.kt"
    }

    private fun buildDestinationPackage(
        configuration: ProcessorConfiguration,
        recursive: Boolean,
        path: Path,
        parent: Path,
    ): String = configuration.destinationPackage.get().let { pkg ->
        pkg + if (recursive && path.parent != parent) {
            ".${
                path.relativeTo(parent).parent?.segments?.joinToString(".") {
                    it.toKotlinPackageSegment()
                }
            }"
        } else {
            ""
        }
    }

    private fun findAllFiles(
        configuration: ProcessorConfiguration,
        fileManager: FileManager,
    ): List<SourceFile> {
        val iconConfiguration = configuration.iconConfiguration.get()
        val roots = configuration.sourceConfiguration.get().localDirectoryPaths
        return roots.flatMap { root ->
            fileManager.findFilesToProcess(
                from = root,
                recursive = configuration.recursive.get(),
                maxDepth = configuration.maxDepth.orNull,
                exclude = iconConfiguration.exclude.orNull,
                excludeDir = iconConfiguration.excludeDir.orNull,
            ).filter { roots.ownerOf(it) == root }.map { SourceFile(it, root) }
        }
    }

    private fun findMissingPersistentOutputs(
        configuration: ProcessorConfiguration,
        registry: PersistentOutputRegistry,
        fileManager: FileManager,
    ): List<SourceFile> {
        val roots = configuration.sourceConfiguration.get().localDirectoryPaths
        return registry.allEntries()
            .filter { (origin, output) ->
                fileManager.exists(origin.toPath()) &&
                    !fileManager.exists(output.toPath())
            }
            .mapNotNull { (origin, _) -> roots.sourceFile(origin.toPath()) }
            .filter { it.isEligible(configuration) }
    }

    /**
     * Finds registry entries whose source files have been deleted. Used during
     * non-incremental persistent builds to detect origins that no longer exist
     * so their outputs can be cleaned up.
     */
    private fun findDeletedPersistentOrigins(
        configuration: ProcessorConfiguration,
        registry: PersistentOutputRegistry,
        fileManager: FileManager,
    ): List<SourceFile> {
        val roots = configuration.sourceConfiguration.get().localDirectoryPaths
        return registry.allEntries()
            .filter { (origin, _) ->
                !fileManager.exists(origin.toPath())
            }
            .mapNotNull { (origin, _) -> roots.sourceFile(origin.toPath()) }
    }
}

private data class SourceFile(val path: Path, val root: Path)

private fun List<Path>.ownerOf(path: Path): Path? = asSequence()
    .filter { path.toNioPath().startsWith(it.toNioPath()) }
    .maxByOrNull { it.segments.size }

private fun List<Path>.sourceFile(path: Path): SourceFile? =
    ownerOf(path)?.let { SourceFile(path, it) }

private fun SourceFile.isEligible(configuration: ProcessorConfiguration): Boolean {
    val iconConfiguration = configuration.iconConfiguration.get()
    return path.isEligibleForProcessing(
        root = root,
        recursive = configuration.recursive.get(),
        maxDepth = configuration.maxDepth.orNull,
        exclude = iconConfiguration.exclude.orNull,
        excludeDir = iconConfiguration.excludeDir.orNull,
    )
}

/**
 * Collects added/modified and removed paths from [inputChanges], applying the
 * same eligibility rules as the full scan in [FileManager.findFilesToProcess]:
 * supported extension, recursion depth, exclude pattern, and excludeDir pattern.
 *
 * Removals are intentionally only filtered by extension, ignoring case: stale
 * outputs from files that previously did not match the current filters still
 * need cleanup when their source is deleted.
 */
private fun collectIncrementalChanges(
    configuration: ProcessorConfiguration,
    inputChanges: InputChanges,
): Pair<MutableList<SourceFile>, MutableList<SourceFile>> {
    val source = configuration.sourceConfiguration.get()
    val roots = source.localDirectoryPaths
    val added = mutableListOf<SourceFile>()
    val removed = mutableListOf<SourceFile>()
    inputChanges.getFileChanges(source.directoryFiles).forEach { change ->
        if (change.fileType == FileType.DIRECTORY) return@forEach
        val file = roots.sourceFile(change.file.toOkioPath()) ?: return@forEach
        when (change.changeType) {
            ChangeType.ADDED, ChangeType.MODIFIED -> {
                if (file.isEligible(configuration)) {
                    added.add(file)
                }
            }

            ChangeType.REMOVED -> {
                if (file.path.hasVectorFileExtension(ignoreCase = true)) {
                    removed.add(file)
                }
            }
        }
    }
    return added to removed
}

/**
 * Registers the "parseSvgToComposeIcon" Gradle task and wires generated sources into the project's Kotlin source sets.
 *
 * Validates the provided extension and fails the build if configuration errors are found. Creates a task
 * configured from the extension (including max parallelism, log level and source directory convention)
 * and makes Kotlin compilation tasks depend on it. If the project is Kotlin Multiplatform, adds the
 * generated directory to the `commonMain` Kotlin source set; otherwise, waits for the Android plugin and
 * adds the generated directory to the Android `main` source set.
 *
 * @param extension The plugin extension containing configuration for parsing SVGs to Compose icons.
 */
internal fun Project.registerParseSvgToComposeIconTask(extension: SvgToComposeExtension) {
    val kmpExtension = extensions.findByType<KotlinMultiplatformExtension>()
    val outputSourceDir = layout.buildDirectory.dir(
        buildString {
            append(GENERATED_FOLDER)
            append(
                if (kmpExtension != null) {
                    "/commonMain"
                } else {
                    "/main"
                },
            )
            append("/kotlin/")
        },
    )

    val task = tasks.register(
        "parseSvgToComposeIcon",
        ParseSvgToComposeIconTask::class.java,
    ) {
        extension.applyCommonIfDefined()
        val errors = extension.validate()
        logger.debug("errors = {}", errors)
        check(errors.isEmpty()) {
            buildString {
                appendLine("Found ${errors.size} configuration errors. See next lines for more details.")
                append(errors.joinToString("\n") { "\t- $it" })
            }
        }

        kmp.set(kmpExtension != null)
        configurations = extension.configurations
        maxParallelExecutions.set(extension.maxParallelExecutions.convention(0))
        logLevel.set(project.gradle.startParameter.logLevel)
        sourceDirectory.set(outputSourceDir)

        // Disable build cache when any configuration uses persistent mode.
        // Persistent outputs live in src/ (outside @OutputDirectory), so restoring
        // from cache would skip the task action and leave persistent outputs stale.
        outputs.cacheIf {
            extension.configurations
                .filter { it.name != COMMON_CONFIGURATION_NAME }
                .none { it.iconConfiguration.orNull?.isCodeGenerationPersistent?.orNull == true }
        }
    }

    // Register this task as a dependency of all Kotlin compile tasks (JVM, JS, Native)
    tasks.withType<AbstractKotlinCompileTool<*>> {
        dependsOn(task)
    }

    when {
        kmpExtension != null -> {
            val sourceSet = kmpExtension.targets
                .first { it.platformType == KotlinPlatformType.common }
                .compilations
                .first { it.platformType == KotlinPlatformType.common }
                .defaultSourceSet
                .kotlin

            sourceSet.srcDirs(outputSourceDir)
        }

        else -> addToAndroidSourceSet(task)
    }
}

/**
 * Registers the task's generated source directory with each Android variant
 * via the [AndroidComponentsExtension] variant API. This keeps resolution
 * fully lazy — [layout.buildDirectory][org.gradle.api.file.ProjectLayout.getBuildDirectory]
 * overrides applied after plugin evaluation are respected.
 *
 * Works with both AGP 8 and AGP 9.
 */
private fun Project.addToAndroidSourceSet(task: TaskProvider<ParseSvgToComposeIconTask>) {
    val androidComponents = project.extensions.getByType(AndroidComponentsExtension::class.java)
    androidComponents.onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(
            task,
            ParseSvgToComposeIconTask::sourceDirectory,
        )
    }
}

/**
 * Creates and configures the GradlePluginGraph used by the task.
 *
 * The returned graph is initialized with the plugin's S2C graph and the project's build directory.
 *
 * @return The configured GradlePluginGraph instance.
 */
private fun createGraph(projectLayout: ProjectLayout): GradlePluginGraph {
    val gradleLogger = Logging.getLogger("ParseSvgToComposeIconTask")
    return createGraphFactory<GradlePluginGraph.Factory>().create(
        config = GradleS2cConfig(logger = gradleLogger),
        logger = createGradleLogger(gradleLogger),
        fileSystem = FileSystem.SYSTEM,
        buildDirectory = projectLayout.buildDirectory,
    )
}
