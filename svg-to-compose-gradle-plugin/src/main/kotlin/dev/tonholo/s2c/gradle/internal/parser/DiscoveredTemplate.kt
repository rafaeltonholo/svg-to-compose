package dev.tonholo.s2c.gradle.internal.parser

import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File

/**
 * Task input for a template found by auto-discovery. Each instance is registered under
 * the output folder that uses it, so the location is part of the input key and only
 * the [file] content needs tracking.
 *
 * @property file The discovered `s2c.template.toml` file.
 */
internal class DiscoveredTemplate(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val file: File,
)
