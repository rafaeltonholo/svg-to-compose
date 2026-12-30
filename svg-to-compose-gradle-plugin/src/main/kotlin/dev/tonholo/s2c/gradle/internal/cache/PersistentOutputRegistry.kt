package dev.tonholo.s2c.gradle.internal.cache

import java.io.File
import java.io.IOException
import java.util.Properties
import java.util.logging.Logger

/**
 * Lightweight registry that tracks which source files produced which output files
 * in persistent mode (output written to `src/` instead of `build/`).
 *
 * Uses [Properties] for storage to avoid adding serialization dependencies.
 * The registry file is managed as Gradle `@LocalState` - preserved across builds
 * but excluded from cache keys.
 */
internal class PersistentOutputRegistry(private val registryFile: File) {
    private val entries: MutableMap<String, String> = mutableMapOf()
    private val processors: MutableMap<String, String> = mutableMapOf()

    init {
        if (registryFile.exists()) {
            try {
                val props = Properties()
                registryFile.inputStream().use { props.load(it) }
                props.stringPropertyNames().forEach { key ->
                    val target = if (key.startsWith(PROCESSOR_PREFIX)) processors else entries
                    target[key.removePrefix(PROCESSOR_PREFIX)] = props.getProperty(key)
                }
            } catch (e: IOException) {
                logger.warning(
                    "Failed to load persistent output registry from ${registryFile.path}: " +
                        "${e.message}. Starting with empty registry.",
                )
            } catch (e: IllegalArgumentException) {
                logger.warning(
                    "Failed to load persistent output registry from ${registryFile.path}: " +
                        "${e.message}. Starting with empty registry.",
                )
            }
        }
    }

    fun register(
        origin: String,
        output: String,
        processor: String? = null,
    ) {
        entries[origin] = output
        if (processor == null) processors.remove(origin) else processors[origin] = processor
    }

    fun getOutput(origin: String): String? = entries[origin]

    /** Returns the name of the processor that generated the output of [origin], if known. */
    fun getProcessor(origin: String): String? = processors[origin]

    fun remove(origin: String) {
        entries.remove(origin)
        processors.remove(origin)
    }

    fun allEntries(): Map<String, String> = entries.toMap()

    fun clear() {
        entries.clear()
        processors.clear()
    }

    fun save() {
        registryFile.parentFile?.mkdirs()
        val props = Properties()
        entries.forEach { (key, value) -> props.setProperty(key, value) }
        processors.forEach { (key, value) -> props.setProperty("$PROCESSOR_PREFIX$key", value) }
        registryFile.outputStream().use { props.store(it, "S2C Persistent Output Registry") }
    }

    companion object {
        private const val PROCESSOR_PREFIX = "processor:"
        private val logger: Logger = Logger.getLogger(PersistentOutputRegistry::class.java.name)
    }
}
