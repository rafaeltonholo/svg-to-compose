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
import dev.tonholo.s2c.gradle.internal.parser.DiscoveredTemplate
import dev.tonholo.s2c.gradle.internal.parser.IconParserConfigurationImpl
import dev.tonholo.s2c.gradle.internal.parser.TemplateMode
import dev.tonholo.s2c.gradle.internal.parser.findDiscoveredTemplate
import dev.tonholo.s2c.gradle.internal.service.S2cWorkerBridge
import dev.tonholo.s2c.gradle.tasks.worker.IconParsingWorkAction
import dev.tonholo.s2c.gradle.tasks.worker.IconParsingWorkActionResult.Status
import dev.tonholo.s2c.gradle.tasks.worker.toResult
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
import java.util.Properties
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
     * Templates found by auto-discovery, keyed by configuration name and the template
     * folder, relative to the configuration output folder.
     */
    @get:Nested
    internal val discoveredTemplates: Map<String, DiscoveredTemplate>
        get() = activeConfigurations
            .filter { it.iconConfiguration.get().templateMode.getOrElse(TemplateMode.Auto) == TemplateMode.Auto }
            .flatMap { configuration -> discoveredTemplatesOf(configuration) }
            .toMap()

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
            val errors = mutableMapOf<Path, Throwable>()
            val outputFiles = mutableMapOf<Path, Path>()

            activeConfigurations.forEach { configuration ->
                processConfiguration(
                    configuration = configuration,
                    inputChanges = inputChanges,
                    errors = errors,
                    outputFiles = outputFiles,
                    bridgeToken = bridgeToken,
                )
            }

            projectLayout.buildDirectory.dir(WORKER_RESULTS_FOLDER).get().asFile.deleteRecursively()
            updatePersistentOutputRegistry(activeConfigurations, outputFiles, registry)
            registry.save()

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

    private fun processConfiguration(
        configuration: ProcessorConfiguration,
        inputChanges: InputChanges,
        errors: MutableMap<Path, Throwable>,
        outputFiles: MutableMap<Path, Path>,
        bridgeToken: String,
    ) {
        val iconConfiguration = configuration.iconConfiguration.get()
        val isPersistent = iconConfiguration.isCodeGenerationPersistent.orNull == true
        val parent = configuration.origin.get().asFile.toOkioPath()
        val recursive = configuration.recursive.get()

        val (filesToProcess, filesToRemove) = resolveFileChanges(
            configuration = configuration,
            inputChanges = inputChanges,
            isPersistent = isPersistent,
        )

        // Handle removed files. Delete corresponding outputs for both persistent and non-persistent modes.
        // Gradle's @OutputDirectory only handles full directory cleanup on non-incremental builds;
        // individual stale outputs must be removed explicitly during incremental builds.
        filesToRemove.forEach { removedPath ->
            if (isPersistent) {
                val outputPath = registry.getOutput(removedPath.toString()) ?: return@forEach
                logger.output("Deleted origin file detected. Deleting generated file $outputPath.")
                fileManager.delete(outputPath.toPath())
                registry.remove(removedPath.toString())
            } else {
                val parent = configuration.origin.get().asFile.toOkioPath()
                val outputDir = buildOutput(
                    configuration = configuration,
                    recursive = configuration.recursive.get(),
                    path = removedPath,
                    parent = parent,
                )
                val baseName = removedPath.name.substringBeforeLast('.')
                val iconConfig = configuration.iconConfiguration.get()
                val mappedName = iconConfig.mapIconNameTo.orNull?.invoke(baseName) ?: baseName
                val outputFile = outputDir / "${mappedName.pascalCase()}.kt"
                if (fileManager.exists(outputFile)) {
                    logger.output("Deleted origin file detected. Deleting generated file $outputFile.")
                    fileManager.delete(outputFile)
                }
            }
        }

        if (filesToProcess.isEmpty()) {
            logger.info("No files to process for configuration '${configuration.name}'")
            return
        }

        logger.info("Files eligible for processing: ${filesToProcess.map { it.name }}")
        logger.debug("Processing ${filesToProcess.size} files")
        processFiles(
            filesToProcess,
            configuration,
            recursive,
            parent,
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
    ): Pair<List<Path>, List<Path>> {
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
        return added.distinct() to removed
    }

    private fun updatePersistentOutputRegistry(
        activeConfigurations: List<ProcessorConfiguration>,
        outputFiles: Map<Path, Path>,
        registry: PersistentOutputRegistry,
    ) {
        outputFiles.forEach { (origin, output) ->
            val configForOrigin = activeConfigurations.firstOrNull { config ->
                val configOrigin = config.origin.get().asFile.toOkioPath()
                origin.toString().startsWith("$configOrigin/") ||
                    origin == configOrigin
            }
            val isPersistent = configForOrigin?.iconConfiguration?.orNull
                ?.isCodeGenerationPersistent?.orNull == true
            if (isPersistent) {
                registry.register(origin.toString(), output.toString())
            }
        }
    }

    private fun processFiles(
        filesToProcess: List<Path>,
        configuration: ProcessorConfiguration,
        recursive: Boolean,
        parent: Path,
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
        if (!resultsDir.exists()) resultsDir.mkdirs()

        // Concurrency is controlled by chunking based on maxParallelExecutions and Gradle's max workers.
        val chunkSize = if (maxParallelExecutions.get() > 1) maxParallelExecutions.get() else 1
        filesToProcess
            .chunked(chunkSize)
            .forEachIndexed { chunkIndex, chunk ->
                queue = workerExecutor.noIsolation()
                chunk.forEachIndexed { index, path ->
                    val globalIndex = chunkIndex * chunkSize + index
                    val output = buildOutput(configuration, recursive, path, parent)
                    val destinationPackage = buildDestinationPackage(configuration, recursive, path, parent)
                    val resultFile = File(resultsDir, "result-$globalIndex.properties")
                    // Pre-compute file output to avoid passing non-serializable icon name mapper to workers
                    queue.submit(
                        path,
                        iconConfiguration,
                        output,
                        destinationPackage,
                        configuration,
                        resultFile,
                        bridgeToken,
                    )
                }
                queue.await()
            }

        val expectedResultCount = filesToProcess.size
        val actualResultFiles = resultsDir.listFiles()?.size ?: 0
        if (actualResultFiles != expectedResultCount) {
            logger.warn(
                "Expected $expectedResultCount result files but found $actualResultFiles. " +
                    "Some workers may have failed. Please see the logs for further investigation.",
            )
        }

        // Collect results
        resultsDir.listFiles()?.forEach { file ->
            val props = Properties()
            file.inputStream().use { props.load(it) }
            val result = props.toResult()
            val origin = result.origin.toPath()
            when (result.status) {
                Status.Ok -> {
                    val output = result.output.toPath()
                    outputFiles[origin] = output
                }

                Status.Error -> {
                    val errorMessage = result.message
                    errors[origin] = RuntimeException(errorMessage)
                }

                Status.Unknown -> {
                    errors[origin] = RuntimeException("Unexpected error while processing $file")
                }
            }
        }
        resultsDir.deleteRecursively()
    }

    private fun WorkQueue.submit(
        path: Path,
        iconConfiguration: IconParserConfigurationImpl,
        output: Path,
        destinationPackage: String,
        configuration: ProcessorConfiguration,
        resultFile: File,
        bridgeToken: String,
    ) {
        val baseName = path.name.substringBeforeLast('.')
        val mappedName = iconConfiguration.mapIconNameTo.orNull?.invoke(baseName) ?: baseName
        val finalFile = (output / "${mappedName.pascalCase()}.kt").toFile()
        submit(IconParsingWorkAction::class.java) {
            inputFilePath.set(path.toFile().absolutePath)
            outputDirPath.set(finalFile.absolutePath)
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
            templateMode.set(iconConfiguration.templateMode)
            resultFilePath.set(resultFile.absolutePath)
            this.bridgeToken.set(bridgeToken)
            tempDirPath.set(temporaryDir.resolve("worker-${path.name.hashCode()}").absolutePath)
        }
    }

    private fun buildOutput(
        configuration: ProcessorConfiguration,
        recursive: Boolean,
        path: Path,
        parent: Path,
    ): Path = requireNotNull(outputDirectories[configuration.name])
        .toOkioPath()
        .let { output ->
            if (recursive && path.parent != parent) {
                (output / path.relativeTo(parent)).parent
            } else {
                null
            } ?: output
        }

    private fun discoveredTemplatesOf(
        configuration: ProcessorConfiguration,
    ): List<Pair<String, DiscoveredTemplate>> {
        val configurationOutput = requireNotNull(outputDirectories[configuration.name])
        return iconOutputDirectories(configuration)
            .mapNotNull(::findDiscoveredTemplate)
            .distinct()
            .map { template ->
                val templateFolder = template.parentFile.relativeTo(configurationOutput).invariantSeparatorsPath
                "${configuration.name}/$templateFolder".trimEnd('/') to DiscoveredTemplate(file = template)
            }
    }

    private fun iconOutputDirectories(configuration: ProcessorConfiguration): Set<File> {
        val root = configuration.origin.get().asFile.toOkioPath()
        val recursive = configuration.recursive.get()
        return firstIconOfEachFolder(configuration)
            .map { icon -> buildOutput(configuration, recursive, icon, root).toFile() }
            .toSet()
    }

    private fun firstIconOfEachFolder(configuration: ProcessorConfiguration): Collection<Path> {
        val origin = configuration.origin.get().asFile
        val root = origin.toOkioPath()
        val recursive = configuration.recursive.get()
        val iconConfiguration = configuration.iconConfiguration.get()
        val firstIconByFolder = mutableMapOf<File, Path>()
        origin.walkTopDown()
            .maxDepth(if (recursive) Int.MAX_VALUE else 1)
            .filter { file -> file.parentFile !in firstIconByFolder && file.isFile }
            .forEach { file ->
                val path = file.toOkioPath()
                val isIcon = path.isEligibleForProcessing(
                    root = root,
                    recursive = recursive,
                    maxDepth = configuration.maxDepth.orNull,
                    exclude = iconConfiguration.exclude.orNull,
                    excludeDir = iconConfiguration.excludeDir.orNull,
                )
                if (isIcon) firstIconByFolder[file.parentFile] = path
            }
        return firstIconByFolder.values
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
    ): List<Path> {
        val iconConfiguration = configuration.iconConfiguration.get()
        return fileManager.findFilesToProcess(
            from = configuration.origin.get().asFile.toOkioPath(),
            recursive = configuration.recursive.get(),
            maxDepth = configuration.maxDepth.orNull,
            exclude = iconConfiguration.exclude.orNull,
            excludeDir = iconConfiguration.excludeDir.orNull,
        )
    }

    private fun findMissingPersistentOutputs(
        configuration: ProcessorConfiguration,
        registry: PersistentOutputRegistry,
        fileManager: FileManager,
    ): List<Path> {
        val configOrigin = configuration.origin.get().asFile.toOkioPath()
        return registry.allEntries()
            .filter { (origin, output) ->
                origin.startsWith("$configOrigin/") &&
                    fileManager.exists(origin.toPath()) &&
                    !fileManager.exists(output.toPath())
            }
            .map { (origin, _) -> origin.toPath() }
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
    ): List<Path> {
        val configOrigin = configuration.origin.get().asFile.toOkioPath()
        return registry.allEntries()
            .filter { (origin, _) ->
                origin.startsWith("$configOrigin/") &&
                    !fileManager.exists(origin.toPath())
            }
            .map { (origin, _) -> origin.toPath() }
    }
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
): Pair<MutableList<Path>, MutableList<Path>> {
    val iconConfiguration = configuration.iconConfiguration.get()
    val exclude = iconConfiguration.exclude.orNull
    val excludeDir = iconConfiguration.excludeDir.orNull
    val root = configuration.origin.get().asFile.toOkioPath()
    val recursive = configuration.recursive.get()
    val maxDepth = configuration.maxDepth.orNull
    val added = mutableListOf<Path>()
    val removed = mutableListOf<Path>()
    inputChanges.getFileChanges(configuration.origin).forEach { change ->
        val path = change.file.toOkioPath()
        when (change.changeType) {
            ChangeType.ADDED, ChangeType.MODIFIED -> {
                val isEligible = path.isEligibleForProcessing(
                    root = root,
                    recursive = recursive,
                    maxDepth = maxDepth,
                    exclude = exclude,
                    excludeDir = excludeDir,
                )
                if (isEligible) {
                    added.add(path)
                }
            }

            ChangeType.REMOVED -> {
                if (path.hasVectorFileExtension(ignoreCase = true)) {
                    removed.add(path)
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
